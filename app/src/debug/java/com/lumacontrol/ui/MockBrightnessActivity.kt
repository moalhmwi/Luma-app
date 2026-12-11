package com.lumacontrol.ui

import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.lumacontrol.ble.BleCommand
import com.lumacontrol.ble.BleCommandQueue
import com.lumacontrol.ble.BleState
import com.lumacontrol.ble.MockBleTransport
import com.lumacontrol.data.Device
import com.lumacontrol.data.Settings
import com.lumacontrol.data.ThemeMode
import com.lumacontrol.data.defaultFavorites
import com.lumacontrol.protocol.HexUtils
import com.lumacontrol.protocol.MagicLanternProtocol
import com.lumacontrol.protocol.ProtocolProfile

/** Debug APK entry point for exercising the real popup and inspecting encoded frames without a controller. */
class MockBrightnessActivity : ComponentActivity() {
    private val transport = MockBleTransport()
    private var settings by mutableStateOf(
        Settings(
            device = Device("02:00:00:00:00:01", "MELK-OA10WCT"),
            rgb = defaultFavorites.first { it.name == "Purple" }.rgb,
            requestedPower = true,
            theme = ThemeMode.Dark
        )
    )
    private var brightness by mutableIntStateOf(65)
    private var lastFrame by mutableStateOf<String?>(null)
    private var message by mutableStateOf<String?>(null)
    private lateinit var queue: BleCommandQueue

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFinishOnTouchOutside(true)
        queue = BleCommandQueue(lifecycleScope, { 65L }, SystemClock::elapsedRealtime) {
            message = it.message ?: "Simulated write failed"
        }
        setContent {
            BrightnessPopup(
                settings = settings,
                percent = brightness,
                state = BleState.Connected,
                onChange = ::submitBrightness,
                onFinish = ::submitBrightness,
                onPower = ::togglePower,
                onColor = ::submitColor,
                onWhiteTemperature = { warm ->
                    settings = settings.copy(warmPercent = warm, submittedBrightness = null)
                    enqueue(MagicLanternProtocol.colorTemperature(warm))
                },
                message = message,
                onDismissMessage = { message = null }
            ) {
                Text("Simulation · no Bluetooth writes", style = MaterialTheme.typography.labelLarge)
                lastFrame?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }

    private fun submitBrightness(value: Int) {
        brightness = value
        queue.brightness(BleCommand {
            if (settings.submittedBrightness != value) {
                transmit(MagicLanternProtocol.brightness(value, cct = settings.warmPercent != null))
                settings = settings.copy(submittedBrightness = value)
            }
        })
    }

    private fun togglePower() {
        val on = settings.requestedPower != true
        settings = settings.copy(requestedPower = on)
        enqueue(MagicLanternProtocol.power(on, ProtocolProfile.MagicLantern))
    }

    private fun submitColor(rgb: Int) {
        settings = settings.copy(rgb = rgb, warmPercent = null, submittedBrightness = null)
        enqueue(MagicLanternProtocol.rgb(rgb shr 16 and 255, rgb shr 8 and 255, rgb and 255))
    }

    private fun enqueue(bytes: ByteArray) {
        if (!queue.action(BleCommand { transmit(bytes) })) message = "Simulated transport is busy"
    }

    private suspend fun transmit(bytes: ByteArray) {
        transport.write(bytes)
        lastFrame = HexUtils.format(bytes)
    }
}
