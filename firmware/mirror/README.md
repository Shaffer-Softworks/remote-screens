# Mirror panel

For a board with too little memory for the panel's own player, such as the Sunton ESP32-3248S035C (320x480, no PSRAM).
A computer runs the player and sends the picture. The board shows it and sends touches back.

- `bridge`: runs on the computer. To the add-on it is a panel. It uses the player in `../esp32`.
- `board`: the firmware, an ESP-IDF project.
- `protocol`: what the two say to each other, built into both.
- `test`: the tests, and a simulated board that runs the board's own loop.
- `tools/sunton.py`: backs up, flashes and restores the board.

The board waits on port 18300 and the bridge connects to it, so the computer's address may change. Both need the same
key. The key keeps others out, but the picture and the touches are not encrypted. The bridge opens no port, and only
connects to addresses on private networks.

## Settings

Both files are in `local`, which Git ignores. Make a key with `openssl rand -hex 32`.

`local/bridge.conf`:

    board=<address the board shows while it waits>
    server=<address:port of the add-on for players>
    key=<key>
    name=<name in the editor>

`local/sdkconfig.board`:

    CONFIG_MIRROR_WIFI_SSID="<network>"
    CONFIG_MIRROR_WIFI_PASSWORD="<password>"
    CONFIG_MIRROR_KEY="<key>"

The bridge reads the board's address again each time it connects, so a new one needs no restart.

## Build and test

With ESP-IDF 5.5 loaded, from this folder:

    cmake -G Ninja -S . -B build -DPANEL_SANITIZE=ON && ninja -C build mirror_bridge mirror_test
    build/mirror_test
    python test/test_sunton.py
    idf.py -C board -DSDKCONFIG_DEFAULTS="sdkconfig.defaults;../local/sdkconfig.board" build
    build/mirror_bridge local/bridge.conf

## Flash and restore

`tools/sunton.py` only writes to a board that has a checked backup of its own. Its first lines show the commands.
