#!/usr/bin/env python3
"""Backs up, flashes and restores the Sunton ESP32-3248S035C over USB.

Run it with ESP-IDF loaded, which brings esptool:

    python tools/sunton.py backup  --port <port> --folder ~/remote-screens-backups
    python tools/sunton.py check   --image <backup.bin>
    python tools/sunton.py flash   --port <port> --image <backup.bin> --build board/build
    python tools/sunton.py restore --port <port> --image <backup.bin>

Nothing is written to a board unless a checked backup of that same board is given. A backup holds the Wi-Fi password and
the keys of the firmware in it, so it is only readable by its owner, and nothing here prints what is inside.
"""

import argparse
import hashlib
import json
import os
import struct
import sys
import tempfile
import time

CHIP = "esp32"
FLASH_BYTES = 4 * 1024 * 1024

# The board's USB chip sometimes loses a byte on its way to the computer, so long transfers never finish. Everything goes
# in pieces that are checked one by one, and a piece that fails is done again.
BAUD = 230400
READ_PIECE = 16 * 1024
WRITE_PIECE = 256 * 1024
ATTEMPTS = 8

EXPECTED_NAME = "porch-panel-35"

PARTITION_TABLE = 0x8000
PARTITION_BYTES = 32
PARTITION_COUNT = 95
PARTITION_MAGIC = b"\xaa\x50"
APP_PARTITION = 0
OTA_DATA = (1, 0)
FIRST_OTA_SLOT = 0x10
DESCRIPTION_OFFSET = 0x20
DESCRIPTION_MAGIC = 0xABCD5432
BOOTLOADER = 0x1000
IMAGE_MAGIC = 0xE9


class Refused(Exception):
    """The board or the file is not what it should be, so nothing is done."""


class Link:
    """The board's own flashing program, through the parts of esptool."""

    def __init__(self, port):
        self.port = port
        self.chip = None

    def open(self):
        from esptool.targets import ESP32ROM

        self.close()
        rom = ESP32ROM(self.port, 115200)
        rom.connect()
        self.chip = rom.run_stub()
        self.chip.change_baud(BAUD)
        self.chip.flash_spi_attach(0)
        self.chip.flash_set_parameters(FLASH_BYTES)

    def close(self, restart=False):
        if self.chip is None:
            return
        if restart:
            self.chip.hard_reset()
        self.chip._port.close()
        self.chip = None

    def again(self, action):
        """Does [action] with the board, connecting afresh after each failure."""
        problem = None
        for _ in range(ATTEMPTS):
            try:
                if self.chip is None:
                    self.open()
                return action(self.chip)
            except Exception as failure:  # esptool raises its own kinds, and those of the serial port
                problem = failure
                self.close()
                time.sleep(1)
        raise Refused(f"the board stopped answering: {str(problem)[-200:]}")

    def identify(self):
        found = self.again(
            lambda chip: {
                "chip": chip.get_chip_description().split(" ")[0],
                "flash": f"{1 << (chip.flash_id() >> 16 & 0xFF) >> 20}MB",
                "mac": ":".join(f"{part:02x}" for part in chip.read_mac()),
                "psram": any("PSRAM" in feature for feature in chip.get_chip_features()),
            }
        )
        return found

    def read(self, offset, size):
        """Reads a piece. The board sends a checksum with it, and esptool compares that."""
        return self.again(lambda chip: chip.read_flash(offset, size))

    def checksum(self, offset, size):
        """The MD5 that the board itself works out of its flash."""
        return self.again(lambda chip: chip.flash_md5sum(offset, size))

    def write(self, offset, data):
        import esptool

        def attempt(_):
            # esptool compares the checksum of what it wrote. "keep" leaves the flash settings in a bootloader alone.
            self.close()
            with tempfile.NamedTemporaryFile() as file:
                file.write(data)
                file.flush()
                keep = ["--flash_mode", "keep", "--flash_freq", "keep", "--flash_size", "keep"]
                common = ["--chip", CHIP, "-p", self.port, "-b", str(BAUD), "--after", "no_reset"]
                esptool.main([*common, "write_flash", *keep, hex(offset), file.name])

        self.again(attempt)


def connect(port):
    return Link(port)


def expect_sunton(board):
    if not board["chip"].startswith(("ESP32-D0", "ESP32-U4")) or board["flash"] != "4MB" or board["psram"]:
        raise Refused(f"not a plain ESP32 with 4 MB of flash and no PSRAM: {board['chip']}, {board['flash']}")


def text(raw):
    return raw.split(b"\0")[0].decode("latin-1")


def partitions(image):
    found = []
    for index in range(PARTITION_COUNT):
        at = PARTITION_TABLE + index * PARTITION_BYTES
        entry = image[at : at + PARTITION_BYTES]
        if entry[:2] != PARTITION_MAGIC:
            break
        kind, subtype, offset, size = struct.unpack("<BBII", entry[2:12])
        found.append({"name": text(entry[12:28]), "kind": kind, "subtype": subtype, "offset": offset, "size": size})
    return found


def active_slot(image, table):
    """The OTA slot that starts, or None when the board has never been updated."""
    slots = [part for part in table if part["kind"] == APP_PARTITION and part["subtype"] >= FIRST_OTA_SLOT]
    data = next((part for part in table if (part["kind"], part["subtype"]) == OTA_DATA), None)
    if not slots or data is None:
        return None
    numbers = [struct.unpack("<I", image[data["offset"] + sector : data["offset"] + sector + 4])[0] for sector in (0, 0x1000)]
    numbers = [number for number in numbers if number not in (0, 0xFFFFFFFF)]
    return slots[(max(numbers) - 1) % len(slots)] if numbers else slots[0]


def apps(image, table):
    """The programs in the image, by the description each carries."""
    found = []
    for part in table:
        at = part["offset"]
        if part["kind"] != APP_PARTITION or image[at : at + 1] != bytes([IMAGE_MAGIC]):
            continue
        description = image[at + DESCRIPTION_OFFSET : at + DESCRIPTION_OFFSET + 144]
        if struct.unpack("<I", description[:4])[0] != DESCRIPTION_MAGIC:
            continue
        found.append({"slot": part["name"], "name": text(description[48:80]), "version": text(description[16:48])})
    return found


def check(path, name=EXPECTED_NAME):
    """Proves that the file is a whole flash that starts the program called [name]."""
    with open(path, "rb") as file:
        image = file.read()
    if len(image) != FLASH_BYTES:
        raise Refused(f"the backup has {len(image)} bytes, not {FLASH_BYTES}")
    if image[BOOTLOADER] != IMAGE_MAGIC:
        raise Refused("the backup has no bootloader")
    table = partitions(image)
    if not table or any(part["offset"] + part["size"] > FLASH_BYTES for part in table):
        raise Refused("the backup has no usable partition table")
    programs = apps(image, table)
    active = active_slot(image, table)
    starting = [app for app in programs if active is None or app["slot"] == active["name"]]
    if not any(app["name"] == name for app in starting):
        raise Refused(f"the program that starts is not {name}: {[app['name'] for app in programs]}")
    return {"sha256": hashlib.sha256(image).hexdigest(), "programs": programs, "starts": starting[0]["slot"]}


def note_path(image):
    return image + ".json"


def backup(port, folder, name):
    os.makedirs(folder, mode=0o700, exist_ok=True)
    os.umask(0o077)
    link = connect(port)
    try:
        board = link.identify()
        expect_sunton(board)
        image = b"".join(link.read(offset, READ_PIECE) for offset in range(0, FLASH_BYTES, READ_PIECE))
        # A second look at the same flash, by the board itself.
        agrees = hashlib.md5(image).hexdigest() == link.checksum(0, FLASH_BYTES)
    finally:
        link.close(restart=True)
    if not agrees:
        raise Refused("what was read differs from what the board says it holds")
    path = os.path.join(folder, f"sunton-{name}-{time.strftime('%Y-%m-%d-%H%M%S')}.bin")
    with open(path, "wb") as file:
        file.write(image)
    found = check(path, name)
    with open(note_path(path), "w") as file:
        json.dump({**board, **found, "name": name}, file, indent=2)
    return path, {**board, **found}


def matching_backup(link, image):
    """Checks the backup, and that it came from this board."""
    with open(note_path(image)) as file:
        note = json.load(file)
    if check(image, note["name"])["sha256"] != note["sha256"]:
        raise Refused("the backup has changed since it was made")
    board = link.identify()
    expect_sunton(board)
    if board["mac"] != note["mac"]:
        raise Refused(f"this board is {board['mac']}, but the backup is of {note['mac']}")


def write_all(link, parts):
    """Writes what differs of each (offset, data), and has the board check all of it."""
    for offset, data in parts:
        for start in range(0, len(data), WRITE_PIECE):
            piece = data[start : start + WRITE_PIECE]
            if link.checksum(offset + start, len(piece)) != hashlib.md5(piece).hexdigest():
                link.write(offset + start, piece)
        if link.checksum(offset, len(data)) != hashlib.md5(data).hexdigest():
            raise Refused(f"the board does not hold what was written at {offset:#x}")


def write_to(port, image, parts):
    link = connect(port)
    try:
        matching_backup(link, image)
        write_all(link, parts)
    finally:
        link.close(restart=True)


def flash(port, image, build):
    with open(os.path.join(build, "flasher_args.json")) as file:
        plan = json.load(file)
    if plan["extra_esptool_args"]["chip"] != CHIP:
        raise Refused("the build is for another chip")
    parts = []
    for offset, name in plan["flash_files"].items():
        with open(os.path.join(build, name), "rb") as file:
            parts.append((int(offset, 0), file.read()))
    write_to(port, image, parts)


def restore(port, image):
    with open(image, "rb") as file:
        write_to(port, image, [(0, file.read())])


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("step", choices=["backup", "check", "flash", "restore"])
    parser.add_argument("--port")
    parser.add_argument("--folder")
    parser.add_argument("--image")
    parser.add_argument("--build")
    parser.add_argument("--name", default=EXPECTED_NAME, help="the program the backup has to hold")
    options = parser.parse_args()
    needed = {"backup": ["port", "folder"], "check": ["image"], "flash": ["port", "image", "build"], "restore": ["port", "image"]}
    missing = [name for name in needed[options.step] if not getattr(options, name)]
    if missing:
        parser.error(f"{options.step} needs --{' and --'.join(missing)}")
    try:
        if options.step == "backup":
            path, found = backup(options.port, os.path.expanduser(options.folder), options.name)
            print(json.dumps({"backup": path, **found}, indent=2))
        elif options.step == "check":
            print(json.dumps(check(options.image, options.name), indent=2))
        elif options.step == "flash":
            flash(options.port, options.image, options.build)
            print("flashed")
        else:
            restore(options.port, options.image)
            print("restored and verified")
    except (Refused, OSError, KeyError, ValueError) as problem:
        sys.exit(f"stopped: {problem}")


if __name__ == "__main__":
    main()
