package com.lumacontrol.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.Composable
import com.lumacontrol.ble.BleState
import com.lumacontrol.data.Settings
import com.lumacontrol.viewmodel.LightingViewModel

class BrightnessPopupActivity : ComponentActivity() {
    private val model: LightingViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFinishOnTouchOutside(true)
        setContent {
            val settings by model.settings.collectAsStateWithLifecycle()
            val percent by model.brightness.collectAsStateWithLifecycle()
            val state by model.connection.collectAsStateWithLifecycle()
            val message by model.message.collectAsStateWithLifecycle()
            BrightnessPopup(
                settings = settings,
                percent = percent,
                state = state,
                onChange = { model.lighting.setBrightness(it) },
                onFinish = { model.lighting.setBrightness(it, final = true) },
                onPower = { model.lighting.setPower(settings.requestedPower != true) },
                onColor = model.lighting::setColor,
                onWhiteTemperature = model.lighting::setWhiteTemperature,
                message = message,
                onDismissMessage = model.lighting::clearMessage,
                onReconnect = model.lighting::connectAgain
            )
        }
    }

    override fun onStart() {
        super.onStart()
        model.lighting.open(connect = true)
    }

    override fun onStop() {
        model.lighting.close()
        super.onStop()
    }
}

@Composable
internal fun BrightnessPopup(
    settings: Settings,
    percent: Int,
    state: BleState,
    onChange: (Int) -> Unit,
    onFinish: (Int) -> Unit,
    onPower: () -> Unit,
    onColor: (Int) -> Unit,
    onWhiteTemperature: (Int) -> Unit,
    message: String? = null,
    onDismissMessage: () -> Unit = {},
    onReconnect: (() -> Unit)? = null,
    extra: (@Composable () -> Unit)? = null
) {
    LumaTheme(settings) {
        Panel {
            Column(
                Modifier.widthIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                BrightnessPanel(settings, percent, state, onChange, onFinish, onPower, onColor, onWhiteTemperature)
                if (settings.device != null && (state is BleState.Error || state == BleState.Disconnected)) {
                    onReconnect?.let { TextButton(onClick = it) { Text("Reconnect") } }
                }
                message?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onDismissMessage) { Text("Dismiss message") }
                }
                extra?.invoke()
            }
        }
    }
}
