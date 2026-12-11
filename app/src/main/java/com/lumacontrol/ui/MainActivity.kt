package com.lumacontrol.ui

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon as AndroidIcon
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.service.quicksettings.TileService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lumacontrol.R
import com.lumacontrol.ble.BleState
import com.lumacontrol.ble.Candidate
import com.lumacontrol.data.*
import com.lumacontrol.protocol.HexUtils
import com.lumacontrol.protocol.ProtocolProfile
import com.lumacontrol.protocol.RgbOrder
import com.lumacontrol.service.RgbTileService
import com.lumacontrol.viewmodel.LightingViewModel

private enum class Page(val label: String) { Lights("Lights"), Devices("Devices"), Settings("Settings"), Debug("Debug") }

class MainActivity : ComponentActivity() {
    private val model: LightingViewModel by viewModels()
    private var pageOverride by mutableStateOf<Page?>(null)
    private var tileMessage by mutableStateOf<String?>(null)
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        model.lighting.ble.refresh()
        if (model.lighting.ble.hasPermission()) {
            if (model.settings.value.device == null) model.lighting.scan() else model.lighting.connectAgain()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent.action == TileService.ACTION_QS_TILE_PREFERENCES) pageOverride = Page.Settings
        setContent {
            val settings by model.settings.collectAsStateWithLifecycle()
            val state by model.connection.collectAsStateWithLifecycle()
            val brightness by model.brightness.collectAsStateWithLifecycle()
            val candidates by model.candidates.collectAsStateWithLifecycle()
            val packets by model.packets.collectAsStateWithLifecycle()
            val services by model.services.collectAsStateWithLifecycle()
            val message by model.message.collectAsStateWithLifecycle()
            var page by rememberSaveable { mutableStateOf(Page.Lights) }
            LaunchedEffect(pageOverride) { pageOverride?.let { page = it; pageOverride = null } }
            LumaTheme(settings) {
                val lightBars = MaterialTheme.colorScheme.background.luminance() > 0.5f
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = lightBars
                        isAppearanceLightNavigationBars = lightBars
                    }
                }
                Scaffold(
                    bottomBar = {
                        Surface(tonalElevation = 3.dp) {
                            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(8.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly) {
                                Page.entries.filter { it != Page.Debug || settings.debug }.forEach { destination ->
                                    FilterChip(selected = page == destination,
                                        onClick = {
                                            if (page == Page.Devices && destination != page) model.lighting.ble.stopScan()
                                            page = destination
                                        },
                                        label = { Text(destination.label) })
                                }
                            }
                        }
                    }
                ) { insets ->
                    key(page) {
                        Column(Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(if (page == Page.Lights) "Luma Control" else page.label,
                                style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
                            if (state == BleState.PermissionRequired) {
                                Button(onClick = {
                                    permission.launch(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT))
                                }) { Text("Allow nearby devices") }
                                TextButton(onClick = {
                                    startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        "package:$packageName".toUri()))
                                }) { Text("Open app permissions") }
                            }
                            if (state == BleState.BluetoothDisabled) {
                                Button(onClick = { startActivity(Intent(AndroidSettings.ACTION_BLUETOOTH_SETTINGS)) }) {
                                    Text("Open Bluetooth settings")
                                }
                            }
                            message?.let {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(it, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    TextButton(onClick = model.lighting::clearMessage) { Text("Dismiss") }
                                }
                            }
                            when (page) {
                                Page.Lights -> Dashboard(settings, brightness, state, model,
                                    { page = Page.Devices }, ::addTile, tileMessage)
                                Page.Devices -> DeviceSetup(settings, state, candidates, model)
                                Page.Settings -> SettingsPage(settings, model, ::addTile, tileMessage, { page = Page.Devices })
                                Page.Debug -> if (settings.debug) DebugPage(state, services, packets, model) else {
                                    TextButton(onClick = { page = Page.Settings }) { Text("Enable debug mode in Settings") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == TileService.ACTION_QS_TILE_PREFERENCES) pageOverride = Page.Settings
    }

    override fun onStart() {
        super.onStart()
        model.lighting.open(connect = true)
    }

    override fun onResume() {
        super.onResume()
        model.lighting.ble.refresh()
    }

    override fun onStop() {
        model.lighting.ble.stopScan()
        model.lighting.close()
        super.onStop()
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT < 33) {
            tileMessage = "Edit Quick Settings and drag RGB Light into your active tiles."
            return
        }
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this, RgbTileService::class.java), getString(R.string.tile_name),
            AndroidIcon.createWithResource(this, R.drawable.ic_lightbulb), mainExecutor
        ) { result ->
            tileMessage = when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "RGB Light added."
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "RGB Light is already in Quick Settings."
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> "Tile wasn't added. You can add it from Quick Settings edit mode."
                else -> "Open Quick Settings edit mode to add RGB Light."
            }
        }
    }
}

@Composable
private fun Dashboard(
    settings: Settings, brightness: Int, state: BleState, model: LightingViewModel,
    setup: () -> Unit, addTile: () -> Unit, tileMessage: String?
) {
    val controller = model.lighting
    if (settings.device == null) {
        Button(onClick = setup) { Text("Set up a light") }
    } else if (state is BleState.Error || state == BleState.Disconnected) {
        OutlinedButton(onClick = controller::connectAgain) { Text("Connect") }
    }
    Panel {
        BrightnessPanel(settings, brightness, state, { controller.setBrightness(it) },
            { controller.setBrightness(it, final = true) }, { controller.setPower(settings.requestedPower != true) },
            controller::setColor, controller::setWhiteTemperature)
        Text("Requested $brightness% · Last brightness submitted ${settings.submittedBrightness?.let { "$it%" } ?: "—"}",
            style = MaterialTheme.typography.bodySmall)
        val submittedColor = settings.warmPercent?.let { "CCT ($it% warm)" }
            ?: settings.submittedRgb?.let { "#%06X".format(it) } ?: "—"
        val submittedPower = settings.submittedPower?.let { if (it) "on" else "off" } ?: "—"
        Text("Last submitted: color $submittedColor · power $submittedPower",
            style = MaterialTheme.typography.bodySmall)
    }
    Panel {
        Text("White temperature (CCT)", style = MaterialTheme.typography.titleMedium)
        var warm by rememberSaveable(settings.warmPercent) { mutableIntStateOf(settings.warmPercent ?: 100) }
        Text("$warm% warm")
        Slider(warm.toFloat(), { warm = it.toInt() }, valueRange = 0f..100f)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { controller.setWhiteTemperature(warm) }, enabled = settings.device != null) {
                Text("Apply white")
            }
            TextButton(onClick = { warm = 100; controller.setWhiteTemperature(100) }, enabled = settings.device != null) {
                Text("Warm white")
            }
        }
    }
    Panel {
        Text("RGB color", style = MaterialTheme.typography.titleMedium)
        ColorPicker(settings.rgb, settings.device != null, controller::setColor)
        TextButton(onClick = controller::saveFavorite) { Text("Save as favorite") }
        if (settings.recent.isNotEmpty()) {
            Text("Recently used", style = MaterialTheme.typography.labelLarge)
            FavoriteColors(settings.recent.map { Favorite("#%06X".format(it), it) },
                settings.rgb, settings.device != null, onSelect = controller::setColor)
        }
    }
    Panel {
        Text("Presets", style = MaterialTheme.typography.titleMedium)
        settings.presets.forEach { preset ->
            Row(Modifier.fillMaxWidth().clickable(enabled = settings.device != null) { controller.applyPreset(preset) }
                .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(color = lightingColor(preset.rgb, preset.warmPercent), shape = CircleShape, modifier = Modifier.size(20.dp)) {}
                Text(preset.name, Modifier.weight(1f).padding(start = 12.dp))
                Text("${preset.brightness}%")
            }
        }
        var name by rememberSaveable { mutableStateOf("") }
        OutlinedTextField(name, { name = it }, label = { Text("Preset name") }, singleLine = true)
        TextButton(onClick = { controller.savePreset(name); name = "" }, enabled = name.isNotBlank()) {
            Text("Save current light settings")
        }
    }
    TileSetup(addTile, tileMessage)
}

@Composable
private fun ColorPicker(color: Int, enabled: Boolean, apply: (Int) -> Unit) {
    var red by rememberSaveable(color) { mutableIntStateOf(color shr 16 and 255) }
    var green by rememberSaveable(color) { mutableIntStateOf(color shr 8 and 255) }
    var blue by rememberSaveable(color) { mutableIntStateOf(color and 255) }
    val rgb = (red shl 16) or (green shl 8) or blue
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(color = rgbColor(rgb), shape = CircleShape, modifier = Modifier.size(32.dp)) {}
        Text("#%06X".format(rgb))
    }
    ChannelSlider("Red", red) { red = it }
    ChannelSlider("Green", green) { green = it }
    ChannelSlider("Blue", blue) { blue = it }
    FilledTonalButton(onClick = { apply(rgb) }, enabled = enabled) { Text("Apply color") }
}

@Composable
private fun ChannelSlider(name: String, value: Int, change: (Int) -> Unit) {
    Text("$name · $value", style = MaterialTheme.typography.labelMedium)
    Slider(value.toFloat(), { change(it.toInt()) }, valueRange = 0f..255f)
}

@Composable
private fun DeviceSetup(settings: Settings, state: BleState, candidates: List<Candidate>, model: LightingViewModel) {
    val controller = model.lighting
    Text(state.label, color = MaterialTheme.colorScheme.onSurfaceVariant)
    settings.device?.let { device ->
        Panel {
            Text(device.label, style = MaterialTheme.typography.titleLarge)
            Text(device.address)
            var alias by rememberSaveable(device.address, device.alias) { mutableStateOf(device.alias) }
            OutlinedTextField(alias, { alias = it }, singleLine = true, label = { Text("Device name") })
            Row {
                TextButton(onClick = { controller.rename(alias) }) { Text("Save name") }
                TextButton(onClick = controller::disconnect) { Text("Disconnect") }
                TextButton(onClick = controller::forget) { Text("Forget") }
            }
        }
    }
    Button(onClick = controller::scan, enabled = state !in listOf(BleState.Scanning, BleState.Connecting,
        BleState.DiscoveringServices, BleState.Reconnecting, BleState.BluetoothDisabled, BleState.PermissionRequired)) {
        Text(if (candidates.isEmpty()) "Scan nearby" else "Rescan")
    }
    candidates.forEach { candidate ->
        ListItem(headlineContent = { Text(candidate.device.name) },
            supportingContent = {
                Text("${candidate.device.address} · ${candidate.rssi} dBm\n" +
                    if (candidate.likelyCompatible) "Likely compatible · tap to verify" else "Compatibility unknown · tap to verify")
            },
            modifier = Modifier.clickable { controller.select(candidate.device) })
    }
}

@Composable
private fun SettingsPage(
    settings: Settings, model: LightingViewModel, addTile: () -> Unit, tileMessage: String?,
    devices: () -> Unit
) {
    val controller = model.lighting
    Panel {
        Text("Default device", style = MaterialTheme.typography.titleMedium)
        Text(settings.device?.label ?: "No device selected")
        Row {
            TextButton(onClick = devices) { Text("Change device") }
            if (settings.device != null) TextButton(onClick = controller::forget) { Text("Forget device") }
        }
        SettingSwitch("Automatic reconnection", settings.reconnect) { controller.edit(Keys.reconnect, it) }
        Text("Connection timeout · ${settings.timeout}s")
        Slider(settings.timeout.toFloat(), { controller.edit(Keys.timeout, it.toInt()) }, valueRange = 5f..25f, steps = 19)
        Text("BLE write interval · ${settings.interval} ms")
        Slider(settings.interval.toFloat(), { controller.edit(Keys.interval, it.toInt()) }, valueRange = 50f..150f, steps = 19)
    }
    Panel {
        Text("RGB channel order", style = MaterialTheme.typography.titleMedium)
        Text("Change this if pure red, green, and blue appear swapped. Then test the color again.",
            style = MaterialTheme.typography.bodySmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RgbOrder.entries.forEach { order ->
                FilterChip(settings.rgbOrder == order, { controller.edit(Keys.rgbOrder, order.name) },
                    label = { Text(order.name) }, enabled = settings.device != null)
            }
        }
    }
    Panel {
        Text("Theme", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach {
                FilterChip(settings.theme == it, { controller.edit(Keys.theme, it.name) }, { Text(it.name) })
            }
        }
        SettingSwitch("Slider haptics", settings.haptic) { controller.edit(Keys.haptic, it) }
        SettingSwitch("Debug mode", settings.debug) { controller.edit(Keys.debug, it) }
        if (settings.debug) {
            SettingSwitch("I verified Magic Lantern power on this device",
                settings.powerValidated, enabled = settings.device != null) { controller.edit(Keys.powerValidated, it) }
        }
    }
    TileSetup(addTile, tileMessage)
}

@Composable
private fun SettingSwitch(label: String, value: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = change, enabled = enabled)
    }
}

@Composable
private fun TileSetup(addTile: () -> Unit, message: String?) {
    Panel {
        Text("Quick Settings", style = MaterialTheme.typography.titleMedium)
        Button(onClick = addTile) { Text("Add to Quick Settings") }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun DebugPage(state: BleState, services: List<String>, packets: List<String>, model: LightingViewModel) {
    var hex by rememberSaveable { mutableStateOf("") }
    var invalid by rememberSaveable { mutableStateOf<String?>(null) }
    var profile by rememberSaveable { mutableStateOf(ProtocolProfile.MagicLantern) }
    Panel {
        Text(state.label)
        OutlinedTextField(hex, { hex = it; invalid = null }, label = { Text("Hexadecimal bytes") },
            supportingText = { Text(invalid ?: "Example: 7E 04 01 32 01 FF FF 00 EF") }, isError = invalid != null)
        Button(onClick = {
            try {
                model.lighting.raw(HexUtils.parse(hex))
            } catch (error: IllegalArgumentException) {
                invalid = error.message
            }
        }) { Text("Send raw packet") }
        Text("Test power profiles · hardware validation required", style = MaterialTheme.typography.titleSmall)
        ProtocolProfile.entries.forEach { option ->
            FilterChip(profile == option, { profile = option }, { Text(option.label) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { model.lighting.setPower(true, profile) }) { Text("Test on") }
            OutlinedButton(onClick = { model.lighting.setPower(false, profile) }) { Text("Test off") }
        }
    }
    Panel {
        Text("Discovered GATT attributes", style = MaterialTheme.typography.titleMedium)
        if (services.isEmpty()) Text("Connect to inspect the GATT table.")
        services.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
    Panel {
        Text("Connection and packet log", style = MaterialTheme.typography.titleMedium)
        if (packets.isEmpty()) Text("No events captured yet.")
        packets.asReversed().forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
