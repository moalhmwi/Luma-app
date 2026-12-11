package com.lumacontrol.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MagicLanternProtocolTest {
    @Test
    fun everyBrightnessLevelUsesTheVerifiedNineByteFrame() {
        for (percent in 0..100) {
            val expected = octets(0x7E, 0x04, 0x01, percent, 0x01, 0xFF, 0xFF, 0x00, 0xEF)
            assertArrayEquals("Brightness $percent%", expected, MagicLanternProtocol.brightness(percent))
        }
    }

    @Test
    fun rgbEncodesChannelsInOrderWithoutSignExtension() {
        assertArrayEquals(
            octets(0x7E, 0x07, 0x05, 0x03, 0x12, 0x80, 0xFF, 0x10, 0xEF),
            MagicLanternProtocol.rgb(0x12, 0x80, 0xFF)
        )
        assertArrayEquals(
            octets(0x7E, 0x07, 0x05, 0x03, 0, 0, 0, 0x10, 0xEF),
            MagicLanternProtocol.rgb(0, 0, 0)
        )
    }

    @Test
    fun eachPowerProfileEncodesBothDirections() {
        val expected = listOf(
            Triple(ProtocolProfile.MagicLantern, 0xF0, 0x01 to 0x00),
            Triple(ProtocolProfile.Melk01, 0x01, 0x01 to 0x00),
            Triple(ProtocolProfile.Scheduler, 0xF0, 0xFF to 0xFF)
        )
        for ((profile, onByte, arguments) in expected) {
            assertArrayEquals(octets(0x7E, 4, 4, onByte, 0, arguments.first, 0xFF, 0, 0xEF),
                MagicLanternProtocol.power(true, profile))
            assertArrayEquals(octets(0x7E, 4, 4, 0, 0, arguments.second, 0xFF, 0, 0xEF),
                MagicLanternProtocol.power(false, profile))
        }
    }

    @Test
    fun gattUuidsMatchTheController() {
        assertEquals("0000fff0-0000-1000-8000-00805f9b34fb", MagicLanternProtocol.service.toString())
        assertEquals("0000fff3-0000-1000-8000-00805f9b34fb", MagicLanternProtocol.write.toString())
        assertEquals("0000fff4-0000-1000-8000-00805f9b34fb", MagicLanternProtocol.notify.toString())
    }

    @Test
    fun outOfRangeBrightnessAndRgbAreRejected() {
        for (invalid in listOf(-1, 101)) {
            assertThrows(IllegalArgumentException::class.java) { MagicLanternProtocol.brightness(invalid) }
        }
        for (invalid in listOf(-1, 256)) {
            assertThrows(IllegalArgumentException::class.java) { MagicLanternProtocol.rgb(invalid, 0, 0) }
            assertThrows(IllegalArgumentException::class.java) { MagicLanternProtocol.rgb(0, invalid, 0) }
            assertThrows(IllegalArgumentException::class.java) { MagicLanternProtocol.rgb(0, 0, invalid) }
        }
    }

    @Test
    fun colorTemperatureUsesDedicatedWarmAndCoolChannels() {
        for (warm in listOf(0, 40, 100)) {
            assertArrayEquals(octets(0x7E, 6, 5, 2, warm, 100 - warm, 0xFF, 8, 0xEF),
                MagicLanternProtocol.colorTemperature(warm))
        }
        assertThrows(IllegalArgumentException::class.java) { MagicLanternProtocol.colorTemperature(101) }
    }

    @Test
    fun channelOrdersPermuteOnlyTheRgbPayload() {
        val expected = listOf(listOf(1, 2, 3), listOf(1, 3, 2), listOf(2, 1, 3),
            listOf(2, 3, 1), listOf(3, 1, 2), listOf(3, 2, 1))
        for ((order, channels) in RgbOrder.entries.zip(expected)) {
            assertArrayEquals(octets(0x7E, 7, 5, 3, channels[0], channels[1], channels[2], 0x10, 0xEF),
                order.encode(0x010203))
        }
    }

    @Test
    fun brightnessTargetsCctWhileKeepingVerifiedRgbSelector() {
        for (percent in 0..100) {
            assertArrayEquals(octets(0x7E, 4, 1, percent, 3, 0xFF, 0xFF, 0, 0xEF),
                MagicLanternProtocol.brightness(percent, cct = true))
        }
        assertThrows(IllegalArgumentException::class.java) { MagicLanternProtocol.brightness(101, cct = true) }
    }

    private fun octets(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
}
