# Remote Screens

Remote Screens turns Android tablets into Home Assistant wall screens. You design the screens in your browser, and the
tablets show them live.

![Remote Screens: your home, on the wall](https://raw.githubusercontent.com/Shaffer-Softworks/remote-screens/main/docs/screenshots/banner.png)

**How it works.** The add-on draws each screen and sends it to the tablets, which show it in the Remote Screens app.
A tap goes back to the add-on, and the add-on calls Home Assistant. The tablets never talk to Home Assistant
themselves, apart from fetching audio for their speaker, and need no token.

| I want to… | Go to |
| ---------- | ----- |
| Show my first screen on a tablet | [Getting started](#getting-started) |
| Mount a tablet on the wall | [A tablet on the wall](#a-tablet-on-the-wall), [Kiosk lock](#kiosk-lock) |
| Design pages | [The editor](#the-editor), [Tiles](#tiles), [Full-page panels](#full-page-panels), [Free-form pages](#free-form-pages) |
| Change how it looks | [Themes](#themes), [Top bar](#top-bar), [Navigation](#navigation) |
| Wake the screen when someone walks in | [Waking from standby](#waking-from-standby) |
| Use screens in automations | [Home Assistant integration](#settings-from-home-assistant), [Notifications](#device-notifications) |
| Talk to a tablet, or between tablets | [Assist](#assist), [Intercom](#intercom) |
| Use a small ESP32 touchscreen | [ESP32 panels](#esp32-panels) |
| Fix a problem | [Troubleshooting](#troubleshooting) |

There is more, with pictures, on the [wiki](https://github.com/Shaffer-Softworks/remote-screens/wiki).

## Getting started

You need this add-on, and an Android tablet with Android 8 or later on the same network.

1. **Open the editor.** Start the add-on and open **Remote Screens** in the sidebar.
2. **Make a screen.** Press **Create screen** and pick the size of your tablet.
3. **Install the app on the tablet.** Use **Download app** in the editor, or the APK from the latest
   [GitHub release](https://github.com/Shaffer-Softworks/remote-screens/releases). Android asks you to allow
   installing apps from your browser.
4. **Open the app.** It finds the add-on on your network and shows a six-digit code.
5. **Pair it.** The tablet appears under **Tablets** in the editor with its code. Check that the codes match, choose the
   screen and press **Pair**. The tablet shows the screen at once.
6. **Design it.** Open the screen, drag entities from the library onto the page, and press **Save**.
7. **Optional: add the integration.** It gives you entities and actions for automations. Open **Settings** (the gear),
   choose **Install integration** and restart Home Assistant. See
   [Settings from Home Assistant](#settings-from-home-assistant).

![The pairing code on a tablet](https://raw.githubusercontent.com/Shaffer-Softworks/remote-screens/main/docs/screenshots/player-pairing.png)

**The app does not find the add-on?** Tap **Enter address** and type the address of your Home Assistant host with port
8100, such as `192.168.1.10:8100`. This happens when the tablet is on another VLAN, for example.

## A tablet on the wall

- **Start by itself.** Make Remote Screens the tablet's home app (Android settings, Apps, Default apps, Home app). It then
  opens when the tablet starts and after every update, and the Home button cannot leave it. To keep your own launcher,
  long press the top bar and choose **Open by itself after a restart or update** instead. Android calls this
  permission "Display over other apps".
- **Keep it plugged in.** The screen dims on its own after the standby time and at night.
- **Lock it.** See [Kiosk lock](#kiosk-lock).
- **When the add-on is out of reach.** The tablet keeps the last screen it was sent. If it restarts while Home Assistant
  updates or the Wi-Fi drops, it shows that screen with a "Lost the connection" notice, and goes live again once it
  reconnects. Unpairing the tablet forgets the screen.

### What the screen does in standby

| You want | In the screen's settings | On the tablet |
| -------- | ------------------------ | ------------- |
| Dim it | Set the standby time | Nothing |
| Turn it fully off | Tick **Turn the screen off in standby** | Long press the top bar and choose **Allow turning the screen off in standby**. Android asks to activate Remote Screens as a device admin |
| Show photos | Tick **Screensaver** | Nothing |

A screen that is fully off does not wake on a touch. Press the power button, or see
[Waking from standby](#waking-from-standby).

**Screensaver.** The photos start after the standby time, always with the clock on them. They come from a Home Assistant
media folder or an Immich album. **Turn the screen off after** ends the photos after a while; 0 keeps them up until
something wakes the tablet. The **Screensaver** switch in Home Assistant only turns the photos on or off. The Immich API
key stays in the screen file: it is not sent to the tablet and is not a Home Assistant entity. An old tablet app that does
not know the screensaver keeps dimming.

## The editor

![The editor, with the Living room page open](https://raw.githubusercontent.com/Shaffer-Softworks/remote-screens/main/docs/screenshots/editor.png)

Open a screen to edit it. **Add** has everything you can place on the page. Click something on the page to change it.
**Page** has the settings of this page, and **Screen** those of the whole screen.

| To do this | Do that |
| ---------- | ------- |
| Try changes on a tablet without saving | **Preview** |
| Send them to the tablets | **Save** |
| Copy a page, with its background | **Page**, then **Duplicate** |
| Move a tile to another grid page | Select it, then **Move to page…** |
| Pick several tiles | Shift-, Ctrl- or ⌘-click them. Arrow keys move them together, Delete removes them |
| Copy, cut and paste tiles | Ctrl/⌘ C, X and V, also onto another page or screen |
| Undo | Ctrl/⌘ Z |
| Test rules without touching devices | The list beside the eye icon: live states, or everything on, off or unavailable |
| See the dark theme | **Day** / **Dark** |
| Zoom a free-form page | **Fit**, or 50% to 200% |

The library marks entities the screen already shows, with the page they are on. Pasted tiles keep their layout where it
fits, and otherwise take the first free cells.

**Copy a whole screen.** **Export** downloads it as a file, **Import** adds such a file as a new screen, and
**Duplicate** makes a copy directly. Background images are included. Tablets stay on the original screen.

**Page settings.** A page can have a JPEG or PNG behind its tiles. A hidden page has no page dot and no button; you reach
it from a navigation tile, and it has a Back key.

### The Stage design

![The Stage design of the editor](https://raw.githubusercontent.com/Shaffer-Softworks/remote-screens/main/docs/screenshots/stage.png)

Stage is a second design for the same editor: the open screen is large in the middle, your screens and their pages are in
a strip along the bottom, and settings are on the right. Press **Try the Stage design** to switch, and **Current design** to go back. Your
browser remembers the choice, and your unsaved edits stay.

Stage also has a **Tablets** page, with a card for each tablet, and a **Tools** page with the intercom, notifications,
ADB, the boot animation builder and the player app. Drag a tablet's card onto a screen in the strip to show that screen
on it. On a free-form page, drag the grips to resize a component, or use **Show it as** to turn it into a tile, button,
switch, slider or gauge. The buttons in this guide are those of the current design; in Stage you find the tablet tools under **Tools**.

## Tiles

Every tile follows its entity live. **A tap does the obvious thing**, such as toggling a light. **A long press opens the
card** with everything else: brightness and colour, modes, the media library, history.

![The card of a thermostat](https://raw.githubusercontent.com/Shaffer-Softworks/remote-screens/main/docs/screenshots/player-card.png)

### Change what a tile does

Click a tile in the editor to set its name, icon, colours and size, and what a tap and a long press do:

- toggle, or open the card
- run a Home Assistant action, or fire an event
- go to a page, or open a URL on the tablet
- nothing

**Ask to tap again first** waits for a second tap within four seconds. Use it on garage doors, locks and alarms.

### Rules: show when, colour when

At the bottom of a tile's settings:

- **Show when** draws the tile only while all its conditions hold, such as `person.sam is home`. A hidden tile leaves its
  cells empty.
- **Colour when** gives the tile a colour while a condition holds, such as red above 30 and orange above 25. The first
  rule that holds wins.

A condition tests the tile's own entity unless you name another, and can test an attribute, such as
`hvac_action is heating`. Free-form components have **Show when** too, and give their room back while hidden.

### Which tiles there are

- **Your entities.** The usual Home Assistant domains have a tile of their own: lights, covers, climate, media, cameras,
  calendars, timers, humidifiers and more. Any other entity is in the library as a generic on/off tile.
- **Tiles without an entity:** clock, bedside clock, page navigation, history graph, energy flow, map, and a favourite
  (a playlist on a player).

Some have extras:

| Tile | Good to know |
| ---- | ------------ |
| Update | Shows the version on offer and installs it after a second tap |
| Event (doorbells, remote buttons) | Shows the last event type |
| Text and `input_text` | The card has a field: type, then press Done to send. Closing the keyboard any other way sends nothing |
| To-do list | The card has an **Add item** field |
| Camera | **Live video** plays the stream instead of snapshots. Only one stream plays per page |
| Map | The tile is a still image. Its card, and that of a person or device tracker, can be zoomed and dragged |
| Person, image, avatar | **Shape**: circle, rounded, squircle or hexagon |

Older versions of the tablet app leave some of this out: text stays read-only, the map card stays a still image, and
squircles and hexagons show as rounded corners. [Update the tablets](#updating-the-tablets) to get it all.

## Full-page panels

Panels fill a whole page. Drop one from **Other tiles** in the library onto an empty page.

![The Lights panel](https://raw.githubusercontent.com/Shaffer-Softworks/remote-screens/main/docs/screenshots/player-lights.png)

| Panel | What it does | Needs |
| ----- | ------------ | ----- |
| **Home** | Weather, the next event of every calendar, and who is home | Nothing |
| **Lights** | Lights, switches and covers by room | Areas in Home Assistant |
| **Blinds** | Covers by room, with tilt | Areas in Home Assistant |
| **Cameras** | The cameras you choose, with live video | Cameras added in the tile's settings |
| **Security** | Locks, and door, window and garage sensors | Nothing |
| **Alarm panel** | Zones and a keypad | An alarm panel |
| **Weather** | Conditions and forecast | A weather entity |
| **Thermostat** | Setpoints, mode and fan | A climate entity |
| **Music** | Now playing, browse, search and queue | A Music Assistant player |
| **Calendar** | Upcoming events | A calendar |
| **Vacuum** | Start, pause, dock, locate, fan speed, clean by room | A vacuum |
| **Energy now** | Live solar, grid and battery flow | Home Assistant's energy settings |
| **Energy dashboard** | Energy use by day, week or month | Home Assistant's energy settings |
| **Intercom** | Calls between tablets | See [Intercom](#intercom) |
| **Assist** | Talk to Home Assistant | See [Assist](#assist) |
| **Bedside clock** | A large clock | Nothing |

A panel that needs an entity takes the first one of its kind. Choose another in the tile's settings. If the editor says
"A full-page tile needs a page of its own", the page already has tiles.

### Lights and Blinds

- Choose a room, then a row, to switch a light, set its brightness or tilt a cover. A light with more controls opens its
  card from the row.
- A device uses its own area, or its device's area when it has none.
- The count under a room is the lights that are on, or on **Blinds** the covers that are open.

### Cameras

- Add the cameras under **Cameras** in the tile's settings, each with a label if you like.
- The right side is blank until you tap a camera, and then plays its live stream. If the stream fails, you see a still.
- Leaving the page stops the video. It also pauses while a camera card or an alert is open.
- An older tablet app stays on the spinner. Install the current one.

### Alarm panel and Security

- **Alarm panel** arms and disarms. The tile's own panel is **All Zones**; **Zones** in its settings adds other alarm
  panels, such as Alarmo areas.
- Arming and disarming need a four-digit PIN. When Alarmo reports open sensors, arming is refused and disarming still
  works. Switching zone clears the PIN.
- **Security** has Lock and Unlock for each lock, and shows which doors and windows are open. It does not arm or disarm.

### Weather, Thermostat, Music and Calendar

- **Weather** stacks its content on a tall page, and the forecast becomes a scrolling list of days.
- **Thermostat** moves in steps with **+** and **−**. Heat/Cool uses two setpoints, and so does Auto when the entity has
  a low and a high.
- **Music** moves the progress bar on from the last position Home Assistant reported.
- **Calendar** has a button to add an event when the calendar allows it. Hold a row to delete an event.

### Vacuum

- Every vacuum is listed. With only one, it is already selected.
- **Rooms** cleans only the rooms you pick. Vacuums that support Home Assistant's `vacuum.clean_area` use mapped areas.
  Others use room segment ids, through `vacuum.send_command` and `app_segment_clean`. The card of a vacuum has it too,
  also on an ESP32 panel.

### Energy

- **Energy now** leaves out a source you have not configured. Long press solar, the grid or the battery for its history.
  There is a 2×2 tile of it as well.
- **Energy dashboard** shows grid use, the total, each device, a low-carbon gauge and where the energy went. Tap the
  period at the bottom to change between day, week (from Monday) and month. The arrows go back and forward, and **Now**
  returns to today.
- It does not show live power, and solar production is not in the totals. The cost is your grid use times the fixed price
  in the energy settings. **Untracked consumption** is grid energy that no listed device accounts for.
- The low-carbon share needs `sensor.electricity_maps_grid_fossil_fuel_percentage`. Without it, the gauge reads 100%.
- "Update the tablet app for the Energy dashboard" means what it says: the app draws the charts. Empty charts mean the
  energy settings could not be read.

## Free-form pages

A free-form page has no grid. You build it from components: columns, rows, dials, tabs, markdown, QR codes, a
thermostat, weather and more.

![A free-form page on a tablet](https://raw.githubusercontent.com/Shaffer-Softworks/remote-screens/main/docs/screenshots/player-home.png)

**Start from an example.** **Add a starter page** adds a ready-made Home, Room or Climate page. Nothing is linked yet: a
caption beside each control says what to link. Link the caption too and it shows the entity's state, or delete it.
**Next up** shows every calendar until you choose some, and **All off** does nothing until you give it an action. The
page has two columns, or one that scrolls on a screen under 600 dp wide.

**Start from a page you have.** Convert a grid page to free-form in its page settings.

**Show a template.** A **Text** that is not linked to an entity can show a Home Assistant template, such as
`{{ states('sensor.outdoor_temperature') }}°`. It updates on the tablet when the result changes. A template with an error
shows nothing, and the error is in the add-on log. The editor shows a new template in angle brackets until you save.

**Hidden components.** The editor follows your rules, so a component that is hidden now is not on the page. Select it in
the tree to see it, dimmed.

The wiki has [every component](https://github.com/Shaffer-Softworks/remote-screens/wiki/Free-form-components).

## Themes

![The same page in three themes](https://raw.githubusercontent.com/Shaffer-Softworks/remote-screens/main/docs/screenshots/feature-themes.png)

A screen has a **Theme**, and a **Dark theme** for dark mode and, with **Dark at night**, the night hours. Choose both
in the screen's settings.

| Theme | Look |
| ----- | ---- |
| **RPI dark** | Dark grey with teal. The default |
| **Light** | Light grey and white |
| **OLED black** | True black |
| **High contrast** | The strongest contrast |
| **Slate** | Near-black with teal, on rounded panels |
| **Slate amber** | Slate in warm brown |
| **Slate indigo** | Slate in deep blue |
| **Slate light** | White panels on cool grey. Goes well with Slate as the dark theme |

**Make your own.** Open the **Themes** tab, duplicate a theme and change its colours. Each group says where its colours
land on the tablet, and the preview shows the main ones. A colour you leave alone follows the theme you started from.
Saving updates every tablet that wears the theme. Deleting it puts those screens back on RPI dark.

## Top bar

The top bar can show the clock, date, outdoor temperature, people at home, Wi-Fi signal, battery and a notification bell.
Turn each on or off in the screen's settings.

**Long press the top bar** to open the settings on the tablet itself.

## Navigation

Every visible page has a button, followed by Settings. Choose where the buttons are in the screen's settings:

- **Navigation bar, bottom.** The default. Untick **Default height** to make it lower or taller, from 24 to 160 dp.
  Under 48 dp, each icon sits beside its name. If the name of the open page is hard to read, choose another colour under
  **Current page icon and name**.
- **Navigation bar, left.** An icon over the name of each page, and the page gets the height back. If the pages do not
  fit, the list scrolls. A device under 600 dp wide keeps the bar at the bottom.
- **Navigation drawer.** A menu key opens a panel from the left or right, and takes no room from the page. You can turn
  the navigation bar off then.

### Open a page by itself

- **On waking, open** shows a page of your choice when the tablet wakes, instead of the last one.
- **Home page by time of day** makes another page the home page from a set time, such as a kitchen page from 06:30. It
  works overnight, and while the add-on is down. A tablet someone is using stays where it is.

## Orientation

Choose **Follow the tablet**, portrait or landscape in the screen's settings.

**A large tablet turns back to portrait after it wakes?** Android can ignore apps that ask for an orientation on tablets
of about 600 dp and wider. With [adb](#managing-a-tablet-with-adb) on a computer, check it:

```sh
adb shell wm get-ignore-orientation-request
```

If that says true, this lets the lock survive waking:

```sh
adb shell wm set-ignore-orientation-request false
```

`adb shell wm set-ignore-orientation-request reset` puts Android's default back.

## Waking from standby

A touch wakes a dimmed screen, and the power button always works. A screen can also wake from:

| Source | Good for | Set it up |
| ------ | -------- | --------- |
| **Home Assistant** | Someone entering the room. The reliable way | Call `remote_screens.wake` from an automation |
| **Proximity** | A hand near the tablet, often only a few centimetres | Tick **Wake on proximity** |
| **Face** | Someone looking at the tablet | Tick **Wake on face** |

**Face** needs a front camera and the camera permission, and is skipped on low-RAM (Android Go) tablets. Detection stays
on the tablet, and Android shows its privacy indicator while the camera runs. Standby then keeps a black screen instead
of turning it off, because the camera has to keep running. You can use proximity and face together.

This automation wakes the screens when a motion sensor trips:

```yaml
automation:
  - alias: Wake screens on motion
    triggers:
      - trigger: state
        entity_id: binary_sensor.hallway_motion
        to: "on"
    actions:
      - action: remote_screens.wake
      # Or pick devices under screens, or fire event: remote_screens_wake
```

## Kiosk lock

Kiosk lock keeps the tablet on Remote Screens. Turn on **Lock the tablet to this screen** in the editor, or the screen's
**Kiosk lock** switch in Home Assistant. How strong the lock is depends on the tablet:

| Tablet | What happens |
| ------ | ------------ |
| **Enrolled as a kiosk** | Home, Recents, the notifications and the power menu cannot leave the screen. Android calls this the *device owner* |
| **Any other** | Android pins the app. Holding Back and Recents still unpins it |

### Enroll with a QR code

No computer is needed. **The tablet must be new or factory reset, with no Google account added.**

1. In the editor, under **Tablets**, choose **Enroll a tablet**. Add your Wi-Fi if you like, then press **Show QR code**.
   The Wi-Fi password only goes into the code; the add-on does not keep it.
2. On the tablet's first Welcome screen, tap the same spot six times. A QR scanner opens. Some tablets ask for Wi-Fi first.
3. Scan the code. The tablet joins Wi-Fi, downloads the app from the add-on and sets itself up.
4. Pair it with a screen as usual.

The code works for an hour, for as many tablets as you like. An enrolled tablet stays locked until it is paired, and then
follows its screen's **Kiosk lock**. Turn that on before pairing to keep it locked throughout.

### Enroll with adb

For tablets without the QR scanner, such as some AOSP and Fire tablets, or ones already set up. Android only accepts this
on a tablet with no accounts, so remove them under Settings, Accounts first, or factory reset it.

In the editor, connect the tablet under **Tablets → ADB** ([how](#managing-a-tablet-with-adb)) and choose **Make device
owner**. The app keeps its pairing. If Android refuses because of a stuck admin, **Reinstall as device owner** removes the
app first. That clears its data, so pair the tablet again afterwards.

Or connect the tablet to a computer with USB debugging on, and run this from the
[repository](https://github.com/Shaffer-Softworks/remote-screens). It reinstalls the app, so pair the tablet again
afterwards. `--help` lists the other options.

```sh
./scripts/enroll-device-owner.sh --fresh remote-screens.apk
```

### Without enrolling

Android asks to confirm the pinning the first time. So that only you can unpin the app, turn on **Ask for PIN before
unpinning** (Android settings, Security, App pinning). The app pins itself again when it comes back to the front.

### Unlocking on the tablet

Give the screen a **Kiosk PIN** of 4 to 8 digits, in the editor or Home Assistant. Then long press the top bar, type the
PIN and choose **Unlock tablet**. It stays unlocked, even after a restart, until you choose **Lock again** or turn the
screen's Kiosk lock off and on. Without a PIN, you can only unlock from Home Assistant or the editor.

### Rotation

The lock also tries to keep the current rotation and turn Android's auto-rotate off, so a restart does not flip the
screen. Android often does not let an app do that, and it is then skipped. When it works, auto-rotate stays off after you
unlock. The screen's own [Orientation](#orientation) is separate.

### Stop managing a tablet

Unlock it, long press the top bar and choose **Stop managing this tablet**. You can then uninstall the app like any
other. A factory reset does the same.

## Settings from Home Assistant

![A Home Assistant action, and the alert it shows on a tablet](https://raw.githubusercontent.com/Shaffer-Softworks/remote-screens/main/docs/screenshots/feature-automations.png)

The **Remote Screens integration** brings your screens and tablets into Home Assistant. It is optional, and installed
with HACS.

1. In the editor, open **Settings** and choose **Install integration**. It opens HACS. You can also add
   [remote-screens-ha](https://github.com/Shaffer-Softworks/remote-screens-ha) there yourself, as a custom repository of
   type *Integration*.
2. Download it and restart Home Assistant.
3. The add-on announces itself, so Home Assistant offers to set the integration up. Accept.

**Each screen** gets entities for brightness, dark mode, standby, night mode, going back to the home page, the page
shown, kiosk lock, and waking on proximity or a face. **You also get these actions:**

| Action | What it does |
| ------ | ------------ |
| `remote_screens.send_notification` | Shows a banner or an alert |
| `remote_screens.show_alert` | Shows an alert, and wakes the screen |
| `remote_screens.open_page` | Opens a page, and wakes the screen |
| `remote_screens.wake` | Wakes the screen |
| `remote_screens.close` | Closes an alert or card |

### Device notifications

![An alert with a camera and buttons](https://raw.githubusercontent.com/Shaffer-Softworks/remote-screens/main/docs/screenshots/player-alert.png)

Send one from **Tablets → Send notification**, from a tablet's menu, or with `remote_screens.send_notification`.

- A **banner** is small, and the page stays usable. An **alert** covers the page, and can have a camera and up to two
  buttons.
- Send it to chosen tablets, to every tablet that shows a screen, or to all paired tablets. ESP32 panels get them too,
  without the camera.
- Notifications are silent, and **Wake screen** is off unless you turn it on.
- An offline tablet gets it when it reconnects, if it has not expired. Alerts that wait for someone are kept for an hour.
  The queue is lost when the add-on restarts.

The **Notifications** tab in the editor lists everything you sent, and what each tablet did with it. On the tablet, swipe
down from the top edge or tap the bell to see its own list.

Results such as `sent`, `queued`, `unsupported` and `failed` say whether it reached the tablet, not whether someone read
it. For all options, update the add-on, the tablet app and the integration. The
[notification guide](https://github.com/Shaffer-Softworks/remote-screens/wiki/Device-notifications) has examples.

**Without the integration**, fire an event:

```yaml
- event: remote_screens_alert
  event_data:
    title: Someone is at the door
    level: warning
    camera: camera.front_door
    timeout: 60
    buttons:
      - title: Open
        service: lock.open
        data: {entity_id: lock.front_door}
      - title: Ignore
```

A button fires `remote_screens_alert_action` with its `action`, or its title when it has none, so an automation can
answer. `remote_screens_open_page` (with `page`), `remote_screens_wake` and `remote_screens_close` work the same way.

### Tablet sensors

Each tablet is a device of its own in Home Assistant, under the screen it shows. You only get what its hardware has:

| Kind | Entities |
| ---- | -------- |
| **Sensors** | Illuminance, pressure, ambient temperature, humidity, orientation, last motion |
| **Binary sensors** | Online, charging, awake, moving, proximity |
| **Diagnostics** | Battery level, temperature and health, Wi-Fi network and signal, free storage, memory, Android and app version, kiosk mode, last report |
| **Diagnostics, off until you enable them** | Battery power, voltage and cycles, charger, BSSID, IP address, link speed, frequency, uptime, security patch |
| **CPU temperature and fan** | Only on tablets that let apps read them, such as the Raspberry Pi 4 player |
| **Location** | A `device_tracker`, only with **Share tablet location** on |
| **Buttons** | **Wake screen**, **Identify** (shows the tablet's name for a few seconds), **Reload screen**, **Restart app** |
| **Speaker** | A media player, for `tts.speak`, music and announcements |

**When something is stuck,** try **Reload screen** first: it sends the screen again from scratch, without restarting the
app. **Restart app** closes the app and opens it again.

**The speaker** needs to reach Home Assistant's internal URL (**Settings → System → Network**), because the tablet fetches
the audio itself. An announcement turns down music until it ends. Volume and mute are the tablet's media volume.

Buttons and the speaker are only on tablets that show a screen. **Restart app** and the speaker need a tablet app from
December 2026 or later, and older apps only report battery, charging and kiosk mode.

**Privacy.** Two settings of each screen control this, in the editor and in Home Assistant:

- **Report tablet sensors** is on by default.
- **Share tablet location** is off by default. The tablet asks for Android's location permission when you turn it on, or
  from its settings. A managed tablet also turns location services on, and asks once for Location accuracy, which finds
  it indoors. Without the permission, the Wi-Fi network name is hidden too. A new position is reported at most every 5
  minutes, after moving 50 m.

**How fast it updates.** Tablets report every minute, and at once when the light changes a lot, something comes near, the
tablet moves or its location changes. Home Assistant asks every 30 seconds. It refreshes right away when a tablet
connects, is paired, renamed or forgotten, wakes, changes page, kiosk or charging, moves, or something comes near. A tablet
that is gone for less than about 5 seconds, such as during an app update, is not shown as offline.

## Assist

Talk to Home Assistant through the tablet. Tick **Assist** in the screen's settings, then choose a **Wake word** (Okay
Nabu, Hey Jarvis, Hey Mycroft or Alexa) and a **Pipeline**.

The tablet listens for the wake word itself. Sound leaves the tablet only after the wake word, for that one command. Home
Assistant then turns it into text and speaks the reply. Tap the microphone in the top bar to mute it. The **Assist** panel
shows the conversation on a page of its own.

## Intercom

Call between tablets, the editor and a Home Assistant dashboard.

1. Add the **Intercom** panel to a page of each tablet, and allow the microphone when the tablet asks.
2. Open that page. A tablet is only in the list while it shows this page.
3. Choose a station and press **Call**. The other tablet answers by itself. **Mute** turns off your microphone, and **Hang
   up** ends the call.

**From the editor,** open **Tablets → Intercom**. **On a dashboard,** add a `custom:remote-screens-intercom` card. Both
need Home Assistant over HTTPS (or localhost) and permission to use the microphone. If you hear nothing, press **Enable
audio**.

Sound goes straight from one end to the other on your local network. Calls from outside your home, or through Nabu Casa,
do not work. The [intercom guide](https://github.com/Shaffer-Softworks/remote-screens/wiki/Intercom) has more.

## ESP32 panels

![Three ESP32 panels: tiles on a 3.5 inch and a 3.2 inch one, and a free-form page on a 7 inch one](https://raw.githubusercontent.com/Shaffer-Softworks/remote-screens/main/docs/screenshots/panels.png)

A small ESP32 touchscreen can show your screens too. It suits a desk, a bedside table or a spot by the door where a tablet
is too much. The add-on draws the pages and sends them to the panel as pictures, so a cheap board is enough. You design its
screen in the same editor.

This is a trial: it works, but on few boards so far, and with [less than on a tablet](#what-a-panel-can-show).

### Which board to buy

These boards have ready-made firmware:

| Board | Screen | How to recognise it | Tried on a real board |
| ----- | ------ | ------------------- | --------------------- |
| [Sunton ESP32-3248S035C](https://esp3d.io/ESP3D-TFT/Version_1.X/hardware/esp32/sunton-35-3248) | 3.5 inch, 320 × 480 | The number ends with a C. The R model does not work | Yes |
| [QDtech E32R32P](https://www.lcdwiki.com/3.2inch_ESP32-32E_Display) | 3.2 inch, 240 × 320 | The back says "3.2 LCD Display ESP32-32E 240x320". The Sunton ESP32-2432S032 and the E32N32P, which has no touch, do not work | Yes |
| [Waveshare ESP32-S3-Touch-LCD-7](https://www.waveshare.com/wiki/ESP32-S3-Touch-LCD-7) | 7 inch, 800 × 480 | Not the 7B, which has 1024 × 600. Its backlight goes on and off but does not dim | Yes |
| [Waveshare ESP32-P4-WIFI6-Touch-LCD-4B](https://www.waveshare.com/wiki/ESP32-P4-WIFI6-Touch-LCD-4B) | 4 inch, 720 × 720 | Only with a chip older than revision 3 | Not yet |

Check the exact number before you buy. Boards that look the same can have other parts inside, and then the screen stays dark
or shows wrong colours.

You also need a USB cable that carries data, and a computer with Chrome or Edge for the first install.

For another board, somebody has to describe it first. That takes some knowledge of ESPHome: see
[how to add a board](https://github.com/Shaffer-Softworks/remote-screens/tree/main/firmware/esphome-mirror/boards#add-a-board).

### Put the firmware on a new panel

1. Open the [install page](https://shaffer-softworks.github.io/remote-screens/) in Chrome or Edge on a computer.
2. Connect the panel by USB and choose your exact board. The Waveshare 7 inch has two USB sockets: use the one marked
   **UART**.
3. Press **Connect and install** and choose the panel's serial port. This replaces whatever is on the board.
4. Type your Wi-Fi name and password when the page asks. They go straight to the panel over the cable.

The panel now shows **Add this panel in the editor** and its address.

**Did the page not ask for Wi-Fi?** The panel opens a network of its own instead. Its screen shows the name, which starts
with **PANEL**, and a password. Join that network with your phone and choose your own Wi-Fi.

If you use ESPHome, you can add the panel [to your own configuration](https://github.com/Shaffer-Softworks/remote-screens/tree/main/firmware/esphome-mirror#with-your-own-esphome-configuration) instead.

### Add the panel

1. Make a screen for it in the editor, if you have none yet.
2. Press **ESP32 panels** beside **Enroll a tablet**.
3. Under **Add a panel**, choose the panel whose address is on its screen. Then choose the screen to show and press **Add**.
4. The panel shows six digits. Type them in the editor and press **Pair**.
5. The panel asks whether that was you. Tap it.

![The panel shows its address, then a code, then asks for a tap](https://raw.githubusercontent.com/Shaffer-Softworks/remote-screens/main/docs/screenshots/panel-pairing.png)

The panel then appears under **Tablets**, where you change its screen, rename or unpair it.

**Is your panel not listed?** Press **Look again**, or type the address that the panel shows. The add-on only finds panels on
the same network as Home Assistant, and only with the ready-made firmware. With your own ESPHome configuration, type the
address. The list can also show a panel that is paired with another add-on, and choosing it does not take it over.

You can pair one panel at a time, and a code works for two minutes. After a wrong code, the panel makes you wait before the
next one: five seconds at first, and longer each time.

![The ESP32 panels window in the editor](https://raw.githubusercontent.com/Shaffer-Softworks/remote-screens/main/docs/screenshots/esp32-panels.png)

### Design for a small screen

- **Give the panel a screen of its own.** A page made for a tablet does not fit on 3.5 inches.
- **Use few, large tiles.** On the two small boards, two columns and two or three rows are comfortable. On a page of tiles
  a panel draws only the first six.
- **Use more pages instead of fuller ones.** The bottom bar and page buttons work as on a tablet, and so does a
  **Go to page** tile, which opens the page you choose for it.
- **Let a tile open its card.** Choose **Open its card** under **Tap**, and the page needs only one tile for a light with
  brightness, colours and effects.
- **On the 7 inch panel, try a free-form page** with a clock, the weather and a few sliders.

On a screen that only panels show, the editor hides what a panel cannot do. It is all back when a tablet shows the screen
too. On a shared screen, a tile that the panel leaves out says so in its settings.

### What a panel can show

| | Works | Is left out |
| --- | --- | --- |
| **Tiles** | Lights, switches, fans, covers, locks, scenes, scripts, buttons, sensors, numbers, navigation and the clock | Full-page panels, media players, thermostats, cameras, weather, maps, tiles with a graph, and other kinds |
| **Free-form pages** | Text, icons, buttons, switches, sliders, clock, weather, forecast, graphs, calendar events, to-do lists, timers, keypads, tabs and more | Photos, camera pictures and the analog clock. They leave an empty space |
| **Cards** | Those of most devices: lights, fans, covers, locks, thermostats, media players, alarms, weather, the history of a sensor and more | Cards of cameras, of people and places on the map, and of energy. A tap does nothing there |
| **Look** | Your themes, and light and dark | Background photos, gliding text and animations |
| **Touch** | Taps, and swiping a row or column that is set to scroll | Long presses |
| **Screen** | Brightness, standby, and night times with their own brightness | Screensaver, Settings page, kiosk lock |
| **Notifications** | Banners, and alerts with up to three buttons | Camera pictures, and the list of past notifications |
| **Other** | | Assist, intercom and sound |

### Use it

- **Turn the page.** If the panel hangs on its side or upside down, press **Rotate** beside it in the list of tablets, or
  in its screen's settings. The page is laid out for the new shape, and the panel stays paired. Its own messages, such as
  the pairing code, do not turn.
- **Scroll.** Swipe a free-form row or column that is set to scroll. It moves by about what is in sight for each swipe, and
  a thin bar shows where you are. A button in it works when you let go.
- **See the Wi-Fi signal.** Tick **Wi-Fi signal** under **Top bar** in the settings of its screen. The panel then shows it
  from 0 (weak) to 4 (strong), as a tablet does. It needs the newest panel firmware: a panel with an older one shows no
  icon, and the editor says which panels those are. Without a top bar there is no place for it. On a 240 pixel wide panel
  with the temperature and people at home there too, choose a height of 36 dp or less for the bar, or the signal is cut off.
- **Open a card.** Tap a tile that opens one. The card fills the panel. Swipe up for the rest of it, and tap the arrow at
  the top left to go back. The card of a media player shows the album art of what is playing. The card also closes when the panel goes to standby.
- **Close a notification.** Tap a banner to close it. Close an alert with a button or the cross, or, when it has no
  buttons, with a tap anywhere. Both also close by themselves when their time is up, and the page comes back. In standby,
  the first touch only wakes the panel.
- **Change the brightness and standby.** A panel has no Settings page. Brightness, standby, theme and night times are those
  of its screen.
- **Dim it at night.** In the settings of its screen, tick **Night mode**, set the hours and choose the **Night
  brightness**. The panel dims when night begins and returns to its normal brightness when it ends. A tap works as by day
  and does not make it brighter. After the standby time it goes to its standby brightness, at night too. The backlight of
  the Waveshare 7 inch cannot dim, so that panel stays at full brightness until standby.

### Calibrate the touch

Do this if the panel does something else than what you tap. The QDtech board may need it, because its screen feels pressure
and every one is a little different. The other boards rarely do.

1. Press **ESP32 panels** beside **Enroll a tablet**.
2. Press **Calibrate touch** beside the panel. It has to be connected.
3. The panel shows a cross. Tap it right in the middle, with a fingernail or a blunt pen.
4. Do the same for each next cross. There are six.
5. The panel says **Touch is calibrated**, and your page comes back.

The correction stays after a restart, and when you turn the page. Unpairing or removing the panel forgets it.

**Did it not work?** The touch only changes when all six taps are right, so you can try again. To stop halfway, press **Stop**
in the editor, or leave the panel alone for a minute. To go back to how the panel came, press **Reset touch**.

### In Home Assistant

The panel's firmware is made with ESPHome, so Home Assistant finds it by itself under **Settings → Devices & services**.
Add it there. It then has:

- **Firmware**: shows when there is an update, and installs it over Wi-Fi. The panel looks for one every hour.
- **Backlight**: the light behind the screen.
- **LED**: the small coloured light on the Sunton and QDtech boards. It is off until you use it.

The panel works without this step, but then you get no updates over Wi-Fi.

### Update, move or reset a panel

- **Update the firmware.** Use **Firmware** in Home Assistant, or connect the panel to the
  [install page](https://shaffer-softworks.github.io/remote-screens/) again. Leave **Erase device** off there, so that it
  keeps the Wi-Fi details and stays paired.
- **Change the Wi-Fi.** Connect the panel to the install page and choose **Change Wi-Fi**. Or wait: after five minutes
  without Wi-Fi, it opens its own network again.
- **Pair it again.** Hold the screen for ten seconds, let go, and tap it. The panel forgets its key and shows its address.

### When something is wrong

| What you see | What to do |
| ------------ | ---------- |
| The screen stays dark or has wrong colours after the install | The board is probably another one than you chose. Compare its number with the table above |
| The install page cannot use USB | Open it in Chrome or Edge on a computer, not on a phone |
| The computer does not see the panel | Try another USB cable. Many only charge |
| **Connect this panel to Wi-Fi** on the panel | Join the network it names with your phone, and choose your own |
| **Nothing answers at this address** in the editor | Check that the panel is on, that the address is the one on its screen, and that Home Assistant can reach that network |
| **No connection** on the panel | It cannot reach Wi-Fi or the add-on. It keeps trying, and the page comes back by itself |
| **This panel is paired with another server** | Hold the screen for ten seconds, let go, and tap it. Then pair it again |
| **This panel needs an update** | Install the current firmware, then pair it |
| **This panel's firmware is newer than this add-on** | Update the add-on |
| An empty space where something should be | A panel cannot draw that part. See [what a panel can show](#what-a-panel-can-show) |
| A tap does something else than what you tap | [Calibrate the touch](#calibrate-the-touch) |
| It does not scroll, or you cannot reach the end of a card | Update the firmware. Firmware from before December 2026 cannot scroll |

### Security

- Each panel gets its own key when you pair it, and everything between it and the add-on is encrypted. **Unpair** or
  **Remove** deletes the key.
- The panel has no password or token for Home Assistant.
- Add the panel in Home Assistant, even if you do not need its light. Until you do, anybody on your network can dim it or
  start an update from the install page's address. They cannot see or change the page.
- Somebody who has the board and a USB cable can read the pairing key from it. Unpair a panel before you give it away, and
  use **Erase device** on the install page to remove your Wi-Fi details.

## Languages

The screens follow Home Assistant's language, or the one set in the editor. Words for states, such as "Open" and "Armed
away", come from Home Assistant, so they match its dashboards in every language. The add-on's own texts are in English,
Dutch, German, French, Spanish, Italian, Polish and Portuguese, and in English for any other language.

## Updating the tablets

When the add-on has a newer app, the tablet offers to install it. Android asks once for permission to install apps from
Remote Screens, and then to confirm each update. To check yourself, long press the top bar and choose **Check for
updates**. A tablet only accepts an app signed with the same key as the one it has.

**Coming from the old app?** Its ID changed from `dev.remotescreens.player` to
`tech.shaffersoftworks.remotescreens.player`, so it cannot update to this one. Uninstall it, install the new app and pair
the tablet again. A tablet enrolled as a kiosk has to be factory reset and enrolled again.

## Managing a tablet with ADB

**Tablets → ADB** in the editor controls a tablet over the network, without a computer. The add-on must be able to reach
the tablet on your local network.

| Button | What it does |
| ------ | ------------ |
| **Install player APK** | Installs the same app as **Download app**. A failed install leaves the current app in place |
| **Restart player** | Stops and starts Remote Screens |
| **Make device owner** | [Enrolls the tablet as a kiosk](#enroll-with-adb) |
| **Screenshot** | Downloads a picture of the screen |
| **Download logs** | Downloads the latest 500 lines of the log, which include messages from other apps |
| **Disconnect** | Closes the connection |

There are three ways to connect.

### Wi-Fi, on Android 11 or newer

1. On the tablet, turn on Developer options and **Wireless debugging**.
2. Choose **Pair device with pairing code**.
3. In the editor, enter that address (`host:port`) and the six-digit code, then press **Pair ADB**.
4. Enter the other address, from the main Wireless debugging screen, and press **Connect**. The two ports are different.
5. Press **Refresh** to see the tablet.

The second port can change when the tablet or wireless debugging restarts. Connect again with the new address.

### USB cable, on any Android version

1. On the tablet, turn on Developer options and **USB debugging**, and connect it to Wi-Fi or Ethernet.
2. Plug it into the machine that runs Home Assistant and choose **Allow** on the tablet.
3. In the editor, press **Refresh**, then **Switch to network**. When it says so, unplug the cable.

Unless the tablet is rooted, this lasts until it restarts. A virtual machine sees the tablet only when its USB port is
passed through.

### Rooted tablets

1. Long press the top bar for **Screen settings**, turn on **Network debugging (root)**, and allow root if it asks. A
   locked kiosk has to be unlocked first.
2. In the editor, **Connect** with the address it shows, and choose **Allow** on the tablet.

This opens port 5555 on your network, turns on USB debugging, and stays on after a restart unless that Android version
resets it. Turning it off closes the port and leaves USB debugging on.

### Good to know

- **ADB device for** remembers which connection belongs to which paired tablet. It is only a label: each button works on
  the serial shown beside it.
- To take away the add-on's access, use **Forget** in the tablet's list of paired computers.
- The add-on cannot skip the tablet's own approval, has no free command line, and stops each command after two minutes.
  These actions are only in the editor, not on the ports for tablets and the integration.

## Troubleshooting

| Problem | Try this |
| ------- | -------- |
| The app does not find the add-on | Tap **Enter address** and type your Home Assistant host with port 8100. Check firewalls between VLANs |
| Every entity is under **No area** | Refresh the editor. The areas could not be read when it opened |
| A page drew wrong | **Reload screen** on the tablet's device in Home Assistant |
| The tablet shows an old screen and "Lost the connection" | It cannot reach the add-on. Check that the add-on runs and the tablet has Wi-Fi |
| The screen does not wake on a touch | It is fully off. Use the power button or [another way to wake it](#waking-from-standby) |
| A large tablet wakes in portrait | See [Orientation](#orientation) |
| The microphone does not work in the browser | Open Home Assistant over HTTPS |

The tablets' warnings and errors are in the add-on's log, so look there first: **Settings → Apps → Remote Screens → Log**
(**Add-ons** on older Home Assistant versions).

## Network

| Port | What |
| ---- | ---- |
| 8100 | Tablets connect here, and the integration |
| 8766 | Intercom calls between tablets. The standalone signaling add-on keeps 8765 |
| (free port) | The editor, only through Home Assistant. The Supervisor picks a free port |

The add-on uses the host network, so that tablets can find it with mDNS (`_remotescreens._tcp`).

## Data

Everything is in the add-on's data folder and in Home Assistant's backups. **Keep your backups private:** they hold keys.

| File | What |
| ---- | ---- |
| `/data/layouts.json` | Your screens and paired tablets. A tablet's token is only stored as a hash |
| `/data/esp32_panels.json` | The keys and tokens of ESP32 panels. Only the add-on can read it |
| `/data/server_id` | The name of this add-on for its tablets |

To remove a tablet, use **Unpair** in the editor.

A tablet only unpairs when the add-on that paired it says so. If it meets another Remote Screens server, such as a test
add-on, that one shows a pairing code of its own and leaves the pairing alone. **Enter address** goes back. A tablet that
was paired before this was added learns the name the next time it connects.

## Options

| Option | What |
| ------ | ---- |
| `map_tiles` | Where map tiles come from, as a URL with `{z}`, `{x}` and `{y}`. Empty is OpenStreetMap, which asks for light use. With many tablets, or for another map style, use a tile provider you have a key for. The add-on keeps a copy of the tiles for map tiles on the grid; map cards fetch them on the tablet |

## Sentry crash reporting

**This is optional, and off until you set it up.** [Sentry](https://sentry.io) is a service that collects crash reports.

Open **Settings** (the gear beside the Screens and Themes tabs), then **Sentry crash reporting**. Enter your
Sentry Android project's public DSN (Project Settings → Client Keys), choose an environment, enable reporting,
then save. This applies
to all paired tablets running a player build with Sentry support; older players ignore the setting.
The public DSN is not an auth token. Upload credentials belong only in **Readable crash reports** below.

### Check that it works

To check delivery, choose a connected tablet under **Verify a tablet**, then **Send test event**.
This explicitly sends one nonfatal connectivity event with app/device metadata to that tablet's
saved DSN. **Accepted** means Sentry's ingestion endpoint acknowledged the event; use the returned
event ID to find it in Sentry after indexing. A timeout does not prove failure: the report may be
queued. Offline, disabled, unsupported, dropped, and failed results are shown separately.
Both the server and tablet need a version that supports the test action.

Connected tablets apply changes immediately. Offline tablets receive them on reconnect. The player
caches the configuration, so reporting starts again after an app restart even without the add-on.
Disabling closes Sentry when the tablet receives the update; unpairing also disables it.

### What is reported

Reporting covers uncaught JVM exceptions, native crashes, and optional ANRs, including release builds.
Sentry queues reports while offline. Reports may contain exception messages, stack traces, app version,
and device/OS details. Default PII collection, breadcrumbs, screenshots, view hierarchy attachments,
session replay, session tracking, and performance tracing are disabled. A full device freeze, abrupt
power loss, or an early crash before SDK initialization may not produce a report.

### Why the app stopped

On Android 11 and newer, the player also reports why its previous run ended when it starts again.
Low-memory kills, ANRs, JVM crashes, and native crashes become Sentry warning events tagged
`diagnostic:previous-process-exit`, with the exit time, reason, and memory use. The event's app
version is the build that reported it, which may be newer than the one that exited, and the first
start after updating can include older exits Android still remembers. Later starts skip exits
already reported.
The same diagnostics go to Logcat under the tag `ProcessExitDiagnostics` and to the add-on log,
even when Sentry is disabled. Only exits Android recorded are covered, and only after the app
restarts; a freeze while the app keeps running is not detected.

### Tablet errors in the add-on log

Player warnings and errors also appear in **Settings → Apps → Remote Screens → Log** in Home
Assistant (called Add-ons on older HA versions), prefixed with the tablet ID and original timestamp.
This works in release builds and without Sentry, once the tablet is paired, and needs a player and
add-on that both support it. While the add-on is unreachable, the tablet keeps up to 1,000 entries,
including across restarts, and sends them when it reconnects; when that fills, the oldest are dropped,
except process-exit diagnostics, which are kept.
An entry can occasionally appear twice after the add-on restarts, and the last few can be lost if the
app is killed abruptly. A crash is saved before the app closes and sent after it restarts. Messages and
stack traces are cut at 4,000 characters and shown on one line.

Stack traces in the log show class names, methods and line numbers from the source code, without
Sentry. The add-on reads them from the mapping it keeps for each player version it has bundled (see
below). The first trace from a version can take a few seconds to appear. Traces from a version the
add-on never bundled stay as R8 wrote them.

### Readable crash reports

Release builds use R8. Under **Readable crash reports**, enter your Sentry Cloud organization slug
and a Sentry organization upload token with the `org:ci` scope for the project in your saved DSN. Choose **Save and
upload mappings**. The server stores the token separately from layouts in a file readable only by
its owner; it never returns the token to the editor, sends it to tablets, or includes it in exports.
Add-on backups include this credential file, so protect your backups. **Remove saved token** stops
future uploads without disabling tablet reporting or deleting files already uploaded to Sentry.

The matching R8 mapping is bundled with each new release APK. Sentry's build plugin embeds its
mapping identifier in that APK. The add-on verifies the APK checksum, retains the mapping in its
persistent data, and uploads it when reporting is enabled or a new bundled APK appears (within
30 seconds). Status lists retained builds; **Retry upload** retries failures. Already uploaded
mappings are remembered per organization and project. Save settings before retrying after a DSN
change. Uploads currently support Sentry Cloud only; self-hosted DSNs still receive crash events.

This applies to APKs built with mapping support. Earlier APKs need an update; rebuilding an old
version does not recover its exact mapping. New events include the mapping identifier required for
deobfuscation. Native-symbol uploads are not included. For local manual retracing, keep the exact
build's `player/build/outputs/mapping/release/mapping.txt`.
This integration reports the Android player, not the add-on server or browser editor.
