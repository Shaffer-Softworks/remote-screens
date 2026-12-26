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
- `test`: tests for screens of other sizes and kinds. The tests of `../mirror` run against this code too.

## What is different from `../mirror`

- The board says how large its screen is, its colour format, whether it is round and whether it has touch. The bridge takes
  sides from 120 to 1024 pixels and only RGB565, and tells the add-on the size it heard.
- The bridge also takes boards of the first version, so it can replace the bridge in `../mirror`. That bridge refuses boards
  with this component.
- A round screen is only reported. The page is still drawn as a rectangle, so its corners are cut off.

## Build

Put `wifi_ssid`, `wifi_password`, `api_key`, `ota_password` and `mirror_key` in `examples/secrets.yaml`, which Git ignores.
The mirror key is 64 hexadecimal digits, the same as `key` in the settings of the bridge. Then:

```bash
esphome compile examples/sunton-3248s035c.yaml
```

The display cannot have a `lambda`, `pages`, a test card or LVGL, and `rotation` works only when the display itself can turn
the picture.

## Test

With ESP-IDF loaded, from this folder:

```bash
cmake -S . -B build -DPANEL_SANITIZE=ON && cmake --build build && ./build/first_test && ./build/screens_test
```
