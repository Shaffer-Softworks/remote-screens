# Remote Screens mirror for ESPHome

An ESPHome component that shows a Remote Screens page on a small ESP32 board, and the bridge that draws the page for it.
ESPHome brings the drivers for the display and touch, Wi-Fi, updates and the connection to Home Assistant. The component
only receives pieces of picture, puts them on the display and sends touches back.

This is a trial. It runs on the Sunton ESP32-3248S035C, with ESPHome 2026.7.3. The Waveshare example only builds, and has not
run on a board. [`../mirror`](../mirror) is firmware for the Sunton board without ESPHome.

## Files

- `components/remote_screens_mirror`: the ESPHome component. `remote_screens_mirror.*` connects ESPHome to the rest, which
  has no ESPHome in it and is what the tests run.
- `bridge`: the bridge, with the parts that differ from the one in `../mirror`. It takes the rest from there.
- `examples`: an ESPHome configuration for the Sunton ESP32-3248S035C, and one for a Waveshare board with an RGB screen.
- `test`: tests for the connection, for screens of other sizes and kinds, and for pairing, and `simulated_board`: a board
  in memory, to try the bridge or the add-on without one.
- `THIRD_PARTY.md`: what the bridge is built with, and the licences.

## What is different from `../mirror`

- The board says how large its screen is, its colour format, whether it is round and whether it has touch. The bridge takes
  sides from 120 to 1024 pixels and only RGB565, and tells the add-on the size it heard.
- There is no key in the firmware. The board gets one by pairing, see below. Every message after the greeting is encrypted.
- Both sides say their version first. A board with an older version is reported as one that needs an update. That goes for
  the firmware in `../mirror`, which has its own bridge.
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

## Build

Put `wifi_ssid`, `wifi_password`, `api_key` and `ota_password` in `examples/secrets.yaml`, which Git ignores. Then:

```bash
esphome compile examples/sunton-3248s035c.yaml
```

The display cannot have a `lambda`, `pages`, a test card or LVGL, and `rotation` works only when the display itself can turn
the picture.

## Test

With ESP-IDF loaded, from this folder:

```bash
cmake -S . -B build -DPANEL_SANITIZE=ON && cmake --build build && ./build/bridge_test && ./build/screens_test && ./build/pairing_test
```

The add-on's image builds the bridge from what `tools/package_esp32_bridge.sh` packs. To let a server on your computer use
one, put `mirror_bridge` and `Roboto-Regular.ttf` in a folder and set `REMOTE_SCREENS_ESP32_BRIDGE` to it.
