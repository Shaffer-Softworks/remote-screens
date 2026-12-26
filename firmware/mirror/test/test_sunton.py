"""Checks tools/sunton.py without a board: which backups it accepts, and that it writes nothing to the wrong one."""

import hashlib
import json
import os
import struct
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "tools"))
import sunton  # noqa: E402

BOARD = {"chip": "ESP32-D0WD-V3", "flash": "4MB", "mac": "aa:bb:cc:00:11:22", "psram": False}


def image(names=("porch-panel-35", "older"), sequence=(1, 0xFFFFFFFF)):
    raw = bytearray(b"\xff" * sunton.FLASH_BYTES)
    raw[sunton.BOOTLOADER] = sunton.IMAGE_MAGIC
    table = [("otadata", 1, 0, 0x9000, 0x2000), ("app0", 0, 0x10, 0x10000, 0x1C0000), ("app1", 0, 0x11, 0x1D0000, 0x1C0000)]
    for index, (name, kind, subtype, offset, size) in enumerate(table):
        at = sunton.PARTITION_TABLE + index * 32
        raw[at : at + 32] = b"\xaa\x50" + struct.pack("<BBII", kind, subtype, offset, size) + name.encode().ljust(16, b"\0") + bytes(4)
    for sector, number in zip((0x9000, 0xA000), sequence):
        raw[sector : sector + 4] = struct.pack("<I", number)
    for name, offset in zip(names, (0x10000, 0x1D0000)):
        raw[offset] = sunton.IMAGE_MAGIC
        description = struct.pack("<I", sunton.DESCRIPTION_MAGIC) + bytes(12) + b"2026.7.3".ljust(32, b"\0") + name.encode().ljust(32, b"\0")
        raw[offset + 0x20 : offset + 0x20 + 144] = description.ljust(144, b"\0")
    return bytes(raw)


class FakeLink:
    """A board whose flash is a bytearray."""

    def __init__(self, board, flash):
        self.board = board
        self.flash = bytearray(flash)
        self.writes = []
        self.restarts = 0

    def identify(self):
        return dict(self.board)

    def read(self, offset, size):
        return bytes(self.flash[offset : offset + size])

    def checksum(self, offset, size):
        return hashlib.md5(self.flash[offset : offset + size]).hexdigest()

    def write(self, offset, data):
        self.writes.append(offset)
        self.flash[offset : offset + len(data)] = data

    def close(self, restart=False):
        self.restarts += restart


class SuntonTest(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.link = FakeLink(BOARD, image())
        real = sunton.connect
        sunton.connect = lambda port: self.link
        self.addCleanup(lambda: setattr(sunton, "connect", real))

    def saved(self):
        return sunton.backup("port", self.folder.name, sunton.EXPECTED_NAME)[0]

    def build(self, chip="esp32"):
        with open(os.path.join(self.folder.name, "app.bin"), "wb") as file:
            file.write(b"test" * 100000)
        with open(os.path.join(self.folder.name, "flasher_args.json"), "w") as file:
            json.dump({"extra_esptool_args": {"chip": chip}, "flash_files": {"0x10000": "app.bin"}}, file)
        return self.folder.name

    def refuses(self, action):
        with self.assertRaises(sunton.Refused):
            action()
        self.assertEqual([], self.link.writes)

    def test_a_backup_is_whole_and_private(self):
        path = self.saved()
        with open(path, "rb") as file:
            self.assertEqual(image(), file.read())
        self.assertEqual(0o600, os.stat(path).st_mode & 0o777)
        self.assertEqual(1, self.link.restarts)

    def test_a_backup_that_differs_from_the_board_is_refused(self):
        self.link.checksum = lambda offset, size: "other"
        self.refuses(self.saved)

    def test_the_slot_that_starts_decides(self):
        cases = [((1, 0xFFFFFFFF), True), ((1, 2), False), ((3, 2), True), ((0xFFFFFFFF, 0xFFFFFFFF), True)]
        for sequence, accepted in cases:
            path = os.path.join(self.folder.name, "image.bin")
            with open(path, "wb") as file:
                file.write(image(sequence=sequence))
            if accepted:
                self.assertEqual("app0", sunton.check(path)["starts"])
            else:
                self.assertRaises(sunton.Refused, sunton.check, path)

    def test_another_program_or_board_is_refused(self):
        self.link.flash = bytearray(image(names=("panel", "older")))
        self.refuses(self.saved)
        self.link.flash = bytearray(image())
        for change in ({"chip": "ESP32-P4"}, {"chip": "ESP32-S3"}, {"flash": "16MB"}, {"psram": True}):
            self.link.board = {**BOARD, **change}
            self.refuses(self.saved)

    def test_nothing_is_written_to_another_board_or_from_a_changed_backup(self):
        path = self.saved()
        build = self.build()
        self.link.board = {**BOARD, "mac": "aa:bb:cc:00:11:33"}
        self.refuses(lambda: sunton.restore("port", path))
        self.refuses(lambda: sunton.flash("port", path, build))
        self.link.board = BOARD
        with open(path, "r+b") as file:
            file.seek(0x300000)
            file.write(b"\0")
        self.refuses(lambda: sunton.restore("port", path))

    def test_a_restore_undoes_a_flash_and_writes_only_what_differs(self):
        path = self.saved()
        sunton.flash("port", path, self.build())
        self.assertNotEqual(image(), bytes(self.link.flash))
        self.assertEqual([0x10000, 0x10000 + sunton.WRITE_PIECE], self.link.writes)
        self.link.writes.clear()
        sunton.restore("port", path)
        self.assertEqual(image(), bytes(self.link.flash))
        self.assertEqual([0, sunton.WRITE_PIECE], self.link.writes)

    def test_a_write_that_does_not_hold_is_noticed(self):
        path = self.saved()
        self.link.write = lambda offset, data: None
        self.assertRaises(sunton.Refused, sunton.flash, "port", path, self.build())

    def test_a_build_for_another_chip_is_refused(self):
        path = self.saved()
        self.refuses(lambda: sunton.flash("port", path, self.build("esp32p4")))


if __name__ == "__main__":
    unittest.main()
