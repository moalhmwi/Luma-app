# Hardware test checklist

Start with the debug APK, a powered MELK-OA10WCT within range, and a Samsung Galaxy S23 Ultra with Android 17 and One UI. Record the exact Android build, One UI build, Luma version, controller firmware if available, and whether a second BLE client is running. Mark every row with Pass, Fail, or Not run and capture the observed result. Physical tests were not performed in the cloud development environment.

| Scenario | Expected result |
| --- | --- |
| 1. Discover and select the controller | Scan shows the device name, address, and RSSI. Selection verifies `FFF0`/`FFF3` with Write Without Response and saves the device. A rename survives restart. |
| 2. Dashboard brightness | At 10%, 25%, 50%, 75%, and 100%, the LED follows the control and requests match the bytes in the protocol notes. Check that 1% is selectable. |
| 3. Quick Settings | Add **RGB Light**, tap it, and confirm that the standalone popup appears without the dashboard. Check first launch after idle, repeated taps, back gesture, outside tap, light/dark themes, landscape, large font, and long-press opening Settings. |
| 4. Rapid drag and final value | Brightness changes during a fast drag. Stop on a known value. Verify the last brightness frame and physical output. In the debug log, check that intermediate requests coalesce at the configured spacing. |
| 5. Remove app from recents | Swipe Luma out of the recent-apps list. Open the tile and verify the popup and brightness still work. |
| 6. Normal process termination | When Luma is in the background, run `adb shell am kill com.lumacontrol` and verify the process stopped if allowed by the system. Then open the tile and set brightness without launching the dashboard. Android Force Stop is a separate package state and is outside this expectation. |
| 7. Bluetooth off and on | Disable Bluetooth and check that the tile becomes unavailable. Re-enable Bluetooth and verify reconnect behavior with the same saved device. |
| 8. Controller power interrupted | While controlling the LED, remove controller power, then restore it. Check the connection error and bounded retry. Verify the next user-selected brightness succeeds when the link returns. |
| 9. Controller out of range | Verify a timeout or disconnect is shown. Return to range and retry. Confirm reconnect does not send saved brightness, color, or power commands on its own. |
| 10. Another client connected | Connect Magic Lantern or nRF Connect first. If the controller rejects concurrent clients, verify Luma times out gracefully, then connects after the other client disconnects. |
| 11. Phone reboot | After unlocking, check that the saved device and tile are restored. Open the popup without first launching Luma. Check that no saved commands are sent just by reconnecting. |
| 12. Permissions denied or revoked | Deny Nearby devices at setup, and later revoke it from system app settings. Confirm the app recovers gracefully, displays a permission action, and recovers after permission is granted again. |
| 13. Power, RGB, and profiles | Compare Magic Lantern power on/off and pure red/green/blue/white to physical output. Verify whether FFF4 echoes, reports distinct data, or stays silent. Check a preset and a favorite color. If default power is physically verified, enable that setting and test the optional brightness auto-on behavior. Record any alternate profile that works before using it. |
| 14. Offline operation | Disable Wi-Fi and mobile data while keeping Bluetooth enabled. Verify device discovery, brightness, and popup behavior. |

For a failing write, preserve the exact outgoing bytes, GATT callback status, display value, and observed LED behavior. A local GATT success or notification echo alone is insufficient for a hardware pass.
