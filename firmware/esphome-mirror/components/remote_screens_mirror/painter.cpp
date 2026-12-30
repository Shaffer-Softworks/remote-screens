#include "painter.h"

#include <algorithm>
#include <cmath>

namespace {

constexpr int STEPS_PER_PIXEL = 16;
constexpr int FULL_SHADE = 15;
constexpr int OPAQUE = 255;
constexpr float MIDDLE = 0.5f;

/** The colours of the logo. Its lines go from the first at the top through the second to the third at the bottom. */
constexpr int LOGO_LINE[3][3] = {{0x00, 0xD9, 0xFF}, {0x0A, 0x9B, 0xFF}, {0x0A, 0x72, 0xFF}};
constexpr uint32_t LOGO_FIELD = 0x0A2F86;

int coverageOf(float amount) {
    return static_cast<int>(std::clamp(amount, 0.0f, 1.0f) * OPAQUE);
}

constexpr int RIGHT = 1;
constexpr int UPSIDE_DOWN = 2;
constexpr int LEFT = 3;

/** The buffer of one strip, with places counted upright. */
struct Canvas {
    /** Where a place is in the buffer, which has its rows as they are on the glass. */
    int indexOf(int x, int y) const {
        int right = x - area.x;
        int down = y - area.y;
        switch (quarters) {
            case RIGHT: return right * area.height + area.height - 1 - down;
            case UPSIDE_DOWN: return (area.height - 1 - down) * area.width + area.width - 1 - right;
            case LEFT: return (area.width - 1 - right) * area.height + down;
            default: return down * area.width + right;
        }
    }

    void blend(int x, int y, uint32_t color, int coverage) const {
        uint8_t* pixel = bytes + indexOf(x, y) * mirror::BYTES_PER_PIXEL;
        // To the nearest shade there is: cut off, these dark ones would turn green.
        auto part = [color](int shift, int most) { return (static_cast<int>(color >> shift & 0xFF) * most + OPAQUE / 2) / OPAQUE; };
        int red = part(16, 0x1F);
        int green = part(8, 0x3F);
        int blue = part(0, 0x1F);
        if (coverage < OPAQUE) {
            int under = pixel[0] << 8 | pixel[1];
            auto mix = [coverage](int from, int to) { return from + ((to - from) * coverage + (to > from ? OPAQUE / 2 : -OPAQUE / 2)) / OPAQUE; };
            red = mix(under >> 11, red);
            green = mix(under >> 5 & 0x3F, green);
            blue = mix(under & 0x1F, blue);
        }
        int mixed = red << 11 | green << 5 | blue;
        pixel[0] = static_cast<uint8_t>(mixed >> 8);
        pixel[1] = static_cast<uint8_t>(mixed);
    }

    Area area;
    uint8_t* bytes;
    int quarters;
};

/** Where [area] is after turning everything to the right, on something that is [width] by [height] then. */
Area turned(const Area& area, int quarters, int width, int height) {
    int endX = area.x + area.width;
    int endY = area.y + area.height;
    switch (quarters) {
        case RIGHT: return {width - endY, area.x, area.height, area.width};
        case UPSIDE_DOWN: return {width - endX, height - endY, area.width, area.height};
        case LEFT: return {area.y, height - endX, area.height, area.width};
        default: return area;
    }
}

/** What two areas share. It has no width or no height when they share nothing. */
Area shared(const Area& one, const Area& other) {
    int left = std::max(one.x, other.x);
    int top = std::max(one.y, other.y);
    int right = std::min(one.x + one.width, other.x + other.width);
    int bottom = std::min(one.y + one.height, other.y + other.height);
    return {left, top, std::max(0, right - left), std::max(0, bottom - top)};
}

void drawBox(const Canvas& canvas, const Part& part, const Area& seen) {
    const Area& box = part.area;
    float radius = static_cast<float>(part.radius);
    for (int y = seen.y; y < seen.y + seen.height; y++) {
        // How far the row is above or below the straight part of the sides.
        float down = std::max(static_cast<float>(box.y + part.radius) - MIDDLE - static_cast<float>(y),
                              static_cast<float>(y - (box.y + box.height - part.radius)) + MIDDLE);
        for (int x = seen.x; x < seen.x + seen.width; x++) {
            int side = std::max(box.x + part.radius - 1 - x, x - (box.x + box.width - part.radius));
            if (down <= 0 || side < 0) {
                canvas.blend(x, y, part.color, OPAQUE);
                continue;
            }
            canvas.blend(x, y, part.color, coverageOf(radius + MIDDLE - std::hypot(static_cast<float>(side) + MIDDLE, down)));
        }
    }
}

void drawText(const Canvas& canvas, const Part& part, const Area& seen) {
    int place = part.area.x * STEPS_PER_PIXEL;
    for (char character : part.words) {
        const Letter* letter = findLetter(*part.font, character);
        if (letter == nullptr) continue;
        int left = (place + STEPS_PER_PIXEL / 2) / STEPS_PER_PIXEL + letter->left;
        int top = part.area.y + letter->top;
        place += letter->advance;
        Area visible = shared({left, top, letter->width, letter->height}, seen);
        const uint8_t* shades = part.font->shades + letter->at;
        for (int y = visible.y; y < visible.y + visible.height; y++) {
            for (int x = visible.x; x < visible.x + visible.width; x++) {
                int at = (y - top) * letter->width + x - left;
                int shade = at % 2 == 0 ? shades[at / 2] >> 4 : shades[at / 2] & FULL_SHADE;
                if (shade > 0) canvas.blend(x, y, part.color, shade * OPAQUE / FULL_SHADE);
            }
        }
    }
}

/** The colour of the logo's lines in row [y] of [size]. */
uint32_t lineColor(int y, int size) {
    int place = 2 * OPAQUE * y / size;
    const int* from = LOGO_LINE[place / OPAQUE];
    const int* to = from + 3;
    uint32_t color = 0;
    for (int part = 0; part < 3; part++) color = color << 8 | static_cast<uint32_t>(from[part] + (to[part] - from[part]) * (place % OPAQUE) / OPAQUE);
    return color;
}

void drawLogo(const Canvas& canvas, const Part& part, const Area& seen) {
    const Logo& logo = *part.logo;
    for (int y = seen.y; y < seen.y + seen.height; y++) {
        int row = y - part.area.y;
        uint32_t line = lineColor(row, logo.size);
        const uint8_t* run = logo.runs + logo.rows[row];
        for (int x = part.area.x; x < part.area.x + logo.size; run++) {
            bool isEdge = *run >= Logo::LINE_ON_CLEAR;
            int count = isEdge ? 1 : *run % Logo::LONGEST + 1;
            int kind = isEdge ? *run & ~FULL_SHADE : *run / Logo::LONGEST;
            int coverage = isEdge ? (*run & FULL_SHADE) * OPAQUE / FULL_SHADE : OPAQUE;
            int end = std::min(x + count, seen.x + seen.width);
            for (int at = std::max(x, seen.x); at < end && kind != Logo::CLEAR; at++) {
                if (kind == Logo::LINE_ON_FIELD) canvas.blend(at, y, LOGO_FIELD, OPAQUE);
                bool isField = kind == Logo::FIELD || kind == Logo::FIELD_ON_CLEAR;
                canvas.blend(at, y, isField ? LOGO_FIELD : line, coverage);
            }
            x += count;
        }
    }
}

}  // namespace

const Letter* findLetter(const Font& font, char letter) {
    const Letter* end = font.letters + font.count;
    const Letter* found = std::lower_bound(font.letters, end, letter, [](const Letter& known, char wanted) { return known.letter < wanted; });
    return found != end && found->letter == letter ? found : nullptr;
}

int widthOf(const Font& font, const std::string& words) {
    int width = 0;
    for (char character : words) {
        if (const Letter* letter = findLetter(font, character)) width += letter->advance;
    }
    return (width + STEPS_PER_PIXEL - 1) / STEPS_PER_PIXEL;
}

void paint(Glass* glass, const std::vector<Part>& parts, const Area& area, const GlassTurn& turn) {
    bool isSideways = turn.quarters % 2 != 0;
    int width = isSideways ? turn.height : turn.width;
    int height = isSideways ? turn.width : turn.height;
    Area onGlass = turned(area, turn.quarters, turn.width, turn.height);
    int rows = static_cast<int>(mirror::STRIP_BYTES) / (onGlass.width * mirror::BYTES_PER_PIXEL);
    for (int top = onGlass.y; top < onGlass.y + onGlass.height; top += rows) {
        Area strip{onGlass.x, top, onGlass.width, std::min(rows, onGlass.y + onGlass.height - top)};
        // The rest of the way round is the way back.
        Canvas canvas{turned(strip, (mirror::QUARTERS - turn.quarters) % mirror::QUARTERS, width, height), glass->freeStrip(), turn.quarters};
        for (const Part& part : parts) {
            Area seen = shared(part.area, canvas.area);
            if (seen.width == 0 || seen.height == 0) continue;
            switch (part.kind) {
                case Part::Kind::BOX: drawBox(canvas, part, seen); break;
                case Part::Kind::TEXT: drawText(canvas, part, seen); break;
                case Part::Kind::LOGO: drawLogo(canvas, part, seen); break;
            }
        }
        glass->show({strip.x, strip.y, strip.width, strip.height, mirror::Encoding::RAW});
    }
    glass->finish();
}
