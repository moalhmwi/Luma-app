package com.lumacontrol.ble

sealed interface BleState {
    data object BluetoothDisabled : BleState
    data object PermissionRequired : BleState
    data object Disconnected : BleState
    data object Scanning : BleState
    data object Connecting : BleState
    data object DiscoveringServices : BleState
    data object Connected : BleState
    data object Reconnecting : BleState
    data class Error(val message: String) : BleState

    val label: String get() = when (this) {
        BluetoothDisabled -> "Bluetooth is off"
        PermissionRequired -> "Nearby devices permission required"
        Disconnected -> "Disconnected"
        Scanning -> "Scanning nearby"
        Connecting -> "Connecting"
        DiscoveringServices -> "Checking LED services"
        Connected -> "Connected"
        Reconnecting -> "Reconnecting"
        is Error -> message
    }
}

enum class LinkEvent { Start, Retry, LinkUp, ServicesReady, Closed }

fun BleState.transition(event: LinkEvent): BleState = when (event) {
    LinkEvent.Start -> BleState.Connecting
    LinkEvent.Retry -> BleState.Reconnecting
    LinkEvent.LinkUp -> if (this == BleState.Connecting || this == BleState.Reconnecting) {
        BleState.DiscoveringServices
    } else this
    LinkEvent.ServicesReady -> if (this == BleState.DiscoveringServices) BleState.Connected else this
    LinkEvent.Closed -> BleState.Disconnected
}
