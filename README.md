# Luma Control

Luma Control is a native Android utility for controlling supported RGB LEDs over Bluetooth Low Energy. The **RGB Light** Quick Settings tile opens a focused brightness popup. The app works offline and requires the Android **Nearby devices** permission.

## Build

Use Android Studio or a shell with a full JDK 17 or compatible newer JDK, Android SDK Platform 36, and Build Tools 35.0.0. Set `ANDROID_HOME` to the SDK or let Android Studio generate `local.properties`.

```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

On Windows, run `gradlew.bat testDebugUnitTest` and `gradlew.bat assembleDebug`. The signed debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`. With Android USB debugging enabled, install it with:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Android 12 (API 31) and newer are supported. The first Gradle build needs access to package repositories. The installed app has no Internet permission.

## Set up your light

1. Turn on Bluetooth, power the controller, and grant the app access to nearby devices.
2. Open **Devices**, tap **Scan nearby**, then select your controller. Model names and advertised services are discovery hints. Luma saves the device only after verifying that service `FFF0` exposes `FFF3` with Write Without Response support.
3. From **Lights** or **Settings**, tap **Add to Quick Settings**. On Android 12, edit the tile list in Quick Settings and drag **RGB Light** into your active tiles.
4. Tap the tile and drag the pill slider, or tap a point on the track. Tap outside the popup or use Android Back to dismiss it. Long-press the tile to open Luma Control settings.

The connection opens on demand and is typically released 30 seconds after the last Luma surface closes. Automatic reconnection makes bounded attempts while the controls are in use. If the device is already connected to Magic Lantern or another BLE client, close that connection and retry.

The app distinguishes the value you request from the last command submitted successfully through Android's GATT stack. A successful Write Without Response callback indicates local submission. The app has no confirmed device-reported brightness, color, or power state. Reconnecting does not replay saved lighting controls.

The brightness packet was verified on the target hardware before this app was implemented. Power and RGB require physical validation. The debug screen lets you test power variants and inspect outgoing packets, GATT results, services, and optional notifications. Enable automatic power-on when increasing brightness only after verifying the default power commands on the saved device.

## Test without an LED

The JVM tests cover packet encoding, command pacing and coalescing, final value submission, and connection transitions. The debug APK also includes a simulated popup with the same control UI:

```sh
adb shell am start -n com.lumacontrol/.ui.MockBrightnessActivity
```

Use the simulator for gesture and layout checks. See [Hardware test checklist](HARDWARE_TEST_CHECKLIST.md) for Samsung Quick Settings and physical LED validation, and [Protocol notes](PROTOCOL.md) for the wire format and reference research.
