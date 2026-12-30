#pragma once

#include <cstdint>
#include <string>
#include <vector>

#include "board_loop.h"
#include "letters.h"
#include "logo.h"

struct Area {
    int x = 0;
    int y = 0;
    int width = 0;
    int height = 0;
};

/** One thing on the glass. Later ones go over earlier ones. */
struct Part {
    enum class Kind { BOX, TEXT, LOGO };

    Kind kind = Kind::BOX;
    Area area;

    /** As 0xRRGGBB. */
    uint32_t color = 0;

    /** How round the corners of a box are, in pixels. */
    int radius = 0;

    /** Of a text, which is one line. */
    const Font* font = nullptr;
    std::string words;

    /** Of a logo, which has colours of its own. */
    const Logo* logo = nullptr;
};

/** The letter in [font], or null when it has none. */
const Letter* findLetter(const Font& font, char letter);

/** How wide [words] are, in pixels. */
int widthOf(const Font& font, const std::string& words);

/** How the glass hangs: what is drawn upright is turned to the right by this many quarters. The size is the glass's own. */
struct GlassTurn {
    int quarters = 0;
    int width = 0;
    int height = 0;
};

/**
 * Draws what of [parts] is inside [area], strip by strip, so that no picture of the whole glass is needed. Both are upright;
 * [turn] says where that is on the glass.
 */
void paint(Glass* glass, const std::vector<Part>& parts, const Area& area, const GlassTurn& turn = {});
