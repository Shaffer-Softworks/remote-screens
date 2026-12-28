#!/usr/bin/env python3
"""The made-up home of the documentation pictures, for a demo server (see docs/SCREENSHOTS.md).

    python3 tools/docs_demo_layout.py    # fill the editor's demo home before tools/capture_screenshots.mjs

tools/capture_player_screenshots.py uses the same pages.
"""

from __future__ import annotations

import argparse
import copy
import json
import urllib.request
from pathlib import Path

SCREEN_ID = "demo"
HOME_PAGE = Path(__file__).resolve().parent / "docs_home_page.json"

# The navigation bar of every picture: id, title, icon.
NAV = [
    ("home", "Home", "home"),
    ("living", "Living room", "sofa"),
    ("climate", "Climate", "thermostat"),
    ("music", "Music", "music"),
    ("lights", "Lights", "lightbulb-group"),
    ("cameras", "Cameras", "cctv"),
    ("security", "Security", "shield-home"),
]


def full_page(page_id: str, title: str, icon: str, **tile: object) -> dict:
    return {"id": page_id, "title": title, "icon": icon, "tiles": [{"id": f"{page_id}-1", "full": True, **tile}]}


PANELS = {
    page["id"]: page
    for page in [
        full_page("lights", "Lights", "lightbulb-group", kind="lights"),
        full_page("blinds", "Blinds", "blinds", kind="blinds"),
        full_page("security", "Security", "shield-home", kind="security"),
        full_page("energy", "Energy now", "lightning-bolt", kind="energy"),
        full_page("energy_dashboard", "Energy", "chart-box", kind="energy_dashboard"),
        full_page("vacuum", "Vacuum", "robot-vacuum", kind="vacuum", entityId="vacuum.robot"),
        full_page("calendar", "Calendar", "calendar", entityId="calendar.family"),
        full_page(
            "cameras",
            "Cameras",
            "cctv",
            kind="cameras",
            options={"cameras": "camera.front_door=Front door;camera.driveway=Driveway"},
        ),
        full_page(
            "alarm",
            "Alarm",
            "shield-home",
            entityId="alarm_control_panel.house",
            options={
                "zones": "alarm_control_panel.basement=Basement;"
                "alarm_control_panel.upstairs=Upstairs;alarm_control_panel.garage=Garage"
            },
        ),
    ]
}

# Pages of tiles, on a grid of 6 by 4: entity or kind, column, row, width, height, more.
GRID = {"cols": 6, "rows": 4}
LIVING_TILES = [
    ("light.living_room", 0, 0, 2, 1, {}),
    ("light.table_lamp", 2, 0, 1, 1, {}),
    ("light.kitchen", 3, 0, 1, 1, {}),
    ("weather.home", 4, 0, 2, 2, {"name": "Weather"}),
    ("climate.living_room", 0, 1, 2, 2, {}),
    ("media_player.living_room", 2, 1, 2, 2, {}),
    ("lock.front_door", 4, 2, 1, 1, {}),
    ("cover.living_room_curtains", 5, 2, 1, 1, {}),
    ("scene.movie_night", 0, 3, 1, 1, {}),
    ("switch.coffee_machine", 1, 3, 1, 1, {}),
    ("sensor.kitchen_temperature", 2, 3, 1, 1, {}),
    ("fan.bedroom", 3, 3, 1, 1, {}),
    ("vacuum.robot", 4, 3, 1, 1, {}),
    ("person.sam", 5, 3, 1, 1, {}),
]
ROOMS_TILES = [
    ("cover.living_room_curtains", 0, 0, 3, 1, {}),
    ("fan.bedroom", 3, 0, 3, 1, {}),
    ("sensor.kitchen_temperature", 0, 1, 3, 3, {"options": {"graph": "true"}}),
    ("map", 3, 1, 3, 3, {}),
]

NOTIFICATIONS = [
    {"title": "Laundry is ready", "message": "The washing machine has finished.", "presentation": "banner"},
    {"title": "Garage door is open", "message": "It has been open for 10 minutes.", "presentation": "alert", "level": "warning"},
    {"title": "Water leak in the basement", "message": "Check the boiler room.", "presentation": "alert", "level": "danger"},
]


class Demo:
    """The demo server's editor API."""

    def __init__(self, base: str) -> None:
        self.base = base.rstrip("/")

    def call(self, method: str, path: str, body: object = None) -> object:
        data = None if body is None else json.dumps(body).encode()
        request = urllib.request.Request(
            f"{self.base}/api{path}", data=data, method=method, headers={"Content-Type": "application/json"}
        )
        with urllib.request.urlopen(request, timeout=20) as response:
            text = response.read()
        return json.loads(text) if text else None

    def screen(self) -> dict:
        screens = self.call("GET", "/layout")["screens"]
        return next(screen for screen in screens if screen["id"] == SCREEN_ID)


def grid_page(page_id: str, title: str, icon: str, tiles: list[tuple]) -> dict:
    """A page of [tiles]. A name without a dot is a kind of tile that needs no entity."""
    return {
        "id": page_id,
        "title": title,
        "icon": icon,
        "tiles": [
            {
                "id": f"{page_id}-{index}",
                "entityId" if "." in what else "kind": what,
                "col": col, "row": row, "w": width, "h": height, **more,
            }
            for index, (what, col, row, width, height, more) in enumerate(tiles)
        ],
    }


def docs_pages(screen: dict) -> dict[str, dict]:
    """Every page the pictures use, by id: those of the demo [screen], the panels, and a linked Home page."""
    pages = {page["id"]: page for page in screen["pages"]} | PANELS
    pages["home"] = json.loads(HOME_PAGE.read_text())
    pages["living"] = grid_page("living", "Living room", "sofa", LIVING_TILES)
    pages["rooms"] = grid_page("rooms", "Rooms", "floor-plan", ROOMS_TILES)
    # The demo's own page of 12 tiles fills the grid when each is two wide.
    for index, tile in enumerate(pages["extras"]["tiles"]):
        tile.update(col=index % 3 * 2, row=index // 3, w=2, h=1)
    return pages


def dressed(screen: dict, name: str, theme: str, pages: list[dict]) -> dict:
    result = copy.deepcopy(screen)
    result.update(name=name, pages=copy.deepcopy(pages), homePage=pages[0]["id"])
    result["grid"] = GRID
    result["settings"].update(theme=theme, darkTheme=theme)
    result["navBar"]["position"] = "left"
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--ingress", default="http://127.0.0.1:18099", help="the demo server's editor address")
    demo = Demo(parser.parse_args().ingress)
    base = demo.screen()
    pages = docs_pages(base)
    main_ids = ["home", "living", "rooms", "thermostat", "music", "lights", "vacuum", "energy_dashboard", "extras"]
    demo.call("PUT", f"/screens/{SCREEN_ID}", dressed(base, "Living room tablet", "slate", [pages[i] for i in main_ids]))
    have = {screen["name"] for screen in demo.call("GET", "/layout")["screens"]}
    others = {"Kitchen wall": ("slate-light", ["living", "extras"]), "Hallway panel": ("slate-amber", ["alarm", "cameras", "blinds", "security"])}
    for name, (theme, ids) in others.items():
        if name not in have:
            screen = dressed(base, name, theme, [pages[i] for i in ids])
            body = {"kind": "remote-screens.screen", "schemaVersion": 2, "screen": screen}
            demo.call("POST", "/screens/import", body)
    sent = {entry["title"] for entry in demo.call("GET", "/notifications/log")["entries"]}
    for notification in NOTIFICATIONS:
        if notification["title"] not in sent:
            demo.call("POST", "/notifications", {**notification, "all": True, "wake": False, "timeout": 5})
    print("screens:", ", ".join(screen["name"] for screen in demo.call("GET", "/layout")["screens"]))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
