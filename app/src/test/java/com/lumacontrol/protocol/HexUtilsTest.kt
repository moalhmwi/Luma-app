package com.lumacontrol.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class HexUtilsTest {
    @Test
    fun parsesCompactAndSeparatedHexadecimalAsBinary() {
        val expected = byteArrayOf(0x7E, 0, 0xF0.toByte(), 0xEF.toByte())
        for (input in listOf("7e00f0EF", "7E 00 f0 ef", "  7E:00\tF0\nef  ")) {
            assertArrayEquals(expected, HexUtils.parse(input))
        }
        assertEquals("7E 00 F0 EF", HexUtils.format(expected))
    }

    @Test
    fun rejectsInvalidHexadecimalAndOversizePackets() {
        for (input in listOf("", " ", "7", "7X", "0x7e", "7E-04", "ＦＦ", "00".repeat(21))) {
            assertThrows("Input: $input", IllegalArgumentException::class.java) { HexUtils.parse(input) }
        }
        assertEquals(20, HexUtils.parse("FF".repeat(20)).size)
    }
}
