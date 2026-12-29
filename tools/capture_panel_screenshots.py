#!/usr/bin/env python3
"""Capture the ESP32 panel pictures in docs/screenshots, without a panel.

A simulated board runs the firmware's own code with its glass in memory, and pairs with a demo server as a real one does.
See docs/SCREENSHOTS.md for how to build it. Needs Pillow.

    python3 tools/capture_panel_screenshots.py path/to/build
"""

from __future__ import annotations

import argparse
import copy
import itertools
import subprocess
import tempfile
import time
from pathlib import Path

from PIL import Image, ImageDraw
from pathlib import Path

from docs_demo_layout import Demo

OUT = Path(__file__).resolve().parent.parent / "docs" / "screenshots"
FIRST_PORT = 18310
NODE_IDS = itertools.count()


def tile(entity: str, col: int, row: int, width: int = 1, **more: object) -> dict:
    return {"id": f"panel-{col}-{row}", "entityId": entity, "col": col, "row": row, "w": width, "h": 1, **more}


def node(kind: str, width: str = "fill", height: str = "wrap", children: list | None = None, entity: str = "", **props: str) -> dict:
    result = {"id": f"panel-{next(NODE_IDS)}", "type": kind, "size": {"width": width, "height": height}, "props": props, "children": children or []}
    if entity:
        result["bind"] = {"entityId": entity}
    return result


def light(name: str, entity: str) -> dict:
    return node(
        "column", height="dp:84", gap="10",
        children=[
            node("text", text=name, fontSize="18", weight="500"),
            node("slider", height="dp:42", entity=entity),
        ],
    )


def weather_page() -> dict:
    left = [
        node("clock", show="both", fontSize="72"),
        node("weather", height="dp:120", entity="weather.home"),
        node("forecast", height="dp:96", entity="weather.home", days="4"),
    ]
    right = [light("Living room", "light.living_room"), light("Kitchen", "light.kitchen"), light("Bedroom", "light.bedroom")]
    scenes = node(
        "row", height="dp:84", gap="14",
        children=[
            node("button", "weight:1", "fill", entity="scene.movie_night", text="Movie night", icon="movie-open"),
            node("button", "weight:1", "fill", entity="script.good_night", text="Good night", icon="weather-night"),
        ],
    )
    page = node(
        "row", height="fill", gap="32",
        children=[
            node("column", "weight:1", "fill", left, gap="24"),
            node("column", "weight:1", "fill", [*right, scenes], gap="24"),
        ],
    )
    return page | {"style": {"padding": 24}}


TILES = [
    tile("light.living_room", 0, 0, 2),
    tile("lock.front_door", 0, 1),
    tile("cover.living_room_curtains", 1, 1),
    tile("sensor.outdoor_temperature", 0, 2, name="Outside"),
    tile("scene.movie_night", 1, 2),
]

# Each panel: its name, size in pixels, theme, and the grid with its tiles or a free-form page.
PANELS = {
    "sunton": {"name": "Porch", "size": (320, 480), "theme": "slate", "grid": (2, 3), "tiles": TILES},
    "qdtech": {"name": "Desk", "size": (240, 320), "theme": "slate-amber", "grid": (2, 2), "tiles": [
        tile("light.table_lamp", 0, 0, 2, name="Desk lamp"), tile("fan.bedroom", 0, 1, name="Fan"),
        tile("switch.coffee_machine", 1, 1, name="Coffee")]},
    "waveshare": {"name": "Kitchen", "size": (800, 480), "theme": "slate-indigo", "root": weather_page()},
}


class Board:
    """The simulated board: commands on its standard input, what it shows on its standard output."""

    def __init__(self, program: Path, port: int, size: tuple[int, int], folder: Path) -> None:
        self.size = size
        self.picture_file = folder / f"{port}.raw"
        self.process = subprocess.Popen(
            [program, str(port), str(size[0]), str(size[1]), str(folder / f"{port}.key")],
            stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, bufsize=1,
        )
        self.read_until("ready")

    def read_until(self, start: str) -> str:
        for line in self.process.stdout:
            if line.startswith(start) and line.strip() != "code":
                return line.strip()
        raise RuntimeError("the simulated board stopped")

    def say(self, command: str) -> None:
        self.process.stdin.write(command + "\n")

    def tap(self) -> None:
        self.say(f"touch {self.size[0] // 2} {self.size[1] // 2}")
        time.sleep(0.2)
        self.say(f"release {self.size[0] // 2} {self.size[1] // 2}")

    def picture(self) -> Image.Image:
        self.say(f"save {self.picture_file}")
        self.read_until("saved")
        return Image.frombytes("RGB", self.size, rgb888(self.picture_file.read_bytes()))


def rgb888(data: bytes) -> bytes:
    result = bytearray()
    for high, low in zip(data[::2], data[1::2]):
        value = high << 8 | low
        red, green, blue = value >> 11, value >> 5 & 63, value & 31
        result += bytes((red * 255 // 31, green * 255 // 63, blue * 255 // 31))
    return bytes(result)


def framed(picture: Image.Image) -> Image.Image:
    """[picture] at twice its size in a plain dark edge, with see-through corners."""
    scale, bezel, corner = 2, 28, 26
    glass = picture.resize((picture.width * scale, picture.height * scale), Image.Resampling.LANCZOS)
    size = (glass.width + 2 * bezel, glass.height + 2 * bezel)
    big = Image.new("RGBA", (size[0] * 4, size[1] * 4))
    ImageDraw.Draw(big).rounded_rectangle(
        (0, 0, big.width - 1, big.height - 1), corner * 4, fill="#15181a", outline="#4b5257", width=8
    )
    frame = big.resize(size, Image.Resampling.LANCZOS)
    frame.paste(glass, (bezel, bezel))
    return frame


def save(picture: Image.Image, name: str) -> None:
    picture.save(OUT / f"{name}.png", optimize=True)
    print(f"{name}.png", flush=True)


def line_up(pictures: list[Image.Image], name: str) -> None:
    """[pictures] side by side, each at its own number of pixels."""
    gap, height = 60, max(picture.height for picture in pictures)
    whole = Image.new("RGBA", (sum(picture.width for picture in pictures) + gap * (len(pictures) - 1), height))
    left = 0
    for picture in pictures:
        whole.paste(picture, (left, height - picture.height))
        left += picture.width + gap
    save(whole.resize((whole.width * 2 // 3, whole.height * 2 // 3), Image.Resampling.LANCZOS), name)


def panel_screen(base: dict, panel: dict) -> dict:
    screen = copy.deepcopy(base)
    page = {"id": "panel", "title": panel["name"], "tiles": panel.get("tiles", [])}
    if "root" in panel:
        page["root"] = panel["root"]
    width, height = panel["size"]
    screen.update(name=f"{panel['name']} panel", pages=[page], homePage="panel", designSize={"widthDp": width, "heightDp": height})
    columns, rows = panel.get("grid", (2, 2))
    screen["grid"] = {"cols": columns, "rows": rows}
    screen["settings"].update(theme=panel["theme"], darkTheme=panel["theme"], standbyMinutes=0)
    screen["navBar"]["show"] = False
    screen["topBar"]["show"] = "root" not in panel
    screen["topBar"].update(people=False, notifications=False, temperatureEntity=None, date=False)
    return screen


def wait_for(demo: Demo, device: str, state: str) -> None:
    for _ in range(60):
        panel = next(item for item in demo.call("GET", "/esp32-panels") if item["deviceId"] == device)
        if panel["state"] == state:
            return
        time.sleep(0.5)
    raise RuntimeError(f"{panel['name']} is {panel['state']}, not {state}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("build", type=Path, help="the folder with simulated_board")
    parser.add_argument("--ingress", default="http://127.0.0.1:18099", help="the demo server's editor address")
    parser.add_argument("--only", choices=PANELS, help="one panel (default: all)")
    args = parser.parse_args()
    panels = {key: panel for key, panel in PANELS.items() if args.only in (None, key)}
    demo = Demo(args.ingress)
    base = demo.screen()
    with tempfile.TemporaryDirectory() as folder:
        for index, (key, panel) in enumerate(panels.items()):
            port = FIRST_PORT + index
            board = Board(args.build / "simulated_board", port, panel["size"], Path(folder))
            screen_ids, device = [], None
            time.sleep(1)
            pairing = [framed(board.picture())]
            try:
                before = {screen["id"] for screen in demo.call("GET", "/layout")["screens"]}
                demo.call("POST", "/screens/import", {
                    "kind": "remote-screens.screen", "schemaVersion": 2, "screen": panel_screen(base, panel)})
                screen_ids = [s["id"] for s in demo.call("GET", "/layout")["screens"] if s["id"] not in before]
                device = demo.call("POST", "/esp32-panels", {
                    "address": f"127.0.0.1:{port}", "name": panel["name"], "screenId": screen_ids[0]})["deviceId"]
                code = board.read_until("code ").split()[1]
                time.sleep(1)
                pairing.append(framed(board.picture()))
                wait_for(demo, device, "waiting_for_code")
                demo.call("POST", f"/esp32-panels/{device}/code", {"code": code})
                wait_for(demo, device, "waiting_for_tap")
                time.sleep(2)  # The board ignores a tap until its question was there long enough to read.
                pairing.append(framed(board.picture()))
                board.tap()
                wait_for(demo, device, "connected")
                time.sleep(4)
                save(framed(board.picture()), f"panel-{key}")
                if key == "sunton":
                    line_up(pairing, "panel-pairing")
            finally:
                if device:
                    demo.call("DELETE", f"/esp32-panels/{device}")
                for screen_id in screen_ids:
                    demo.call("DELETE", f"/screens/{screen_id}")
                board.process.kill()
    line_up([Image.open(OUT / f"panel-{key}.png") for key in PANELS], "panels")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
