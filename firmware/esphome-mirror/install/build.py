"""Builds the install page: one firmware image and one entry on the page for every file in ../boards.

    python -m pip install esphome==2026.7.3
    python install/build.py --site https://shaffer-softworks.github.io/remote-screens

Run it with the Python that has ESPHome. The page ends up in install/dist, with everything it needs, and has to be served
over https, or from localhost, as browsers only let such a page use USB. [--site] is where it will be: panels look for
updates there, so it is part of the firmware.
"""

import argparse
import base64
import hashlib
import html
import importlib.metadata
import io
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile

import requests
import yaml

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
REPOSITORY = ROOT.parent.parent
SOURCES = "https://github.com/Shaffer-Softworks/remote-screens"

ESPHOME = "2026.7.3"
WEB_TOOLS = "10.5.2"
WEB_TOOLS_SHA512 = "i5qsHv1bnrb/9gmKEN7qIaDTMOMy6OctrgFVXStrU2s79erY2Z7IKydveNk0eDhQTarfwyR4eXspOUIF6kYawg=="

BOARD_KEYS = {"maker", "name", "screen", "link", "tested"}
OPTIONAL_BOARD_KEYS = {"look_for"}

# The chip that an image is for is in its own header, so nobody has to write it down.
CHIP_AT = 12
CHIPS = {0: "ESP32", 2: "ESP32-S2", 5: "ESP32-C3", 9: "ESP32-S3", 13: "ESP32-C6", 18: "ESP32-P4", 23: "ESP32-C5"}
IMAGE_MAGIC = 0xE9


class BoardLoader(yaml.SafeLoader):
    """Reads ESPHome's files without following its own tags, such as !secret and !include."""


BoardLoader.add_multi_constructor("!", lambda loader, suffix, node: None)


def read_board(path: Path) -> dict:
    board = (yaml.load(path.read_text(), Loader=BoardLoader) or {}).get(".board")
    if not isinstance(board, dict):
        raise SystemExit(f"{path.name} has no .board")
    missing = BOARD_KEYS - board.keys()
    unknown = board.keys() - BOARD_KEYS - OPTIONAL_BOARD_KEYS
    if missing or unknown:
        raise SystemExit(f"{path.name}: .board lacks {sorted(missing)} and does not know {sorted(unknown)}")
    if not isinstance(board["tested"], bool):
        raise SystemExit(f"{path.name}: tested is true or false")
    if not board["link"].startswith("https://"):
        raise SystemExit(f"{path.name}: link starts with https://")
    return {"id": path.stem, **board}


def configuration(board: dict, site: str, version: str) -> dict:
    """What ESPHome builds for [board]. JSON is YAML too, except for the includes, which are filled in later."""
    return {
        "substitutions": {"board_id": board["id"], "board_name": board["name"], "site": site, "version": version},
        "external_components": [
            {"source": {"type": "local", "path": str(ROOT / "components")}, "components": ["remote_screens_mirror"]}
        ],
    }


def compile_board(board: dict, site: str, version: str, work: Path) -> Path:
    folder = work / board["id"]
    folder.mkdir(parents=True, exist_ok=True)
    parts = [ROOT / "boards" / f"{board['id']}.yaml", ROOT / "common/panel.yaml", ROOT / "common/ready-made.yaml"]
    lines = [f"{key}: {json.dumps(value)}" for key, value in configuration(board, site, version).items()]
    lines += ["packages:"] + [f"  {part.stem}: !include {json.dumps(str(part))}" for part in parts]
    (folder / "panel.yaml").write_text("\n".join(lines) + "\n")
    log = folder / "build.log"
    with log.open("w") as out:
        done = subprocess.run(
            [sys.executable, "-m", "esphome", "compile", "panel.yaml"], cwd=folder, stdout=out, stderr=out, check=False
        )
    if done.returncode != 0:
        raise SystemExit(f"{board['id']} was not built, see {log}")
    return folder / ".esphome/build/remote-screens"


def one(build: Path, name: str) -> Path:
    found = sorted(build.rglob(name))
    if not found:
        raise SystemExit(f"{build} has no {name}")
    return found[0]


def chip_family(image: bytes) -> str:
    number = int.from_bytes(image[CHIP_AT : CHIP_AT + 2], "little")
    if image[0] != IMAGE_MAGIC or number not in CHIPS:
        raise SystemExit(f"This is not an image for a known chip ({number})")
    return CHIPS[number]


def manifest(board: dict, chip: str, update: bytes, version: str) -> dict:
    """Read by the install page and, for updates, by the panels themselves."""
    return {
        "name": f"Remote Screens for {board['maker']} {board['name']}",
        "version": version,
        "home_assistant_domain": "esphome",
        "new_install_prompt_erase": True,
        "builds": [
            {
                "chipFamily": chip,
                "parts": [{"path": "firmware.factory.bin", "offset": 0}],
                "ota": {"path": "firmware.ota.bin", "md5": hashlib.md5(update).hexdigest(), "release_url": SOURCES},
            }
        ],
    }


def pack_source(build: Path, folder: Path, target: Path) -> None:
    """The source that the image was built from, which ESPHome's licence asks for next to the image."""
    parts = {f"remote-screens/{name}": ROOT / name for name in ("boards", "common", "components", "install/build.py")}
    parts |= {f"build/{name}": build / name for name in ("src", "CMakeLists.txt", "dependencies.lock", "partitions.csv")}
    parts |= {f"build/{settings.name}": settings for settings in build.glob("sdkconfig*")}
    parts["panel.yaml"] = folder / "panel.yaml"

    # Where this computer keeps its files is nobody's business, and of no use elsewhere.
    places = {str(place).encode(): name for place, name in ((ROOT, b"remote-screens"), (folder.resolve(), b"work"))}
    with tarfile.open(target, "w:gz") as archive:
        for name, part in parts.items():
            for file in sorted(part.rglob("*")) if part.is_dir() else [part]:
                if not file.is_file() or "__pycache__" in file.parts:
                    continue
                content = file.read_bytes()
                for place, instead in places.items():
                    content = content.replace(place, instead)
                inside = Path("source") / name / file.relative_to(part) if part.is_dir() else Path("source") / name
                entry = tarfile.TarInfo(str(inside))
                entry.size = len(content)
                archive.addfile(entry, io.BytesIO(content))


def fetch_web_tools(output: Path) -> None:
    address = f"https://registry.npmjs.org/esp-web-tools/-/esp-web-tools-{WEB_TOOLS}.tgz"
    answer = requests.get(address, timeout=60)
    answer.raise_for_status()
    packed = answer.content
    if base64.b64encode(hashlib.sha512(packed).digest()).decode() != WEB_TOOLS_SHA512:
        raise SystemExit("esp-web-tools is not the expected file")
    target = output / "esp-web-tools"
    target.mkdir()
    with tarfile.open(fileobj=io.BytesIO(packed)) as archive:
        for entry in archive.getmembers():
            path = Path(entry.name)
            if entry.isfile() and (path.parent == Path("package/dist/web") or entry.name == "package/LICENSE"):
                (target / path.name).write_bytes(archive.extractfile(entry).read())


def board_choice(board: dict) -> str:
    text = {key: html.escape(str(value)) for key, value in board.items()}
    mark = "" if board["tested"] else '<span class="untested">Untested</span>'
    look_for = f"<small>{text['look_for']}</small>" if "look_for" in board else ""
    return f"""
        <label class="board">
          <input type="radio" name="board" value="{text['id']}" data-tested="{str(board['tested']).lower()}" />
          <span>
            <strong>{text['maker']} {text['name']}</strong> {mark}
            <small>{text['screen']}, {text['chip']}. <a href="{text['link']}" rel="noreferrer" target="_blank">What it looks like</a></small>
            {look_for}
          </span>
        </label>"""


def write_page(boards: list[dict], version: str, output: Path) -> None:
    page = (HERE / "index.html").read_text()
    in_order = sorted(boards, key=lambda board: (not board["tested"], board["maker"], board["name"]))
    sources = "".join(
        f'<li><a href="{html.escape(board["id"])}/source.tar.gz">{html.escape(board["maker"])} {html.escape(board["name"])}</a></li>'
        for board in in_order
    )
    for mark, text in {
        "<!-- boards -->": "".join(map(board_choice, in_order)),
        "<!-- sources -->": sources,
        "<!-- version -->": html.escape(version),
        "<!-- esphome -->": ESPHOME,
    }.items():
        if mark not in page:
            raise SystemExit(f"index.html has no {mark}")
        page = page.replace(mark, text)
    (output / "index.html").write_text(page)


def main() -> None:
    arguments = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    arguments.add_argument("--site", required=True, help="where the page will be: https://, or http://127.0.0.1:8000 for a try")
    arguments.add_argument("--output", type=Path, default=HERE / "dist")
    arguments.add_argument("--work", type=Path, default=HERE / "work", help="keeps what ESPHome builds, for the next time")
    chosen = arguments.parse_args()

    site = chosen.site.rstrip("/")
    if not site.startswith(("https://", "http://127.0.0.1:")):
        raise SystemExit("--site starts with https://, or panels could be given other firmware on the way")
    if (installed := importlib.metadata.version("esphome")) != ESPHOME:
        raise SystemExit(f"This needs ESPHome {ESPHOME}, not {installed}")

    version = (REPOSITORY / "addon/VERSION").read_text().strip()
    boards = [read_board(path) for path in sorted((ROOT / "boards").glob("*.yaml"))]
    output, work = chosen.output.resolve(), chosen.work.resolve()
    if output.exists():
        if not (output / "index.html").exists() and any(output.iterdir()):
            raise SystemExit(f"{output} holds something else")
        shutil.rmtree(output)
    output.mkdir(parents=True)

    fetch_web_tools(output)
    for board in boards:
        print(f"Building {board['id']}", flush=True)
        build = compile_board(board, site, version, work)
        folder = output / board["id"]
        folder.mkdir()
        update = one(build, "firmware.ota.bin").read_bytes()
        board["chip"] = chip_family(update)
        (folder / "firmware.ota.bin").write_bytes(update)
        shutil.copy(one(build, "firmware.factory.bin"), folder)
        (folder / "manifest.json").write_text(json.dumps(manifest(board, board["chip"], update, version), indent=2) + "\n")
        pack_source(build, work / board["id"], folder / "source.tar.gz")

    shutil.copy(HERE / "logo.svg", output)
    shutil.copy(REPOSITORY / "LICENSE", output / "remote-screens-LICENSE")
    licence = next(file for file in importlib.metadata.files("esphome") if file.name == "LICENSE")
    shutil.copy(licence.locate(), output / "ESPHome-LICENSE")
    write_page(boards, version, output)
    print(f"The page is in {output}")


if __name__ == "__main__":
    main()
