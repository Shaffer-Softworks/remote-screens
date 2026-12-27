"""Writes letters.cpp of the component: Roboto in the few sizes and letters that the panel's own messages need.

Run it with Pillow installed after a message gets a letter that is not here yet. The tests say when one is missing.
"""

from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
FONT = HERE.parent.parent / "esp32" / "fonts" / "Roboto-Regular.ttf"
OUT = HERE.parent / "components" / "remote_screens_mirror" / "letters.cpp"

DIGITS = "0123456789."
CAPITALS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
ALL = " ',-:?" + DIGITS + CAPITALS + "abcdefghijklmnopqrstuvwxyz"

# The largest size is only for addresses and codes.
SIZES = {12: ALL, 14: ALL, 18: ALL, 20: ALL, 24: ALL, 30: ALL, 40: ALL, 56: DIGITS}

STEPS_PER_PIXEL = 16
SHADES = 15
NUMBERS_PER_LINE = 40


def draw(font, letter):
    """The box around a letter from the top left of its line, and its shades from 0 to 15."""
    left, top, right, bottom = font.getbbox(letter)
    if letter == " ":
        return 0, 0, 0, 0, []
    image = Image.new("L", (right - left, bottom - top))
    ImageDraw.Draw(image).text((-left, -top), letter, font=font, fill=255)
    box = image.getbbox()
    image = image.crop(box)
    shades = [(shade * SHADES + 127) // 255 for shade in image.tobytes()]
    return left + box[0], top + box[1], image.width, image.height, shades


def main():
    lines = [
        "// Made by tools/make_letters.py from Roboto, which is under the Apache License 2.0. Do not change it by hand.",
        '#include "letters.h"',
        "",
        "namespace {",
        "",
    ]
    total = 0
    for size, letters in SIZES.items():
        font = ImageFont.truetype(str(FONT), size, layout_engine=ImageFont.Layout.BASIC)
        glyphs, shades = [], []
        for letter in sorted(letters):
            left, top, width, height, own = draw(font, letter)
            advance = round(font.getlength(letter) * STEPS_PER_PIXEL)
            if len(own) % 2:
                own.append(0)
            name = "\\'" if letter == "'" else letter
            glyphs.append(f"    {{'{name}', {left}, {top}, {width}, {height}, {advance}, {len(shades) // 2}}},")
            shades += own
        packed = [shades[at] << 4 | shades[at + 1] for at in range(0, len(shades), 2)]
        total += len(packed)
        lines.append(f"constexpr uint8_t SHADES_{size}[] = {{")
        for at in range(0, len(packed), NUMBERS_PER_LINE):
            lines.append("    " + ",".join(map(str, packed[at : at + NUMBERS_PER_LINE])) + ",")
        lines += ["};", f"constexpr Letter LETTERS_{size}[] = {{", *glyphs, "};", ""]
    lines += ["}  // namespace", ""]
    for size, letters in SIZES.items():
        font = ImageFont.truetype(str(FONT), size, layout_engine=ImageFont.Layout.BASIC)
        lines.append(f"const Font FONT_{size} = {{{size}, {sum(font.getmetrics())}, LETTERS_{size}, {len(letters)}, SHADES_{size}}};")
    OUT.write_text("\n".join(lines) + "\n")
    print(f"{total} bytes of shades")


if __name__ == "__main__":
    main()
