package com.lumacontrol

import android.app.Application
import android.os.SystemClock
import com.lumacontrol.ble.*
import com.lumacontrol.data.*
import com.lumacontrol.protocol.MagicLanternProtocol as Protocol
import com.lumacontrol.protocol.ProtocolProfile
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class LumaApplication : Application() {
    lateinit var controller: LightingController
        private set
    override fun onCreate() {
        super.onCreate()
        controller = LightingController(this)
    }
}

class LightingController(private val app: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val repository = SettingsRepository(app)
    val ble = BleManager(app, scope)
    val settings = repository.settings.stateIn(scope, SharingStarted.Eagerly, Settings())
    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()
    private val _brightnessDraft = MutableStateFlow<Int?>(null)
    val brightness = combine(settings, _brightnessDraft) { s, draft -> draft ?: s.brightness }
        .stateIn(scope, SharingStarted.Eagerly, 50)
    private val queue = BleCommandQueue(scope, { settings.value.interval.toLong() }, SystemClock::elapsedRealtime) {
        if (it !is BleOperationInvalidated) _message.value = it.message ?: "Bluetooth action failed"
    }

    private data class BrightnessIntent(
        val address: String, val generation: Long, val gesture: Long, val percent: Int, val increases: Boolean
    )
    private var latestBrightness: BrightnessIntent? = null
    private var lastBrightness: BrightnessIntent? = null
    private var submittedCct: Boolean? = null
    private var gesture = 0L
    private var gestureBaseline: Int? = null
    private var deviceGeneration = 0L
    private var selectedAddress: String? = null
    private var surfaces = 0
    private var closeJob: Job? = null
    private var connectJob: Job? = null
    private var selectionJob: Job? = null
    private var selecting = false
    private var manuallyDisconnected = false
    private var openedWithConnect = false

    init {
        scope.launch {
            var debug = false
            settings.collect { current ->
                val changed = selectedAddress != current.device?.address
                selectedAddress = current.device?.address
                ble.debug = current.debug
                if ((changed && openedWithConnect) || (current.debug && !debug)) {
                    if (surfaces > 0) ensureConnected()
                }
                debug = current.debug
            }
        }
        ble.onLinkLost = {
            lastBrightness = null
            if (settings.value.reconnect && surfaces > 0 && !manuallyDisconnected) {
                ensureConnected()
            }
        }
        ble.refresh()
    }

    fun open(connect: Boolean) {
        surfaces++
        openedWithConnect = openedWithConnect || connect
        closeJob?.cancel()
        if (surfaces == 1) manuallyDisconnected = false
        ble.refresh()
        if (connect) ensureConnected()
    }

    fun close() {
        surfaces = (surfaces - 1).coerceAtLeast(0)
        if (surfaces == 0) {
            openedWithConnect = false
            ble.stopScan()
            closeJob = scope.launch {
                delay(30_000)
                invalidate()
            }
        }
    }

    fun clearMessage() { _message.value = null }

    fun ensureConnected() {
        if (selecting || manuallyDisconnected || connectJob?.isActive == true) return
        val device = settings.value.device ?: return
        connectJob = scope.launch {
            report {
                val s = settings.value
                ble.connect(device, s.timeout * 1_000L, s.reconnect)
                if (s.debug) ble.subscribeNotifications()
            }
        }
    }

    fun scan() {
        if (selecting) return
        invalidate()
        ble.scan()
    }

    fun connectAgain() {
        manuallyDisconnected = false
        ensureConnected()
    }

    fun select(device: Device) {
        if (selecting) return
        manuallyDisconnected = false
        invalidate()
        selecting = true
        selectionJob = scope.launch {
            try {
                report {
                    val s = settings.value
                    ble.connect(device, s.timeout * 1_000L, s.reconnect)
                    repository.select(s.device?.takeIf { it.address == device.address } ?: device)
                    _message.value = "LED device saved"
                    if (s.debug) ble.subscribeNotifications()
                }
            } finally {
                selecting = false
            }
        }
    }

    fun rename(alias: String) {
        val device = settings.value.device ?: return
        scope.launch { report { repository.forDevice(device.address, Keys.alias, alias.trim().take(40)) } }
    }

    fun disconnect() {
        manuallyDisconnected = true
        invalidate()
    }

    fun forget() {
        disconnect()
        scope.launch { report { repository.select(null) } }
    }

    private fun invalidate() {
        deviceGeneration++
        submittedCct = null
        latestBrightness = null
        lastBrightness = null
        gestureBaseline = null
        queue.clearPending()
        _brightnessDraft.value = null
        connectJob?.cancel()
        selectionJob?.cancel()
        ble.disconnect()
    }

    fun setBrightness(percent: Int, final: Boolean = false) {
        if (selecting) return
        val device = settings.value.device
        val level = percent.coerceIn(1, 100)
        val baseline = gestureBaseline ?: (_brightnessDraft.value ?: settings.value.brightness)
        val gestureId = gesture
        _brightnessDraft.value = level
        gestureBaseline = baseline
        if (final) scope.launch {
            report {
                if (device == null) repository.set(Keys.brightness, level)
                else repository.forDevice(device.address, Keys.brightness, level)
            }
        }
        if (final) {
            gesture++
            gestureBaseline = null
        }
        if (device == null) return
        val intent = BrightnessIntent(device.address, deviceGeneration, gestureId, level, level > baseline)
        latestBrightness = intent
        queue.brightness(BleCommand {
            repeat(2) { attempt ->
                if (!isCurrent(device, intent.generation) || latestBrightness == null) return@BleCommand
                try {
                    submitLatestBrightness(device)
                    return@BleCommand
                } catch (error: BleLinkLost) {
                    if (attempt != 0 || !settings.value.reconnect || ble.availability() != null) throw error
                }
            }
        })
    }

    private suspend fun submitLatestBrightness(device: Device) {
        connectForWrite(device)
        val pending = latestBrightness ?: return
        if (!isCurrent(device, pending.generation) || pending.address != device.address || pending == lastBrightness) return
        val s = settings.value
        if (pending.increases && s.powerValidated && s.submittedPower == false) {
            repository.forDevice(device.address, Keys.requestedPower, true)
            requireCurrent(device, pending.generation)
            val powered = ble.writeWhileCurrent(Protocol.power(true, ProtocolProfile.MagicLantern)) {
                pending == latestBrightness && isCurrent(device, pending.generation)
            }
            if (!powered) return
            repository.forDevice(device.address, Keys.submittedPower, true)
            delay(s.interval.toLong())
        }
        val submitted = ble.writeWhileCurrent(Protocol.brightness(pending.percent, submittedCct ?: (s.warmPercent != null))) {
            pending == latestBrightness && isCurrent(device, pending.generation)
        }
        if (submitted && isCurrent(device, pending.generation)) {
            lastBrightness = pending
            repository.forDevice(device.address, Keys.submittedBrightness, pending.percent)
        }
    }

    fun setPower(on: Boolean, profile: ProtocolProfile = ProtocolProfile.MagicLantern) {
        val device = settings.value.device
        if (device != null && !selecting) {
            // Power actions supersede slider values queued before this tap.
            latestBrightness = null
            scope.launch { report { repository.forDevice(device.address, Keys.requestedPower, on) } }
        }
        action { target, _ ->
            ble.write(Protocol.power(on, profile))
            repository.forDevice(target.address, Keys.submittedPower, on)
            lastBrightness = null
        }
    }

    fun setColor(rgb: Int) {
        scope.launch { report { repository.color(rgb) } }
        action { device, generation ->
            ble.write(colorPacket(rgb))
            requireCurrent(device, generation)
            submittedCct = false
            lastBrightness = null
            repository.submitRgb(device.address, rgb)
        }
    }

    fun setWhiteTemperature(warm: Int) = action { device, generation ->
        submitWhiteTemperature(device, generation, warm, _brightnessDraft.value ?: settings.value.brightness)
    }

    private suspend fun submitWhiteTemperature(device: Device, generation: Long, warm: Int, percent: Int) {
        ble.write(Protocol.colorTemperature(warm))
        requireCurrent(device, generation)
        submittedCct = true
        lastBrightness = null
        repository.setWhiteTemperature(device.address, warm)
        delay(settings.value.interval.toLong())
        requireCurrent(device, generation)
        ble.write(Protocol.brightness(percent, cct = true))
        repository.forDevice(device.address, Keys.submittedBrightness, percent)
    }

    fun applyPreset(preset: LightingPreset) {
        _brightnessDraft.value = preset.brightness
        scope.launch {
            report {
                if (preset.warmPercent == null) repository.color(preset.rgb)
                repository.set(Keys.brightness, preset.brightness)
            }
        }
        // The latest preset supersedes pending slider values. Subsequent slider input still wins.
        latestBrightness = null
        action { device, generation ->
            if (preset.warmPercent != null) {
                submitWhiteTemperature(device, generation, preset.warmPercent, preset.brightness)
            } else {
                ble.write(colorPacket(preset.rgb))
                requireCurrent(device, generation)
                submittedCct = false
                lastBrightness = null
                repository.submitRgb(device.address, preset.rgb)
                delay(settings.value.interval.toLong())
                requireCurrent(device, generation)
                ble.write(Protocol.brightness(preset.brightness))
                repository.forDevice(device.address, Keys.submittedBrightness, preset.brightness)
            }
        }
    }

    fun raw(bytes: ByteArray) = action { _, _ ->
        check(settings.value.debug) { "Enable debug mode first" }
        ble.write(bytes)
        lastBrightness = null
    }

    fun saveFavorite() {
        val s = settings.value
        val name = s.warmPercent?.let { "White · $it% warm" } ?: "#%06X".format(s.rgb)
        scope.launch {
            report {
                repository.saveFavorites((s.favorites.filterNot { it.name == name } + Favorite(name, s.rgb, s.warmPercent)).takeLast(14))
            }
        }
    }

    fun savePreset(name: String) {
        val cleaned = name.trim().replace(Regex("[|:]"), "").take(30)
        if (cleaned.isBlank()) return
        val s = settings.value
        scope.launch {
            report {
                repository.savePresets((s.presets.filterNot { it.name == cleaned } +
                    LightingPreset(cleaned, s.rgb, brightness.value, s.warmPercent)).takeLast(20))
            }
        }
    }

    internal fun <T> edit(key: androidx.datastore.preferences.core.Preferences.Key<T>, value: T) {
        scope.launch { report { repository.set(key, value) } }
    }

    private fun isCurrent(device: Device, generation: Long) =
        generation == deviceGeneration && settings.value.device?.address == device.address

    private fun requireCurrent(device: Device, generation: Long) {
        if (!isCurrent(device, generation)) throw BleOperationInvalidated()
    }

    private fun action(command: suspend (Device, Long) -> Unit) {
        val device = settings.value.device
        if (device == null || selecting) {
            _message.value = "Select a compatible LED controller first"
            return
        }
        val generation = deviceGeneration
        val accepted = queue.action(BleCommand {
            requireCurrent(device, generation)
            connectForWrite(device)
            requireCurrent(device, generation)
            command(device, generation)
        })
        if (!accepted) _message.value = "Bluetooth is busy. Try again in a moment."
    }

    private suspend fun connectForWrite(device: Device) {
        manuallyDisconnected = false
        val s = settings.value
        ble.connect(device, s.timeout * 1_000L, s.reconnect)
        if (s.debug) ble.subscribeNotifications()
    }

    private fun colorPacket(rgb: Int) = settings.value.rgbOrder.encode(rgb)

    private suspend fun report(block: suspend () -> Unit) {
        try {
            block()
        } catch (_: BleOperationInvalidated) {
            // Changing or disconnecting a device cancels previous work.
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            _message.value = error.message ?: "Operation failed"
        }
    }

}
