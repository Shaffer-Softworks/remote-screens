#!/usr/bin/env python3
"""Capture the tablet pictures in docs/screenshots from an emulator paired to a demo server.

See docs/SCREENSHOTS.md. Needs Pillow, and an adb device of 1280x800 dp (2560x1600 pixels). A tablet that is not
paired yet is paired to the demo screen first. Each picture gets a small screen of its own: the page it shows, and
empty pages that fill the navigation bar. One big document can make Remote Compose draw a red triangle on the emulator.

    python3 tools/capture_player_screenshots.py                 # every picture
    python3 tools/capture_player_screenshots.py lights vacuum   # some of them
"""

from __future__ import annotations

import argparse
import copy
import io
import os
import subprocess
import sys
import time
from pathlib import Path

from PIL import Image, ImageDraw

from docs_demo_layout import GRID, NAV, SCREEN_ID, Demo, docs_pages

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "docs" / "screenshots"
PACKAGE = "tech.shaffersoftworks.remotescreens.player"
PIXELS_PER_DP = 2
FULL_SIZE = (1280 * PIXELS_PER_DP, 800 * PIXELS_PER_DP)
PICTURE_SIZE = (1600, 1000)

# Each picture: the page, the place it takes in the navigation bar, and what to do before the picture is taken.
SHOTS: dict[str, dict] = {
    "home": {"page": "home"},
    "living": {"page": "living"},
    "lights": {"page": "lights", "tap": (190, 525)},
    "blinds": {"page": "blinds", "slot": "lights", "tap": (190, 146)},
    "cameras": {"page": "cameras"},
    "security": {"page": "security", "tap": (190, 221)},
    "vacuum": {"page": "vacuum", "slot": "security"},
    "energy-dashboard": {"page": "energy_dashboard", "slot": "climate"},
    "energy-now": {"page": "energy", "slot": "climate"},
    "alarm": {"page": "alarm", "slot": "security"},
    "weather": {"page": "weather", "slot": "home"},
    "thermostat": {"page": "thermostat", "slot": "climate"},
    "music": {"page": "music"},
    "calendar": {"page": "calendar", "slot": "home"},
    "extras": {"page": "extras", "slot": "home"},
    "rooms": {"page": "rooms", "slot": "living", "wait": 6},
    "compose": {"page": "compose", "slot": "home"},
    "card": {"page": "living", "tap": (300, 390)},
    "alert": {
        "page": "living",
        "notify": {
            "title": "Someone is at the door",
            "message": "The front door camera saw a person.",
            "presentation": "alert",
            "level": "warning",
            "timeout": 60,
            "camera": "camera.front_door",
            "buttons": [{"title": "Unlock", "action": "unlock"}, {"title": "Ignore", "action": "ignore"}],
        },
    },
    "alert-garage": {
        "page": "living",
        "notify": {
            "title": "Garage door is open",
            "message": "It has been open for 10 minutes.",
            "presentation": "alert",
            "level": "warning",
            "timeout": 60,
        },
    },
    "banner": {
        "page": "living",
        "notify": {
            "title": "Laundry is ready",
            "message": "The washing machine has finished.",
            "presentation": "banner",
            "timeout": 60,
        },
    },
    "shade": {"page": "living", "tap": (963, 24)},
    "theme-rpi": {"page": "living", "theme": "rpi", "position": "bottom"},
    "theme-slate-light": {"page": "living", "theme": "slate-light"},
    "theme-slate-amber": {"page": "living", "theme": "slate-amber"},
    "theme-slate-indigo": {"page": "living", "theme": "slate-indigo"},
}


class Tablet:
    """The emulator, over adb. Positions are in dp."""

    def __init__(self, serial: str, server: str) -> None:
        self.adb = [os.environ.get("ADB", "adb"), "-s", serial]
        self.server = server

    def run(self, *args: str) -> bytes:
        return subprocess.run([*self.adb, *args], capture_output=True, timeout=60, check=True).stdout

    def launch(self) -> None:
        start = f"am start --windowingMode 1 -n {PACKAGE}/.MainActivity --es server {self.server}"
        self.run("shell", f"am force-stop {PACKAGE}; {start}")
        time.sleep(4.5)

    def tap(self, x: float, y: float, wait: float = 1.5) -> None:
        self.run("shell", f"input tap {int(x * PIXELS_PER_DP)} {int(y * PIXELS_PER_DP)}")
        time.sleep(wait)

    def picture(self) -> Image.Image:
        return Image.open(io.BytesIO(self.run("exec-out", "screencap", "-p"))).convert("RGB")


def failed(picture: Image.Image) -> bool:
    """Whether the page drew the red triangle, or nothing at all yet."""
    middle = picture.crop((1220, 740, 1340, 860))
    red = sum(count for count, (r, g, b) in middle.getcolors(middle.width * middle.height) if r > 220 and g < 40 and b < 40)
    few_colours = picture.resize((64, 40)).getcolors(12) is not None
    return red > 150 or few_colours


def framed(picture: Image.Image) -> Image.Image:
    """[picture] in a plain tablet frame with see-through corners, for light and dark pages alike."""
    bezel, outer, inner, scale = 26, 46, 20, 4
    width, height = PICTURE_SIZE
    size = (width + 2 * bezel, height + 2 * bezel)
    big = Image.new("RGBA", (size[0] * scale, size[1] * scale))
    ImageDraw.Draw(big).rounded_rectangle(
        (0, 0, big.width - 1, big.height - 1), outer * scale, fill="#15181a", outline="#4b5257", width=2 * scale
    )
    frame = big.resize(size, Image.Resampling.LANCZOS)
    mask = Image.new("L", (width * scale, height * scale))
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, mask.width - 1, mask.height - 1), inner * scale, fill=255)
    screen = picture.resize(PICTURE_SIZE, Image.Resampling.LANCZOS)
    frame.paste(screen, (bezel, bezel), mask.resize(PICTURE_SIZE, Image.Resampling.LANCZOS))
    return frame


def save(picture: Image.Image, name: str) -> None:
    path = OUT / f"player-{name}.png"
    framed(picture).save(path, optimize=True)
    print(f"{path.name} ({path.stat().st_size // 1024} KB)", flush=True)


def pair(demo: Demo, tablet: Tablet) -> None:
    """Pairs a tablet that is not paired yet, and takes the picture of its code first."""
    tablet.launch()
    waiting = [player for player in demo.call("GET", "/players") if player["online"] and player.get("pairingCode")]
    if not waiting:
        return
    save(tablet.picture(), "pairing")
    body = {"code": waiting[0]["pairingCode"], "screenId": SCREEN_ID, "name": "Living room tablet"}
    demo.call("POST", "/pair", body)
    time.sleep(3)


def docs_screen(base: dict, page: dict, slot: str, shot: dict) -> tuple[dict, int]:
    """The demo screen with [page] at [slot] in the navigation bar, and the index of that place."""
    screen = copy.deepcopy(base)
    index = next(i for i, item in enumerate(NAV) if item[0] == slot)
    screen["pages"] = [
        page if i == index else {"id": f"nav-{page_id}", "title": title, "icon": icon, "tiles": []}
        for i, (page_id, title, icon) in enumerate(NAV)
    ]
    if page["id"] in ("living", "rooms", "extras"):
        screen["grid"] = GRID
    theme = shot.get("theme", "slate")
    screen["settings"].update(theme=theme, darkTheme=theme, standbyMinutes=0)
    screen["navBar"]["position"] = shot.get("position", "left")
    screen["topBar"].update(wifi=True, battery=True)
    screen["homePage"] = screen["pages"][1 if index == 0 else 0]["id"]
    return screen, index


def capture(demo: Demo, tablet: Tablet, base: dict, pages: dict[str, dict], name: str) -> bool:
    shot = SHOTS[name]
    page = copy.deepcopy(pages[shot["page"]])
    screen, index = docs_screen(base, page, shot.get("slot", page["id"]), shot)
    demo.call("PUT", f"/screens/{SCREEN_ID}", screen)

    def open_page(at: int, wait: float) -> None:
        if shot.get("position") == "bottom":
            width = 1280 / (len(NAV) + 1)
            tablet.tap(width * (at + 0.5), 750, wait=wait)
        else:
            tablet.tap(52, 48 + 88 * at + 44, wait=wait)

    for _ in range(3):
        # An empty page first: the app reopens the page it was on, and a full one is what fails to draw.
        tablet.launch()
        open_page(1 if index == 0 else 0, wait=0.8)
        open_page(index, wait=1.8)
        time.sleep(shot.get("wait", 0))
        if "tap" in shot:
            tablet.tap(*shot["tap"])
        if "notify" in shot:
            demo.call("POST", "/notifications", {**shot["notify"], "all": True, "wake": False})
            time.sleep(2)
        picture = tablet.picture()
        if not failed(picture):
            save(picture, name)
            return True
    print(f"player-{name}.png: the page did not draw", file=sys.stderr)
    return False


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("names", nargs="*", metavar="picture", help=f"any of: {', '.join(SHOTS)} (default: all)")
    parser.add_argument("--serial", default="emulator-5554", help="adb serial of the emulator")
    parser.add_argument("--ingress", default="http://127.0.0.1:18099", help="the demo server's editor address")
    parser.add_argument("--server", default="127.0.0.1:18100", help="the address the tablet app connects to")
    args = parser.parse_args()
    unknown = [name for name in args.names if name not in SHOTS]
    if unknown:
        parser.error(f"unknown picture: {', '.join(unknown)}")

    demo = Demo(args.ingress)
    tablet = Tablet(args.serial, args.server)
    size = tablet.picture().size
    if size != FULL_SIZE:
        parser.error(f"the device is {size[0]}x{size[1]}, not {FULL_SIZE[0]}x{FULL_SIZE[1]}")
    OUT.mkdir(parents=True, exist_ok=True)
    pair(demo, tablet)
    original = demo.screen()
    pages = docs_pages(original)
    try:
        results = [capture(demo, tablet, original, pages, name) for name in args.names or SHOTS]
    finally:
        demo.call("PUT", f"/screens/{SCREEN_ID}", original)
    return 0 if all(results) else 1


if __name__ == "__main__":
    raise SystemExit(main())
