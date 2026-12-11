# Magic Lantern BLE protocol

## Transport

The target is a MELK-OA10WCT. The supplied sample address is a test fixture and does not restrict discovery. The tested controller did not require pairing.

| GATT attribute | UUID | Use |
| --- | --- | --- |
| Service | `0000fff0-0000-1000-8000-00805f9b34fb` | Required |
| Write | `0000fff3-0000-1000-8000-00805f9b34fb` | Required, Write Without Response |
| Notify | `0000fff4-0000-1000-8000-00805f9b34fb` | Optional debug subscription |

Commands are byte arrays. Spaced hexadecimal in the UI and docs represents binary bytes. Standard commands are 9 bytes with framing bytes `7E` and `EF`. The debug console accepts short hexadecimal payloads for controlled testing. The app does not send initialization packets automatically, read assumed device state, or fall back to a different write service.

## Frame formats

| Operation | Frame | Evidence on the target |
| --- | --- | --- |
| Brightness | `7E 04 01 BB 01 FF FF 00 EF` | Verified before app development; `BB` is 0–100 decimal |
| Power on | `7E 04 04 F0 00 01 FF 00 EF` | Pending physical validation |
| Power off | `7E 04 04 00 00 00 FF 00 EF` | Pending physical validation |
| RGB | `7E 07 05 03 RR GG BB 10 EF` | Pending physical validation; each channel is 0–255 |

Brightness examples are `0A` for 10%, `19` for 25%, `32` for 50%, `4B` for 75%, and `64` for 100%. The production slider ranges from 1% to 100%. The encoder also accepts 0% for protocol tests and debugging. Power off is an independent command.

The debug profiles vary power only. The default emits the table above. **MELK alternate power** uses `01` in place of `F0` for on. **Scheduler alternate power** uses `FF` at byte index 5 for both on and off. All profiles preserve the verified brightness frame. The app uses only the default power profile for optional auto-on after the user confirms it on the selected device.

## Source comparison

| Reference and inspected revision | Findings |
| --- | --- |
| [Home Assistant issue #145934](https://github.com/home-assistant/core/issues/145934) | Packet captures show the supplied brightness format, including `01` immediately following the value. The captured maximum byte is `64`, matching 100 decimal. The issue also shows the supplied power on and off frames. |
| [MELK BLE Controller – melk.py](https://github.com/achevalet/melk-ble/blob/1d509134ee3433a9dc493d8fb55a09b2b3abd3fb/melk.py) | Same brightness and power frames. The CLI sends two optional short MELK login packets (`7E 07 83`, `7E 04 04`) and spaces writes. Its color frame uses a `00` second byte and a `00` trailer argument, where the supplied RGB format uses `07` and `10`. It includes effects, a state query, and notification inspection. |
| [Lantern – Light.swift](https://github.com/Mayukh-D/lantern/blob/cc9866e2708d8c7f53d6d13cb505a85f3767b375/Sources/Light.swift) | Discovers `FFF0`/`FFF3`, filters by MELK/ELK names, and uses CoreBluetooth Write Without Response. A single pending write waits for CoreBluetooth's readiness callback. RGB matches the supplied frame. Brightness uses `FF` after the value, and the on frame differs at bytes 3–5. It powers on automatically after discovery and includes controller effect commands. |
| [BLE LED Scheduler – strips.py](https://github.com/mikeoverbay/BleLEDScheduler/blob/616db55f564c9940d813bfc8f2738b9405dbbc86/strips.py) and [scanner.py](https://github.com/mikeoverbay/BleLEDScheduler/blob/616db55f564c9940d813bfc8f2738b9405dbbc86/scanner.py) | Matches the verified brightness frame and RGB opcode, with configurable RGB channel order. Its power arguments differ. The scanner ranks by advertised service and name hints, then RSSI. The controller bounds connection and write attempts and explicitly writes without response. |
| [ELK_BLEDOM – captures and example](https://github.com/elkhayder/ELK_BLEDOM/blob/5cef98e423282fa3b01559ee31bf07d2de10f165/README.md) | This checkout contains a protocol document and embedded Bleak example. It records model-dependent brightness arguments, multiple RGB formats, and FFF4 echoes even for unrecognized writes. Some models use short login writes. |
| [LED_UNION – fff0.ts](https://github.com/chameleonbr/LED_UNION/blob/71b1f0425bdd387911a0fcf406cb6d70982091db/src/lib/protocol/fff0.ts) and [ble.svelte.ts](https://github.com/chameleonbr/LED_UNION/blob/71b1f0425bdd387911a0fcf406cb6d70982091db/src/lib/ble.svelte.ts) | Same RGB frame, model-specific power arguments, and `FF` in the brightness light-mode slot. The transport prefers Write Without Response and can fall back on some devices. Its debug tool exposes short login writes. |

The Android write pipeline has one consumer, a conflated brightness slot, and a bounded FIFO for discrete controls. The default minimum interval is 65 ms and is adjustable in Settings. Dragging updates the requested value immediately. A final gesture callback resubmits the selected value to the queue, with duplicate successful values suppressed. Forward progress still depends on the BLE link accepting writes. The UI reports failures separately from the requested value. FFF4 payloads are debug evidence and are not interpreted as confirmation.

## Android platform behavior

The official developer.android.com pages were blocked by the cloud network during implementation. AOSP framework and SystemUI source was available to verify the platform contracts.

- AOSP attaches the Quick Settings window token and the `TYPE_QS_DIALOG` window type in `TileService.showDialog`. The API collapses the panel and its dialog sits below the lock screen. The dialog-themed Activity was chosen to give the Compose popup a normal Activity lifecycle, outside-touch dismissal, and a single-instance launch policy. [AOSP TileService](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-16.0.0_r1/core/java/android/service/quicksettings/TileService.java)
- Android 14 and newer use `startActivityAndCollapse(PendingIntent)`. Android 12 and 13 use the Intent overload. The activity preferences action supplies the system long-press entry point. Android 13 and newer can request tile addition through `StatusBarManager.requestAddTileService` while Luma is in the foreground. AOSP SystemUI dispatches long-press preferences by package and suppresses taps when a tile is unavailable. [AOSP CustomTile](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-16.0.0_r1/packages/SystemUI/src/com/android/systemui/qs/external/CustomTile.java) · [AOSP TileService](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-16.0.0_r1/core/java/android/service/quicksettings/TileService.java) · [AOSP StatusBarManager](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-16.0.0_r1/core/java/android/app/StatusBarManager.java)
- Luma uses GATT service discovery and the Android write callback. The framework declares scan and connect as runtime permissions in the Nearby devices permission group. A home-screen widget is a separate Android surface and is outside the requested Quick Settings launch path. [AOSP BluetoothGatt](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-12.0.0_r1/core/java/android/bluetooth/BluetoothGatt.java) · [AOSP permission declarations](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-16.0.0_r1/core/res/AndroidManifest.xml) · [Quick Settings tiles](https://developer.android.com/develop/ui/views/quicksettings-tiles) · [BLE overview](https://developer.android.com/develop/connectivity/bluetooth/ble/ble-overview) · [Bluetooth permissions](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions) · [Widgets overview](https://developer.android.com/develop/ui/views/appwidgets/overview)

## White temperature and RGB order

**White temperature (CCT)** sends `7E 06 05 02 WW CC FF 08 EF`, with warm and cool percentages totaling 100. Full warm white is `7E 06 05 02 64 00 FF 08 EF`. This frame matches both the MELK BLE Controller and LED_UNION source. The target unit still needs a physical test. RGB keeps the verified brightness selector `01`. CCT brightness uses selector `03` in the same frame (`7E 04 01 BB 03 FF FF 00 EF`), per the LED_UNION protocol documentation. The app also reapplies CCT brightness after selecting white temperature. This selector still needs physical validation on the target light.

The default Red, Green, and Blue favorites send pure primary colors. For controllers whose physical RGB channels are swapped, Settings offers all six channel orders. This changes the RGB payload only.
