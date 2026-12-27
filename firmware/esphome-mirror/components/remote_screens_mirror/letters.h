#pragma once

#include <cstdint>

struct Letter {
    char letter;

    /** Where its picture begins, from the left end and the top of the line. */
    int8_t left;
    int8_t top;
    uint8_t width;
    uint8_t height;

    /** How far on the next letter begins, in sixteenths of a pixel. */
    uint16_t advance;

    /** Where its picture is in the font's shades, in bytes. */
    uint16_t at;
};

struct Font {
    int size;
    int lineHeight;

    /** In the order of their codes. */
    const Letter* letters;
    int count;

    /** From 0 to 15, two in a byte with the left one in the high bits. Rows follow each other without a gap. */
    const uint8_t* shades;
};

/** Roboto, named by its size. The largest one has only digits and the dot. */
extern const Font FONT_12;
extern const Font FONT_14;
extern const Font FONT_18;
extern const Font FONT_20;
extern const Font FONT_24;
extern const Font FONT_30;
extern const Font FONT_40;
extern const Font FONT_56;
