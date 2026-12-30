# Screenshots

The pictures in the README, the [user guide](../addon/DOCS.md) and the
[wiki](https://github.com/Shaffer-Softworks/remote-screens/wiki) are in [`docs/screenshots/`](screenshots/). Scripts take
them from the [demo home](DEMO.md), so they never show a real home, and anyone can take them again.

**Keep the file names.** The wiki loads the pictures from `main` by name.

## Take them again

**1. Start the [demo server](DEMO.md#start-it)** with an empty `REMOTE_SCREENS_DATA` folder. Add `REMOTE_SCREENS_APK` for
`editor-enroll.png`.

**2. Fill it with the sample screens and notifications.** This replaces the demo screen:

```sh
python3 tools/docs_demo_layout.py
```

**3. Take the editor pictures:**

```sh
npm i --no-save playwright && npx playwright install chromium    # once
node tools/capture_screenshots.mjs http://localhost:18099                # all of them
node tools/capture_screenshots.mjs http://localhost:18099 esp32-panels   # or only some
```

**4. Take the tablet pictures.** Start an emulator of 2560 × 1600 pixels, such as Pixel Tablet, and install the debug app
(`./gradlew :player:installDebug`). Then:

```sh
pip install pillow                                               # once
python3 tools/capture_player_screenshots.py                      # all of them
python3 tools/capture_player_screenshots.py lights vacuum        # or only some
```

The script pairs the emulator when it is not paired yet, and takes `player-pairing.png` then. `--serial` picks a device
when there are several.

**5. Take the ESP32 panel pictures.** No panel is needed: `simulated_board` runs the firmware's own code. Build it and the
bridge as [the firmware's guide](../firmware/esphome-mirror/README.md#test) says. Put `mirror_bridge` and
the fonts from `firmware/esp32/fonts` in a folder, and start the demo server with `REMOTE_SCREENS_ESP32_BRIDGE` set to it. Then:

```sh
python3 tools/capture_panel_screenshots.py firmware/esphome-mirror/build
```

**6. Build the artwork** from the new pictures: the banner, and the three feature pictures of the README:

```sh
node tools/make_docs_artwork.mjs
```

**7. Look at every picture** before you commit it.

## What there is

| Files | Show |
| ----- | ---- |
| `banner.png`, `feature-design.png`, `feature-themes.png`, `feature-automations.png` | The README's artwork, made of the pictures below |
| `screens.png`, `themes.png` | The editor's Screens and Themes pages |
| `notifications.png`, `send-notification.png`, `esp32-panels.png` | The Notifications tab and two dialogs |
| `editor.png`, `editor-room.png` | A home page and a page of tiles in the editor |
| `editor-add.png`, `editor-tile.png`, `editor-card.png`, `editor-screen-settings.png` | Adding a tile, and changing a tile, a card and a screen |
| `editor-enroll.png` | The QR code that sets up a new tablet |
| `editor-<page>.png` | Full-page panels, extra tiles and a free-form page in the editor |
| `stage.png`, `stage-tablets.png`, `stage-free-form.png` | The optional Stage design of the editor |
| `player-pairing.png` | The pairing code |
| `player-<page>.png` | Each page on a tablet |
| `player-card.png`, `player-alert.png`, `player-alert-garage.png`, `player-banner.png`, `player-shade.png` | A card, two alerts, a banner and the list of notifications |
| `panels.png`, `panel-<board>.png` | Pages on three ESP32 panels, together and apart |
| `panel-pairing.png` | The three steps of pairing an ESP32 panel |
| `player-theme-<theme>.png` | One page in four themes |

## Good to know

- **A red triangle on the emulator** is Remote Compose failing on a big document. The capture script avoids it with a
  small screen for each picture, and tries again when it sees one.
- **No drawings of ideas.** Only pictures of the real editor and app. Local ideas can go in `docs/mockups/`, which git
  ignores.
- **To add a picture**, add it to `SHOTS` in `tools/capture_player_screenshots.py`, or to a visit in
  `tools/capture_screenshots.mjs`, and to the table above.
