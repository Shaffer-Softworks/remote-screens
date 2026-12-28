<div align="center">

<img src="docs/screenshots/banner.png" alt="Remote Screens: your home, on the wall. Turn Android tablets into Home Assistant wall screens." width="100%">

<br><br>

[![Release](https://img.shields.io/github/v/release/Shaffer-Softworks/remote-screens?style=flat-square&label=release&color=15a88f)](https://github.com/Shaffer-Softworks/remote-screens/releases)
[![Home Assistant add-on](https://img.shields.io/badge/Home%20Assistant-add--on-18bcf2?style=flat-square&logo=homeassistant&logoColor=white)](#get-started)
[![Android 8 or later](https://img.shields.io/badge/Android-8%2B-34a853?style=flat-square&logo=android&logoColor=white)](#get-started)
[![License: Apache 2.0](https://img.shields.io/badge/license-Apache--2.0-3e7ee2?style=flat-square)](LICENSE)

**[Get started](#get-started)** &nbsp;·&nbsp; **[Documentation](https://github.com/Shaffer-Softworks/remote-screens/wiki)** &nbsp;·&nbsp; **[Screenshots](https://github.com/Shaffer-Softworks/remote-screens/wiki/Screenshots)** &nbsp;·&nbsp; **[Changelog](addon/CHANGELOG.md)**

</div>

# Remote Screens

Remote Screens is a Home Assistant add-on and an Android app. You design screens in your browser, and your tablets show
them live. A tap on the wall goes to the add-on, which calls Home Assistant, so no tablet holds a Home Assistant token.

## Design it in your browser

Drag lights, climate, music, cameras and more onto a grid, or build a page freely. Save, and every tablet with that screen
updates.

<img src="docs/screenshots/feature-design.png" alt="A screen in the editor, and the same screen on a tablet" width="100%">

## Make it yours

Start from eight themes or make your own. A screen can change to a dark theme at night, dim in standby, show your photos,
and lock the tablet to Remote Screens.

<img src="docs/screenshots/feature-themes.png" alt="The same screen in three themes" width="100%">

## Use it in automations

Show an alert with buttons or a live camera, open a page, or wake the screen when someone walks in. The tablets' own sensors are in Home
Assistant too.

<img src="docs/screenshots/feature-automations.png" alt="A Home Assistant action, and the alert it shows on a tablet" width="100%">

## Panels for the whole home

<table>
  <tr>
    <td width="33%" align="center"><img src="docs/screenshots/player-lights.png" alt="Lights by room"><br><b>Lights</b></td>
    <td width="33%" align="center"><img src="docs/screenshots/player-thermostat.png" alt="A thermostat"><br><b>Thermostat</b></td>
    <td width="33%" align="center"><img src="docs/screenshots/player-music.png" alt="Music"><br><b>Music</b></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/player-energy-dashboard.png" alt="Energy use over a day"><br><b>Energy</b></td>
    <td align="center"><img src="docs/screenshots/player-alarm.png" alt="An alarm panel with a keypad"><br><b>Alarm</b></td>
    <td align="center"><img src="docs/screenshots/player-weather.png" alt="Weather"><br><b>Weather</b></td>
  </tr>
</table>

There are also panels for blinds, cameras, security, calendars, vacuums, intercom and voice. See
[all the screenshots](https://github.com/Shaffer-Softworks/remote-screens/wiki/Screenshots). Every picture shows a made-up home.

## Small ESP32 panels

<p align="center">
  <img src="docs/screenshots/panels.png" alt="Three ESP32 panels: tiles on a 3.5 inch and a 3.2 inch one, and a free-form page on a 7 inch one" width="90%">
</p>

No room for a tablet? A small ESP32 touchscreen can show your screens too. You design them in the same editor, and install
the firmware from a web page over USB. This is a trial.

| Board | Screen | Tried on a real board |
| ----- | ------ | --------------------- |
| Sunton ESP32-3248S035C | 3.5 inch, 320 × 480 | Yes |
| QDtech E32R32P | 3.2 inch, 240 × 320 | Yes |
| Waveshare ESP32-S3-Touch-LCD-7 | 7 inch, 800 × 480 | Yes |
| Waveshare ESP32-P4-WIFI6-Touch-LCD-4B | 4 inch, 720 × 720 | Not yet |

**[Read the guide](addon/DOCS.md#esp32-panels)** · **[Install the firmware](https://shaffer-softworks.github.io/remote-screens/)** ·
**[Add another board](firmware/esphome-mirror/boards/README.md)**

<a id="install"></a>

## Get started

You need Home Assistant with add-ons (called apps since Home Assistant 2026.2), and a tablet with Android 8 or later.

**1. Install the add-on.** Add this repository to Home Assistant with the button, then install **Remote Screens** from the
add-on store:

[![Add the repository to Home Assistant](https://my.home-assistant.io/badges/supervisor_add_addon_repository.svg)](https://my.home-assistant.io/redirect/supervisor_add_addon_repository/?repository_url=https%3A%2F%2Fgithub.com%2FShaffer-Softworks%2Fremote-screens)

Or add `https://github.com/Shaffer-Softworks/remote-screens` to the store's repositories yourself.

**2. Make a screen.** Start the add-on, open **Remote Screens** in the sidebar and press **Create screen**.

**3. Put the app on your tablet.** Use **Download app** in the editor, or the APK from the
[latest release](https://github.com/Shaffer-Softworks/remote-screens/releases).

**4. Pair it.** The app shows six digits. The tablet appears under **Tablets** in the editor with the same digits. Choose
a screen and press **Pair**.

**5. Design it.** Open the screen, drag things onto it and press **Save**.

**6. Optional: use it in automations.** In the editor, open **Settings** and choose **Install integration**. It installs
[remote-screens-ha](https://github.com/Shaffer-Softworks/remote-screens-ha) with HACS. Restart Home Assistant and accept
the setup it offers.

No add-ons on your Home Assistant? Run the server with Docker: see [docker/compose.yaml](docker/compose.yaml).

<details>
<summary><b>Did you install the integration from this repository before?</b> It has moved. How to switch</summary>

The integration is now in [remote-screens-ha](https://github.com/Shaffer-Softworks/remote-screens-ha). Home Assistant
won't uninstall the old repository while the integration is set up, so the order matters:

1. Back up Home Assistant.
2. Delete Remote Screens under **Settings → Devices & services**. Leave the add-on installed and running.
3. In HACS, uninstall the old Remote Screens integration.
4. Add [remote-screens-ha](https://github.com/Shaffer-Softworks/remote-screens-ha) as a custom repository of type
   *Integration* and download it.
5. Restart Home Assistant.
6. Under **Settings → Devices & services**, set up Remote Screens again. It should be listed as discovered.

Do this in one go: Remote Screens entities and actions don't work between steps 2 and 6. Your screens stay in the
add-on. Home Assistant keeps deleted entities for 30 days and restores their IDs, names and areas when you set the
integration up again.

</details>

## Guides

| I want to… | Read |
| ---------- | ---- |
| Learn everything, step by step | [The user guide](addon/DOCS.md), also in the add-on's **Documentation** tab |
| Lock a tablet to its screen | [Kiosk lock](addon/DOCS.md#kiosk-lock) |
| Wake a screen with a motion sensor | [Waking from standby](addon/DOCS.md#waking-from-standby) |
| Send a banner or an alert | [Notifications](docs/NOTIFICATIONS.md) |
| Call from tablet to tablet | [Intercom](docs/INTERCOM.md) |
| Set up a small ESP32 touchscreen (trial) | [ESP32 panels](addon/DOCS.md#esp32-panels) and the [install page](https://shaffer-softworks.github.io/remote-screens/) |
| Fix a problem | [Troubleshooting](addon/DOCS.md#troubleshooting) |

## How it works

```mermaid
flowchart LR
    E["Editor<br>in your browser"] -->|saves screens| A["Remote Screens<br>add-on"]
    A <-->|states and actions| H["Home Assistant"]
    A -->|pages and live values| T["Tablets"]
    T -->|taps| A
    A <-->|pictures and taps| P["ESP32 panels"]
```

The add-on draws every page as a [Remote Compose](https://developer.android.com/jetpack/androidx/releases/compose-remote)
document. The tablet app plays the document, and fills in new values as they arrive. For an
ESP32 panel the add-on plays it too, and sends the picture. The
[architecture page](https://github.com/Shaffer-Softworks/remote-screens/wiki/Architecture) and
[docs/SERVER.md](docs/SERVER.md) go deeper.

## For developers

Try it without Home Assistant or a tablet: the [demo home](docs/DEMO.md) is made up, and runs on your computer.
[CONTRIBUTING.md](CONTRIBUTING.md) has the setup, the checks and the releases.

| Path | What |
| ---- | ---- |
| `server/` | The add-on: a Kotlin/Ktor server that talks to Home Assistant, draws the pages and serves the editor |
| `player/` | The Android tablet app |
| `editor/` | The Vue 3 editor |
| `shared/` | The layout model, the grid maths and the protocol, for the server and the tablet app |
| `catalogue/` | Which tiles and cards each Home Assistant domain gets |
| `preview/` | Android Studio previews of the pages ([guide](preview/README.md)) |
| `firmware/` | ESP32 panels ([guide](firmware/esphome-mirror/README.md)) |
| `addon/` | The add-on's packaging, user guide and changelog |
| `docker/` | Running without add-ons |
| `tools/` | Packaging, generated code and screenshots |

## License

Apache License 2.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
