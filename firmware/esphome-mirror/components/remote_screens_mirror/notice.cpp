#include "notice.h"

#include <algorithm>
#include <cstring>

namespace {

constexpr int LETTER_COLUMNS = 5;
constexpr int LETTER_ROWS = 7;
constexpr int LETTER_STEP = LETTER_COLUMNS + 1;
constexpr int WORD_SCALE = 3;
constexpr int DETAIL_SCALE = 2;
constexpr int BOX_TOP = 12;
constexpr int BOX_HEIGHT = 64;
constexpr int BOX_MARGIN = 12;
constexpr int BORDER = 2;
constexpr int WORD_TOP = 10;
constexpr int DETAIL_TOP = 40;
constexpr uint16_t INK = 0xFFFF;
constexpr uint16_t FILL = 0x10A3;

struct Letter {
    char letter;

    /** Five columns from the left, with the top row in the lowest bit. */
    uint8_t columns[LETTER_COLUMNS];
};

constexpr Letter LETTERS[] = {
    {'0', {0x3E, 0x51, 0x49, 0x45, 0x3E}}, {'1', {0x00, 0x42, 0x7F, 0x40, 0x00}}, {'2', {0x42, 0x61, 0x51, 0x49, 0x46}},
    {'3', {0x21, 0x41, 0x45, 0x4B, 0x31}}, {'4', {0x18, 0x14, 0x12, 0x7F, 0x10}}, {'5', {0x27, 0x45, 0x45, 0x45, 0x39}},
    {'6', {0x3C, 0x4A, 0x49, 0x49, 0x30}}, {'7', {0x01, 0x71, 0x09, 0x05, 0x03}}, {'8', {0x36, 0x49, 0x49, 0x49, 0x36}},
    {'9', {0x06, 0x49, 0x49, 0x29, 0x1E}}, {'.', {0x00, 0x60, 0x60, 0x00, 0x00}}, {'-', {0x08, 0x08, 0x08, 0x08, 0x08}},
    {'A', {0x7E, 0x11, 0x11, 0x11, 0x7E}},
    {'B', {0x7F, 0x49, 0x49, 0x49, 0x36}}, {'C', {0x3E, 0x41, 0x41, 0x41, 0x22}}, {'D', {0x7F, 0x41, 0x41, 0x22, 0x1C}},
    {'E', {0x7F, 0x49, 0x49, 0x49, 0x41}}, {'F', {0x7F, 0x09, 0x09, 0x09, 0x01}}, {'G', {0x3E, 0x41, 0x49, 0x49, 0x7A}},
    {'H', {0x7F, 0x08, 0x08, 0x08, 0x7F}}, {'I', {0x00, 0x41, 0x7F, 0x41, 0x00}}, {'J', {0x20, 0x40, 0x41, 0x3F, 0x01}},
    {'K', {0x7F, 0x08, 0x14, 0x22, 0x41}}, {'L', {0x7F, 0x40, 0x40, 0x40, 0x40}}, {'M', {0x7F, 0x02, 0x0C, 0x02, 0x7F}},
    {'N', {0x7F, 0x04, 0x08, 0x10, 0x7F}}, {'O', {0x3E, 0x41, 0x41, 0x41, 0x3E}}, {'P', {0x7F, 0x09, 0x09, 0x09, 0x06}},
    {'Q', {0x3E, 0x41, 0x51, 0x21, 0x5E}}, {'R', {0x7F, 0x09, 0x19, 0x29, 0x46}}, {'S', {0x46, 0x49, 0x49, 0x49, 0x31}},
    {'T', {0x01, 0x01, 0x7F, 0x01, 0x01}}, {'U', {0x3F, 0x40, 0x40, 0x40, 0x3F}}, {'V', {0x1F, 0x20, 0x40, 0x20, 0x1F}},
    {'W', {0x3F, 0x40, 0x38, 0x40, 0x3F}}, {'X', {0x63, 0x14, 0x08, 0x14, 0x63}}, {'Y', {0x07, 0x08, 0x70, 0x08, 0x07}},
    {'Z', {0x61, 0x51, 0x49, 0x45, 0x43}},
};

bool isInk(const std::string& words, int scale, int left, int top, int x, int y) {
    if (x < left || y < top) return false;
    int column = (x - left) / scale;
    int row = (y - top) / scale;
    size_t index = static_cast<size_t>(column / LETTER_STEP);
    if (row >= LETTER_ROWS || index >= words.size() || column % LETTER_STEP == LETTER_COLUMNS) return false;
    for (const Letter& known : LETTERS) {
        if (known.letter == words[index]) return (known.columns[column % LETTER_STEP] >> row & 1) != 0;
    }
    return false;
}

int middle(const std::string& words, int scale, int width) {
    return std::max(BORDER, (width - static_cast<int>(words.size()) * LETTER_STEP * scale + scale) / 2);
}

int stripRows(int width) {
    return static_cast<int>(mirror::STRIP_BYTES) / (width * mirror::BYTES_PER_PIXEL);
}

}  // namespace

void drawNotice(Hardware* hardware, int width, const std::string& words, const std::string& detail) {
    int boxWidth = width - 2 * BOX_MARGIN;
    int wordLeft = middle(words, WORD_SCALE, boxWidth);
    int detailLeft = middle(detail, DETAIL_SCALE, boxWidth);
    int rows = stripRows(boxWidth);
    for (int top = 0; top < BOX_HEIGHT; top += rows) {
        mirror::StripHead strip{BOX_MARGIN, BOX_TOP + top, boxWidth, std::min(rows, BOX_HEIGHT - top), mirror::Encoding::RAW};
        uint8_t* out = hardware->freeStrip();
        for (int y = top; y < top + strip.height; y++) {
            for (int x = 0; x < boxWidth; x++) {
                bool isEdge = x < BORDER || y < BORDER || x >= boxWidth - BORDER || y >= BOX_HEIGHT - BORDER;
                bool isLit = isEdge || isInk(words, WORD_SCALE, wordLeft, WORD_TOP, x, y) ||
                    isInk(detail, DETAIL_SCALE, detailLeft, DETAIL_TOP, x, y);
                uint16_t color = isLit ? INK : FILL;
                *out++ = static_cast<uint8_t>(color >> 8);
                *out++ = static_cast<uint8_t>(color);
            }
        }
        hardware->show(strip);
    }
    hardware->finish();
}

void clearGlass(Hardware* hardware, int width, int height) {
    int rows = stripRows(width);
    for (int top = 0; top < height; top += rows) {
        mirror::StripHead strip{0, top, width, std::min(rows, height - top), mirror::Encoding::RAW};
        std::memset(hardware->freeStrip(), 0, strip.pixelBytes());
        hardware->show(strip);
    }
    hardware->finish();
}
