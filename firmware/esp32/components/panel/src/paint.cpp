#include "panel_player.h"

#include <thorvg.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstring>
#include <iterator>
#include <vector>

namespace {

constexpr int CHANNEL_SHIFT_RED = 16;
constexpr int CHANNEL_SHIFT_GREEN = 8;
constexpr int CHANNEL_MASK = 0xFF;
constexpr int ALIGN_CENTER = 3;
constexpr int ALIGN_RIGHT = 2;
constexpr float TEXT_WIDTH_FACTOR = 0.55f;
constexpr float LINE_STROKE = 2.f;
constexpr char ELLIPSIS[] = "…";
/** For the rounding between how wide a text is and how much room it was given for that. */
constexpr float LINE_SLACK = 0.5f;
// In grey that lets through what is behind it, to show on a light and on a dark page.
constexpr float BAR_WIDTH = 3.f;
constexpr float BAR_SHORTEST = 24.f;
constexpr uint8_t BAR_GREY = 128;
constexpr uint8_t BAR_ALPHA = 200;
// The line of Android's own Roboto. The font here has the same letters in a taller line.
constexpr float LINE_ASCENT = 1900.f / 2048.f;
constexpr float LINE_DESCENT = 500.f / 2048.f;
constexpr int SHAPE_CIRCLE = 1;
constexpr int STYLE_OUTLINE = 1;
constexpr int SHAPE_ROUNDED = 2;
constexpr float TEXT_LINE_ROOM = 1.2f;
constexpr float ROUNDING = 0.01f;
constexpr float FONT_DPI = 96.f;
constexpr float POINTS_PER_INCH = 72.f;
constexpr float WEIGHT_MEDIUM = 500.f;
constexpr float WEIGHT_BOLD = 600.f;
constexpr size_t FACES = 3;
constexpr const char* FACE_NAMES[FACES] = {"Roboto", "Roboto Medium", "Roboto Bold"};

/** What the regular font has and the heavier ones lack: the arrows up and down, and the frame of a key. */
constexpr const char* ONLY_REGULAR[] = {"\u2191", "\u2193", "\u20E3"};

bool ensureEngine(const char* fontPath);

/** A font as it is in memory, and whether it can be drawn with. */
struct FaceFont {
    const uint8_t* bytes = nullptr;
    size_t size = 0;
    bool isReady = false;
};

FaceFont faceFonts[FACES];

struct Channels {
    uint8_t red;
    uint8_t green;
    uint8_t blue;
    uint8_t alpha;
};

Channels channelsOf(uint32_t argb) {
    return Channels{
        static_cast<uint8_t>((argb >> CHANNEL_SHIFT_RED) & CHANNEL_MASK),
        static_cast<uint8_t>((argb >> CHANNEL_SHIFT_GREEN) & CHANNEL_MASK),
        static_cast<uint8_t>(argb & CHANNEL_MASK),
        static_cast<uint8_t>((argb >> 24) & CHANNEL_MASK),
    };
}

bool command(float value, int* id) {
    uint32_t bits = 0;
    std::memcpy(&bits, &value, sizeof(bits));
    if ((bits & 0x7f800000u) != 0x7f800000u) return false;
    *id = static_cast<int>(bits & 0x3fffffu);
    return *id >= 10 && *id <= 16;
}

constexpr int PATH_MOVE = 10;
constexpr int PATH_LINE = 11;
constexpr int PATH_QUADRATIC = 12;
constexpr int PATH_CONIC = 13;
constexpr int PATH_CUBIC = 14;
constexpr int PATH_CLOSE = 15;
constexpr int PATH_START_SLOT = 2;
constexpr int CONIC_CUTS = 2;
constexpr float DEFAULT_TEXT_SIZE = 16.f;

float coordinate(const std::vector<float>& points, size_t* index) {
    if (*index >= points.size()) return 0;
    return points[(*index)++];
}

void skipStart(const std::vector<float>& points, size_t* index) {
    for (int slot = 0; slot < PATH_START_SLOT; slot++) coordinate(points, index);
}

struct Spot {
    float x;
    float y;
};

/** A quadratic curve as the cubic with the same shape. */
void quadTo(tvg::Shape* shape, Spot from, Spot control, Spot to) {
    constexpr float PULL = 2.f / 3.f;
    shape->cubicTo(
        from.x + (control.x - from.x) * PULL, from.y + (control.y - from.y) * PULL,
        to.x + (control.x - to.x) * PULL, to.y + (control.y - to.y) * PULL,
        to.x, to.y
    );
}

/** A conic, such as a part of a circle, cut in half [cuts] times and then drawn as quadratics. */
void conicTo(tvg::Shape* shape, Spot from, Spot control, Spot to, float weight, int cuts) {
    if (cuts == 0 || !(weight > 0.f)) {
        if (weight > 0.f) quadTo(shape, from, control, to);
        else shape->lineTo(to.x, to.y);
        return;
    }
    float scale = 1.f / (1.f + weight);
    Spot first{(from.x + control.x * weight) * scale, (from.y + control.y * weight) * scale};
    Spot second{(control.x * weight + to.x) * scale, (control.y * weight + to.y) * scale};
    Spot middle{(first.x + second.x) / 2.f, (first.y + second.y) / 2.f};
    float half = std::sqrt((1.f + weight) / 2.f);
    conicTo(shape, from, first, middle, half, cuts - 1);
    conicTo(shape, middle, second, to, half, cuts - 1);
}

void addPath(tvg::Shape* shape, const std::vector<float>& points, float originX, float originY) {
    size_t index = 0;
    Spot at{originX, originY};
    Spot start = at;
    auto next = [&]() {
        float x = coordinate(points, &index);
        float y = coordinate(points, &index);
        return Spot{originX + x, originY + y};
    };
    while (index < points.size()) {
        int id = 0;
        if (!command(points[index], &id)) {
            index++;
            continue;
        }
        index++;
        if (id == PATH_MOVE) {
            at = start = next();
            shape->moveTo(at.x, at.y);
        } else if (id == PATH_LINE) {
            skipStart(points, &index);
            at = next();
            shape->lineTo(at.x, at.y);
        } else if (id == PATH_QUADRATIC) {
            skipStart(points, &index);
            Spot control = next();
            Spot to = next();
            quadTo(shape, at, control, to);
            at = to;
        } else if (id == PATH_CONIC) {
            skipStart(points, &index);
            Spot control = next();
            Spot to = next();
            conicTo(shape, at, control, to, coordinate(points, &index), CONIC_CUTS);
            at = to;
        } else if (id == PATH_CUBIC) {
            skipStart(points, &index);
            Spot first = next();
            Spot second = next();
            at = next();
            shape->cubicTo(first.x, first.y, second.x, second.y, at.x, at.y);
        } else if (id == PATH_CLOSE) {
            shape->close();
            at = start;
        } else {
            break;
        }
    }
}

float pointSize(float pixelSize) {
    return std::max(1.f, pixelSize) * POINTS_PER_INCH / FONT_DPI;
}

/** A text to measure or draw in [face], or in the regular one when that has no font. */
tvg::Text* textIn(PanelFace face) {
    size_t index = static_cast<size_t>(face);
    auto text = tvg::Text::gen();
    text->font(FACE_NAMES[faceFonts[index].isReady ? index : 0]);
    return text;
}

/** The start of the letter after the one at [cursor]. */
const char* afterLetter(const char* cursor) {
    cursor++;
    while ((static_cast<uint8_t>(*cursor) & 0xC0) == 0x80) cursor++;
    return cursor;
}

/** Measures the letter at [cursor] and gives where the next one starts. False for one that is not drawn. */
bool measureLetter(tvg::Text* text, const char* cursor, tvg::GlyphMetrics* glyph, const char** next) {
    const char* found = nullptr;
    bool isKnown = text->metrics(cursor, *glyph, &found) == tvg::Result::Success && found != nullptr && found > cursor;
    *next = isKnown ? found : afterLetter(cursor);
    return isKnown;
}

/** [line] is the height of a line, and [lift] how far above it the text has to start for its letters to sit right. */
bool measureText(const char* words, float pixelSize, PanelFace face, float* width, float* line, float* lift = nullptr) {
    if (!ensureEngine(nullptr)) return false;
    auto text = textIn(face);
    if (text->size(pointSize(pixelSize)) != tvg::Result::Success) {
        delete text;
        return false;
    }
    bool measured = true;
    if (line != nullptr) {
        tvg::TextMetrics metrics;
        if (text->metrics(metrics) != tvg::Result::Success) measured = false;
        else *line = pixelSize * (LINE_ASCENT + LINE_DESCENT);
        if (lift != nullptr) *lift = metrics.ascent - pixelSize * LINE_ASCENT;
    }
    if (measured && width != nullptr) {
        float advance = 0;
        const char* cursor = words == nullptr ? "" : words;
        while (*cursor != '\0') {
            tvg::GlyphMetrics glyph;
            if (measureLetter(text, cursor, &glyph, &cursor)) advance += glyph.advance;
        }
        *width = advance;
    }
    delete text;
    return measured;
}

/** Where a letter ends in its text, and how far it takes the line. */
struct Letter {
    size_t end;
    float advance;
};

/** The letters of [words], one after the other. */
std::vector<Letter> lettersOf(const std::string& words, float pixelSize, PanelFace face) {
    std::vector<Letter> letters;
    bool hasFont = ensureEngine(nullptr);
    auto text = textIn(face);
    hasFont = hasFont && text->size(pointSize(pixelSize)) == tvg::Result::Success;
    size_t at = 0;
    while (at < words.size()) {
        tvg::GlyphMetrics glyph;
        const char* cursor = words.c_str() + at;
        const char* next = afterLetter(cursor);
        float advance = pixelSize * TEXT_WIDTH_FACTOR;
        if (hasFont) advance = measureLetter(text, cursor, &glyph, &next) ? glyph.advance : 0.f;
        at = std::min(words.size(), at + static_cast<size_t>(next - cursor));
        letters.push_back({at, advance});
    }
    delete text;
    return letters;
}

/** [words] with "…" at its end, and as much of the rest as fits in [width] with it. */
std::string shortened(const std::string& words, float pixelSize, float width, PanelFace face) {
    float room = width - panelTextWidth(ELLIPSIS, pixelSize, face);
    size_t end = 0;
    for (const Letter& letter : lettersOf(words, pixelSize, face)) {
        room -= letter.advance;
        if (room < 0.f) break;
        end = letter.end;
    }
    while (end > 0 && words[end - 1] == ' ') end--;
    return words.substr(0, end) + ELLIPSIS;
}

/** Adds a box whose corners are made smaller together where they don't fit, so that a low one ends round, not pointed. */
void appendRounded(tvg::Shape* shape, float left, float top, float width, float height, float radiusX, float radiusY) {
    float fits = 1.f;
    if (radiusX > 0.f) fits = std::min(fits, width / (2.f * radiusX));
    if (radiusY > 0.f) fits = std::min(fits, height / (2.f * radiusY));
    shape->appendRect(left, top, width, height, radiusX * fits, radiusY * fits);
}

/** The box around a drawing, and how round its own corners are. */
struct Bounds {
    float left = 0;
    float top = 0;
    float right = 0;
    float bottom = 0;
    float radius = 0;
};

/** The box around the letters themselves, from where the text starts to be drawn: its left and the top of its line. */
bool measureInk(const char* words, float pixelSize, PanelFace face, Bounds* ink) {
    if (words == nullptr || !ensureEngine(nullptr)) return false;
    auto text = textIn(face);
    tvg::TextMetrics metrics;
    bool measured = text->size(pointSize(pixelSize)) == tvg::Result::Success && text->metrics(metrics) == tvg::Result::Success;
    bool any = false;
    float start = 0;
    const char* cursor = words;
    while (measured && *cursor != '\0') {
        tvg::GlyphMetrics glyph;
        if (!measureLetter(text, cursor, &glyph, &cursor)) continue;
        if (glyph.max.x > glyph.min.x && glyph.max.y > glyph.min.y) {
            Bounds letter{start + glyph.min.x, metrics.ascent - glyph.max.y, start + glyph.max.x, metrics.ascent - glyph.min.y, 0};
            if (!any) *ink = letter;
            ink->left = std::min(ink->left, letter.left);
            ink->top = std::min(ink->top, letter.top);
            ink->right = std::max(ink->right, letter.right);
            ink->bottom = std::max(ink->bottom, letter.bottom);
            any = true;
        }
        start += glyph.advance;
    }
    delete text;
    return measured && any;
}

float estimatedWidth(const PanelDocument* document, const PanelNode* node, PanelFace face) {
    const std::string* text = document->text(node->textId);
    size_t letters = text == nullptr ? 1 : std::max<size_t>(1, text->size());
    float fallback = static_cast<float>(letters) * node->fontSize * TEXT_WIDTH_FACTOR;
    float measured = 0;
    if (text != nullptr && measureText(text->c_str(), node->fontSize, face, &measured, nullptr) && measured > 0.f) return measured;
    return fallback;
}

/** A box with rounded corners that nothing inside it is drawn outside of. */
struct RoundedClip {
    Bounds box;
    float radius;

    /** Whether [drawn] keeps clear of the edges and corners, so that cutting it would change nothing. */
    bool holds(const Bounds& drawn) const {
        if (drawn.left < box.left || drawn.top < box.top || drawn.right > box.right || drawn.bottom > box.bottom) return false;
        bool middle = drawn.left >= box.left + radius && drawn.right <= box.right - radius;
        bool between = drawn.top >= box.top + radius && drawn.bottom <= box.bottom - radius;
        if (middle || between) return true;
        // Clear of each corner when the arc of its own corner, or its square corner, is inside the arc.
        float left = std::max(0.f, box.left + radius - (drawn.left + drawn.radius));
        float right = std::max(0.f, drawn.right - drawn.radius - (box.right - radius));
        float top = std::max(0.f, box.top + radius - (drawn.top + drawn.radius));
        float bottom = std::max(0.f, drawn.bottom - drawn.radius - (box.bottom - radius));
        float across = std::max(left, right);
        float down = std::max(top, bottom);
        return std::sqrt(across * across + down * down) + drawn.radius <= radius + ROUNDING;
    }
};

/** Where the drawings go, and the rounded boxes they are inside of, the outermost first. */
struct Surface {
    tvg::Canvas* canvas;
    std::vector<RoundedClip> clips;

    /** Draws [paint], which covers [drawn], cut to every rounded box it reaches past. */
    void add(tvg::Paint* paint, const Bounds& drawn) {
        for (size_t left = clips.size(); left > 0; left--) {
            const RoundedClip& clip = clips[left - 1];
            if (clip.holds(drawn)) continue;
            auto edge = tvg::Shape::gen();
            edge->appendRect(clip.box.left, clip.box.top, clip.box.right - clip.box.left, clip.box.bottom - clip.box.top, clip.radius, clip.radius);
            // A drawing takes one clip, so each further one goes around the drawing so far.
            if (paint->clip() != nullptr) {
                auto around = tvg::Scene::gen();
                around->add(paint);
                paint = around;
            }
            paint->clip(edge);
        }
        canvas->add(paint);
    }
};

Bounds boundsOf(const tvg::Shape* shape) {
    const tvg::Point* spots = nullptr;
    uint32_t count = 0;
    shape->path(nullptr, nullptr, &spots, &count);
    if (count == 0) return Bounds{};
    Bounds bounds{spots[0].x, spots[0].y, spots[0].x, spots[0].y, 0};
    for (uint32_t index = 1; index < count; index++) {
        bounds.left = std::min(bounds.left, spots[index].x);
        bounds.top = std::min(bounds.top, spots[index].y);
        bounds.right = std::max(bounds.right, spots[index].x);
        bounds.bottom = std::max(bounds.bottom, spots[index].y);
    }
    return bounds;
}

void addText(Surface* surface, const char* words, float size, PanelFace face, uint32_t argb, float x, float y, float width) {
    Channels color = channelsOf(argb);
    if (words == nullptr || words[0] == '\0' || color.alpha == 0) return;
    auto text = textIn(face);
    text->size(pointSize(size));
    text->text(words);
    text->fill(color.red, color.green, color.blue);
    text->opacity(color.alpha);
    text->translate(x, y);
    surface->add(text, Bounds{x, y, x + width, y + size * TEXT_LINE_ROOM, 0});
}

/** What a drawing in a canvas is painted with. */
struct Brush {
    uint32_t color = 0xFF000000u;
    float textSize = 0;
    float textWeight = PANEL_WEIGHT_NORMAL;
    bool isOutline = false;
    float stroke = 1.f;

    void take(const PanelDocument* document, const PanelNode* node) {
        if (node->hasPaint) {
            color = node->paintIsRef ? document->colorOf(node->paintColorId, 0xFFFFFFFFu) : node->paintColor;
            if (node->fontSize > 0.f) textSize = node->fontSize;
        }
        if (node->fontWeight > 0.f) textWeight = node->fontWeight;
        if (node->paintStyle >= 0) isOutline = node->paintStyle == STYLE_OUTLINE;
        float width = document->resolve(node->paintStroke);
        if (width >= 0.f) stroke = width;
    }
};

/** The outline of [node], as the Android player draws it: inside its box, or half outside when it is on the edge. */
void addBorder(Surface* surface, const PanelDocument* document, const PanelNode* node) {
    float stroke = document->resolve(node->borderWidth);
    Channels color = channelsOf(node->borderIsRef ? document->colorOf(node->borderColorId, node->borderArgb) : node->borderArgb);
    if (!(stroke > 0.f) || color.alpha == 0 || node->w <= 0.f || node->h <= 0.f) return;
    float half = std::min(node->w, node->h) / 2.f;
    float radius = 0;
    if (node->borderShape == SHAPE_CIRCLE) radius = half;
    else if (node->borderShape == SHAPE_ROUNDED) radius = std::min(half, std::max(0.f, document->resolve(node->borderRadius)));
    auto shape = tvg::Shape::gen();
    float outside = 0;
    if (!node->borderOnEdge && stroke >= half) {
        shape->appendRect(node->x, node->y, node->w, node->h, radius, radius);
        shape->fill(color.red, color.green, color.blue, color.alpha);
    } else {
        float inset = node->borderOnEdge ? 0.f : stroke / 2.f;
        outside = stroke / 2.f - inset;
        float corner = std::max(0.f, radius - inset);
        shape->appendRect(node->x + inset, node->y + inset, node->w - 2.f * inset, node->h - 2.f * inset, corner, corner);
        shape->strokeWidth(stroke);
        shape->strokeJoin(tvg::StrokeJoin::Miter);
        shape->strokeFill(color.red, color.green, color.blue, color.alpha);
    }
    surface->add(shape, Bounds{
        node->x - outside,
        node->y - outside,
        node->x + node->w + outside,
        node->y + node->h + outside,
        radius,
    });
}

/** Where the part in sight is in all there is, along the end side of what scrolls. */
void addScrollBar(Surface* surface, const PanelScroll& scroll) {
    float length = scroll.isRow ? scroll.w : scroll.h;
    float thumb = std::max(std::min(BAR_SHORTEST, length), length * length / scroll.content);
    float start = (length - thumb) * std::min(1.f, scroll.offset / scroll.hidden());
    float left = scroll.isRow ? scroll.x + start : scroll.x + scroll.w - BAR_WIDTH;
    float top = scroll.isRow ? scroll.y + scroll.h - BAR_WIDTH : scroll.y + start;
    float width = scroll.isRow ? thumb : BAR_WIDTH;
    float height = scroll.isRow ? BAR_WIDTH : thumb;
    auto shape = tvg::Shape::gen();
    appendRounded(shape, left, top, width, height, BAR_WIDTH / 2.f, BAR_WIDTH / 2.f);
    shape->fill(BAR_GREY, BAR_GREY, BAR_GREY, BAR_ALPHA);
    surface->add(shape, Bounds{left, top, left + width, top + height, BAR_WIDTH / 2.f});
}

/** Fills the box of [node] with its picture, and cuts off what is over. Until the picture is there it draws nothing. */
void addPicture(Surface* surface, const PanelDocument* document, const PanelNode* node) {
    auto room = document->pictures.find(node->pictureId);
    if (room == document->pictures.end() || room->second.picture == nullptr || node->w < 1.f || node->h < 1.f) return;
    const PanelPicture& picture = *room->second.picture;
    uint32_t across = static_cast<uint32_t>(picture.width);
    uint32_t down = static_cast<uint32_t>(picture.height);
    auto drawing = tvg::Picture::gen();
    if (drawing->load(picture.pixels.data(), across, across, down, tvg::ColorSpace::ABGR8888S, true) != tvg::Result::Success) {
        delete drawing;
        return;
    }
    float scale = std::max(node->w / static_cast<float>(picture.width), node->h / static_cast<float>(picture.height));
    float width = static_cast<float>(picture.width) * scale;
    float height = static_cast<float>(picture.height) * scale;
    float left = node->x + (node->w - width) / 2.f;
    float top = node->y + (node->h - height) / 2.f;
    drawing->size(width, height);
    drawing->translate(left, top);
    surface->clips.push_back(RoundedClip{Bounds{node->x, node->y, node->x + node->w, node->y + node->h, 0}, 0.f});
    surface->add(drawing, Bounds{left, top, left + width, top + height, 0});
    surface->clips.pop_back();
}

void paintNode(
    Surface* surface,
    const PanelDocument* document,
    const PanelNode* node,
    float originX,
    float originY,
    Brush* brush
) {
    if (!node->shown && node->op != 40 && node->op != 123 && node->op != 124 && node->op != 133) return;
    float nextX = originX;
    float nextY = originY;
    if (node->w > 0 && node->h > 0 && node->op != 40) {
        nextX = node->x;
        nextY = node->y;
    }
    if (node->borderIsUnder) addBorder(surface, document, node);
    if (node->hasBackground && node->w > 1.f && node->h > 1.f) {
        uint32_t argb = node->backgroundIsRef ? document->colorOf(node->backgroundColorId, node->backgroundArgb) : node->backgroundArgb;
        Channels color = channelsOf(argb);
        if (color.alpha > 0) {
            auto shape = tvg::Shape::gen();
            float radius = std::max(0.f, node->radius);
            appendRounded(shape, node->x, node->y, node->w, node->h, radius, radius);
            shape->fill(color.red, color.green, color.blue, color.alpha);
            float own = std::min(radius, std::min(node->w, node->h) / 2.f);
            surface->add(shape, Bounds{node->x, node->y, node->x + node->w, node->y + node->h, own});
        }
    }
    bool clips = node->radius > 0.f && node->w > 1.f && node->h > 1.f;
    if (clips) {
        float radius = std::min(node->radius, std::min(node->w, node->h) / 2.f);
        surface->clips.push_back(RoundedClip{Bounds{node->x, node->y, node->x + node->w, node->y + node->h, 0}, radius});
    }
    if (!node->borderIsUnder) addBorder(surface, document, node);
    if (node->op == 239) {
        const std::string* words = document->text(node->textId);
        uint32_t argb = node->textColorId > 0 ? document->colorOf(node->textColorId, node->textColor) : node->textColor;
        auto leftOf = [node](float width) {
            if (node->align == ALIGN_CENTER) return node->x + (node->w - width) / 2.f;
            if (node->align == ALIGN_RIGHT) return node->x + node->w - width;
            return node->x;
        };
        float line = 0;
        float lift = 0;
        PanelFace face = words == nullptr ? PanelFace::REGULAR : panelFaceOf(*words, node->fontWeight);
        if (!measureText(nullptr, node->fontSize, face, nullptr, &line, &lift) || line <= 0.f) line = node->fontSize;
        if (document->wrapsText && words != nullptr) {
            std::vector<std::string> lines = panelTextLines(*words, node->fontSize, node->w, node->maxLines, face);
            float top = node->y + std::max(0.f, (node->h - line * static_cast<float>(lines.size())) / 2.f) - lift;
            for (const std::string& part : lines) {
                float width = panelTextWidth(part.c_str(), node->fontSize, face);
                addText(surface, part.c_str(), node->fontSize, face, argb, leftOf(width), top, width);
                top += line;
            }
        } else {
            float width = estimatedWidth(document, node, face);
            float top = node->y + std::max(0.f, (node->h - line) / 2.f) - lift;
            addText(surface, words == nullptr ? "" : words->c_str(), node->fontSize, face, argb, leftOf(width), top, width);
        }
    }
    if (node->op == 234) addPicture(surface, document, node);
    if (node->op == 205) brush->isOutline = false;
    if (node->op == 40) brush->take(document, node);
    bool drawing = node->op == 42 || node->op == 51 || node->op == 56 || node->op == 46 || node->op == 47;
    if (drawing && channelsOf(brush->color).alpha > 0) {
        auto shape = tvg::Shape::gen();
        float left = originX + document->resolve(node->boxLeft);
        float top = originY + document->resolve(node->boxTop);
        float right = originX + document->resolve(node->boxRight);
        float bottom = originY + document->resolve(node->boxBottom);
        float radiusX = std::max(0.f, document->resolve(node->radiusX));
        float radiusY = std::max(0.f, document->resolve(node->radiusY));
        if (node->op == 46) {
            shape->appendCircle(left, top, radiusX, radiusY);
        } else if (node->op == 47) {
            shape->moveTo(left, top);
            shape->lineTo(right, bottom);
        } else if (node->op == 56) {
            float rx = right > left ? (right - left) / 2.f : (left - right) / 2.f;
            float ry = bottom > top ? (bottom - top) / 2.f : (top - bottom) / 2.f;
            shape->appendCircle((left + right) / 2.f, (top + bottom) / 2.f, rx, ry);
        } else {
            float width = right - left;
            float height = bottom - top;
            if (width > 0.5f && height > 0.5f) {
                appendRounded(shape, left, top, width, height, radiusX, radiusY);
            }
        }
        Channels color = channelsOf(brush->color);
        if (node->op == 47) {
            shape->strokeWidth(LINE_STROKE);
            shape->strokeFill(color.red, color.green, color.blue, color.alpha);
        }
        else if (brush->isOutline) {
            shape->strokeWidth(brush->stroke);
            shape->strokeJoin(tvg::StrokeJoin::Miter);
            shape->strokeFill(color.red, color.green, color.blue, color.alpha);
        }
        else shape->fill(color.red, color.green, color.blue, color.alpha);
        Bounds drawn{std::min(left, right), std::min(top, bottom), std::max(left, right), std::max(top, bottom), 0};
        if (node->op == 51 && radiusX == radiusY) drawn.radius = std::min(radiusX, std::min(right - left, bottom - top) / 2.f);
        if (node->op == 46) drawn = Bounds{left - radiusX, top - radiusY, left + radiusX, top + radiusY, 0};
        if (node->op == 47) drawn = Bounds{drawn.left - LINE_STROKE, drawn.top - LINE_STROKE, drawn.right + LINE_STROKE, drawn.bottom + LINE_STROKE, 0};
        if (node->op != 47 && brush->isOutline) {
            float half = brush->stroke / 2.f;
            drawn = Bounds{drawn.left - half, drawn.top - half, drawn.right + half, drawn.bottom + half, drawn.radius > 0.f ? drawn.radius + half : 0.f};
        }
        surface->add(shape, drawn);
    }
    if (node->op == 124 && channelsOf(brush->color).alpha > 0) {
        auto found = document->paths.find(node->pathId);
        if (found != document->paths.end()) {
            auto shape = tvg::Shape::gen();
            addPath(shape, found->second, originX, originY);
            Channels color = channelsOf(brush->color);
            shape->fill(color.red, color.green, color.blue, color.alpha);
            surface->add(shape, surface->clips.empty() ? Bounds{} : boundsOf(shape));
        }
    }
    if (node->op == 133) {
        const std::string* words = document->text(node->textId);
        float size = brush->textSize > 0.f ? brush->textSize : DEFAULT_TEXT_SIZE;
        // The letters themselves are placed around the anchor, as on the Android player, not their line.
        Bounds ink;
        PanelFace face = words == nullptr ? PanelFace::REGULAR : panelFaceOf(*words, brush->textWeight);
        if (words != nullptr && measureInk(words->c_str(), size, face, &ink)) {
            float left = originX + document->resolve(node->anchorX) - (ink.right - ink.left) * (1.f + document->resolve(node->panX)) / 2.f - ink.left;
            float top = originY + document->resolve(node->anchorY) - (ink.bottom - ink.top) * (1.f - document->resolve(node->panY)) / 2.f - ink.top;
            addText(surface, words->c_str(), size, face, brush->color, left, top, ink.right);
        }
    }
    auto scroll = node->scrolls ? document->scrolls.find(node->id) : document->scrolls.end();
    bool scrolls = scroll != document->scrolls.end() && scroll->second.hidden() > 0.f;
    if (scrolls) {
        const PanelScroll& view = scroll->second;
        surface->clips.push_back(RoundedClip{Bounds{view.x, view.y, view.x + view.w, view.y + view.h, 0}, 0.f});
    }
    for (const PanelNode& child : node->children) {
        paintNode(surface, document, &child, nextX, nextY, brush);
    }
    if (scrolls) {
        addScrollBar(surface, scroll->second);
        surface->clips.pop_back();
    }
    if (clips) surface->clips.pop_back();
}

bool ensureEngine(const char* fontPath) {
    static bool ready = false;
    if (!ready) {
        if (tvg::Initializer::init(0) != tvg::Result::Success) return false;
        ready = true;
    }
    for (size_t index = 0; index < FACES; index++) {
        FaceFont& font = faceFonts[index];
        if (font.isReady || font.bytes == nullptr || font.size == 0) continue;
        const char* bytes = reinterpret_cast<const char*>(font.bytes);
        font.isReady = tvg::Text::load(FACE_NAMES[index], bytes, static_cast<uint32_t>(font.size), "ttf", true) == tvg::Result::Success;
    }
    FaceFont& regular = faceFonts[0];
    if (!regular.isReady && fontPath != nullptr) regular.isReady = tvg::Text::load(fontPath) == tvg::Result::Success;
    return true;
}

}  // namespace

void panelSetFont(const uint8_t* bytes, size_t size, PanelFace face) {
    faceFonts[static_cast<size_t>(face)] = FaceFont{bytes, size, false};
}

PanelFace panelFaceOf(const std::string& words, float weight) {
    if (weight < WEIGHT_MEDIUM || !ensureEngine(nullptr)) return PanelFace::REGULAR;
    PanelFace face = weight < WEIGHT_BOLD ? PanelFace::MEDIUM : PanelFace::BOLD;
    bool lacksLetter = std::any_of(std::begin(ONLY_REGULAR), std::end(ONLY_REGULAR), [&words](const char* letter) {
        return words.find(letter) != std::string::npos;
    });
    return faceFonts[static_cast<size_t>(face)].isReady && !lacksLetter ? face : PanelFace::REGULAR;
}

float panelTextWidth(const char* words, float pixelSize, PanelFace face) {
    float width = 0;
    if (words == nullptr || !measureText(words, pixelSize, face, &width, nullptr)) return 0;
    return width;
}

std::vector<std::string> panelTextLines(const std::string& words, float pixelSize, float width, int most, PanelFace face) {
    std::vector<std::string> lines;
    std::vector<Letter> letters = lettersOf(words, pixelSize, face);
    size_t start = 0;
    size_t next = 0;
    while (next < letters.size()) {
        if (static_cast<int>(lines.size()) + 1 >= most) {
            // The last one there may be takes all that is left, up to where the text itself starts a new line.
            size_t end = std::min(words.find('\n', start), words.size());
            std::string rest = words.substr(start, end - start);
            while (!rest.empty() && rest.back() == ' ') rest.pop_back();
            bool isAll = words.find_first_not_of(" \n", end) == std::string::npos;
            bool fits = isAll && panelTextWidth(rest.c_str(), pixelSize, face) <= width + LINE_SLACK;
            lines.push_back(fits ? rest : shortened(rest, pixelSize, width, face));
            return lines;
        }
        float used = 0;
        size_t end = start;
        size_t space = 0;
        size_t afterSpace = 0;
        bool isBroken = false;
        while (next < letters.size()) {
            size_t from = next == 0 ? 0 : letters[next - 1].end;
            bool isSpace = words[from] == ' ';
            if (words[from] == '\n') {
                next++;
                isBroken = true;
                break;
            }
            if (isSpace) {
                space = end;
                afterSpace = next + 1;
            }
            // A space may hang over the edge. At least one letter goes on each line, however narrow it is.
            if (!isSpace && used + letters[next].advance > width + LINE_SLACK && end > start) {
                if (afterSpace > 0) {
                    end = space;
                    next = afterSpace;
                }
                isBroken = true;
                break;
            }
            used += letters[next].advance;
            end = letters[next].end;
            next++;
        }
        while (end > start && words[end - 1] == ' ') end--;
        lines.push_back(words.substr(start, end - start));
        if (!isBroken) break;
        start = next == 0 ? 0 : letters[next - 1].end;
    }
    return lines;
}

float panelTextLine(float pixelSize) {
    float line = 0;
    if (!measureText(nullptr, pixelSize, PanelFace::REGULAR, nullptr, &line)) return 0;
    return line;
}

#ifndef ESP_PLATFORM

namespace {

constexpr int JPEG_MARK = 0xFF;
constexpr int JPEG_START = 0xD8;
constexpr int JPEG_SCAN = 0xDA;
constexpr size_t JPEG_FRAME_LENGTH = 9;

/** The size that the JPEG in [bytes] says it has. */
bool sizeOfJpeg(const std::vector<uint8_t>& bytes, int* width, int* height) {
    if (bytes.size() < 2 || bytes[0] != JPEG_MARK || bytes[1] != JPEG_START) return false;
    size_t at = 2;
    auto word = [&bytes](size_t index) { return bytes[index] << 8 | bytes[index + 1]; };
    while (at + JPEG_FRAME_LENGTH <= bytes.size() && bytes[at] == JPEG_MARK) {
        int kind = bytes[at + 1];
        if (kind == JPEG_SCAN) return false;
        // The kinds of frame, without the tables that are numbered among them.
        if (kind >= 0xC0 && kind <= 0xCF && kind != 0xC4 && kind != 0xC8 && kind != 0xCC) {
            *height = word(at + 5);
            *width = word(at + 7);
            return *width > 0 && *height > 0;
        }
        at += 2 + static_cast<size_t>(word(at + 2));
    }
    return false;
}

}  // namespace

std::shared_ptr<const PanelPicture> panelReadPicture(const std::vector<uint8_t>& bytes, int maxWidth, int maxHeight) {
    int width = 0;
    int height = 0;
    if (!sizeOfJpeg(bytes, &width, &height) || width > maxWidth || height > maxHeight || !ensureEngine(nullptr)) return nullptr;
    auto drawing = tvg::Picture::gen();
    if (drawing->load(reinterpret_cast<const char*>(bytes.data()), static_cast<uint32_t>(bytes.size()), "jpg", nullptr, true) != tvg::Result::Success) {
        delete drawing;
        return nullptr;
    }
    auto picture = std::make_shared<PanelPicture>();
    picture->width = width;
    picture->height = height;
    picture->pixels.resize(static_cast<size_t>(width) * static_cast<size_t>(height));
    uint32_t across = static_cast<uint32_t>(width);
    auto canvas = tvg::SwCanvas::gen();
    bool isReady = canvas->target(picture->pixels.data(), across, across, static_cast<uint32_t>(height), tvg::ColorSpace::ABGR8888S) == tvg::Result::Success;
    canvas->add(drawing);
    bool isDrawn = isReady && canvas->draw(true) == tvg::Result::Success && canvas->sync() == tvg::Result::Success;
    delete canvas;
    return isDrawn ? picture : nullptr;
}

#endif

bool panelPaint(PanelDocument* document, uint32_t* pixels, int width, int height, const char* fontPath, PanelFrame* frame) {
    if (document == nullptr || pixels == nullptr || width <= 0 || height <= 0) return false;
    auto started = std::chrono::steady_clock::now();
    if (!ensureEngine(fontPath)) return false;
    auto canvas = tvg::SwCanvas::gen();
    if (canvas->target(pixels, static_cast<uint32_t>(width), static_cast<uint32_t>(width), static_cast<uint32_t>(height), tvg::ColorSpace::ABGR8888S) != tvg::Result::Success) {
        return false;
    }
    Brush brush;
    Surface surface{canvas, {}};
    for (const PanelNode& root : document->roots) paintNode(&surface, document, &root, 0, 0, &brush);
    bool drew = canvas->draw(true) == tvg::Result::Success && canvas->sync() == tvg::Result::Success;
    delete canvas;
    if (!drew) return false;
    auto elapsed = std::chrono::steady_clock::now() - started;
    if (frame != nullptr) {
        frame->microseconds = static_cast<int>(std::chrono::duration_cast<std::chrono::microseconds>(elapsed).count());
        frame->milliseconds = frame->microseconds / 1000;
        frame->dirty = document->dirty;
        frame->documentBytes = document->byteSize;
        if (frame->dirty.w <= 0 || frame->dirty.h <= 0) frame->dirty = PanelRect{0, 0, width, height};
    }
    document->dirty = PanelRect{};
    return true;
}
