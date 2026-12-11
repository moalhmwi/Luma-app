# Third-party notices

## Protocol research

Luma Control uses an independent Kotlin implementation of the packet formats supplied for the target hardware. The reference implementations were inspected for protocol behavior and interoperability. No reference implementation source, assets, or branding are bundled.

| Reference | Upstream terms |
| --- | --- |
| [Home Assistant issue #145934](https://github.com/home-assistant/core/issues/145934) | Public issue and contributor packet captures, cited as protocol evidence |
| [MELK BLE Controller](https://github.com/achevalet/melk-ble/blob/1d509134ee3433a9dc493d8fb55a09b2b3abd3fb/LICENSE) | MIT, copyright © 2026 achevalet |
| [Lantern](https://github.com/Mayukh-D/lantern/blob/cc9866e2708d8c7f53d6d13cb505a85f3767b375/LICENSE) | MIT, copyright © 2026 Mayukh Das |
| [BLE LED Scheduler](https://github.com/mikeoverbay/BleLEDScheduler/blob/616db55f564c9940d813bfc8f2738b9405dbbc86/LICENSE.txt) | MIT, copyright © 2026 Mikee |
| [ELK_BLEDOM](https://github.com/elkhayder/ELK_BLEDOM/tree/5cef98e423282fa3b01559ee31bf07d2de10f165) | No repository license file observed in the inspected revision. Documentation was consulted without incorporating its source. |
| [LED_UNION](https://github.com/chameleonbr/LED_UNION/blob/71b1f0425bdd387911a0fcf406cb6d70982091db/LICENSE) | MIT, copyright © 2026 LED Union contributors |

## Build and runtime dependencies

- [AndroidX](https://github.com/androidx/androidx/blob/androidx-main/LICENSE.txt), including Compose, Material 3, Activity, Lifecycle, and DataStore, is under Apache License 2.0.
- [Kotlin](https://github.com/JetBrains/kotlin/blob/master/license/LICENSE.txt), [Kotlin Coroutines](https://github.com/Kotlin/kotlinx.coroutines/blob/master/LICENSE.txt), and the [Gradle Wrapper](https://github.com/gradle/gradle/blob/v8.13.0/LICENSE) are under Apache License 2.0.
- [JUnit 4](https://github.com/junit-team/junit4/blob/r4.13.2/LICENSE-junit.txt) is under Eclipse Public License 1.0 and is used for JVM tests.
- [Android Open Source Project framework source](https://source.android.com/docs/setup/about/licenses) was consulted under Apache License 2.0.

Dependency versions are specified in the Gradle build files. See the [Apache License 2.0 text](https://www.apache.org/licenses/LICENSE-2.0).
