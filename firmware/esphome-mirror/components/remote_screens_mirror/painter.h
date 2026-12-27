#pragma once

#include <cstdint>
#include <string>
#include <vector>

#include "board_loop.h"
#include "letters.h"

struct Area {
    int x = 0;
    int y = 0;
    int width = 0;
    int height = 0;
};

/** One thing on the glass. Later ones go over earlier ones. */
struct Part {
    enum class Kind { BOX, TEXT, TICK };

    Kind kind = Kind::BOX;
    Area area;

    /** As 0xRRGGBB. */
    uint32_t color = 0;

    /** How round the corners of a box are, in pixels. */
    int radius = 0;

    /** Of a text, which is one line. */
    const Font* font = nullptr;
    std::string words;
};

/** The letter in [font], or null when it has none. */
const Letter* findLetter(const Font& font, char letter);

/** How wide [words] are, in pixels. */
int widthOf(const Font& font, const std::string& words);

/** Draws what of [parts] is inside [area], strip by strip, so that no picture of the whole glass is needed. */
void paint(Glass* glass, const std::vector<Part>& parts, const Area& area);
