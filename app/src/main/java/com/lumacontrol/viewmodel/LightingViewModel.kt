package com.lumacontrol.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.lumacontrol.LumaApplication

class LightingViewModel(application: Application) : AndroidViewModel(application) {
    val lighting = (application as LumaApplication).controller
    val settings = lighting.settings
    val brightness = lighting.brightness
    val connection = lighting.ble.state
    val candidates = lighting.ble.devices
    val services = lighting.ble.services
    val packets = lighting.ble.events
    val message = lighting.message
}
