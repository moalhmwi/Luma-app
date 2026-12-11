package com.lumacontrol.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.ParcelUuid
import com.lumacontrol.data.Device
import com.lumacontrol.protocol.MagicLanternProtocol
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow

data class Candidate(val device: Device, val rssi: Int, val likelyCompatible: Boolean)

@SuppressLint("MissingPermission")
class BleScanner(private val adapter: BluetoothAdapter) {
    fun scan() = callbackFlow {
        val scanner = checkNotNull(adapter.bluetoothLeScanner) { "Bluetooth scanner unavailable" }
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                try {
                    val name = result.scanRecord?.deviceName ?: result.device.name ?: "Unnamed device"
                    val advertised = result.scanRecord?.serviceUuids.orEmpty()
                    val compatible = ParcelUuid(MagicLanternProtocol.service) in advertised ||
                        listOf("MELK", "ELK", "XSL", "CLK").any { name.startsWith(it, ignoreCase = true) }
                    trySend(Candidate(Device(result.device.address, name), result.rssi, compatible))
                } catch (error: SecurityException) {
                    close(error)
                }
            }
            override fun onScanFailed(errorCode: Int) {
                close(IllegalStateException("Bluetooth scan failed ($errorCode)"))
            }
        }
        scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
        awaitClose { runCatching { scanner.stopScan(callback) } }
    }
}
