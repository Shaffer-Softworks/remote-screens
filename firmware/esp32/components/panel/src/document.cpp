#include "panel_player.h"

#include "expression.h"

#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <cstring>
#include <new>
#include <sstream>

#ifdef ESP_PLATFORM
#include "esp_heap_caps.h"
#include "esp_log.h"
#else
#include <cstdio>
#endif

void* panelNodeMemory(size_t bytes) {
#ifdef ESP_PLATFORM
    void* memory = heap_caps_malloc_prefer(bytes, 2, MALLOC_CAP_SPIRAM | MALLOC_CAP_8BIT, MALLOC_CAP_DEFAULT);
#else
    void* memory = std::malloc(bytes);
#endif
    if (memory == nullptr) throw std::bad_alloc();
    return memory;
}

void panelNodeFree(void* memory) {
    std::free(memory);
}

namespace {

constexpr int OP_HEADER = 0;
constexpr int OP_WIDTH = 16;
constexpr int OP_CLIP_RECT = 39;
constexpr int OP_PAINT = 40;
constexpr int OP_DRAW_RECT = 42;
constexpr int OP_DRAW_CIRCLE = 46;
constexpr int OP_DRAW_LINE = 47;
constexpr int OP_DRAW_ROUND_RECT = 51;
constexpr int OP_DRAW_OVAL = 56;
constexpr int OP_ROUNDED_CLIP = 54;
constexpr int OP_BACKGROUND = 55;
constexpr int OP_PADDING = 58;
constexpr int OP_CLICK = 59;
constexpr int OP_HEIGHT = 67;
constexpr int OP_BORDER = 107;
constexpr int OP_CLIP = 108;
constexpr int OP_BITMAP = 101;
constexpr int OP_TEXT = 102;
constexpr int OP_PATH = 123;
constexpr int OP_DRAW_PATH = 124;
constexpr int OP_MATRIX_SCALE = 126;
constexpr int OP_MATRIX_TRANSLATE = 127;
constexpr int OP_MATRIX_SKEW = 128;
constexpr int OP_MATRIX_ROTATE = 129;
constexpr int OP_MATRIX_SAVE = 130;
constexpr int OP_MATRIX_RESTORE = 131;
constexpr int OP_DRAW_TEXT = 133;
constexpr int OP_NAMED = 137;
constexpr int OP_COLOR = 138;
constexpr int OP_INT = 140;
constexpr int OP_FLOAT = 80;
constexpr int OP_FLOAT_EXPRESSION = 81;
constexpr int EXPRESSION_LIMIT = 256;
constexpr int OP_TOUCH = 157;
constexpr int OP_FIT_BOX = 176;
constexpr int OP_ROOT = 200;
constexpr int OP_CONTENT = 201;
constexpr int OP_BOX = 202;
constexpr int OP_ROW = 203;
constexpr int OP_COLUMN = 204;
constexpr int OP_CANVAS = 205;
constexpr int OP_VISIBILITY = 211;
constexpr int OP_CONTAINER_END = 214;
constexpr int OP_HOST_META = 216;
constexpr int OP_STATE = 217;
constexpr int OP_SCROLL = 226;
constexpr int OP_COLLAPSIBLE = 233;
constexpr int OP_IMAGE = 234;
constexpr int OP_CORE_TEXT = 239;
constexpr int OP_CONSTRAINTS = 243;
constexpr int CONSTRAIN_WIDTH = 0;
constexpr int REQUIRE_WIDTH = 2;
constexpr int OP_SEMANTICS = 250;

constexpr int TYPE_EXACT = 0;
constexpr int TYPE_FILL = 1;
constexpr int TYPE_WRAP = 2;
constexpr int TYPE_WEIGHT = 3;
constexpr int TYPE_EXACT_DP = 6;
constexpr int TYPE_FILL_MAX_WIDTH = 7;
constexpr int TYPE_FILL_MAX_HEIGHT = 8;
constexpr int POS_START = 1;
constexpr int POS_CENTER = 2;
constexpr int POS_END = 3;
constexpr int POS_TOP = 4;
constexpr int POS_BOTTOM = 5;
constexpr int POS_SPACE_BETWEEN = 6;
constexpr int POS_SPACE_EVENLY = 7;
constexpr int POS_SPACE_AROUND = 8;

constexpr int VISIBLE = 1;
constexpr int OVERRIDE_VISIBLE = 32;

constexpr int DOC_WIDTH = 5;
constexpr int DOC_HEIGHT = 6;
constexpr int DOC_DENSITY = 7;
constexpr int HEADER_MAGIC = 0x048C0000;
constexpr int COLOR_REF = 2;

constexpr int PARAM_FLOAT = 2;
constexpr int PARAM_BOOL = 5;
constexpr int PARAM_INTS = 6;
constexpr int PARAM_FLOATS = 7;
constexpr int P_COLOR = 3;
constexpr int P_COLOR_ID = 4;
constexpr int P_FONT_SIZE = 5;
constexpr int P_FONT_WEIGHT = 7;
constexpr int P_TEXT_ALIGN = 9;
constexpr int P_MAX_LINES = 11;
constexpr int P_LETTER_SPACING = 12;
constexpr int P_LINE_HEIGHT_ADD = 13;
constexpr int P_LINE_HEIGHT_MULTIPLIER = 14;
constexpr int P_UNDERLINE = 18;
constexpr int P_STRIKETHROUGH = 19;
constexpr int P_FONT_AXIS = 20;
constexpr int P_FONT_AXIS_VALUES = 21;
constexpr int P_AUTOSIZE = 22;
constexpr int P_MIN_FONT_SIZE = 25;
constexpr int P_MAX_FONT_SIZE = 26;

constexpr char PAGE_VARIABLE[] = "USER:page";

constexpr int CHANNEL_MAX = 255;
constexpr int PAINT_WEIGHT_MASK = 0x3FF;

/** A side of a picture shares its word with how the picture is written. */
constexpr int PICTURE_SIDE = 0xFFFF;

/** Room without an end, for what scrolls. */
constexpr float ENDLESS = 1.0e6f;

/** How much of what was in sight stays in sight, so that the eye keeps its place. */
constexpr float SCROLL_OVERLAP = 0.15f;
/** The size of a text that names none: a document leaves out what is at the library's own default. */
constexpr float TEXT_SIZE_LEFT_OUT = 36.f;
constexpr float TEXT_WIDTH_FACTOR = 0.55f;
constexpr float TEXT_LINE_FACTOR = 1.2f;

bool isContainer(int op) {
    switch (op) {
        case OP_CLICK:
        case OP_SCROLL:
        case OP_FIT_BOX:
        case OP_ROOT:
        case OP_CONTENT:
        case OP_BOX:
        case OP_ROW:
        case OP_COLUMN:
        case OP_CANVAS:
        case OP_STATE:
        case OP_COLLAPSIBLE:
        case OP_IMAGE:
        case OP_CORE_TEXT:
            return true;
        default:
            return false;
    }
}

bool isLayout(int op) {
    switch (op) {
        case OP_FIT_BOX:
        case OP_ROOT:
        case OP_BOX:
        case OP_ROW:
        case OP_COLUMN:
        case OP_CANVAS:
        case OP_STATE:
        case OP_COLLAPSIBLE:
        case OP_IMAGE:
        case OP_CORE_TEXT:
            return true;
        default:
            return false;
    }
}

class Reader {
public:
    Reader(const uint8_t* bytes, size_t size) : bytes_(bytes), size_(size) {}

    bool ok() const { return error_.empty(); }
    const std::string& error() const { return error_; }
    size_t offset() const { return offset_; }
    bool remaining() const { return offset_ < size_; }

    int u8() {
        if (offset_ >= size_) {
            fail("truncated byte");
            return 0;
        }
        return bytes_[offset_++];
    }

    int u16() {
        int high = u8();
        int low = u8();
        return (high << 8) | low;
    }

    int i32() {
        uint32_t value = 0;
        for (int shift = 24; shift >= 0; shift -= 8) value |= static_cast<uint32_t>(u8()) << shift;
        return static_cast<int>(value);
    }

    float f32() {
        uint32_t bits = static_cast<uint32_t>(i32());
        float value = 0;
        std::memcpy(&value, &bits, sizeof(value));
        return value;
    }

    std::string utf8() {
        int count = i32();
        if (count < 0 || offset_ + static_cast<size_t>(count) > size_) {
            fail("bad string");
            return {};
        }
        std::string text(reinterpret_cast<const char*>(bytes_ + offset_), static_cast<size_t>(count));
        offset_ += static_cast<size_t>(count);
        return text;
    }

    void skip(int count) {
        if (count < 0 || static_cast<size_t>(count) > size_ - offset_) {
            fail("bad length");
            return;
        }
        offset_ += static_cast<size_t>(count);
    }

    void fail(const std::string& message) {
        if (!error_.empty()) return;
        std::ostringstream out;
        out << message << " at " << offset_;
        error_ = out.str();
    }

private:
    const uint8_t* bytes_;
    size_t size_;
    size_t offset_ = 0;
    std::string error_;
};

/** A colour written as red, green, blue and alpha, each from 0 to 1. */
uint32_t readChannels(Reader* reader) {
    auto channel = [reader]() {
        float value = reader->f32();
        float scaled = value <= 1.f ? value * CHANNEL_MAX : value;
        return static_cast<uint32_t>(std::max(0, std::min(CHANNEL_MAX, static_cast<int>(std::lround(scaled)))));
    };
    uint32_t red = channel();
    uint32_t green = channel();
    uint32_t blue = channel();
    return (channel() << 24) | (red << 16) | (green << 8) | blue;
}

int parameterKind(int id) {
    switch (id) {
        case P_FONT_SIZE:
        case P_FONT_WEIGHT:
        case P_LETTER_SPACING:
        case P_LINE_HEIGHT_ADD:
        case P_LINE_HEIGHT_MULTIPLIER:
        case P_MIN_FONT_SIZE:
        case P_MAX_FONT_SIZE:
            return PARAM_FLOAT;
        case P_UNDERLINE:
        case P_STRIKETHROUGH:
        case P_AUTOSIZE:
            return PARAM_BOOL;
        case P_FONT_AXIS:
            return PARAM_INTS;
        case P_FONT_AXIS_VALUES:
            return PARAM_FLOATS;
        default:
            return 1;
    }
}

void readParameters(Reader* reader, int count, PanelNode* node) {
    for (int index = 0; index < count && reader->ok(); index++) {
        int id = reader->u8();
        switch (parameterKind(id)) {
            case PARAM_FLOAT: {
                float value = reader->f32();
                if (id == P_FONT_SIZE && !isReference(value)) node->fontSize = value;
                if (id == P_FONT_WEIGHT && !isReference(value)) node->fontWeight = value;
                break;
            }
            case PARAM_BOOL:
                reader->u8();
                break;
            case PARAM_INTS: {
                int values = reader->u16();
                for (int value = 0; value < values; value++) reader->i32();
                break;
            }
            case PARAM_FLOATS: {
                int values = reader->u16();
                for (int value = 0; value < values; value++) reader->f32();
                break;
            }
            default: {
                int value = reader->i32();
                if (id == P_COLOR) node->textColor = static_cast<uint32_t>(value);
                if (id == P_COLOR_ID) node->textColorId = value;
                if (id == P_TEXT_ALIGN) node->align = value;
                if (id == P_MAX_LINES) node->maxLines = std::max(1, value);
                break;
            }
        }
    }
}

void skipGradient(const std::vector<int>& words, size_t* index, int command) {
    if (*index >= words.size()) return;
    int colors = words[(*index)++] & 0xFF;
    *index += static_cast<size_t>(std::max(0, colors));
    if (*index >= words.size()) return;
    int stops = words[(*index)++];
    *index += static_cast<size_t>(std::max(0, stops));
    int kind = command >> 16;
    int extra = 0;
    if (kind == 0) extra = 5;
    else if (kind == 1) extra = 4;
    else if (kind == 2) extra = 2;
    else if (kind == 3) extra = 7;
    *index += static_cast<size_t>(extra);
}

void readPaint(Reader* reader, PanelNode* node) {
    int count = reader->i32();
    if (count < 0 || count > 4096) {
        reader->fail("bad paint");
        return;
    }
    node->fontSize = 0;
    std::vector<int> words(static_cast<size_t>(count));
    for (int index = 0; index < count; index++) words[static_cast<size_t>(index)] = reader->i32();
    size_t cursor = 0;
    while (cursor < words.size()) {
        int command = words[cursor++];
        int key = command & 0xFFFF;
        auto take = [&]() -> int {
            if (cursor >= words.size()) return 0;
            return words[cursor++];
        };
        switch (key) {
            case 1: {
                int bits = take();
                float size = 0;
                std::memcpy(&size, &bits, sizeof(size));
                if (size > 0.f) node->fontSize = size;
                break;
            }
            case 5: {
                int bits = take();
                std::memcpy(&node->paintStroke, &bits, sizeof(node->paintStroke));
                break;
            }
            case 8:
                node->paintStyle = command >> 16;
                break;
            case 16:
                // The family is not read: there is one. Its weight is in the lowest ten bits.
                node->fontWeight = static_cast<float>((command >> 16) & PAINT_WEIGHT_MASK);
                take();
                break;
            case 6:
            case 12:
            case 22:
            case 26:
                take();
                break;
            case 4:
                node->paintColor = static_cast<uint32_t>(take());
                node->hasPaint = true;
                node->paintIsRef = false;
                break;
            case 19:
                node->paintColorId = take();
                node->hasPaint = true;
                node->paintIsRef = true;
                break;
            case 9:
            case 13:
            case 20:
                take();
                break;
            case 23:
                cursor += static_cast<size_t>(std::max(0, command >> 16)) * 2;
                break;
            case 24:
                cursor += 3;
                break;
            case 25:
                cursor += static_cast<size_t>(std::max(0, command >> 16));
                break;
            case 11:
                skipGradient(words, &cursor, command);
                break;
            default:
                break;
        }
    }
}

void readHeader(Reader* reader, PanelDocument* document) {
    int major = reader->i32();
    reader->i32();
    reader->i32();
    if (major < 0x10000) {
        document->width = reader->i32();
        document->height = reader->i32();
        reader->i32();
        reader->i32();
        return;
    }
    if ((major & 0xFFFF0000) != HEADER_MAGIC) {
        reader->fail("bad header");
        return;
    }
    int length = reader->i32();
    if (length < 0 || length > 256) {
        reader->fail("bad header map");
        return;
    }
    for (int index = 0; index < length; index++) {
        int tag = reader->u16();
        reader->u16();
        int dataType = tag >> 10;
        int key = tag & 0x3F;
        if (dataType == 0) {
            int value = reader->i32();
            if (key == DOC_WIDTH) document->width = value;
            if (key == DOC_HEIGHT) document->height = value;
        } else if (dataType == 1) {
            float value = reader->f32();
            if (key == DOC_DENSITY && value > 0) document->density = value;
        } else if (dataType == 2) {
            reader->i32();
            reader->i32();
        } else if (dataType == 3) {
            reader->utf8();
        } else {
            reader->fail("bad header type");
            return;
        }
    }
}

bool readNode(Reader* reader, int op, PanelNode* node, PanelDocument* document) {
    node->op = op;
    switch (op) {
        case OP_HEADER:
            readHeader(reader, document);
            break;
        case OP_WIDTH:
            node->widthType = reader->i32();
            node->widthValue = reader->f32();
            break;
        case OP_HEIGHT:
            node->heightType = reader->i32();
            node->heightValue = reader->f32();
            break;
        case OP_PADDING:
            node->padLeft = reader->f32();
            node->padTop = reader->f32();
            node->padRight = reader->f32();
            node->padBottom = reader->f32();
            break;
        case OP_BACKGROUND: {
            int flags = reader->i32();
            node->backgroundColorId = reader->i32();
            reader->i32();
            reader->i32();
            uint32_t argb = readChannels(reader);
            reader->i32();
            node->hasBackground = true;
            node->backgroundIsRef = (flags & COLOR_REF) != 0;
            if (!node->backgroundIsRef) node->backgroundArgb = argb;
            break;
        }
        case OP_BORDER: {
            int flags = reader->i32();
            node->borderColorId = reader->i32();
            node->borderOnEdge = reader->i32() == 0;
            reader->i32();
            node->borderWidth = reader->f32();
            node->borderRadius = reader->f32();
            node->borderArgb = readChannels(reader);
            node->borderShape = reader->i32();
            node->borderIsRef = (flags & COLOR_REF) != 0;
            break;
        }
        case OP_ROUNDED_CLIP: {
            float corners[4] = {reader->f32(), reader->f32(), reader->f32(), reader->f32()};
            node->radius = 0;
            for (float corner : corners) node->radius = std::max(node->radius, isReference(corner) ? 0 : corner);
            break;
        }
        // The panel moves by itself what scrolls, so how Android follows the finger is skipped.
        case OP_SCROLL:
            node->scrolls = true;
            for (int word = 0; word < 4; word++) reader->i32();
            break;
        case OP_TOUCH: {
            for (int word = 0; word < 6; word++) reader->i32();
            for (int list = 0; list < 3; list++) {
                int count = reader->i32() & 0xFFFF;
                for (int index = 0; index < count && reader->ok(); index++) reader->i32();
            }
            break;
        }
        case OP_CLIP: break;
        case OP_VISIBILITY:
            node->hasVisibility = true;
            node->visibilityId = reader->i32();
            break;
        // Only its size: what is in the document is empty, and the picture comes by itself later.
        case OP_BITMAP: {
            int id = reader->i32();
            PanelPictureRoom room;
            room.width = reader->i32() & PICTURE_SIDE;
            room.height = reader->i32() & PICTURE_SIDE;
            reader->skip(reader->i32());
            document->pictures[id] = room;
            node->id = id;
            break;
        }
        case OP_TEXT: {
            int id = reader->i32();
            document->texts[id] = reader->utf8();
            node->textId = id;
            node->id = id;
            break;
        }
        case OP_NAMED: {
            int id = reader->i32();
            int type = reader->i32();
            std::string name = reader->utf8();
            document->names[name] = id;
            document->nameTypes[id] = type;
            node->id = id;
            break;
        }
        case OP_COLOR: {
            int id = reader->i32();
            document->colors[id] = static_cast<uint32_t>(reader->i32());
            node->id = id;
            break;
        }
        case OP_INT: {
            int id = reader->i32();
            int value = reader->i32();
            document->ints[id] = value;
            document->floats[id] = static_cast<float>(value);
            node->id = id;
            break;
        }
        case OP_FLOAT: {
            int id = reader->i32();
            document->floats[id] = reader->f32();
            node->id = id;
            break;
        }
        case OP_FLOAT_EXPRESSION: {
            int id = reader->i32();
            int length = reader->i32();
            int valueCount = length & 0xFFFF;
            int animationCount = (length >> 16) & 0xFFFF;
            if (valueCount > EXPRESSION_LIMIT || animationCount > EXPRESSION_LIMIT) {
                reader->fail("bad float expression");
                break;
            }
            PanelExpression expression;
            expression.id = id;
            expression.values.resize(static_cast<size_t>(valueCount));
            for (float& item : expression.values) item = reader->f32();
            // The panel draws no motion, so an animated value is the one it would settle on.
            for (int index = 0; index < animationCount; index++) reader->f32();
            document->expressions.push_back(std::move(expression));
            node->id = id;
            break;
        }
        case OP_PATH: {
            int packed = reader->i32();
            int id = packed & 0xFFFFFF;
            int count = reader->i32();
            if (count < 0 || count > 100000) {
                reader->fail("bad path");
                break;
            }
            std::vector<float> points(static_cast<size_t>(count));
            for (int index = 0; index < count; index++) points[static_cast<size_t>(index)] = reader->f32();
            document->paths[id] = std::move(points);
            node->pathId = id;
            break;
        }
        case OP_DRAW_PATH:
            node->pathId = reader->i32();
            break;
        case OP_DRAW_TEXT:
            node->textId = reader->i32();
            node->anchorX = reader->f32();
            node->anchorY = reader->f32();
            node->panX = reader->f32();
            node->panY = reader->f32();
            reader->i32();
            break;
        case OP_PAINT:
            readPaint(reader, node);
            break;
        case OP_CLIP_RECT:
            reader->f32();
            reader->f32();
            reader->f32();
            reader->f32();
            break;
        case OP_DRAW_RECT:
        case OP_DRAW_OVAL:
        case OP_DRAW_LINE:
            node->boxLeft = reader->f32();
            node->boxTop = reader->f32();
            node->boxRight = reader->f32();
            node->boxBottom = reader->f32();
            break;
        case OP_DRAW_CIRCLE:
            node->boxLeft = reader->f32();
            node->boxTop = reader->f32();
            node->radiusX = reader->f32();
            node->radiusY = node->radiusX;
            break;
        case OP_DRAW_ROUND_RECT:
            node->boxLeft = reader->f32();
            node->boxTop = reader->f32();
            node->boxRight = reader->f32();
            node->boxBottom = reader->f32();
            node->radiusX = reader->f32();
            node->radiusY = reader->f32();
            break;
        case OP_HOST_META: {
            reader->i32();
            int metadataId = reader->i32();
            auto found = document->texts.find(metadataId);
            if (found != document->texts.end()) node->action = found->second;
            node->textId = metadataId;
            break;
        }
        case OP_CONSTRAINTS: {
            int kind = reader->u8();
            float least = reader->f32();
            reader->f32();
            if (kind == CONSTRAIN_WIDTH || kind == REQUIRE_WIDTH) node->minWidth = least;
            break;
        }
        case OP_SEMANTICS:
            reader->i32();
            reader->u8();
            reader->i32();
            reader->i32();
            reader->u8();
            reader->u8();
            reader->u8();
            break;
        case OP_MATRIX_TRANSLATE:
        case OP_MATRIX_SKEW:
            reader->f32();
            reader->f32();
            break;
        case OP_MATRIX_ROTATE:
            reader->f32();
            reader->f32();
            reader->f32();
            break;
        case OP_MATRIX_SCALE:
            reader->f32();
            reader->f32();
            reader->f32();
            reader->f32();
            break;
        case OP_MATRIX_SAVE:
        case OP_MATRIX_RESTORE:
        case OP_CLICK:
            break;
        case OP_ROOT:
        case OP_CONTENT:
            node->id = reader->i32();
            break;
        case OP_CANVAS:
            node->id = reader->i32();
            reader->i32();
            break;
        case OP_BOX:
        case OP_FIT_BOX:
            node->id = reader->i32();
            reader->i32();
            node->alignH = reader->i32();
            node->alignV = reader->i32();
            break;
        case OP_ROW:
        case OP_COLUMN:
        case OP_COLLAPSIBLE:
            node->id = reader->i32();
            reader->i32();
            node->alignH = reader->i32();
            node->alignV = reader->i32();
            node->spacedBy = reader->f32();
            break;
        case OP_STATE:
            node->id = reader->i32();
            reader->i32();
            reader->i32();
            reader->i32();
            node->indexId = reader->i32();
            break;
        // How it fits is skipped: the panel fills the box and cuts off what is over, as the add-on asks for.
        case OP_IMAGE:
            node->id = reader->i32();
            reader->i32();
            node->pictureId = reader->i32();
            reader->i32();
            reader->f32();
            break;
        case OP_CORE_TEXT: {
            node->textId = reader->i32();
            node->fontSize = TEXT_SIZE_LEFT_OUT;
            int count = reader->u16();
            readParameters(reader, count, node);
            break;
        }
        default:
            reader->fail("opcode " + std::to_string(op));
            return false;
    }
    return reader->ok();
}

/** Reads every operation into a tree. A node still open is the last of its siblings, so the pointers in [open] hold. */
void readTree(Reader* reader, PanelDocument* document) {
    std::vector<PanelNode*> open;
    while (reader->ok() && reader->remaining()) {
        int op = reader->u8();
        if (op == OP_CONTAINER_END && !open.empty()) {
            open.pop_back();
            continue;
        }
        PanelNodes& siblings = open.empty() ? document->roots : open.back()->children;
        siblings.emplace_back();
        PanelNode* node = &siblings.back();
        if (!readNode(reader, op, node, document)) return;
        if (!isContainer(op)) continue;
        if (open.size() >= PANEL_NESTING) {
            reader->fail("nested too deep");
            return;
        }
        open.push_back(node);
    }
    if (!open.empty()) reader->fail("unclosed container");
}

void logExpression(int id, int unknown) {
#ifdef ESP_PLATFORM
    ESP_LOGW("panel", "float %d keeps its last value: cannot work out its expression (0x%x)", id, unknown);
#else
    std::fprintf(stderr, "float %d keeps its last value: cannot work out its expression (0x%x)\n", id, unknown);
#endif
}

/** Works out every expression, in document order, and adds the ids of the floats that changed to [changed]. */
void evaluate(PanelDocument* document, std::vector<int>* changed) {
    for (PanelExpression& expression : document->expressions) {
        float value = 0;
        int unknown = 0;
        if (!evaluateExpression(expression.values, document->floats, &value, &unknown)) {
            if (!expression.failed) logExpression(expression.id, unknown);
            expression.failed = true;
            continue;
        }
        auto held = document->floats.find(expression.id);
        if (held != document->floats.end() && held->second == value) continue;
        document->floats[expression.id] = value;
        changed->push_back(expression.id);
    }
}

bool fills(int type) {
    return type < 0 || type == TYPE_FILL || type == TYPE_WEIGHT || type == TYPE_FILL_MAX_WIDTH || type == TYPE_FILL_MAX_HEIGHT;
}

/** Whether a side of [node] with no size of its own is as long as what is in it. Only a canvas has nothing to go by. */
bool wraps(const PanelNode* node, int type) {
    return type == TYPE_WRAP || (type < 0 && node->op != OP_CANVAS);
}

bool stretches(const PanelNode* node, int type) {
    return !wraps(node, type) && fills(type);
}

void absorb(PanelNode* node) {
    for (PanelNode& child : node->children) {
        if (child.op == OP_WIDTH) {
            node->widthType = child.widthType;
            node->widthValue = child.widthValue;
        } else if (child.op == OP_HEIGHT) {
            node->heightType = child.heightType;
            node->heightValue = child.heightValue;
        } else if (child.op == OP_PADDING) {
            node->padLeft = child.padLeft;
            node->padTop = child.padTop;
            node->padRight = child.padRight;
            node->padBottom = child.padBottom;
        } else if (child.op == OP_BACKGROUND) {
            node->hasBackground = true;
            node->backgroundIsRef = child.backgroundIsRef;
            node->backgroundColorId = child.backgroundColorId;
            node->backgroundArgb = child.backgroundArgb;
            node->borderIsUnder = node->borderWidth != 0.f;
        } else if (child.op == OP_BORDER) {
            node->borderWidth = child.borderWidth;
            node->borderRadius = child.borderRadius;
            node->borderShape = child.borderShape;
            node->borderOnEdge = child.borderOnEdge;
            node->borderIsUnder = false;
            node->borderIsRef = child.borderIsRef;
            node->borderColorId = child.borderColorId;
            node->borderArgb = child.borderArgb;
        } else if (child.op == OP_SCROLL) {
            node->scrolls = true;
        } else if (child.op == OP_CONSTRAINTS) {
            node->minWidth = std::max(node->minWidth, child.minWidth);
        } else if (child.op == OP_ROUNDED_CLIP) {
            node->radius = std::max(node->radius, child.radius);
        } else if (child.op == OP_VISIBILITY) {
            node->hasVisibility = true;
            node->visibilityId = child.visibilityId;
        } else if (child.op != OP_WIDTH) {
            absorb(&child);
        }
    }
}

void bindActions(PanelDocument* document, PanelNode* node) {
    if (node->op == OP_HOST_META && node->action.empty()) {
        auto found = document->texts.find(node->textId);
        if (found != document->texts.end()) node->action = found->second;
    }
    for (PanelNode& child : node->children) bindActions(document, &child);
}

void pullAction(PanelNode* node) {
    for (PanelNode& child : node->children) {
        pullAction(&child);
        bool click = child.op == OP_CLICK || child.op == OP_HOST_META;
        if (node->action.empty() && click) node->action = child.action;
    }
}

void resolveShow(PanelDocument* document, PanelNode* node) {
    if (node->hasVisibility) {
        int value = VISIBLE;
        auto found = document->ints.find(node->visibilityId);
        if (found != document->ints.end()) value = found->second;
        node->shown = value == VISIBLE || value == OVERRIDE_VISIBLE;
        node->takesSpace = node->shown || value == 2 || value == 64;
    }
    for (PanelNode& child : node->children) resolveShow(document, &child);
}

std::vector<PanelNode*> layoutKids(PanelNode* node) {
    std::vector<PanelNode*> kids;
    for (PanelNode& child : node->children) {
        if (child.op == OP_CONTENT) {
            for (PanelNode& nested : child.children) {
                if (isLayout(nested.op)) kids.push_back(&nested);
            }
            return kids;
        }
    }
    for (PanelNode& child : node->children) {
        if (isLayout(child.op)) kids.push_back(&child);
    }
    return kids;
}

float textWidth(const PanelDocument* document, const PanelNode* node) {
    const std::string* text = document->text(node->textId);
    if (text != nullptr && text->empty()) return 0;
    if (text != nullptr) {
        float measured = panelTextWidth(text->c_str(), node->fontSize, panelFaceOf(*text, node->fontWeight));
        if (measured > 0.f) return measured;
    }
    float letters = text == nullptr ? 1.f : static_cast<float>(std::max<size_t>(1, text->size()));
    return letters * node->fontSize * TEXT_WIDTH_FACTOR;
}

float textLine(const PanelNode* node) {
    float measured = panelTextLine(node->fontSize);
    if (measured > 0.f) return measured;
    return node->fontSize * TEXT_LINE_FACTOR;
}

/** What a text takes of a room this wide when it goes on in a next line: the longest line, or all their heights. */
float wrappedText(const PanelDocument* document, const PanelNode* node, float width, bool horizontal) {
    const std::string* text = document->text(node->textId);
    if (text == nullptr) return horizontal ? 0.f : textLine(node);
    PanelFace face = panelFaceOf(*text, node->fontWeight);
    std::vector<std::string> lines = panelTextLines(*text, node->fontSize, width, node->maxLines, face);
    if (!horizontal) return textLine(node) * static_cast<float>(std::max<size_t>(1, lines.size()));
    float longest = 0;
    for (const std::string& line : lines) longest = std::max(longest, panelTextWidth(line.c_str(), node->fontSize, face));
    return longest;
}

struct Frame {
    float x;
    float y;
    float w;
    float h;
};

void place(PanelDocument* document, PanelNode* node, Frame area);

PanelNode* fitting(const PanelDocument* document, PanelNode* node, Frame inner);

float along(const PanelDocument* document, PanelNode* node, Frame inner, bool horizontal);

/** The child of a state layout that is on show, or -1 for a layout that shows them all. */
int stateOf(const PanelDocument* document, const PanelNode* node) {
    if (node->op != OP_STATE) return -1;
    auto found = document->ints.find(node->indexId);
    return found == document->ints.end() ? 0 : found->second;
}

/** The room for a child of a row, and its width there. */
struct RowPlace {
    Frame room;
    float width;
};

/**
 * How the [kids] of the row [node] divide [room]. As in the Android player each gets what those before it leave, so that
 * a long text ends in "…" at the end of the row. What stretches shares the rest.
 */
std::vector<RowPlace> rowPlaces(const PanelDocument* document, const PanelNode* node, const std::vector<PanelNode*>& kids, Frame room) {
    std::vector<RowPlace> places(kids.size(), RowPlace{room, 0});
    float gap = std::max(0.f, node->spacedBy);
    float left = room.w;
    int count = 0;
    int flex = 0;
    for (PanelNode* kid : kids) count += kid->takesSpace ? 1 : 0;
    if (count > 1) left -= gap * static_cast<float>(count - 1);
    for (size_t index = 0; index < kids.size(); index++) {
        PanelNode* kid = kids[index];
        if (!kid->takesSpace) continue;
        if (stretches(kid, kid->widthType)) {
            flex++;
            continue;
        }
        places[index].room.w = std::max(0.f, left);
        places[index].width = along(document, kid, places[index].room, true);
        left -= places[index].width;
    }
    float share = flex > 0 ? std::max(0.f, left) / static_cast<float>(flex) : 0.f;
    for (size_t index = 0; index < kids.size(); index++) {
        if (kids[index]->takesSpace && stretches(kids[index], kids[index]->widthType)) places[index].room.w = places[index].width = share;
    }
    return places;
}

/**
 * How many of [kids] show in a column that collapses, [high] pixels high: from the first that does not fit on, none does,
 * as in the Android player. Only the first one always shows, as half a name says more than an empty tile.
 */
size_t uncollapsed(const PanelDocument* document, const std::vector<PanelNode*>& kids, Frame room) {
    float used = 0;
    bool isFirst = true;
    for (size_t at = 0; at < kids.size(); at++) {
        if (!kids[at]->takesSpace) continue;
        used += along(document, kids[at], room, false);
        if (!isFirst && used > room.h + 0.5f) return at;
        isFirst = false;
    }
    return kids.size();
}

/** What the children of [node] take up in [room]: one after the other along a row or column, or else the largest. */
float contentOf(const PanelDocument* document, PanelNode* node, Frame room, bool horizontal) {
    bool column = node->op == OP_COLUMN || node->op == OP_COLLAPSIBLE;
    bool adds = horizontal ? node->op == OP_ROW : column;
    int state = stateOf(document, node);
    int index = 0;
    int count = 0;
    float total = 0;
    std::vector<PanelNode*> kids = layoutKids(node);
    if (node->op == OP_COLLAPSIBLE) kids.resize(uncollapsed(document, kids, room));
    std::vector<RowPlace> places;
    if (node->op == OP_ROW && !node->scrolls) places = rowPlaces(document, node, kids, room);
    for (size_t at = 0; at < kids.size(); at++) {
        PanelNode* kid = kids[at];
        bool isOther = state >= 0 && index++ != state;
        if (isOther || (state < 0 && !kid->takesSpace)) continue;
        float size = 0;
        if (places.empty()) size = along(document, kid, room, horizontal);
        else size = horizontal ? places[at].width : along(document, kid, places[at].room, false);
        total = adds ? total + size : std::max(total, size);
        count++;
    }
    if (adds && count > 1) total += std::max(0.f, node->spacedBy) * static_cast<float>(count - 1);
    return total;
}

/** The size [node] asks for in [inner]. */
float along(const PanelDocument* document, PanelNode* node, Frame inner, bool horizontal) {
    int type = horizontal ? node->widthType : node->heightType;
    float available = horizontal ? inner.w : inner.h;
    float value = document->resolve(horizontal ? node->widthValue : node->heightValue);
    if (type == TYPE_EXACT) return value;
    if (type == TYPE_EXACT_DP) return value * document->density;
    if (!wraps(node, type)) return available;
    // How high something is goes by its own width, where it has one.
    bool hasWidth = node->widthType == TYPE_EXACT || node->widthType == TYPE_EXACT_DP;
    if (!horizontal && hasWidth) inner.w = along(document, node, inner, true);
    // A least width counts for the text's own size too, so a fit box and its child agree.
    if (node->op == OP_CORE_TEXT) {
        float size = 0;
        if (document->wrapsText) size = wrappedText(document, node, inner.w, horizontal);
        else size = horizontal ? textWidth(document, node) : textLine(node);
        return horizontal ? std::max(document->resolve(node->minWidth), size) : size;
    }
    float across = document->resolve(node->padLeft) + document->resolve(node->padRight);
    float down = document->resolve(node->padTop) + document->resolve(node->padBottom);
    Frame room{0, 0, std::max(0.f, inner.w - across), std::max(0.f, inner.h - down)};
    float content = 0;
    if (node->op == OP_FIT_BOX) {
        PanelNode* child = fitting(document, node, room);
        if (child == nullptr) return 0;
        content = along(document, child, room, horizontal);
    } else {
        content = contentOf(document, node, room, horizontal);
    }
    float size = content + (horizontal ? across : down);
    if (horizontal) size = std::max(size, document->resolve(node->minWidth));
    return std::min(available, size);
}

/** The first child that fits in [inner], as in the Android player; with none, the last, which is the smallest. */
PanelNode* fitting(const PanelDocument* document, PanelNode* node, Frame inner) {
    PanelNode* last = nullptr;
    for (PanelNode* kid : layoutKids(node)) {
        if (!kid->takesSpace) continue;
        last = kid;
        float least = document->resolve(kid->minWidth);
        // A text with a least width is shortened when it turns out longer, so only that width counts.
        bool shortens = kid->op == OP_CORE_TEXT && least > 0;
        float width = shortens ? least : std::max(least, along(document, kid, inner, true));
        if (width <= inner.w + 1.f && along(document, kid, inner, false) <= inner.h + 1.f) return kid;
    }
    return last;
}

/** Where something [size] long starts in [room]. */
float startOf(int position, float room, float size) {
    if (position == POS_CENTER) return (room - size) / 2.f;
    if (position == POS_END || position == POS_BOTTOM) return room - size;
    return 0;
}

void placeKids(PanelDocument* document, PanelNode* node, Frame inner) {
    std::vector<PanelNode*> kids = layoutKids(node);
    if (node->op == OP_STATE) {
        int index = stateOf(document, node);
        int seen = 0;
        for (PanelNode* kid : kids) {
            kid->shown = seen == index;
            kid->takesSpace = seen == index;
            if (seen == index) place(document, kid, inner);
            seen++;
        }
        return;
    }
    if (node->op == OP_FIT_BOX) {
        PanelNode* best = fitting(document, node, inner);
        for (PanelNode* kid : kids) kid->shown = kid == best;
        if (best != nullptr) {
            float width = stretches(best, best->widthType) ? inner.w : std::min(inner.w, along(document, best, inner, true));
            float height = stretches(best, best->heightType) ? inner.h : std::min(inner.h, along(document, best, inner, false));
            float x = inner.x + startOf(node->alignH, inner.w, width);
            float y = inner.y + startOf(node->alignV, inner.h, height);
            place(document, best, Frame{x, y, width, height});
        }
        return;
    }
    bool row = node->op == OP_ROW;
    bool column = node->op == OP_COLUMN || node->op == OP_COLLAPSIBLE;
    if (!row && !column) {
        for (PanelNode* kid : kids) {
            if (!kid->takesSpace) continue;
            // As in the Android player, nothing is larger than the box it is in.
            float width = stretches(kid, kid->widthType) ? inner.w : std::min(inner.w, along(document, kid, inner, true));
            float height = stretches(kid, kid->heightType) ? inner.h : std::min(inner.h, along(document, kid, inner, false));
            float x = inner.x;
            float y = inner.y;
            if (node->alignH == POS_END) x += inner.w - width;
            else if (node->alignH == POS_CENTER) x += (inner.w - width) / 2.f;
            else if (node->alignH != POS_START) x = inner.x;
            if (node->alignV == POS_BOTTOM) y += inner.h - height;
            else if (node->alignV == POS_CENTER) y += (inner.h - height) / 2.f;
            else if (node->alignV != POS_TOP) y = inner.y;
            place(document, kid, Frame{x, y, std::max(0.f, width), std::max(0.f, height)});
        }
        return;
    }
    if (node->op == OP_COLLAPSIBLE) {
        size_t shown = uncollapsed(document, kids, inner);
        for (size_t at = 0; at < kids.size(); at++) {
            if (at >= shown) kids[at]->shown = false;
            else if (!kids[at]->hasVisibility) kids[at]->shown = true;
        }
        kids.resize(shown);
    }
    // What scrolls has all the length it wants, and what stretches in it takes the length in sight.
    Frame room = inner;
    if (node->scrolls) (row ? room.w : room.h) = ENDLESS;
    float gap = std::max(0.f, node->spacedBy);
    int flex = 0;
    int count = 0;
    float used = 0;
    std::vector<RowPlace> places;
    if (row && !node->scrolls) places = rowPlaces(document, node, kids, room);
    for (size_t at = 0; at < kids.size(); at++) {
        PanelNode* kid = kids[at];
        if (!kid->takesSpace) continue;
        count++;
        bool stretch = row ? stretches(kid, kid->widthType) : stretches(kid, kid->heightType);
        if (stretch) flex++;
        else used += places.empty() ? along(document, kid, room, row) : places[at].width;
    }
    if (count > 1) used += gap * static_cast<float>(count - 1);
    float free = std::max(0.f, (row ? inner.w : inner.h) - used);
    float share = flex > 0 ? free / static_cast<float>(flex) : 0;
    int mainAlign = row ? node->alignH : node->alignV;
    float lead = 0;
    float between = 0;
    if (flex == 0 && count > 0) {
        if (mainAlign == POS_CENTER) lead = free / 2.f;
        else if (mainAlign == POS_END || mainAlign == POS_BOTTOM) lead = free;
        else if (mainAlign == POS_SPACE_EVENLY) {
            between = free / static_cast<float>(count + 1);
            lead = between;
        } else if (mainAlign == POS_SPACE_AROUND) {
            between = free / static_cast<float>(count);
            lead = between / 2.f;
        } else if (mainAlign == POS_SPACE_BETWEEN && count > 1) {
            between = free / static_cast<float>(count - 1);
        }
    }
    float cursor = (row ? inner.x : inner.y) + lead;
    if (node->scrolls) {
        PanelScroll& scroll = document->scrolls[node->id];
        scroll = PanelScroll{row, inner.x, inner.y, inner.w, inner.h, used + share * static_cast<float>(flex), scroll.offset};
        scroll.offset = std::max(0.f, std::min(scroll.offset, scroll.hidden()));
        cursor -= scroll.offset;
    }
    int crossAlign = row ? node->alignV : node->alignH;
    for (size_t at = 0; at < kids.size(); at++) {
        PanelNode* kid = kids[at];
        if (!kid->takesSpace) continue;
        Frame own = places.empty() ? room : places[at].room;
        bool stretch = row ? stretches(kid, kid->widthType) : stretches(kid, kid->heightType);
        float main = stretch ? share : along(document, kid, own, row);
        float crossAvail = row ? inner.h : inner.w;
        bool crossFill = row ? stretches(kid, kid->heightType) : stretches(kid, kid->widthType);
        float crossSize = crossFill ? crossAvail : std::min(crossAvail, along(document, kid, own, !row));
        float cross = row ? inner.y : inner.x;
        if (crossAlign == POS_CENTER) cross += (crossAvail - crossSize) / 2.f;
        else if (crossAlign == POS_END || crossAlign == POS_BOTTOM) cross += crossAvail - crossSize;
        Frame child = row
            ? Frame{cursor, cross, main, std::max(0.f, crossSize)}
            : Frame{cross, cursor, std::max(0.f, crossSize), main};
        place(document, kid, child);
        cursor += main + gap + between;
    }
}

void place(PanelDocument* document, PanelNode* node, Frame area) {
    if (!node->takesSpace) {
        node->shown = false;
        return;
    }
    float padLeft = document->resolve(node->padLeft);
    float padTop = document->resolve(node->padTop);
    float padRight = document->resolve(node->padRight);
    float padBottom = document->resolve(node->padBottom);
    node->x = area.x;
    node->y = area.y;
    node->w = std::max(0.f, area.w);
    node->h = std::max(0.f, area.h);
    Frame inner{
        area.x + padLeft,
        area.y + padTop,
        std::max(0.f, area.w - padLeft - padRight),
        std::max(0.f, area.h - padTop - padBottom),
    };
    placeKids(document, node, inner);
}

bool contains(const std::vector<int>& ids, int id) {
    return std::find(ids.begin(), ids.end(), id) != ids.end();
}

bool names(const std::vector<int>& ids, float value) {
    return isReference(value) && contains(ids, referenceId(value));
}

/** Whether a change to one of [ids] can move or resize [node], and so its neighbours. */
bool sizedBy(const PanelNode* node, const std::vector<int>& ids) {
    return (node->hasVisibility && contains(ids, node->visibilityId)) || names(ids, node->widthValue) ||
        names(ids, node->heightValue) || names(ids, node->padLeft) || names(ids, node->padTop) ||
        names(ids, node->padRight) || names(ids, node->padBottom);
}

bool drawnWith(const PanelNode* node, const std::vector<int>& ids) {
    return contains(ids, node->textId) || (node->pictureId != 0 && contains(ids, node->pictureId)) || contains(ids, node->textColorId) || contains(ids, node->indexId) ||
        (node->backgroundIsRef && contains(ids, node->backgroundColorId)) ||
        (node->borderIsRef && contains(ids, node->borderColorId)) || names(ids, node->borderWidth) ||
        names(ids, node->borderRadius) || (node->paintIsRef && contains(ids, node->paintColorId)) || names(ids, node->boxLeft) ||
        names(ids, node->boxTop) || names(ids, node->boxRight) || names(ids, node->boxBottom) ||
        names(ids, node->radiusX) || names(ids, node->radiusY) || names(ids, node->anchorX) ||
        names(ids, node->anchorY) || names(ids, node->panX) || names(ids, node->panY);
}

bool anyUses(const PanelNode* node, const std::vector<int>& ids) {
    if (sizedBy(node, ids) || drawnWith(node, ids)) return true;
    for (const PanelNode& child : node->children) {
        if (anyUses(&child, ids)) return true;
    }
    return false;
}

void include(PanelRect* rect, const PanelRect& more) {
    if (more.w <= 0 || more.h <= 0) return;
    if (rect->w <= 0) {
        *rect = more;
        return;
    }
    int farX = std::max(rect->x + rect->w, more.x + more.w);
    int farY = std::max(rect->y + rect->h, more.y + more.h);
    rect->x = std::min(rect->x, more.x);
    rect->y = std::min(rect->y, more.y);
    rect->w = farX - rect->x;
    rect->h = farY - rect->y;
}

PanelRect areaOf(const PanelNode* node) {
    // An outline on the edge is half outside of it.
    float outside = node->borderOnEdge && !isReference(node->borderWidth) ? node->borderWidth / 2.f : 0.f;
    int left = static_cast<int>(std::floor(node->x - outside));
    int top = static_cast<int>(std::floor(node->y - outside));
    int right = static_cast<int>(std::ceil(node->x + node->w + outside));
    int bottom = static_cast<int>(std::ceil(node->y + node->h + outside));
    return PanelRect{left, top, right - left, bottom - top};
}

/**
 * Adds to [rect] what changes on screen with [ids]. A drawing has no size of its own, so it marks its canvas; what
 * can move its neighbours marks [parent], the closest placed node around it. A page that is not on show is skipped.
 */
void mark(const PanelDocument* document, const PanelNode* node, const std::vector<int>& ids, const PanelRect& parent, PanelRect* rect) {
    if (sizedBy(node, ids)) include(rect, parent);
    if (!node->shown) return;
    PanelRect area = node->w > 0 && node->h > 0 ? areaOf(node) : parent;
    if (node->op == OP_FIT_BOX && anyUses(node, ids)) {
        include(rect, area);
        return;
    }
    if (drawnWith(node, ids)) include(rect, area);
    auto scroll = node->scrolls ? document->scrolls.find(node->id) : document->scrolls.end();
    if (scroll == document->scrolls.end()) {
        for (const PanelNode& child : node->children) mark(document, &child, ids, area, rect);
        return;
    }
    // Only what is in sight changes on screen.
    PanelRect inside;
    for (const PanelNode& child : node->children) mark(document, &child, ids, area, &inside);
    int left = std::max(inside.x, area.x);
    int top = std::max(inside.y, area.y);
    int right = std::min(inside.x + inside.w, area.x + area.w);
    int bottom = std::min(inside.y + inside.h, area.y + area.h);
    include(rect, PanelRect{left, top, right - left, bottom - top});
}

std::string hitAt(const PanelDocument* document, const PanelNode* node, float x, float y, float* bestArea) {
    if (!node->shown) return {};
    std::string found;
    if (!node->action.empty() && x >= node->x && y >= node->y && x < node->x + node->w && y < node->y + node->h) {
        float area = node->w * node->h;
        if (area > 0 && area < *bestArea) {
            *bestArea = area;
            found = node->action;
        }
    }
    if (document->cutsOff(*node, x, y)) return found;
    for (const PanelNode& child : node->children) {
        std::string nested = hitAt(document, &child, x, y, bestArea);
        if (!nested.empty()) found = nested;
    }
    return found;
}

/** The innermost node at a point that scrolls that way and is not at its end. */
void findScroller(const PanelDocument* document, const PanelNode& node, float x, float y, bool isRow, int direction, int* id) {
    if (!node.shown || document->cutsOff(node, x, y)) return;
    if (node.scrolls) {
        auto found = document->scrolls.find(node.id);
        if (found != document->scrolls.end() && found->second.isRow == isRow) {
            const PanelScroll& scroll = found->second;
            float hidden = scroll.hidden();
            bool moves = direction == 0 ? hidden > 0.f : (direction > 0 ? scroll.offset < hidden : scroll.offset > 0.f);
            if (moves) *id = node.id;
        }
    }
    for (const PanelNode& child : node.children) findScroller(document, child, x, y, isRow, direction, id);
}

PanelNode* scrollingNode(PanelNodes* nodes, int id) {
    for (PanelNode& node : *nodes) {
        if (node.scrolls && node.id == id && node.shown) return &node;
        PanelNode* found = scrollingNode(&node.children, id);
        if (found != nullptr) return found;
    }
    return nullptr;
}

}  // namespace

bool PanelDocument::load(const uint8_t* bytes, size_t size, std::string* error) {
    *this = PanelDocument{};
    byteSize = static_cast<int>(size);
    Reader reader(bytes, size);
    readTree(&reader, this);
    if (!reader.ok()) {
        if (error != nullptr) *error = reader.error();
        return false;
    }
    for (PanelNode& root : roots) {
        absorb(&root);
        bindActions(this, &root);
        pullAction(&root);
    }
    std::vector<int> changed;
    evaluate(this, &changed);
    if (width <= 0) width = 320;
    if (height <= 0) height = 240;
    layout();
    return true;
}

const std::string* PanelDocument::text(int id) const {
    auto found = texts.find(id);
    return found == texts.end() ? nullptr : &found->second;
}

float PanelDocument::resolve(float value) const {
    if (!isReference(value)) return value;
    auto found = floats.find(referenceId(value));
    return found == floats.end() ? 0 : found->second;
}

int PanelDocument::page() const {
    auto name = names.find(PAGE_VARIABLE);
    if (name == names.end()) return 0;
    auto value = ints.find(name->second);
    return value == ints.end() ? 0 : value->second;
}

uint32_t PanelDocument::colorOf(int id, uint32_t fallback) const {
    auto found = colors.find(id);
    return found == colors.end() ? fallback : found->second;
}

bool PanelDocument::setVar(const std::string& name, const std::string& type, const std::string& value) {
    std::string key = name;
    auto found = names.find(key);
    if (found == names.end() && key.rfind("USER:", 0) != 0) found = names.find("USER:" + key);
    if (found == names.end() && key.rfind("USER:", 0) == 0) found = names.find(key.substr(5));
    if (found == names.end()) return false;
    int id = found->second;
    bool changed = false;
    if (type == "s" || type == "string") {
        changed = texts[id] != value;
        texts[id] = value;
    } else if (type == "i" || type == "int") {
        int parsed = std::atoi(value.c_str());
        changed = ints[id] != parsed;
        ints[id] = parsed;
        floats[id] = static_cast<float>(parsed);
    } else if (type == "f" || type == "float") {
        float parsed = std::strtof(value.c_str(), nullptr);
        changed = floats[id] != parsed;
        floats[id] = parsed;
    } else if (type == "c" || type == "color") {
        uint32_t parsed = static_cast<uint32_t>(std::strtoul(value.c_str(), nullptr, 16));
        changed = colors[id] != parsed;
        colors[id] = parsed;
    }
    if (!changed) return false;
    std::vector<int> ids{id};
    evaluate(this, &ids);
    PanelRect page{0, 0, width, height};
    PanelRect next;
    for (const PanelNode& root : roots) mark(this, &root, ids, page, &next);
    include(&dirty, next);
    return true;
}

const PanelPictureRoom* PanelDocument::pictureRoom(const std::string& name) const {
    auto found = names.find("USER:" + name);
    if (found == names.end()) return nullptr;
    auto room = pictures.find(found->second);
    return room == pictures.end() ? nullptr : &room->second;
}

bool PanelDocument::setPicture(const std::string& name, std::shared_ptr<const PanelPicture> picture) {
    if (pictureRoom(name) == nullptr) return false;
    int id = names["USER:" + name];
    PanelPictureRoom& room = pictures[id];
    if (room.picture == picture) return false;
    room.picture = std::move(picture);
    PanelRect next;
    for (const PanelNode& root : roots) mark(this, &root, {id}, PanelRect{0, 0, width, height}, &next);
    include(&dirty, next);
    return true;
}

void PanelDocument::layout() {
    for (PanelNode& root : roots) resolveShow(this, &root);
    Frame screen{0, 0, static_cast<float>(width), static_cast<float>(height)};
    for (PanelNode& root : roots) {
        if (root.op == OP_ROOT || isLayout(root.op)) place(this, &root, screen);
    }
    if (dirty.w <= 0) dirty = PanelRect{0, 0, width, height};
}

bool PanelDocument::cutsOff(const PanelNode& node, float x, float y) const {
    if (!node.scrolls) return false;
    auto found = scrolls.find(node.id);
    return found != scrolls.end() && !found->second.contains(x, y);
}

int PanelDocument::scrollerAt(float x, float y, bool isRow, int direction) const {
    int id = 0;
    for (const PanelNode& root : roots) findScroller(this, root, x, y, isRow, direction, &id);
    return id;
}

void PanelDocument::scroll(int id, int direction) {
    auto found = scrolls.find(id);
    PanelNode* node = scrollingNode(&roots, id);
    if (found == scrolls.end() || node == nullptr) return;
    PanelScroll& scroll = found->second;
    float start = scroll.isRow ? scroll.x : scroll.y;
    float length = scroll.isRow ? scroll.w : scroll.h;
    float step = length * (1.f - SCROLL_OVERLAP);
    if (direction > 0) {
        for (const PanelNode* kid : layoutKids(node)) {
            float from = (scroll.isRow ? kid->x : kid->y) - start;
            float size = scroll.isRow ? kid->w : kid->h;
            if (!kid->takesSpace || from + size <= length + 1.f) continue;
            // The first that is cut off comes to the start, unless that is hardly a move.
            if (from >= length / 2.f && from <= length) step = from;
            break;
        }
    } else {
        for (const PanelNode* kid : layoutKids(node)) {
            float from = (scroll.isRow ? kid->x : kid->y) - start;
            float to = from + (scroll.isRow ? kid->w : kid->h);
            if (!kid->takesSpace || from >= -1.f) continue;
            // The last that is cut off comes to the end.
            step = to >= 0.f && to <= length / 2.f ? length - to : length * (1.f - SCROLL_OVERLAP);
        }
    }
    scroll.offset = std::max(0.f, std::min(scroll.offset + (direction > 0 ? step : -step), scroll.hidden()));
    layout();
    int left = static_cast<int>(std::floor(scroll.x));
    int top = static_cast<int>(std::floor(scroll.y));
    dirty = {};
    include(&dirty, PanelRect{left, top, static_cast<int>(std::ceil(scroll.x + scroll.w)) - left, static_cast<int>(std::ceil(scroll.y + scroll.h)) - top});
}

bool PanelDocument::resetScrolls() {
    bool moved = false;
    for (auto& scroll : scrolls) {
        moved = moved || scroll.second.offset > 0.f;
        scroll.second.offset = 0;
    }
    if (!moved) return false;
    layout();
    dirty = PanelRect{0, 0, width, height};
    return true;
}

void PanelDocument::keepScrolls(const PanelDocument& other) {
    for (const auto& kept : other.scrolls) {
        auto found = scrolls.find(kept.first);
        if (found != scrolls.end() && found->second.isRow == kept.second.isRow) found->second.offset = kept.second.offset;
    }
    layout();
}

std::string PanelDocument::hit(float x, float y) const {
    float best = 1.0e12f;
    std::string action;
    for (const PanelNode& root : roots) {
        std::string found = hitAt(this, &root, x, y, &best);
        if (!found.empty()) action = found;
    }
    return action;
}
