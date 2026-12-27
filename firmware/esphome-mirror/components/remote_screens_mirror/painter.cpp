#include "painter.h"

#include <algorithm>
#include <cmath>

namespace {

constexpr int STEPS_PER_PIXEL = 16;
constexpr int FULL_SHADE = 15;
constexpr int OPAQUE = 255;
constexpr float MIDDLE = 0.5f;

/** The corners of a tick and half the width of its line, as parts of its size. */
constexpr float TICK_X[] = {0.28f, 0.44f, 0.73f};
constexpr float TICK_Y[] = {0.52f, 0.67f, 0.36f};
constexpr float TICK_HALF = 0.045f;

int coverageOf(float amount) {
    return static_cast<int>(std::clamp(amount, 0.0f, 1.0f) * OPAQUE);
}

/** The buffer of one strip, with places counted on the glass. */
struct Canvas {
    void blend(int x, int y, uint32_t color, int coverage) const {
        uint8_t* pixel = bytes + ((y - area.y) * area.width + x - area.x) * mirror::BYTES_PER_PIXEL;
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
};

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

/** How far a point is from the line between two others. */
float distance(float x, float y, float fromX, float fromY, float toX, float toY) {
    float alongX = toX - fromX;
    float alongY = toY - fromY;
    float along = ((x - fromX) * alongX + (y - fromY) * alongY) / (alongX * alongX + alongY * alongY);
    along = std::clamp(along, 0.0f, 1.0f);
    return std::hypot(x - fromX - along * alongX, y - fromY - along * alongY);
}

void drawTick(const Canvas& canvas, const Part& part, const Area& seen) {
    float size = static_cast<float>(part.area.width);
    for (int y = seen.y; y < seen.y + seen.height; y++) {
        for (int x = seen.x; x < seen.x + seen.width; x++) {
            float across = static_cast<float>(x - part.area.x) + MIDDLE;
            float down = static_cast<float>(y - part.area.y) + MIDDLE;
            float nearest = size;
            for (int line = 0; line < 2; line++) {
                nearest = std::min(nearest, distance(across, down, TICK_X[line] * size, TICK_Y[line] * size,
                                                     TICK_X[line + 1] * size, TICK_Y[line + 1] * size));
            }
            int coverage = coverageOf(TICK_HALF * size + MIDDLE - nearest);
            if (coverage > 0) canvas.blend(x, y, part.color, coverage);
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

void paint(Glass* glass, const std::vector<Part>& parts, const Area& area) {
    int rows = static_cast<int>(mirror::STRIP_BYTES) / (area.width * mirror::BYTES_PER_PIXEL);
    for (int top = area.y; top < area.y + area.height; top += rows) {
        Canvas canvas{{area.x, top, area.width, std::min(rows, area.y + area.height - top)}, glass->freeStrip()};
        for (const Part& part : parts) {
            Area seen = shared(part.area, canvas.area);
            if (seen.width == 0 || seen.height == 0) continue;
            switch (part.kind) {
                case Part::Kind::BOX: drawBox(canvas, part, seen); break;
                case Part::Kind::TEXT: drawText(canvas, part, seen); break;
                case Part::Kind::TICK: drawTick(canvas, part, seen); break;
            }
        }
        glass->show({canvas.area.x, canvas.area.y, canvas.area.width, canvas.area.height, mirror::Encoding::RAW});
    }
    glass->finish();
}
