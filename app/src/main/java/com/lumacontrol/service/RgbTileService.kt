package com.lumacontrol.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.lumacontrol.LumaApplication
import com.lumacontrol.ui.BrightnessPopupActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine

class RgbTileService : TileService() {
    private val controller get() = (application as LumaApplication).controller
    private var updates: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        controller.ble.refresh()
        updates?.cancel()
        updates = CoroutineScope(Dispatchers.Main.immediate).launch {
            combine(controller.settings, controller.ble.state) { s, state -> s to state }.collect { (s, state) ->
                val tile = qsTile ?: return@collect
                val issue = controller.ble.availability()
                tile.state = when {
                    issue != null || s.device == null -> Tile.STATE_UNAVAILABLE
                    s.submittedPower == true -> Tile.STATE_ACTIVE
                    else -> Tile.STATE_INACTIVE
                }
                tile.subtitle = when {
                    issue != null -> issue.label
                    s.device == null -> "Set up in Luma Control"
                    s.submittedPower == true -> "On command sent"
                    s.submittedPower == false -> "Off command sent"
                    else -> state.label
                }
                tile.updateTile()
            }
        }
    }

    override fun onStopListening() {
        updates?.cancel()
        super.onStopListening()
    }

    override fun onDestroy() {
        updates?.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun(::openPopup) else openPopup()
    }

    private fun openPopup() {
        val intent = Intent(this, BrightnessPopupActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(
                this, 11, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            ))
        } else {
            launchOnAndroid12And13(intent)
        }
    }

    // Android 12 and 13 provide only the Intent overload.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun launchOnAndroid12And13(intent: Intent) {
        startActivityAndCollapse(intent)
    }
}
