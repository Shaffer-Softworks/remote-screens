# ADB development and tablet management

> **Only want to manage a tablet from the editor?** The [user guide](../addon/DOCS.md#managing-a-tablet-with-adb) has the
> steps. This page is for developers.

## Android Studio and local development

The player module exposes tasks in the **adb** Gradle group. Use the Android SDK's
Platform Tools installation; no ADB library is embedded in the player.

```sh
./gradlew :player:adbDevices
./gradlew :player:adbReverse -PadbSerial=DEVICE_SERIAL
./gradlew :player:adbDeploy -PadbSerial=DEVICE_SERIAL
./gradlew :player:adbLaunch -PadbSerial=DEVICE_SERIAL -PadbServer=192.168.1.10:8100
./gradlew :player:adbScreenshot -PadbSerial=DEVICE_SERIAL
./gradlew :player:adbLogs -PadbSerial=DEVICE_SERIAL
```

Every operation except listing requires an explicit serial, including when only one device is
connected. Deploy builds the debug APK, installs it on that device, and launches the player.
An existing release signed with another key cannot be updated with the debug APK.

For a server on your development computer, the defaults are player port **18100** and
server address **127.0.0.1:18100**. Run reverse before launch/deploy; repeat it after reconnecting
the device. Override the forwarded port with `-PadbPort=8100` and set
`-PadbServer=127.0.0.1:8100` when using another local port.
The server itself must already be running.

Screenshots and the latest 500 logcat lines are saved under `player/build/adb/`.
The logs contain system diagnostics, including messages from other apps.

## Editor

The same pairing steps, written for the add-on panel, are in
[addon/DOCS.md](../addon/DOCS.md#managing-a-tablet-with-adb).

Open **Tablets → ADB**. The add-on image includes Android Platform Tools.

1. On an Android 11+ tablet, enable Developer options and Wireless debugging.
2. Choose **Pair device with pairing code** on the tablet.
3. Enter its pairing host:port and six-digit code in the editor, then select **Pair ADB**.
4. Enter the separate debugging host:port from the tablet's main Wireless debugging screen,
   then select **Connect**.
5. Refresh to see device state. Associate a serial with a registered tablet to retain the mapping.

The browser sends requests to the add-on; the add-on must be able to reach the tablet on the
local network. This works through Home Assistant ingress. Pairing and connection ports differ,
and debugging ports can change after wireless debugging or the tablet restarts. Reconnect with
the new address when needed. Associations are labels; actions explicitly target the displayed serial.

The editor does not provision device ownership or bypass tablet authorization.

### USB

The add-on sets `usb: true`, so tablets plugged into the Home Assistant machine appear in the panel.
**Switch to network** (`POST /adb/network`) reads the tablet's Ethernet or Wi-Fi address, runs
`adb tcpip 5555`, connects there and moves the tablet association to the new address. Without root
this lasts until the tablet restarts. In a standalone container, pass `/dev/bus/usb` through.

### Rooted tablets

**Screen settings → Network debugging (root)** in the player needs no cable or code. It appears when an
`su` program is in sight and the kiosk is not locked. `NetworkDebuggingRepository` sends fixed commands
to `su` on standard input: it turns on USB debugging, sets `persist.adb.tcp.port` and
`service.adb.tcp.port` to 5555 and restarts `adbd`, then checks that the port opened. Turning it off
clears the port and leaves USB debugging on. ADB still asks on the tablet before trusting the add-on.

Available actions are switch to network (USB devices), restart player, install the packaged player APK, screenshot, download
logs, and disconnect. Installation uses the same APK offered by **Download app** and requires
compatible signing. Install errors are displayed without uninstalling or clearing app data.
Disconnect closes the network connection; revoke trust using **Forget** in the tablet's
Wireless debugging paired-computer list.

**Make device owner** does what `scripts/enroll-device-owner.sh` does, with the packaged APK: it installs the player
if it is missing, sets it as device owner and exempts it from battery optimization. It stops before changing anything
when the tablet has accounts or the player is already the owner. **Reinstall as device owner** is the script's `--fresh`:
it uninstalls the player first, which clears a stuck admin and the tablet's pairing.

ADB routes exist only on the editor server, under its existing ingress protection.
The player and integration ports do not expose ADB actions. ADB operations are predefined;
there is no arbitrary shell-command endpoint. Commands have a two-minute timeout and a
16 MiB output cap.

## Standalone server

Install `adb` on the server host or set `REMOTE_SCREENS_ADB` to its absolute executable path.
The server uses a separate local ADB server on port **5038**. Keys and tablet associations
live under `<REMOTE_SCREENS_DATA>/adb`; persist this directory across container replacement.
The add-on's existing `/data` storage provides persistence automatically.

Authorization keys grant access to paired tablets. To revoke one tablet, forget this
computer on that tablet. Android debugging must remain enabled for ADB management to work.
