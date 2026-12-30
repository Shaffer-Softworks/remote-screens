# Remote Screens mirror for ESPHome

> **Only want to set up a panel?** Use the [install page](https://shaffer-softworks.github.io/remote-screens/), then follow
> [the user guide](../../addon/DOCS.md#esp32-panels). This page is for developers and ESPHome users.

An ESPHome component that shows a Remote Screens page on a small ESP32 board, and the bridge that draws the page for it.
ESPHome brings the drivers for the display and touch, Wi-Fi, updates and the connection to Home Assistant. The component
only receives pieces of picture, puts them on the display and sends touches back.

This is a trial, built with ESPHome 2026.7.3. These boards have an image on the install page:

| Board | Screen | Tried on a real board |
| ----- | ------ | --------------------- |
| Sunton ESP32-3248S035C | 3.5 inch, 320 × 480 | Yes |
| QDtech E32R32P | 3.2 inch, 240 × 320 | Yes |
| Waveshare ESP32-S3-Touch-LCD-7 | 7 inch, 800 × 480 | Yes |
| Waveshare ESP32-P4-WIFI6-Touch-LCD-4B | 4 inch, 720 × 720 | Not yet |

The Waveshare file in `examples` is for another board, the ESP32-S3 with a 4 inch screen. It only builds, and has not run on a board. [`../mirror`](../mirror) is firmware for the Sunton board without ESPHome.

## Files

- `components/remote_screens_mirror`: the ESPHome component. `remote_screens_mirror.*` connects ESPHome to the rest, which
  has no ESPHome in it and is what the tests run.
- `bridge`: the bridge, with the parts that differ from the one in `../mirror`. It takes the rest from there.
- `boards`: one file for each board, with only what differs. [How to add one](boards/README.md).
- `common`: what all boards share. `panel.yaml` is for every panel, `ready-made.yaml` for the image on the install page.
- `install`: the install page, and `build.py`, which builds it and an image for every board.
- `examples`: `my-panel.yaml` for your own ESPHome configuration, and one for a Waveshare board with an RGB screen.
- `tools`: `make_letters.py` makes the letters for the messages that the board draws itself.
- `test`: tests for the connection, for screens of other sizes and kinds, and for pairing, and `simulated_board`: a board
  in memory, to try the bridge or the add-on without one.
- `THIRD_PARTY.md`: what the bridge is built with, and the licences.

## What is different from `../mirror`

- The board says how large its screen is, its colour format, whether it is round and whether it has touch. The bridge takes
  sides from 120 to 1024 pixels and only RGB565, and tells the add-on the size it heard.
- There is no key in the firmware. The board gets one by pairing, see below. Every message after the greeting is encrypted.
- Both sides say their version first. A board with an older version is reported as one that needs an update. That goes for
  the firmware in `../mirror`, which has its own bridge.
- The board says in its greeting whether it tells where a finger moves to. Rows and columns scroll then, by about their own
  length for each swipe. In them a tap counts when the finger lets go, and elsewhere at once, as before. Firmware from
  before this keeps working, without scrolling.
- The greeting also says whether the board can turn what it draws itself: its messages, the pairing code and the clock on
  them. The bridge then tells it how far the page is turned, already before the code is shown, and the board remembers it
  over a restart. Firmware from before this shows them upright, as ever.
- The greeting also says whether the board knows how strong its Wi-Fi signal is. The bridge then asks for it every 15
  seconds and makes a level from 0 to 4 of it, as on a tablet, for the top bar. It tells the add-on only when the level
  changes, and a signal that wavers around a limit changes nothing. Firmware from before this is not asked, and its top bar
  has no Wi-Fi icon.
- The bridge can correct where a touch is. With `calibrate` it shows crosses in place of the page and works out the
  correction from the taps, in the board's own pixels, so it holds for every rotation. A last tap has to come out right
  before it counts. The add-on keeps it, and the board knows nothing of it, so this needs no new firmware.
- A round screen is only reported. The page is still drawn as a rectangle, so its corners are cut off.

## Pairing

The add-on runs one bridge for each panel. Add the panel in the editor under **ESP32 panels**, type the six digits that it
shows, and tap it.

- The board and the bridge agree on a key with X25519, so the key itself is never sent. The six digits come from both
  sides' public keys. Somebody between them gets one guess in a million for each attempt.
- Each connection gets new keys, one for each direction, and uses AES-256-GCM with a counter.
- The board takes one attempt at a time, for at most two minutes. After a failed one it waits 5 seconds, then twice as long
  each time, up to 5 minutes.
- To make the board forget its key, hold the screen for ten seconds, let go, and tap it. This works without the add-on.
- A board without touch cannot be paired yet.
- The key is in the board's flash, which is not encrypted: somebody who has the board and a USB cable can read it.

## Install page

```bash
python install/build.py --site https://shaffer-softworks.github.io/remote-screens
```

Run it with the Python that has ESPHome 2026.7.3. `install/dist` then has the page, an image for every board and the source of
each. It works from any web server with https, at the address given with `--site`. To try it on your own computer, build it
with `--site http://127.0.0.1:8000`. A panel from that page finds no updates, so install the published one afterwards.

```bash
python -m http.server --bind 127.0.0.1 --directory install/dist 8000
```

`.github/workflows/panel-install-page.yml` builds and publishes the page after each add-on release. GitHub Pages has to be on,
with GitHub Actions as its source. Installed panels keep looking for updates at the address they were built with, so it has to
stay the same.

The image is the same for everybody, so it has no password or key in it:

- **Wi-Fi** goes in over USB right after the install. Without Wi-Fi the panel opens a network of its own, at once when it
  never had any and otherwise after five minutes. Its password is new at every start and only on the panel's screen.
  Whoever joins that network can also put other firmware on the panel.
- **Updates** come from the address given with `--site`, over https with a checked certificate. Home Assistant shows them
  and starts them. The panel has no port that takes firmware from the network it is on. Whoever can change the site can
  change the firmware of every panel that updates from it.
- **Home Assistant** gives the panel a key when it adds it. Until then anybody on the network can connect to ESPHome's API,
  which can dim the light and start an update from the site, but not see or change the page.

ESPHome is under the GPL version 3, and so is an image as a whole. That is why the source is next to it.

## With your own ESPHome configuration

Copy [`examples/my-panel.yaml`](examples/my-panel.yaml) into ESPHome, choose your board's file in it, and put `wifi_ssid`,
`wifi_password`, `api_key` and `ota_password` in ESPHome's secrets.

A board that already runs ESPHome can take it over Wi-Fi, without a cable:

- Keep `name`, the API key and the update password of the configuration it has now. With another name ESPHome looks for
  the board under the new one, and Home Assistant adds a second device. Set `use_address` in `wifi` for the first update.
- Take out everything else that uses the display, touch or their pins.
- The image has to fit in half of the space for programs. ESPHome checks that before it writes.
- Have a USB cable at hand. If the new firmware does not get on Wi-Fi, that is the way back.

The display cannot have a `lambda`, `pages`, a test card or LVGL, and `rotation` works only when the display itself can turn
the picture.

## Test

With ESP-IDF loaded, from this folder:

```bash
cmake -S . -B build -DPANEL_SANITIZE=ON && cmake --build build && ./build/bridge_test && ./build/screens_test && ./build/pairing_test
```

The add-on's image builds the bridge from what `tools/package_esp32_bridge.sh` packs. To let a server on your computer use
one, put `mirror_bridge` and the fonts from `../esp32/fonts` in a folder and set `REMOTE_SCREENS_ESP32_BRIDGE` to it.
