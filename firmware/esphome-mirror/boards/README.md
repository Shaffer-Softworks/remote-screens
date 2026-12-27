# Boards

One file for each board. It has what differs from other boards, and what the install page says about it. Everything else is
in [`../common`](../common), and nothing about a board is listed anywhere else.

## Add a board

1. Start from an ESPHome configuration that already works on it. The [ESPHome devices list](https://devices.esphome.io),
   the maker's examples or a forum usually have one. Without one, begin with ESPHome's own page for the display's chip.
2. Copy the file here that is most like it, and name it after the board, in lower case with hyphens.
3. Fill in `.board`: `maker`, `name` as printed on the board, `screen`, a `link` to a page that shows it, and
   `tested: false`. `look_for` is optional, for what tells it apart from a board that looks the same.
4. Take over the chip, pins, PSRAM, buses, display, touch and backlight. The display is `glass`, the touchscreen is `finger`
   and the backlight's output is `backlight_output`. Leave out Wi-Fi, passwords, sensors, LVGL and anything that draws.
5. Build it with [`install/build.py`](../install/build.py). The page then has the board, marked as untested.

A touchscreen that feels pressure, with an XPT2046 for example, also needs `lift_delay: 60ms` under `remote_screens_mirror`, or
a finger that presses lightly for a moment counts as two taps.

The display needs RGB565 and sides from 120 to 1024 pixels, and the board needs touch, as pairing ends with a tap.

## Before it is `tested: true`

Try the image from the install page on a real board, and say in the pull request which one and which revision.

- An empty board: install, enter Wi-Fi, and the address is on the screen.
- The board's own network: its name and password can be read, and it takes the Wi-Fi details.
- Red, green and blue are right, no edge is cut off or shifted, and nothing flickers or tears.
- A tap lands where the finger is, in all four corners.
- The backlight dims and goes off.
- Pairing, pulling the plug, and pairing again after holding the screen for ten seconds.
- An hour with a clock on the screen, without a restart. Look at the free memory in ESPHome's log.
- An update over Wi-Fi. The panel stays paired.
