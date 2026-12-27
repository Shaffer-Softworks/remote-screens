"""Writes logo.cpp of the component: install/logo.svg in the few sizes that the panel's own messages need.

Run it with Pillow and resvg_py installed after a change to the drawing. The colours are in painter.cpp.
"""

import io
from pathlib import Path

from PIL import Image, ImageChops
import resvg_py

ROOT = Path(__file__).resolve().parent.parent
DRAWING = ROOT / "install" / "logo.svg"
OUT = ROOT / "components" / "remote_screens_mirror" / "logo.cpp"

SIZES = (20, 24, 28, 30, 36, 40, 52, 72, 96, 112, 132, 160, 200, 260)

# How much larger it is drawn first, so that the edges come out smooth.
FINER = 8
SHADES = 15
NUMBERS_PER_LINE = 40

# As in logo.h: what a pixel is, with how many of the same follow, or the shade of one at an edge.
CLEAR, FIELD, LINE = range(3)
LONGEST = 64
EDGE = 192
LINE_ON_CLEAR, LINE_ON_FIELD, FIELD_ON_CLEAR = (EDGE + step * (SHADES + 1) for step in range(3))


def cover(size):
    """For every pixel, how much of it the lines cover and how much the field between them, from 0 to 255."""
    zoom = size * FINER
    picture = Image.open(io.BytesIO(bytes(resvg_py.svg_to_bytes(svg_path=str(DRAWING), width=zoom, height=zoom)))).convert("RGBA")
    red, green, _, alpha = picture.split()
    # The field is the only thing with as little green, also where it is half clear.
    solid = alpha.point(lambda shade: 255 if shade > 127 else 0)
    line = ImageChops.darker(solid, green.point(lambda shade: 255 if shade > 80 else 0))
    field = ImageChops.subtract(solid, line)
    return [part.resize((size, size), Image.Resampling.BOX).tobytes() for part in (line, field)]


def pixel(line, field):
    """The number for one pixel: something whole, or an edge."""
    shade = (line * SHADES + 127) // 255
    if shade == SHADES:
        return LINE
    if shade > 0:
        return (LINE_ON_FIELD if field > 255 - line - field else LINE_ON_CLEAR) + shade
    shade = (field * SHADES + 127) // 255
    return FIELD if shade == SHADES else FIELD_ON_CLEAR + shade if shade > 0 else CLEAR


def pack(row):
    packed = []
    at = 0
    while at < len(row):
        end = at + 1
        if row[at] < EDGE:
            while end < len(row) and row[end] == row[at] and end - at < LONGEST:
                end += 1
        packed.append(row[at] if row[at] >= EDGE else row[at] * LONGEST + end - at - 1)
        at = end
    return packed


def numbers(values):
    return ["    " + ",".join(map(str, values[at : at + NUMBERS_PER_LINE])) + "," for at in range(0, len(values), NUMBERS_PER_LINE)]


def main():
    lines = ["// Made by tools/make_logo.py from install/logo.svg. Do not change it by hand.", '#include "logo.h"', "", "namespace {", ""]
    total = 0
    for size in SIZES:
        line, field = cover(size)
        rows, runs = [], []
        for y in range(size):
            rows.append(len(runs))
            runs += pack([pixel(line[at], field[at]) for at in range(y * size, (y + 1) * size)])
        total += len(runs) + 2 * len(rows)
        lines += [f"constexpr uint16_t ROWS_{size}[] = {{", *numbers(rows), "};"]
        lines += [f"constexpr uint8_t RUNS_{size}[] = {{", *numbers(runs), "};", ""]
    lines += ["}  // namespace", ""]
    lines += [f"const Logo LOGO_{size} = {{{size}, ROWS_{size}, RUNS_{size}}};" for size in SIZES]
    OUT.write_text("\n".join(lines) + "\n")
    print(f"{total} bytes")


if __name__ == "__main__":
    main()
