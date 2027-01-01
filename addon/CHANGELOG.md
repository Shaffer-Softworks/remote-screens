# Changelog

## 0.11.79

### What's Changed
* chore(release): sync 0.11.78 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/330
* Fix red triangle on tablets and keep fixed-size rows and columns from… by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/331
* Add a chosen ink for the current page icon and name on the bottom bar by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/332
* Keep a hidden bottom bar hidden after an add-on restart by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/333


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.11.78...v0.11.79

## 0.11.78

### Highlights
* **Dim ESP32 panels at night.** A panel now follows **Night mode** in the settings of its screen: it dims to the **Night brightness** when night begins, and returns to its normal brightness when it ends. The backlight of the Waveshare 7 inch cannot dim, so that panel stays at full brightness until standby.
* **Calibrate the touch.** If a panel does something else than what you tap, open **ESP32 panels** and press **Calibrate touch**, then tap the six crosses on the panel. The correction stays after a restart. **Reset touch** goes back to how the panel came. The QDtech board is the most likely to need it.
* **Album art on ESP32 panels.** The card of a media player shows the art of what is playing.
* **Clean rooms from an ESP32 panel.** The card of a vacuum that has rooms now opens the **Rooms** list, so you can choose which ones to clean.
* **Wi-Fi signal on ESP32 panels.** Tick **Wi-Fi signal** under **Top bar** in the settings of the screen.

### Other changes
* Text on panels is easier to read: bold text is drawn bold, long text ends in "…", and faint text has more contrast. Navigation buttons fit longer page names.
* On a panel that you turned with **Rotate**, the pairing code, messages and clock that the panel draws itself now turn too.
* Panels look for new firmware every hour instead of every six hours.

### Fixes
* On tablets, the pictures in the list of the **Cameras** page no longer stay as they were when the tablet connected. They refresh every 10 seconds while the page is open.

### Updating
* Update the add-on first. Night dimming, touch calibration, album art, the rooms list and clearer text work with the firmware your panels already have.
* The Wi-Fi signal, the turned messages and the hourly check also need the new panel firmware. Install it with **Firmware** on the panel's device page in Home Assistant, or from the [install page](https://shaffer-softworks.github.io/remote-screens/).

### What's Changed
* chore(release): sync 0.10.78 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/319
* Write the 0.10.77 and 0.10.78 changelog notes by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/320
* Check the ESP32 panel for firmware updates every hour by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/321
* Dim ESP32 panels at night by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/323
* Bump minimatch from 11.0.10 to 11.0.31 in /editor by @dependabot[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/322
* Add touch calibration for ESP32 panels by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/324
* Turn ESP32 panel notices, add bold text and fit panel layout by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/325
* Show the vacuum rooms list on ESP32 panels by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/327
* Show album art on ESP32 panel media cards by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/326
* Refresh camera list stills only while the cameras page is shown by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/328
* Show the Wi-Fi signal in the top bar of ESP32 panels by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/329


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.10.78...v0.11.78

## 0.10.78

### Fixes
* **ESP32 panels no longer reconnect over and over on a large screen.** All pages of a screen go to a panel in one message. A message over 256 KB was refused, so the panel connected and dropped every couple of seconds. This could start after the update to 0.10.77. The limit is now 4 MB.
* **The log says why.** If a screen is ever over the new limit, the add-on log says so and suggests a smaller screen for that panel.

### Updating
* Update the add-on to get this fix. The panel firmware has no changes of its own in this version, so your panels do not need the new firmware for it.

### What's Changed
* chore(release): sync 0.10.77 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/317
* Raise the mirror server message limit to 4 MB and log why a connectio… by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/318


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.10.77...v0.10.78

## 0.10.77

### Highlights
* **Notifications on ESP32 panels.** Panels now show banners, and alerts with up to three buttons. Choose panels as well as tablets in **Send a notification**. If a panel is offline, its notifications wait and are delivered when it is back, unless they expire first. The notification log now shows whether the panel really got them.
* **Cards on ESP32 panels.** A tile can open the card of its device, such as a light with brightness, colours and effects. Choose **Open its card** under **Tap**. The card fills the panel; swipe up for the rest and tap the arrow at the top left to go back. **Go to page** tiles work on panels too.
* **Find panels automatically.** The **ESP32 panels** window lists the panels on your network, so you no longer have to type an address. Press **Look again** to search once more. It finds only panels with the ready-made firmware on the same network as Home Assistant. For others, type the address as before.
* **Live values in the editor.** The canvas shows current readings from Home Assistant, and follows your rules for when to show something and which colour or text to use. A component that its rules hide is left out until you select it.
* **Smaller bars.** The top bar and the navigation bar can now be as low as 24 dp. On a very low bottom bar, each icon sits beside its name.

### Other changes
* The **QDtech E32R32P** (3.2 inch) and **Waveshare ESP32-S3-Touch-LCD-7** (7 inch) are now marked as tested on a real board. The Waveshare ESP32-P4-WIFI6-Touch-LCD-4B (4 inch) is still untested.
* The user guide is rewritten for new readers, with getting-started steps, a troubleshooting table and new pictures.

### What panels cannot do yet
* ESP32 panels are still a trial.
* Notifications on a panel have no camera pictures, and there is no list of past ones.
* Cards of cameras, of people and places on the map, and of energy do not open on a panel.
* Some tiles are left out, such as media players, thermostats and cameras. The user guide lists what a panel can show.

### What's Changed
* chore(release): sync 0.9.77 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/306
* Show live Home Assistant readings and rule results on the editor canvas by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/307
* Mark QDtech E32R32P and Waveshare ESP32-S3 7 inch boards as tested by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/308
* Rewrite the user guide and docs for new readers, and redo the screens… by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/309
* Docs/polish guides and screenshots by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/310
* Docs/polish guides and screenshots by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/311
* Show banners and alerts on ESP32 panels by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/313
* Find ESP32 panels on the network over mDNS by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/314
* Add the screenshot tools and picture that the docs refer to by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/312
* Show entity cards on ESP32 panels by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/315
* Allow 24 dp top and nav bars, with icon-beside-name buttons on short … by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/316


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.9.77...v0.10.77

## 0.9.77

### Highlights
* **Small ESP32 touchscreens can show a screen (trial).** The add-on draws the page and sends it to the panel as pictures, and the panel sends your taps back. Press **ESP32 panels** beside **Enroll a tablet** to add one: type the address on its screen, type the six digits it shows, then tap the panel. Everything between the add-on and the panel is encrypted.
* **Set up a panel from the browser.** Open the [install page](https://shaffer-softworks.github.io/remote-screens/) in Chrome or Edge on a computer, connect the panel by USB, choose your exact board and enter your Wi-Fi. If you use ESPHome, you can [add the panel to your own configuration](https://github.com/Shaffer-Softworks/remote-screens/tree/main/firmware/esphome-mirror#with-your-own-esphome-configuration) instead.
* **Scroll and turn pages on panels.** Swipe to move a free-form row or column that is set to scroll. **Rotate** in the list of tablets turns the page for a panel that hangs on its side or upside down.

### Supported boards
* **Sunton ESP32-3248S035C**, 3.5 inch: tested. Its LED is off, and is a light of its own in Home Assistant.
* **QDtech E32R32P**, 3.2 inch, with "ESP32-32E" on its back: runs on one real board, but not fully tested.
* **Waveshare ESP32-S3-Touch-LCD-7**, 7 inch, and **Waveshare ESP32-P4-WIFI6-Touch-LCD-4B**, 4 inch: this firmware has not run on a real board yet.

### What panels cannot do yet
* Panels do not show notifications. An alert that wakes the screen only lights it up, and the notification log still says it was sent.
* A tile that opens a pop-up does nothing when you tap it.
* A swipe moves a row or column in one jump, and does not follow your finger. One that is too long and not set to scroll is cut off.
* Some tiles and settings are left out. On a screen that only panels show, the editor hides what they cannot do.
* The panel's own messages, such as its pairing code, do not turn with the page.
* A panel needs a touchscreen to be paired.

### Security note
* The keys of your panels are in the add-on's data, so they are in its backups too. Somebody who has the panel in hand can read its key over USB.

### What's Changed
* chore(release): sync 0.8.77 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/302
* Bump postcss-selector-parser from 7.1.6 to 7.2.1 in /editor by @dependabot[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/299
* Show screens on small ESP32 panels by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/303
* Install Remote Screens on an ESP32 panel from the browser by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/304
* Add scrolling, borders, rotation and a new pairing screen to ESP32 panels by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/305


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.8.77...v0.9.77

## 0.8.77

### Highlights
* **Slate themes.** Four new themes draw tiles, pop-ups and the Music page as rounded panels with a thin edge: **Slate** (near-black with teal), **Slate amber** (warm brown), **Slate indigo** (deep blue) and **Slate light** (white on cool grey). A theme you duplicate from one keeps the panel look. Screens stay on their current theme until you choose another.
* **Navigation bar on the left.** Set **Position** to **Left** under **Navigation bar** in a screen's settings. Each page is an icon over its name, with Settings at the bottom, and the page gets the height back. If the pages don't fit, the list scrolls. Devices under 600 dp wide keep the bar at the bottom.
* **Starter pages.** **Add a starter page** adds a ready-made free-form Home, Room or Climate page. It has two columns, or one that scrolls on devices under 600 dp wide. Nothing is linked yet; captions on the page say what to link.
* **Tablets and Tools pages in the Stage design.** **Tablets** has a card per paired tablet with a picture of its screen, its state, and buttons to identify, notify, rename or unpair it. Choose the screen it shows there, or drag the card onto a screen in the strip. **Tools** holds Intercom, Send a notification, ADB, Boot animation and Player app. The settings panel now covers only the open screen.

### Other changes
* On free-form pages, the content of **Tabs** now sits below the tab strip on the tablet, as it does in the editor. It used to cover the strip. Check pages where you added space to work around this.
* In the Stage design, the strip names the tablet that shows each screen, and the toolbar names or counts the tablets that show the open one.
* The upgrade note for 0.6.77 and the README have corrected steps for moving to the new integration repository.

### What's Changed
* chore(release): sync 0.7.77 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/297
* Rewrite the integration move steps as a numbered order by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/298
* Give the Stage design Tablets and Tools pages of their own by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/300
* Add Slate themes, a left navigation bar and starter pages by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/301


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.7.77...v0.8.77

## 0.7.77

### Highlights
* **Stage, a second design for the web editor.** The open screen sits large in the middle, every screen is in a strip along the bottom, and settings and tablets share one panel on the right. Choose **Try the Stage design** on the home page or in the editor toolbar, and **Current design** in Stage's top bar to go back. The current design stays the default. The choice is kept per browser, and switching keeps the open screen with its unsaved edits.
  * On free-form pages, drag the grips on a selected component to resize it, or use **Show it as** to turn an entity's component into a tile, button, switch, slider or gauge.
  * On grid pages, click an empty cell to choose where the next tile goes.
  * Drag a tablet from the **Tablets** tab onto a screen in the strip to show that screen on it.
* **CPU temperature and fan state in Home Assistant.** Tablets that let apps read these values, such as the Raspberry Pi 4 player, now report them. Most Android tablets block access and report neither.

### Other changes
* One **Notifications** switch in a screen's top bar settings now covers both the bell and the pull tab, with or without the top bar. It replaces **Show the notification tab**. Swiping down from the top edge still opens the notifications.

### Upgrade note
* On screens that show the top bar with **Notifications** off, the pull tab no longer appears in place of the bell. Turn **Notifications** on to get the bell back. Screens that had **Show the notification tab** off now have **Notifications** off, which also hides the bell if they show the top bar.
* The CPU temperature and fan sensors need this version's player app on the tablet and a [Remote Screens integration](https://github.com/Shaffer-Softworks/remote-screens-ha/releases) release newer than 0.2.54.

### What's Changed
* chore(release): sync 0.6.77 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/293
* Fold the hidden-bar tab switch into the one Notifications switch by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/294
* Add CPU temperature and fan telemetry for the Raspberry Pi player by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/295
* Add the Stage design beside the current web UI by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/296


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.6.77...v0.7.77

## 0.6.77

### Upgrade note
**The Home Assistant integration has moved** to [remote-screens-ha](https://github.com/Shaffer-Softworks/remote-screens-ha), with its own versions and releases. If you installed it from this repository, switch in this order:

1. Back up Home Assistant.
2. Delete Remote Screens under **Settings → Devices & services**. Leave the add-on installed and running. Home Assistant won't uninstall the old repository while the integration is set up.
3. In HACS, uninstall the old Remote Screens integration.
4. Add `https://github.com/Shaffer-Softworks/remote-screens-ha` as a custom repository of type *Integration* and download it.
5. Restart Home Assistant.
6. Under **Settings → Devices & services**, set up Remote Screens again. It should be listed as discovered.

Do this in one go: Remote Screens entities and actions don't work between steps 2 and 6. Your screens stay in the add-on. Home Assistant keeps deleted entities for 30 days and restores their IDs, names and areas when you set the integration up again.

### Highlights
* **Connect tablets over USB.** Plug a tablet with USB debugging on into the Home Assistant machine and it appears in the editor under **Tablets → ADB**. **Switch to network** moves it to Wi-Fi or Ethernet so you can unplug the cable. Unless the tablet is rooted, this lasts until it restarts.
* **Network debugging on rooted tablets.** A new **Network debugging (root)** switch in the player's screen settings turns on ADB without a cable or pairing code, and stays on after a restart. It opens port 5555 on your network; the tablet still asks before trusting the add-on. The switch is hidden while the kiosk is locked.
* **Device owner setup from the editor.** **Make device owner** lets Kiosk lock fully lock a tablet, without running a script on a computer. The tablet must have no accounts. The app keeps its pairing. If Android refuses because of a stuck admin, **Reinstall as device owner** removes the app first, so you have to pair the tablet again.
* **Boot animation builder.** Make a `bootanimation.zip` from a logo, pictures, a video or an existing zip, with a preview, sized and turned for the tablet. It builds the file for download; it does not install it on a tablet.

### Other changes
* Screens without a top bar can hide the notification tab: turn off **Show the notification tab** in the screen's settings. Swiping down from the top edge still opens the notifications.

### What's Changed
* chore(release): sync 0.5.77 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/288
* Merge HACS 0.2.53 manifest bump by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/289
* Add a setting to hide the notification tab on screens without a top bar by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/290
* Move the Home Assistant integration to its own repository by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/291
* Add USB and root network ADB, device owner setup and a boot animation… by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/292


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.5.77...v0.6.77

## 0.5.77

### What's Changed
* chore(release): sync 0.5.76 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/280
* Stop a new document's StateLayout from animating in from page 0, and … by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/281
* Share a scrolling column's height between filling children, and size … by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/282
* Bump vite from 8.3.3 to 8.4.4 in /editor by @dependabot[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/283
* Add colour and text rules to free-form components, and a height for s… by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/284
* Allow screens with no navigation by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/285
* Add Wake screen button per tablet and bump dependencies by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/286
* Publish add-on releases as prereleases and stop attaching the integra… by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/287


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.5.76...v0.5.77

## 0.5.76

### Highlights
* **Text fields on the tablet.** `input_text` and `text` cards get a field you can tap and type into. Press Done and the value goes to Home Assistant (`set_value`); closing the keyboard any other way sends nothing. Password-mode entities show dots. The to-do card gets an **Add item** field (`todo.add_item`). A new `$text` catalogue placeholder always sends typed text as a string.
* **Photo shapes.** Free-form images, avatars and person tiles take a `shape` option: circle, rounded, squircle or hexagon. The editor has a Shape select in the attributes panel and the tile drawer, previewed on the canvas.
* **Keyboard in dialogs on locked tablets.** On Android 8 tablets in standby (for example the Rockchip PX30 keypads), the keyboard never appeared in the address, kiosk PIN and calendar new-event dialogs. It now opens, and the address field takes focus as soon as its dialog appears.
* **Tablets keep their pairing when another add-on shows them a code.** The add-on now has a stable id sent in every Welcome. A tablet drops its token only for a pairing code from the add-on that paired it. A code from another server (such as a test add-on found over mDNS) leaves it paired, and the pairing screen says so and offers **Enter address**.

### Other changes
* Wi-Fi telemetry keeps reporting while the tablet sleeps. Android 10+ hides the SSID and BSSID when the app is off screen, so the last values seen are reported until the connection drops.
* Tablet stack traces in the add-on log are retraced to source names using the mapping archived for each bundled player build. A crash is queued on the crashing thread, so its trace reaches the add-on after the restart.

### Upgrade note
Text fields and the squircle and hexagon shapes need this add-on and its bundled player APK together. Tablets on an older APK keep read-only text, and squircle and hexagon fall back to rounded corners.

### What's Changed
* chore(release): sync 0.5.75 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/275
* Fix Wi-Fi telemetry reporting while tablet sleeps by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/276
* feat: retrace tablet stack traces in the add-on log by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/277
* Tablets unpair only when their own add-on says so by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/278
* feat: text fields, photo shapes, and keyboard in dialogs on locked tablets by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/279

**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.5.75...v0.5.76

## 0.5.75

### What's Changed
* chore(release): sync 0.5.74 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/272
* Update CHANGELOG for version 0.5.74 by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/273
* Add notification bell to top bar with offline queue tracking by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/274


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.5.74...v0.5.75

## 0.5.74

### Highlights
* **Notification center.** The add-on now keeps a notification log with each tablet's delivery status and timeline. Tablets get a pull tab on the top right (unread count, red dot while an alert waits) and a pull-down shade listing alerts that need someone, today's notifications and earlier ones. The editor has a new Notifications tab with filters, per-tablet columns, a detail panel, and actions to send again, clear or copy as a service call. Retention (1 to 90 days), announcement logging and which tablets show the shade are set in Settings.
* **Home Assistant templates in free-form text.** Free-form text can take a template that Home Assistant renders, and it updates live without a rebuild. The editor shows it on the canvas in angle brackets.
* **Restart app button.** Tablets that support it get a Restart app button in Home Assistant while they are online.
* **Editor canvas.** A "Preview as" option (live, all on, all off, all unavailable) and a zoom select (fit, 50% to 200%) for the free-form canvas.
* **Strikethrough markdown.** `~~text~~` now renders struck through.

### Other changes
* Motion and proximity changes reach Home Assistant at once instead of waiting for the 30 s poll.
* Upgraded to Remote Compose 1.0.0-alpha25 (with Kotlin 2.5.0 and Hilt 2.61). Tablets still on the previous player build keep loading screens.
* Editor dependency bumps: minimatch 11.0.10, cross-spawn 7.1.2.

### What's Changed
* Feat/templates and small adds by @sickkick in #268
* Upgrade to Remote Compose 1.0.0-alpha25 with API updates and strikethrough markdown by @sickkick in 5af95d1f
* Add notification center: per-tablet log, pull tab, and shade by @sickkick in 165bb6f0
* Bump minimatch from 11.0.9 to 11.0.10 in /editor by @dependabot[bot] in #269
* Bump cross-spawn from 7.0.6 to 7.1.2 in /editor by @dependabot[bot] in #271

**Full Changelog**: v0.4.74...v0.5.74

## 0.3.74

### What's Changed
* chore(release): sync 0.3.73 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/236
* Migrate energy dashboard charts to Vico 3.4.0 by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/237
* Rename render helpers to the names they now carry by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/239
* Rename Present and paint helpers, document render functions by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/240
* Rename session methods to match the flow they serve by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/241
* Rename render data loaders and add KDoc to stores and repositories by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/242
* Document Assist, tap routing and cards; fix lock open key and failed … by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/243
* Document server flows and make low-carbon share nullable by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/244
* Type tap verbs as a Verb enum and notification values as enums by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/245
* Refactor/player capabilities by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/246
* Refactor/split player hub by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/247
* Give session state real owners (Phase 5) by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/248
* Split PlayerSession helpers off SessionHost by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/249
* Slim DocContext into inputs, outputs and one overlay list by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/250
* Pass picture sources as a sealed PictureSource by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/251
* Move music into a feature slice that owns its verbs by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/252
* Move lights slice into feature.lights by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/253
* Move vacuum into a feature slice and share the rooms repository by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/254
* Move alarm into feature slice; keep its dialog per tablet by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/255
* Move page feature verbs and data into feature slices by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/256
* Let a dev add-on run beside the store add-on by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/258
* Show vacuum battery level in vacuum panel by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/257


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.3.73...v0.3.74

## 0.3.73

### What's Changed
* chore(release): sync 0.3.72 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/230
* Fix/screen save fix by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/231
* Add a switch between the production dashboard and the new layout by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/232
* Keep optimistic thermostat setpoints and fan mode until Home Assistan… by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/234
* Rename action and session methods to clearer names by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/235


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.3.72...v0.3.73

## 0.3.72

### What's Changed
* chore(release): sync 0.3.71 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/228
* Search Immich albums by metadata and drift screensaver overlay by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/229


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.3.71...v0.3.72

## 0.3.71

### What's Changed
* chore(release): sync 0.2.71 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/225
* Centre card panel in page area with a Box by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/226
* Add photo screensaver after standby by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/227


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.2.71...v0.3.71

## 0.2.71

### What's Changed
* chore(release): sync 0.2.70 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/223
* Fix/tile color on every page by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/224


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.2.70...v0.2.71

## 0.2.70

### What's Changed
* chore(release): sync 0.2.69 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/218
* Update dependencies and set compileSdk minor API level by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/219
* Stop document rebuilds from live values and forced picture resends by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/221
* Let tile colour drive card and home accents by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/222


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.2.69...v0.2.70

## 0.2.69

### What's Changed
* chore(release): sync 0.2.68 on main by @github-actions[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/216
* Play assist wake cue as PCM through AudioTrack by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/217


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/v0.2.68...v0.2.69

## 0.2.68

### What's Changed
* Bump minimatch, eslint, @typescript-eslint/parser and typescript-eslint in /editor by @dependabot[bot] in https://github.com/Shaffer-Softworks/remote-screens/pull/212
* Fix/assist updates fix by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/214
* Keep Assist listening for the wake word through the reply by @sickkick in https://github.com/Shaffer-Softworks/remote-screens/pull/215


**Full Changelog**: https://github.com/Shaffer-Softworks/remote-screens/compare/0.1.51...v0.2.68

## 0.2.67

- See the [v0.2.67](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.2.67) release notes; replace this line with curated notes before merging.

## 0.1.67

- See the [v0.1.67](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.67) release notes; replace this line with curated notes before merging.

## 0.1.66

- See the [v0.1.66](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.66) release notes; replace this line with curated notes before merging.

## 0.1.65

- See the [v0.1.65](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.65) release notes; replace this line with curated notes before merging.

## 0.1.64

- See the [v0.1.64](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.64) release notes; replace this line with curated notes before merging.

## 0.1.62

- See the [v0.1.62](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.62) release notes; replace this line with curated notes before merging.

## 0.1.61

- See the [v0.1.61](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.61) release notes; replace this line with curated notes before merging.

## 0.1.60

- See the [v0.1.60](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.60) release notes; replace this line with curated notes before merging.

## 0.1.59

- See the [v0.1.59](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.59) release notes; replace this line with curated notes before merging.

## 0.1.58

- See the [v0.1.58](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.58) release notes; replace this line with curated notes before merging.

## 0.1.57

- See the [v0.1.57](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.57) release notes; replace this line with curated notes before merging.

## 0.1.56

- See the [v0.1.56](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.56) release notes; replace this line with curated notes before merging.

## 0.1.55

- See the [v0.1.55](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.55) release notes; replace this line with curated notes before merging.

## 0.1.54

- See the [v0.1.54](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.54) release notes; replace this line with curated notes before merging.

## 0.1.53

- See the [v0.1.53](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.53) release notes; replace this line with curated notes before merging.

## 0.1.52

- See the [v0.1.52](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.52) release notes; replace this line with curated notes before merging.

## 0.1.51

- See the [v0.1.51](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.51) release notes; replace this line with curated notes before merging.

## 0.1.50

- See the [v0.1.50](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.50) release notes; replace this line with curated notes before merging.

## 0.1.49

- See the [v0.1.49](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.49) release notes; replace this line with curated notes before merging.

## 0.1.48

- See the [v0.1.48](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.48) release notes; replace this line with curated notes before merging.

## 0.1.47

- See the [v0.1.47](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.47) release notes; replace this line with curated notes before merging.

## 0.1.46

- See the [v0.1.46](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.46) release notes; replace this line with curated notes before merging.

## 0.1.45

- Improve intercom audio in the editor and dashboard card: play remote audio, offer **Enable audio**
  when autoplay is blocked, and explain HTTPS and microphone permission errors. Clean up calls and
  recover subscriptions when panels or cards reopen.

## 0.1.44

- Move the editor intercom to **Tablets → Intercom** and adapt its layout to smaller windows.
- Clarify that notifications require separate add-on, integration, and player updates.

## 0.1.43

- Add silent tablet banners and alerts with explicit tablet/screen targeting, optional wake,
  action buttons, and per-tablet delivery results. Offline notifications are not queued.

## 0.1.42

- See the [v0.1.42](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.42) release notes; replace this line with curated notes before merging.

## 0.1.41

- See the [v0.1.41](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.41) release notes; replace this line with curated notes before merging.

## 0.1.40

- See the [v0.1.40](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.40) release notes; replace this line with curated notes before merging.

## 0.1.39

- See the [v0.1.39](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.39) release notes; replace this line with curated notes before merging.

## 0.1.38

- See the [v0.1.38](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.38) release notes; replace this line with curated notes before merging.

## 0.1.37

- See the [v0.1.37](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.37) release notes; replace this line with curated notes before merging.

## 0.1.36

- See the [v0.1.36](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.36) release notes; replace this line with curated notes before merging.

## 0.1.35

- Hang Up on the intercom ends the call.
- A landscape tablet keeps the side column. Portrait and the keypad keep the stacked header.

## 0.1.34

- See the [v0.1.34](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.34) release notes; replace this line with curated notes before merging.

## 0.1.33

- Full-page lights, cameras, and alarm panels, including the alarm PIN keypad.
- Each tablet is its own Home Assistant device, with environment sensors, diagnostics, motion, and an opt-in GPS tracker. A managed tablet can turn location services on and ask once for Location accuracy.
- An Intercom page calls another tablet on the local network. The add-on signals the call on port 8766. The Remote Screens panel and a dashboard card can join the same call.
- Screens can be imported from a JSON file and exported back out of the editor.

## 0.1.32

- An Intercom page calls another tablet on the local network. The add-on signals the call on port 8766. The Remote Screens panel and a dashboard card can join the same call. The existing signaling add-on stays on 8765.

## 0.1.31

- When a tablet is allowed to share its location, a managed tablet turns location services on and asks once to turn on Location accuracy.

## 0.1.30

- A tablet that is allowed to share its location reports a fix as soon as permission is granted, without waiting until it moves.

## 0.1.29

- Each tablet is its own Home Assistant device, with environment sensors, diagnostics, motion and an opt-in GPS tracker.
- Screen settings: **Report tablet sensors** (on by default) and **Share tablet location** (off by default).

## 0.1.19

- See the [v0.1.19](https://github.com/Shaffer-Softworks/remote-screens/releases/tag/v0.1.19) release notes; replace this line with curated notes before merging.

## 0.1.18

- Free-form weather and next-event components.
- Clarify navigation component docs in the editor.

## 0.1.17

- Detekt / formatting clean-up for the Kotlin modules.

## 0.1.16

- Free-form thermostat component (RPI-style climate page).
- Interactive live map view on current players.
- Player time-zone handling improvements.
- Detekt rules and formatting updates.

## 0.1.15

- Editor preview polish for GridMockup and NodeView.

## 0.1.14

- Release workflow opens a version sync PR after builds.
- Editor attributes panel and component set expansions from 0.1.13.

## 0.1.13

- Free-form components: timer keys, to-do lists, events, media bar, forecast, presence, and LED.
- Attributes panel supports more bindable types and settings for the new components.

## 0.1.12

- Deeper cards for humidifier (humidity target), fan (oscillate, direction, presets), and climate (swing modes,
  dual setpoints).
- New tile domains: calendar, todo, timer, counter, water heater, valve, siren, lawn mower, input_text,
  input_datetime, plus a generic fallback for other entities.
- Free-form components: dial, countdown, tabs, QR code, and constrained markdown; demo screen adds a Compose page.
- Tap actions can open a URL on the tablet or fire a Home Assistant event.

## 0.1.11

- Top bar can show Wi-Fi signal and battery level on the tablet; turn each on per screen in the editor.

## 0.1.10

- Release pipeline check: rebuild the player APK and add-on images so enrolled tablets can verify silent updates.

## 0.1.9

- Colour picks can set opacity: custom and theme colours use an alpha slider and store `#AARRGGBB` when not
  fully opaque (opaque stays `#RRGGBB`).
- Kiosk tablets (device owner) install player app updates on their own, without a confirm dialog; on Android 12+
  the system confirm is skipped for same-signature self-updates.
- Fix free-form text and image taps that stopped working after the live-camera overlay work, and keep the video
  overlay from stealing touches meant for the document.

## 0.1.8

- Faster live camera start: begin Home Assistant's HLS stream while the card or alert builds, reuse a warm
  stream when the same camera is opened again, and keep the player closer to the live edge.

## 0.1.7

- Restore live camera video when the overlay could not resolve the image's bounds (it stayed invisible and only
  the snapshot showed). The overlay sits above the document again and falls back if the library location fails.

## 0.1.6

- Fix the camera card's double preview: live video is hosted inside the document player (same coordinates as
  clicks), fills the image, and covers the snapshot so it no longer floats over the title.

## 0.1.5

- Fix the camera card's live video sitting over the header: the overlay now uses the document's own bounds
  (with padding), so it covers the snapshot instead of showing a second, shifted preview.

## 0.1.4

- Fix live camera video: Home Assistant's low-latency HLS parts (`segment/1.0.m4s`) are relayed to the tablet
  instead of returning 404, so the card's stream plays instead of sticking on the snapshot.

## 0.1.3

- Live camera video on cards and alerts. Tablets that can play video get Home Assistant's HLS stream over the
  snapshot; without a stream, or on an older player, the snapshot stays.
- Player app updates: bump this version whenever the APK changes so tablets are offered the new build. The app
  id is `tech.shaffersoftworks.remotescreens.player`; tablets still on `dev.remotescreens.player` must uninstall
  (kiosk tablets: factory reset and enroll again).

## 0.1.2

- Themes. Screens come in RPI dark (as before), Light, OLED black and High contrast, and you can make your own
  in the editor's new Themes page: duplicate a theme, pick its colours, and see them on a live preview.
- Each screen has a theme and a dark theme. Dark mode, and the night schedule's "dark at night", now switch the
  screen to its dark theme, so the integration's dark mode switch changes what the screen wears.
- The editor's canvas draws in the screen's theme, with a Day / Dark switch to preview both.
- The map follows the theme: light on light themes, dark on dark ones.

## 0.1.1

- Free-form pages: a layout builder like Android Studio's, with columns, rows, boxes, flows and scrolling lists,
  and components for text, icons, buttons, sliders, images, cards, clocks, analog clocks, badges, avatars,
  progress bars, gauges, graphs, switches, steppers, choices, icon buttons, remote keys, colour swatches and a
  keypad. Borders on any component; text that glides along; components shown only while an entity is on or off,
  fading or sliding in and out.
- Remote Compose 1.0.0-alpha21. Tablets on this player app receive their screens compressed, well under half
  the size.
- A clearer home page in the editor: tablets waiting to pair at the top, a preview of each screen, and a tablet
  list with its status, the screen it shows, and plainly named actions.

## 0.1.0

- First release: screens of tiles on Android tablets, drawn with Remote Compose, edited in Home Assistant.
- Tiles for lights, switches, fans, covers, locks, climate, media players, weather, cameras, alarms, selects,
  numbers, vacuums, people, sensors, scenes and scripts, plus clock, bedside clock, navigation, history graph,
  energy flow, map and favourite music.
- Several pages per screen, hidden pages, a top bar with clock, temperature and who is home.
- Cards on long press; alerts with a camera and buttons; light and dark theme with a night schedule.
- An editor in the sidebar: drag entities onto a mockup of the tablet, choose sizes, colours, icons and tap
  actions, then save and send, or preview on a tablet without saving.
- Pairing with a six-digit code; players found over mDNS.
- The tablets update their app from the add-on.
- Texts in English, Dutch, German, French, Spanish, Italian, Polish and Portuguese, with Home Assistant's own
  words for states in every language.
- A Home Assistant integration (HACS) with entities for each screen's settings and services for alerts, pages
  and waking the screen.
