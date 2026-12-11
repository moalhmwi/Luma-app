package com.lumacontrol.protocol

import java.util.UUID

enum class ProtocolProfile(val label: String, val onByte: Int) {
    MagicLantern("Magic Lantern", 0xF0),
    Melk01("MELK alternate power", 0x01),
    Scheduler("Scheduler alternate power", 0xF0)
}

enum class RgbOrder(private val channels: List<Int>) {
    RGB(listOf(0, 1, 2)), RBG(listOf(0, 2, 1)), GRB(listOf(1, 0, 2)),
    GBR(listOf(1, 2, 0)), BRG(listOf(2, 0, 1)), BGR(listOf(2, 1, 0));

    fun encode(rgb: Int): ByteArray {
        require(rgb in 0..0xFFFFFF)
        val values = listOf(rgb shr 16, rgb shr 8 and 255, rgb and 255)
        return MagicLanternProtocol.rgb(values[channels[0]], values[channels[1]], values[channels[2]])
    }
}

object MagicLanternProtocol {
    val service: UUID = uuid("fff0")
    val write: UUID = uuid("fff3")
    val notify: UUID = uuid("fff4")
    val cccd: UUID = uuid("2902")

    fun brightness(percent: Int, cct: Boolean = false): ByteArray {
        require(percent in 0..100)
        return frame(0x04, 0x01, percent, if (cct) 0x03 else 0x01, 0xFF, 0xFF, 0)
    }

    fun rgb(red: Int, green: Int, blue: Int): ByteArray {
        require(listOf(red, green, blue).all { it in 0..255 })
        return frame(0x07, 0x05, 0x03, red, green, blue, 0x10)
    }

    fun colorTemperature(warmPercent: Int): ByteArray {
        require(warmPercent in 0..100)
        return frame(0x06, 0x05, 0x02, warmPercent, 100 - warmPercent, 0xFF, 0x08)
    }

    fun power(on: Boolean, profile: ProtocolProfile): ByteArray {
        val argument = if (profile == ProtocolProfile.Scheduler) 0xFF else if (on) 1 else 0
        return frame(4, 4, if (on) profile.onByte else 0, 0, argument, 0xFF, 0)
    }

    private fun frame(vararg bytes: Int) = byteArrayOf(
        0x7E, *bytes.map(Int::toByte).toByteArray(), 0xEF.toByte()
    )

    private fun uuid(value: String) = UUID.fromString("0000$value-0000-1000-8000-00805f9b34fb")
}

object HexUtils {
    fun parse(input: String): ByteArray {
        val hex = input.trim().replace(Regex("[\\s:]+"), "").uppercase()
        require(hex.length in 2..40 && hex.length % 2 == 0 && hex.all { it in "0123456789ABCDEF" }) {
            "Enter 1–20 complete hexadecimal bytes"
        }
        return hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    fun format(bytes: ByteArray) = bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
}
