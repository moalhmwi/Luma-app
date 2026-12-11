package com.lumacontrol.protocol

import java.util.UUID

enum class ProtocolProfile(val label: String, val onByte: Int) {
    MagicLantern("Magic Lantern", 0xF0),
    Melk01("MELK alternate power", 0x01),
    Scheduler("Scheduler alternate power", 0xF0)
}

object MagicLanternProtocol {
    val service: UUID = uuid("fff0")
    val write: UUID = uuid("fff3")
    val notify: UUID = uuid("fff4")
    val cccd: UUID = uuid("2902")

    fun brightness(percent: Int): ByteArray {
        require(percent in 0..100)
        return frame(0x04, 0x01, percent, 0x01, 0xFF, 0xFF, 0)
    }

    fun rgb(red: Int, green: Int, blue: Int): ByteArray {
        require(listOf(red, green, blue).all { it in 0..255 })
        return frame(0x07, 0x05, 0x03, red, green, blue, 0x10)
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
