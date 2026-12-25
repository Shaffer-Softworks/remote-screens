#pragma once

#include <cstdint>
#include <string>
#include <tuple>
#include <unordered_map>
#include <vector>

/** The containers that may be open at once. Layout and paint recurse through them on the paint task's stack. */
constexpr int PANEL_NESTING = 64;

struct PanelRect {
    int x = 0;
    int y = 0;
    int w = 0;
    int h = 0;
};

struct PanelFrame {
    int milliseconds = 0;
    int microseconds = 0;
    PanelRect dirty;
    int documentBytes = 0;
};

struct PanelNode {
    int op = 0;
    int id = 0;
    std::vector<PanelNode> children;
    int widthType = -1;
    float widthValue = 0;
    int heightType = -1;
    float heightValue = 0;
    float padLeft = 0;
    float padTop = 0;
    float padRight = 0;
    float padBottom = 0;
    bool hasBackground = false;
    bool backgroundIsRef = false;
    int backgroundColorId = 0;
    uint32_t backgroundArgb = 0xFF000000;
    float radius = 0;
    bool hasVisibility = false;
    int visibilityId = 0;
    int textId = 0;
    float fontSize = 16;
    uint32_t textColor = 0xFF000000;
    int textColorId = -1;
    int align = 1;
    int indexId = 0;
    float spacedBy = 0;
    int alignH = 1;
    int alignV = 4;
    std::string action;
    int pathId = 0;
    float anchorX = 0;
    float anchorY = 0;
    float panX = -1;
    float panY = -1;
    uint32_t paintColor = 0xFF000000;
    int paintColorId = -1;
    bool hasPaint = false;
    bool paintIsRef = false;
    float x = 0;
    float y = 0;
    float w = 0;
    float h = 0;
    // Where a drawing goes, inside its canvas. Like the anchors above, each may name a float; see resolve().
    float boxLeft = 0;
    float boxTop = 0;
    float boxRight = 0;
    float boxBottom = 0;
    float radiusX = 0;
    float radiusY = 0;
    bool shown = true;
    bool takesSpace = true;
};

/** A float worked out from others, in postfix order. [failed] is set once it has been logged as unreadable. */
struct PanelExpression {
    int id = 0;
    std::vector<float> values;
    bool failed = false;
};

struct PanelDocument {
    int width = 0;
    int height = 0;
    float density = 1;
    int byteSize = 0;
    std::vector<PanelNode> roots;
    std::unordered_map<int, std::string> texts;
    std::unordered_map<int, uint32_t> colors;
    std::unordered_map<int, int> ints;
    std::unordered_map<int, float> floats;
    std::vector<PanelExpression> expressions;
    std::unordered_map<int, std::vector<float>> paths;
    std::unordered_map<std::string, int> names;
    std::unordered_map<int, int> nameTypes;
    PanelRect dirty{0, 0, 0, 0};

    bool load(const uint8_t* bytes, size_t size, std::string* error);
    bool setVar(const std::string& name, const std::string& type, const std::string& value);
    void layout();
    std::string hit(float x, float y) const;
    const std::string* text(int id) const;

    /** [value], or what the float it names holds now. */
    float resolve(float value) const;

    /** The page on show, or 0 when the document has no pages. */
    int page() const;
    uint32_t colorOf(int id, uint32_t fallback) const;
};

void panelSetFont(const uint8_t* bytes, size_t size);

/** Width of [words] in pixels, or 0 when the font is not ready. */
float panelTextWidth(const char* words, float pixelSize);

/** Line height of a label in pixels, or 0 when the font is not ready. */
float panelTextLine(float pixelSize);

bool panelPaint(
    PanelDocument* document,
    uint32_t* pixels,
    int width,
    int height,
    const char* fontPath,
    PanelFrame* frame
);

void panelDrawText(
    uint32_t* pixels,
    int width,
    int height,
    int stride,
    const char* text,
    int originX,
    int originY,
    int scale,
    uint32_t abgr
);

std::string panelHello(
    const std::string& deviceId,
    const std::string& deviceName,
    int widthDp,
    int heightDp,
    float density,
    const std::string& token = ""
);

/** A tap on [page], from document [revision]. */
std::string panelAction(int revision, const std::string& metadata, int page);

/** Tells the add-on that the panel turned to page [index]. */
std::string panelPage(int index);

bool panelTakeMessage(
    const std::string& json,
    std::string* type,
    std::string* pairingCode,
    std::string* slot,
    int* revision,
    std::string* documentBase64,
    std::vector<std::tuple<std::string, std::string, std::string>>* vars,
    std::string* token = nullptr
);

bool panelDecodeBase64(const std::string& text, std::vector<uint8_t>* out);
