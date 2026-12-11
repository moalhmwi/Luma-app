package com.lumacontrol.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.lumacontrol.data.Device
import com.lumacontrol.protocol.HexUtils
import com.lumacontrol.protocol.MagicLanternProtocol as Protocol
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class BleOperationInvalidated : IllegalStateException("Bluetooth operation was superseded")
internal class BleLinkLost(message: String) : IllegalStateException(message)

/** Accessed on the main thread. All GATT callbacks are delivered on the same handler. */
@SuppressLint("MissingPermission")
class BleManager(private val context: Context, private val scope: CoroutineScope) : BleTransport {
    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val handler = Handler(Looper.getMainLooper())
    private val gate = Mutex()
    private val _state = MutableStateFlow<BleState>(BleState.Disconnected)
    val state = _state.asStateFlow()
    private val _events = MutableStateFlow<List<String>>(emptyList())
    val events = _events.asStateFlow()
    private val _services = MutableStateFlow<List<String>>(emptyList())
    val services = _services.asStateFlow()
    private val _devices = MutableStateFlow<List<Candidate>>(emptyList())
    val devices = _devices.asStateFlow()

    var onLinkLost: () -> Unit = {}
    private var scanJob: Job? = null
    private var link: BluetoothGatt? = null
    private var ready: CompletableDeferred<BluetoothGattCharacteristic>? = null
    private var writer: BluetoothGattCharacteristic? = null
    private var writeResult: CompletableDeferred<Int>? = null
    private var descriptorResult: CompletableDeferred<Int>? = null
    private var notificationAttempted = false
    private var connectionGeneration = 0L
    private val writeGate = Mutex()
    var debug = false

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                    BluetoothAdapter.STATE_OFF, BluetoothAdapter.STATE_TURNING_OFF -> {
                        stopScan()
                        connectionGeneration++
                        closeLink(BleState.BluetoothDisabled)
                    }
                    BluetoothAdapter.STATE_ON -> {
                        refresh()
                        onLinkLost()
                    }
                }
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED
        )
    }

    fun hasPermission() = listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        .all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun availability(): BleState? = when {
        !hasPermission() -> BleState.PermissionRequired
        adapter == null -> BleState.Error("This phone has no Bluetooth adapter")
        runCatching { adapter?.isEnabled }.getOrNull() != true -> BleState.BluetoothDisabled
        else -> null
    }

    fun refresh() {
        val problem = availability()
        if (problem != null) {
            stopScan()
            connectionGeneration++
            closeLink(problem)
        } else if (state.value == BleState.PermissionRequired || state.value == BleState.BluetoothDisabled) {
            move(BleState.Disconnected)
        }
    }

    fun scan() {
        refresh()
        if (availability() != null || scanJob?.isActive == true) return
        val previousScan = scanJob
        disconnect()
        val generation = connectionGeneration
        val bluetooth = adapter ?: return
        scanJob = scope.launch {
            previousScan?.join()
            if (generation != connectionGeneration) return@launch
            _devices.value = emptyList()
            move(BleState.Scanning)
            try {
                withTimeoutOrNull(12_000) {
                    BleScanner(bluetooth).scan().collect { result ->
                        _devices.value = (_devices.value.filterNot { it.device.address == result.device.address } + result)
                            .sortedWith(compareByDescending<Candidate> { it.likelyCompatible }.thenByDescending { it.rssi })
                            .take(100)
                    }
                }
                if (state.value == BleState.Scanning) move(BleState.Disconnected)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                move(availability() ?: BleState.Error(e.message ?: "Scan failed"))
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        if (state.value == BleState.Scanning) move(BleState.Disconnected)
    }

    suspend fun connect(device: Device, timeoutMs: Long, retries: Boolean) {
        val generation = connectionGeneration
        gate.withLock {
            verifyGeneration(generation)
            availability()?.let {
                closeLink(it)
                error(it.label)
            }
            if (link?.device?.address == device.address && writer != null) return@withLock
            stopScan()
            scanJob?.join()
            _services.value = emptyList()
            val attempts = if (retries) 2 else 1
            repeat(attempts) { index ->
                verifyGeneration(generation)
                closeLink(BleState.Disconnected)
                move(state.value.transition(if (index == 0) LinkEvent.Start else LinkEvent.Retry))
                try {
                    val remote = checkNotNull(adapter).getRemoteDevice(device.address)
                    val discovered = CompletableDeferred<BluetoothGattCharacteristic>()
                    ready = discovered
                    val connectingGatt = checkNotNull(remote.connectGatt(
                        context, false, callback, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, handler
                    )) { "GATT connection could not start" }
                    link = connectingGatt
                    val characteristic = withTimeoutOrNull(timeoutMs) { discovered.await() } ?: error("Connection timed out")
                    verifyGeneration(generation)
                    check(link === connectingGatt) { "LED connection lost during discovery" }
                    writer = characteristic
                    ready = null
                    move(state.value.transition(LinkEvent.ServicesReady))
                    return@withLock
                } catch (e: CancellationException) {
                    if (generation == connectionGeneration) closeLink(availability() ?: BleState.Disconnected)
                    throw e
                } catch (e: Exception) {
                    verifyGeneration(generation)
                    val message = e.message ?: "Could not connect"
                    val problem = availability()
                    val terminal = index == attempts - 1 || e is IncompatibleDevice || problem != null
                    closeLink(problem ?: if (terminal) {
                        BleState.Error(if (e is IncompatibleDevice) message else "$message. Check range or close another LED app.")
                    } else BleState.Reconnecting)
                    if (terminal) error(state.value.label)
                    delay(400)
                }
            }
        }
    }

    private fun verifyGeneration(generation: Long) {
        if (generation != connectionGeneration) throw BleOperationInvalidated()
    }

    override suspend fun write(bytes: ByteArray) {
        writeWhileCurrent(bytes) { true }
    }

    suspend fun writeWhileCurrent(bytes: ByteArray, isCurrent: () -> Boolean): Boolean {
        val generation = connectionGeneration
        return writeGate.withLock {
            verifyGeneration(generation)
            val gatt = link ?: throw BleLinkLost("LED disconnected")
            val characteristic = writer ?: throw BleLinkLost("LED services are not ready")
            repeat(3) { attempt ->
                if (!isCurrent()) return@withLock false
                verifyGeneration(generation)
                if (link !== gatt) throw BleLinkLost("LED disconnected during write")
                val result = CompletableDeferred<Int>()
                writeResult = result
                try {
                    log("TX ${HexUtils.format(bytes)}")
                    val accepted = startWrite(gatt, characteristic, bytes)
                    val status = if (accepted) withTimeoutOrNull(1_200) { result.await() } else null
                    if (status == BluetoothGatt.GATT_SUCCESS) return@withLock true
                    if (accepted && status == null) {
                        // A late callback cannot be matched safely to a later write on this link.
                        val problem = BleState.Error("Bluetooth write timed out")
                        closeLink(problem)
                        onLinkLost()
                        throw BleLinkLost(problem.label)
                    }
                    log("Write attempt ${attempt + 1}: ${status ?: "rejected before submission"}")
                } catch (e: SecurityException) {
                    refresh()
                    error((availability() ?: BleState.PermissionRequired).label)
                } finally {
                    writeResult = null
                }
                if (attempt < 2) delay(65)
            }
            error("Bluetooth rejected the write")
        }
    }

    private fun startWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, bytes: ByteArray): Boolean {
        if (Build.VERSION.SDK_INT >= 33) {
            val status = gatt.writeCharacteristic(characteristic, bytes, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
            if (status != BluetoothStatusCodes.SUCCESS) log("FFF3 enqueue result $status")
            return status == BluetoothStatusCodes.SUCCESS
        }
        @Suppress("DEPRECATION")
        return characteristic.run {
            writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            value = bytes
            gatt.writeCharacteristic(this)
        }
    }

    fun disconnect() {
        stopScan()
        connectionGeneration++
        closeLink(availability() ?: state.value.transition(LinkEvent.Closed), BleOperationInvalidated())
    }

    suspend fun subscribeNotifications() = writeGate.withLock {
        val gatt = link ?: return@withLock
        if (!debug || notificationAttempted) return@withLock
        notificationAttempted = true
        val characteristic = gatt.getService(Protocol.service)?.getCharacteristic(Protocol.notify)
        val descriptor = characteristic?.getDescriptor(Protocol.cccd)
        if (characteristic == null || descriptor == null ||
            characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY == 0 ||
            !gatt.setCharacteristicNotification(characteristic, true)
        ) {
            log("FFF4 notifications unavailable")
            return@withLock
        }
        val bytes = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        val result = CompletableDeferred<Int>()
        descriptorResult = result
        try {
            val started = if (Build.VERSION.SDK_INT >= 33) {
                gatt.writeDescriptor(descriptor, bytes) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                descriptor.run { value = bytes; gatt.writeDescriptor(this) }
            }
            if (!started) {
                log("FFF4 subscription rejected")
            } else if (withTimeoutOrNull(1_200) { result.await() } == null) {
                val problem = BleState.Error("FFF4 subscription timed out. Disable debug mode and reconnect.")
                closeLink(problem)
                error(problem.label)
            }
        } catch (e: CancellationException) {
            // There may still be a descriptor operation in flight.
            if (link === gatt) closeLink(availability() ?: BleState.Disconnected)
            throw e
        } finally {
            descriptorResult = null
        }
    }

    private fun closeLink(next: BleState, cause: Exception = IllegalStateException(next.label)) {
        val old = link
        link = null
        writer = null
        notificationAttempted = false
        ready?.completeExceptionally(cause)
        ready = null
        writeResult?.completeExceptionally(cause)
        descriptorResult?.completeExceptionally(cause)
        runCatching { old?.disconnect() }
        runCatching { old?.close() }
        move(next)
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (gatt !== link) return
            log("GATT connection status=$status state=$newState")
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                move(state.value.transition(LinkEvent.LinkUp))
                if (runCatching { gatt.discoverServices() }.getOrDefault(false).not()) {
                    ready?.completeExceptionally(IllegalStateException("Service discovery failed"))
                }
            } else {
                val established = writer != null
                val problem = availability() ?: BleState.Error("LED connection lost ($status)")
                closeLink(problem, BleLinkLost(problem.label))
                if (established) onLinkLost()
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (gatt !== link) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                ready?.completeExceptionally(IllegalStateException("Service discovery failed ($status)"))
                return
            }
            _services.value = gatt.services.flatMap { service ->
                listOf("Service ${service.uuid}") + service.characteristics.map {
                    "  ${it.uuid} · properties 0x${it.properties.toString(16)}"
                }
            }
            val characteristic = gatt.getService(Protocol.service)?.getCharacteristic(Protocol.write)
            if (characteristic == null ||
                characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE == 0
            ) {
                ready?.completeExceptionally(IncompatibleDevice("Missing FFF0/FFF3 write without response"))
            } else {
                ready?.complete(characteristic)
            }
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (gatt !== link || characteristic.uuid != Protocol.write) return
            log("FFF3 write result $status")
            writeResult?.complete(status)
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (gatt !== link || descriptor.uuid != Protocol.cccd || descriptor.characteristic.uuid != Protocol.notify) return
            log("FFF4 subscription result $status")
            descriptorResult?.complete(status)
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (gatt === link && characteristic.uuid == Protocol.notify) log("RX ${HexUtils.format(value)}")
        }

        @Suppress("OVERRIDE_DEPRECATION")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            characteristic.value?.let { onCharacteristicChanged(gatt, characteristic, it) }
        }
    }

    private fun move(next: BleState) {
        if (_state.value != next) log(next.label)
        _state.value = next
    }

    private fun log(message: String) {
        if (debug) _events.value = (_events.value + message).takeLast(100)
    }

    private class IncompatibleDevice(message: String) : IllegalStateException(message)
}
