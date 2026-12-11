package com.lumacontrol.data

import android.content.Context
import com.lumacontrol.protocol.RgbOrder
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.lumaData by preferencesDataStore("lighting")
data class Device(val address: String, val name: String, val alias: String = "") {
    val label get() = alias.ifBlank { name }
}
data class LightingPreset(val name: String, val rgb: Int, val brightness: Int, val warmPercent: Int? = null)
data class Favorite(val name: String, val rgb: Int, val warmPercent: Int? = null)
val defaultFavorites = listOf(
    Favorite("Red", 0xFF0000), Favorite("Orange", 0xFF8E42), Favorite("Warm white", 0xFFD6A1, warmPercent = 100),
    Favorite("Green", 0x00FF00), Favorite("Blue", 0x0000FF), Favorite("Purple", 0xA477FF),
    Favorite("Pink", 0xFF71B1)
)
val defaultPresets = listOf(
    LightingPreset("Relax", 0xFFAA60, 35), LightingPreset("Work", 0xFFF4E6, 90),
    LightingPreset("Gaming", 0x8056FF, 70), LightingPreset("Night", 0xFF5030, 8),
    LightingPreset("Warm White", 0xFFD6A1, 55, warmPercent = 100)
)
enum class ThemeMode { System, Light, Dark }
data class Settings(
    val device: Device? = null,
    val rgbOrder: RgbOrder = RgbOrder.RGB,
    val warmPercent: Int? = null,
    val brightness: Int = 50,
    val rgb: Int = 0xFFD6A1,
    val requestedPower: Boolean? = null,
    val submittedPower: Boolean? = null,
    val submittedBrightness: Int? = null,
    val submittedRgb: Int? = null,
    val favorites: List<Favorite> = defaultFavorites,
    val presets: List<LightingPreset> = defaultPresets,
    val recent: List<Int> = emptyList(),
    val theme: ThemeMode = ThemeMode.System,
    val haptic: Boolean = true,
    val reconnect: Boolean = true,
    val timeout: Int = 10,
    val interval: Int = 65,
    val debug: Boolean = false,
    val powerValidated: Boolean = false
)

internal object Keys {
    val rgbOrder = stringPreferencesKey("rgbOrder")
    val warmPercent = intPreferencesKey("warmPercent")
    val address = stringPreferencesKey("address")
    val name = stringPreferencesKey("name")
    val alias = stringPreferencesKey("alias")
    val brightness = intPreferencesKey("brightness")
    val rgb = intPreferencesKey("rgb")
    val requestedPower = booleanPreferencesKey("requestedPower")
    val submittedPower = booleanPreferencesKey("submittedPower")
    val submittedBrightness = intPreferencesKey("submittedBrightness")
    val submittedRgb = intPreferencesKey("submittedRgb")
    val recent = stringPreferencesKey("recent")
    val favorites = stringPreferencesKey("favorites")
    val presets = stringPreferencesKey("presets")
    val theme = stringPreferencesKey("theme")
    val haptic = booleanPreferencesKey("haptic")
    val reconnect = booleanPreferencesKey("reconnect")
    val timeout = intPreferencesKey("timeout")
    val interval = intPreferencesKey("interval")
    val debug = booleanPreferencesKey("debug")
    val powerValidated = booleanPreferencesKey("powerValidated")
}

class SettingsRepository(context: Context) {
    private val store = context.lumaData

    val settings = store.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }.map { p ->
        Settings(
            device = p[Keys.address]?.let { Device(it, p[Keys.name] ?: "RGB light", p[Keys.alias].orEmpty()) },
            rgbOrder = RgbOrder.entries.firstOrNull { it.name == p[Keys.rgbOrder] } ?: RgbOrder.RGB,
            warmPercent = p[Keys.warmPercent],
            brightness = p[Keys.brightness] ?: 50,
            rgb = p[Keys.rgb] ?: 0xFFD6A1,
            requestedPower = p[Keys.requestedPower],
            submittedPower = p[Keys.submittedPower],
            submittedBrightness = p[Keys.submittedBrightness],
            submittedRgb = p[Keys.submittedRgb],
            recent = p[Keys.recent]?.split(',')?.mapNotNull(String::toIntOrNull).orEmpty(),
            favorites = p[Keys.favorites]?.split('|')?.mapNotNull { entry ->
                val fields = entry.split(':')
                val rgb = fields.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
                val name = fields.first()
                when (name to rgb) {
                    "Red" to 0xFF4248, "Green" to 0x45D581, "Blue" to 0x478CFF ->
                        defaultFavorites.first { it.name == name }
                    "Warm white" to 0xFFD6A1 -> defaultFavorites.first { it.warmPercent != null }
                    else -> Favorite(name, rgb, fields.getOrNull(2)?.toIntOrNull()?.takeIf { it in 0..100 })
                }
            } ?: defaultFavorites,
            presets = p[Keys.presets]?.split('|')?.mapNotNull { entry ->
                val fields = entry.split(':')
                val color = fields.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
                val brightness = fields.getOrNull(2)?.toIntOrNull() ?: return@mapNotNull null
                LightingPreset(fields.first(), color, brightness, fields.getOrNull(3)?.toIntOrNull()?.takeIf { it in 0..100 }
                    ?: 100.takeIf { fields.size == 3 && fields.first() == "Warm White" &&
                        color == 0xFFD6A1 && brightness == 55 })
            } ?: defaultPresets,
            theme = ThemeMode.entries.firstOrNull { it.name == p[Keys.theme] } ?: ThemeMode.System,
            haptic = p[Keys.haptic] ?: true,
            reconnect = p[Keys.reconnect] ?: true,
            timeout = p[Keys.timeout] ?: 10,
            interval = p[Keys.interval] ?: 65,
            debug = p[Keys.debug] ?: false,
            powerValidated = p[Keys.powerValidated] ?: false
        )
    }

    suspend fun <T> set(key: Preferences.Key<T>, value: T) { store.edit { it[key] = value } }

    suspend fun select(device: Device?) {
        store.edit { p ->
            if (p[Keys.address] != device?.address) {
                p.remove(Keys.rgbOrder)
                p.remove(Keys.warmPercent)
                p.remove(Keys.requestedPower)
                p.remove(Keys.submittedPower)
                p.remove(Keys.submittedBrightness)
                p.remove(Keys.submittedRgb)
                p.remove(Keys.powerValidated)
            }
            if (device == null) {
                p.remove(Keys.address)
                p.remove(Keys.name)
                p.remove(Keys.alias)
            } else {
                p[Keys.address] = device.address
                p[Keys.name] = device.name
                p[Keys.alias] = device.alias
            }
        }
    }

    suspend fun <T> forDevice(address: String, key: Preferences.Key<T>, value: T) {
        store.edit { if (it[Keys.address] == address) it[key] = value }
    }

    suspend fun color(rgb: Int) {
        store.edit {
            it[Keys.rgb] = rgb
            val previous = it[Keys.recent]?.split(',')?.mapNotNull(String::toIntOrNull).orEmpty()
            it[Keys.recent] = (listOf(rgb) + previous.filterNot { color -> color == rgb }).take(8).joinToString(",")
        }
    }

    suspend fun submitRgb(address: String, rgb: Int) {
        store.edit {
            if (it[Keys.address] == address) {
                it[Keys.submittedRgb] = rgb
                it.remove(Keys.warmPercent)
            }
        }
    }

    suspend fun setWhiteTemperature(address: String, warm: Int) {
        store.edit {
            if (it[Keys.address] == address) {
                it[Keys.warmPercent] = warm
                it.remove(Keys.submittedRgb)
            }
        }
    }

    suspend fun saveFavorites(items: List<Favorite>) {
        set(Keys.favorites, items.joinToString("|") { "${it.name}:${it.rgb}:${it.warmPercent ?: ""}" })
    }

    suspend fun savePresets(items: List<LightingPreset>) {
        set(Keys.presets, items.joinToString("|") { "${it.name}:${it.rgb}:${it.brightness}:${it.warmPercent ?: ""}" })
    }
}
