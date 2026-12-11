package com.lumacontrol.ble

import org.junit.Assert.assertEquals
import org.junit.Test

class BleStateTest {
    @Test
    fun connectionRequiresAReadyGattServiceAfterLinkEstablishment() {
        val connecting = BleState.Disconnected.transition(LinkEvent.Start)
        assertEquals(BleState.Connecting, connecting)
        assertEquals(connecting, connecting.transition(LinkEvent.ServicesReady))

        val discovering = connecting.transition(LinkEvent.LinkUp)
        assertEquals(BleState.DiscoveringServices, discovering)
        assertEquals(BleState.Connected, discovering.transition(LinkEvent.ServicesReady))
    }

    @Test
    fun closedConnectionIgnoresLateGattEventsAndCanRetry() {
        val disconnected = BleState.Connected.transition(LinkEvent.Closed)
        assertEquals(BleState.Disconnected, disconnected)
        assertEquals(disconnected, disconnected.transition(LinkEvent.LinkUp))
        assertEquals(disconnected, disconnected.transition(LinkEvent.ServicesReady))

        val retrying = disconnected.transition(LinkEvent.Retry)
        assertEquals(BleState.Reconnecting, retrying)
        assertEquals(BleState.DiscoveringServices, retrying.transition(LinkEvent.LinkUp))
    }
}
