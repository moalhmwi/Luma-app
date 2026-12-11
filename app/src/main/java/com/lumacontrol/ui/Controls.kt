package com.lumacontrol.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.lumacontrol.R
import com.lumacontrol.ble.BleState
import com.lumacontrol.data.Favorite
import com.lumacontrol.data.defaultFavorites
import com.lumacontrol.data.Settings
import com.lumacontrol.data.ThemeMode
import kotlin.math.abs
import kotlin.math.roundToInt

fun rgbColor(rgb: Int) = Color(rgb or 0xFF000000.toInt())

fun lightingColor(rgb: Int, warmPercent: Int?): Color =
    if (warmPercent == null) rgbColor(rgb)
    else lerp(Color(0xFFE1EEFF), Color(0xFFFFD6A1), warmPercent / 100f)

@Composable
fun LumaTheme(settings: Settings, content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
    }
    val color = lightingColor(settings.rgb, settings.warmPercent)
    val scheme = if (dark) darkColorScheme(
        primary = lerp(color, Color.White, 0.38f),
        onPrimary = Color(0xFF151417),
        primaryContainer = lerp(color, Color(0xFF252329), 0.74f),
        onPrimaryContainer = Color.White,
        background = Color(0xFF111114),
        surface = Color(0xFF1B1A1F),
        surfaceContainer = Color(0xFF242329),
        surfaceContainerHighest = Color(0xFF34323A)
    ) else lightColorScheme(
        primary = lerp(color, Color.Black, 0.63f),
        onPrimary = Color.White,
        primaryContainer = lerp(color, Color.White, 0.53f),
        onPrimaryContainer = Color(0xFF19171C),
        background = Color(0xFFF8F7FA),
        surface = Color(0xFFFFFFFF),
        surfaceContainer = Color(0xFFF0EEF4),
        surfaceContainerHighest = Color(0xFFE7E4EC)
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun BrightnessSlider(
    percent: Int,
    onChange: (Int) -> Unit,
    onFinished: (Int) -> Unit,
    modifier: Modifier = Modifier,
    hapticEnabled: Boolean = true,
    enabled: Boolean = true,
    accent: Color = MaterialTheme.colorScheme.primary
) {
    val change by rememberUpdatedState(onChange)
    val finished by rememberUpdatedState(onFinished)
    val current by rememberUpdatedState(percent)
    val haptic = LocalHapticFeedback.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scheme = MaterialTheme.colorScheme
    val fraction = (percent / 100f).coerceIn(0f, 1f)
    val track = scheme.surfaceContainerHighest
    val fill = if (abs(accent.luminance() - track.luminance()) < 0.15f) scheme.primary else accent
    val action: (Int) -> Boolean = { value ->
        if (enabled) {
            val level = value.coerceIn(1, 100)
            change(level)
            finished(level)
            true
        } else false
    }
    BoxWithConstraints(
        modifier.fillMaxWidth().height(58.dp)
            .clip(CircleShape).background(track)
            .semantics(mergeDescendants = true) {
                contentDescription = "Brightness"
                stateDescription = "$percent percent"
                progressBarRangeInfo = ProgressBarRangeInfo(percent.toFloat(), 1f..100f, 98)
                if (enabled) setProgress { action(it.roundToInt()) } else disabled()
            }
            .onKeyEvent {
                if (it.type != KeyEventType.KeyDown) false else when (it.key) {
                    Key.DirectionLeft -> action(current + if (rtl) 1 else -1)
                    Key.DirectionRight -> action(current + if (rtl) -1 else 1)
                    Key.DirectionDown -> action(current - 1)
                    Key.DirectionUp -> action(current + 1)
                    else -> false
                }
            }
            .focusable(enabled)
            .pointerInput(enabled, rtl, hapticEnabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val width = size.width.coerceAtLeast(1).toFloat()
                    fun level(x: Float): Int {
                        val position = (x / width).coerceIn(0f, 1f)
                        return ((if (rtl) 1f - position else position) * 100).roundToInt().coerceIn(1, 100)
                    }
                    val touchSlop = viewConfiguration.touchSlop
                    var last = current
                    var dragging = false
                    try {
                        do {
                            val pointer = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (pointer.isConsumed) break
                            val delta = pointer.position - down.position
                            if (!dragging && pointer.pressed) {
                                if (abs(delta.y) > touchSlop && abs(delta.y) > abs(delta.x)) break
                                if (abs(delta.x) <= touchSlop) continue
                                dragging = true
                            }
                            val next = level(pointer.position.x)
                            if (next != last) {
                                if (hapticEnabled && (next == 1 || next == 100 || next / 25 != last / 25)) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                last = next
                                change(next)
                            }
                            pointer.consume()
                            if (!pointer.pressed && !dragging) finished(next)
                        } while (pointer.pressed)
                    } finally {
                        if (dragging) finished(last)
                    }
                }
            }
    ) {
        val fillWidth = maxWidth * fraction
        Box(Modifier.width(fillWidth).fillMaxHeight().clip(CircleShape).background(fill))
        val sunTint = if (fillWidth > 30.dp) contrastingInk(fill) else scheme.onSurface
        Icon(
            painterResource(R.drawable.ic_sun), null,
            Modifier.align(Alignment.CenterStart).padding(start = 18.dp).size(24.dp),
            tint = sunTint
        )
    }
}

private fun contrastingInk(color: Color): Color =
    if (color.luminance() > 0.179f) Color.Black else Color.White

@Composable
fun LightHeader(name: String, state: BleState, power: Boolean?, action: () -> Unit, enabled: Boolean = true) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(color = scheme.primaryContainer, shape = CircleShape, modifier = Modifier.size(52.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_lightbulb), null, Modifier.size(26.dp), tint = scheme.onPrimaryContainer)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_bluetooth), null, Modifier.size(15.dp), tint = scheme.primary)
                Text(state.label, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        val powerColor = if (power == true) Color(0xFF8AEAB2) else scheme.surfaceContainerHighest
        FilledIconButton(
            onClick = action,
            enabled = enabled,
            modifier = Modifier.size(52.dp).semantics {
                stateDescription = when (power) {
                    true -> "On requested"
                    false -> "Off requested"
                    null -> "Power unknown"
                }
            },
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = powerColor,
                contentColor = contrastingInk(powerColor)
            )
        ) {
            Icon(painterResource(R.drawable.ic_power), if (power == true) "Turn off" else "Turn on",
                Modifier.size(25.dp))
        }
    }
}

@Composable
fun FavoriteColors(
    items: List<Favorite>,
    selected: Int?,
    enabled: Boolean = true,
    distribute: Boolean = false,
    selectedWarmPercent: Int? = null,
    onWhiteTemperature: (Int) -> Unit = {},
    onSelect: (Int) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val spacing = 4.dp
        val minimumWidth = 35.dp * items.size
        val fillsWidth = distribute && items.size in 1..7 && maxWidth >= minimumWidth
        val swatchSize = if (fillsWidth) minOf(34.dp, maxWidth / items.size - spacing) else 34.dp
        val rowModifier = if (fillsWidth) Modifier.fillMaxWidth() else Modifier.horizontalScroll(rememberScrollState())
        Row(rowModifier, horizontalArrangement = Arrangement.spacedBy(if (fillsWidth) 0.dp else spacing)) {
            items.forEach { favorite ->
                val color = lightingColor(favorite.rgb, favorite.warmPercent)
                val checked = if (favorite.warmPercent != null) favorite.warmPercent == selectedWarmPercent else favorite.rgb == selected
                val cell = if (fillsWidth) Modifier.weight(1f).height(48.dp) else Modifier.size(48.dp)
                Box(cell.clip(CircleShape)
                    .clickable(enabled = enabled, role = Role.Button) { if (favorite.warmPercent != null) onWhiteTemperature(favorite.warmPercent) else onSelect(favorite.rgb) }
                    .semantics { contentDescription = favorite.name; this.selected = checked },
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(swatchSize).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
                        if (checked) {
                            Icon(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp), tint = contrastingInk(color))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BrightnessPanel(
    settings: Settings,
    percent: Int,
    state: BleState,
    onChange: (Int) -> Unit,
    onFinish: (Int) -> Unit,
    onPower: () -> Unit,
    onColor: (Int) -> Unit,
    onWhiteTemperature: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val device = settings.device
    val theme = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LightHeader(device?.label ?: "RGB light", state, settings.requestedPower, onPower, device != null)
        if (device == null) Text("Set up a light in Luma Control.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(3.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("Brightness", style = MaterialTheme.typography.titleMedium)
            Text("$percent%", Modifier.clearAndSetSemantics {}, color = theme.primary,
                style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        }
        BrightnessSlider(percent, onChange, onFinish, hapticEnabled = settings.haptic,
            enabled = device != null, accent = lightingColor(settings.rgb, settings.warmPercent))
        HorizontalDivider(Modifier.padding(top = 5.dp), color = theme.outlineVariant)
        Text("Favorite colors", style = MaterialTheme.typography.titleMedium)
        val favorites = if (settings.favorites.any { it.warmPercent == 100 }) settings.favorites
            else listOf(defaultFavorites.first { it.warmPercent == 100 }) + settings.favorites
        FavoriteColors(favorites, settings.rgb.takeIf { settings.warmPercent == null },
            device != null, distribute = true, selectedWarmPercent = settings.warmPercent,
            onWhiteTemperature = onWhiteTemperature, onSelect = onColor)
        val selectedWarm = settings.warmPercent
        if (selectedWarm != null) {
            var warm by rememberSaveable(selectedWarm) { mutableIntStateOf(selectedWarm) }
            Text("White temperature · $warm% warm", style = MaterialTheme.typography.bodyMedium)
            Slider(
                value = warm.toFloat(),
                onValueChange = { warm = it.roundToInt() },
                onValueChangeFinished = { if (warm != selectedWarm) onWhiteTemperature(warm) },
                enabled = device != null,
                valueRange = 0f..100f,
                modifier = Modifier.semantics { contentDescription = "White temperature" }
            )
        }
        Text(
            if (settings.powerValidated) "Color pending hardware verification"
            else "Power and color pending hardware verification",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}
