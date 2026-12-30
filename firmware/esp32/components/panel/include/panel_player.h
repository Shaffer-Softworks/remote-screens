#pragma once

#include <climits>
#include <cstddef>
#include <cstdint>
#include <memory>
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

/** Memory for the nodes of a page: PSRAM on a board that has it. Throws `std::bad_alloc` when there is none. */
void* panelNodeMemory(size_t bytes);
void panelNodeFree(void* memory);

/**
 * Keeps the nodes of a page out of internal memory. A page has over a thousand, and two pages are held while one
 * replaces the other: more than all the internal memory, which Wi-Fi and the display drivers need.
 */
template <typename T>
struct PanelNodeAllocator {
    using value_type = T;
    PanelNodeAllocator() = default;
    template <typename U>
    PanelNodeAllocator(const PanelNodeAllocator<U>&) {}
    T* allocate(size_t count) { return static_cast<T*>(panelNodeMemory(count * sizeof(T))); }
    void deallocate(T* memory, size_t) { panelNodeFree(memory); }
    template <typename U>
    bool operator==(const PanelNodeAllocator<U>&) const { return true; }
    template <typename U>
    bool operator!=(const PanelNodeAllocator<U>&) const { return false; }
};

struct PanelNode;
using PanelNodes = std::vector<PanelNode, PanelNodeAllocator<PanelNode>>;

/** What a row or column that scrolls shows of its content, as it was last laid out. */
struct PanelScroll {
    bool isRow = false;

    // Where it is on the page.
    float x = 0;
    float y = 0;
    float w = 0;
    float h = 0;

    /** The length of what is in it, and how much of that is before what it shows. */
    float content = 0;
    float offset = 0;

    /** How much of the content is out of sight at offset 0. */
    float hidden() const { return content - (isRow ? w : h) > 1.f ? content - (isRow ? w : h) : 0.f; }
    bool contains(float atX, float atY) const { return atX >= x && atY >= y && atX < x + w && atY < y + h; }
};

/** The fonts there are for a text, by how heavy they are. */
enum class PanelFace { REGULAR, MEDIUM, BOLD };

/** The weight of a text that names none. */
constexpr float PANEL_WEIGHT_NORMAL = 400.f;

struct PanelNode {
    int op = 0;
    int id = 0;
    PanelNodes children;
    int widthType = -1;
    float widthValue = 0;
    int heightType = -1;
    float heightValue = 0;
    float minWidth = 0;
    float padLeft = 0;
    float padTop = 0;
    float padRight = 0;
    float padBottom = 0;
    bool hasBackground = false;
    bool backgroundIsRef = false;
    int backgroundColorId = 0;
    uint32_t backgroundArgb = 0xFF000000;
    float radius = 0;
    // The outline, drawn over the background unless that comes after it. A width of 0 is none.
    float borderWidth = 0;
    float borderRadius = 0;
    int borderShape = 0;
    bool borderOnEdge = false;
    bool borderIsUnder = false;
    bool borderIsRef = false;
    int borderColorId = 0;
    uint32_t borderArgb = 0;
    bool hasVisibility = false;
    int visibilityId = 0;
    int textId = 0;
    int pictureId = 0;
    float fontSize = 16;
    // Of a text, or of the texts that a paint draws from here on: 0 when it does not say.
    float fontWeight = 0;
    uint32_t textColor = 0xFF000000;
    int textColorId = -1;
    int align = 1;
    int maxLines = INT_MAX;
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
    // How a paint draws from here on: -1 when it does not say, 0 filled, 1 as an outline this wide.
    int paintStyle = -1;
    float paintStroke = -1;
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
    bool scrolls = false;
};

/** A float worked out from others, in postfix order. [failed] is set once it has been logged as unreadable. */
struct PanelExpression {
    int id = 0;
    std::vector<float> values;
    bool failed = false;
};

/** A picture, ready to draw: a pixel has red in its lowest byte. */
struct PanelPicture {
    int width = 0;
    int height = 0;
    std::vector<uint32_t> pixels;
};

/** The room that a document has for a picture, and the picture once the add-on has sent it. */
struct PanelPictureRoom {
    int width = 0;
    int height = 0;
    std::shared_ptr<const PanelPicture> picture;
};

struct PanelDocument {
    int width = 0;
    int height = 0;
    float density = 1;
    int byteSize = 0;
    PanelNodes roots;
    std::unordered_map<int, std::string> texts;
    std::unordered_map<int, uint32_t> colors;
    std::unordered_map<int, int> ints;
    std::unordered_map<int, float> floats;
    std::vector<PanelExpression> expressions;
    std::unordered_map<int, std::vector<float>> paths;
    std::unordered_map<int, PanelPictureRoom> pictures;
    std::unordered_map<std::string, int> names;
    std::unordered_map<int, int> nameTypes;
    /** By the id of the row or column, which stays the same when the page is built again. */
    std::unordered_map<int, PanelScroll> scrolls;
    PanelRect dirty{0, 0, 0, 0};

    /**
     * Whether a text goes on in a next line, up to its own most, and ends in "…" when even that is too short. Without
     * it every text is one line, however long. Call [layout] after changing it.
     */
    bool wrapsText = false;

    bool load(const uint8_t* bytes, size_t size, std::string* error);
    bool setVar(const std::string& name, const std::string& type, const std::string& value);

    /** The room for the picture [name], or nullptr when the document has none. */
    const PanelPictureRoom* pictureRoom(const std::string& name) const;

    /** Puts [picture] in the room for [name]. False when there is none, or it is the one that is there. */
    bool setPicture(const std::string& name, std::shared_ptr<const PanelPicture> picture);
    void layout();
    std::string hit(float x, float y) const;
    const std::string* text(int id) const;

    /**
     * The innermost row or column at a point that can still move [forward], to what comes later, or back. 0 for none.
     * With [direction] 0 it is any that has something out of sight.
     */
    int scrollerAt(float x, float y, bool isRow, int direction) const;

    /**
     * Moves what [id] shows by about its own length, to where a component begins if it can. What was cut off before is
     * in sight then, so everything can be reached.
     */
    void scroll(int id, int direction);

    /** Puts every row and column back to its start. True when one was somewhere else. */
    bool resetScrolls();

    /** Puts them to where they are in [other], the same page from before. */
    void keepScrolls(const PanelDocument& other);

    /** Whether [node] scrolls and shows nothing of its content at a point. */
    bool cutsOff(const PanelNode& node, float x, float y) const;

    /** [value], or what the float it names holds now. */
    float resolve(float value) const;

    /** The page on show, or 0 when the document has no pages. */
    int page() const;
    uint32_t colorOf(int id, uint32_t fallback) const;
};

/** The font of [face], which has to stay in memory. Texts in a face without one are drawn in the regular one. */
void panelSetFont(const uint8_t* bytes, size_t size, PanelFace face = PanelFace::REGULAR);

/** What [words] of this [weight] are drawn in: the regular face when the heavier one lacks a letter of theirs. */
PanelFace panelFaceOf(const std::string& words, float weight);

/** Width of [words] in pixels, or 0 when the font is not ready. */
float panelTextWidth(const char* words, float pixelSize, PanelFace face = PanelFace::REGULAR);

/**
 * [words] cut into lines no wider than [width], at the spaces where it can. What does not fit in [most] lines is left
 * out, and "…" stands for it.
 */
std::vector<std::string> panelTextLines(
    const std::string& words,
    float pixelSize,
    float width,
    int most,
    PanelFace face = PanelFace::REGULAR
);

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

/**
 * Reads the JPEG in [bytes]. nullptr when it is none, or larger than [maxWidth] by [maxHeight]: that is known from its
 * first bytes, before there is memory for its pixels. The board's own program reads none.
 */
std::shared_ptr<const PanelPicture> panelReadPicture(const std::vector<uint8_t>& bytes, int maxWidth, int maxHeight);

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
    const std::string& token = "",
    bool canScroll = false,
    bool canNotify = false,
    bool canOpenCards = false,
    bool canShowPictures = false,
    bool hasSignal = false
);

/** A tap on [page], from document [revision] in [slot]. */
std::string panelAction(int revision, const std::string& metadata, int page, const char* slot = "main");

/** Tells the add-on that the banner [id] is gone: by its button number [button], or with -1 by a tap or by itself. */
std::string panelNotificationAction(const std::string& id, int button = -1);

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
    std::string* token = nullptr,
    std::string* serverId = nullptr
);

/**
 * The screen settings a panel follows, with the meaning and defaults of `ScreenSettings` in the shared module. The
 * add-on leaves out what is at its default. Night brightness is not here: a panel does not know the time, so the add-on
 * sends it as the brightness while it is night.
 */
struct PanelSettings {
    int brightness = 80;

    /** Minutes without a touch before standby, or 0 for never. */
    int standbyMinutes = 10;
    int standbyBrightness = 0;
    bool standbyScreenOff = false;
};

/** Reads a `settings` message. False when it has none. */
bool panelTakeSettings(const std::string& json, PanelSettings* settings);

/** What a `document` message says about an alert besides its picture. The add-on leaves out what is at its default. */
struct PanelAlert {
    /** Seconds until it closes by itself, or 0 for never. */
    int timeout = 0;
    bool wakesPanel = true;

    /** False for the same alert drawn again: its time goes on. */
    bool restartsTimeout = true;
};
bool panelTakeAlert(const std::string& json, PanelAlert* alert);

/** A `notification_banner` message. [document] is base64, and empty from an add-on that does not draw it for panels. */
struct PanelBanner {
    std::string id;
    std::string document;
    int timeout = 10;
};
bool panelTakeBanner(const std::string& json, PanelBanner* banner);

/** Reads a `bitmap` message: the name of a picture, and the picture itself in base64. */
bool panelTakePicture(const std::string& json, std::string* name, std::string* encoded);

/** Reads the slot that a `close` message closes. */
bool panelTakeClose(const std::string& json, std::string* slot);

/** Reads a `wake` message: true in [awake] wakes the panel, false sends it to standby. */
bool panelTakeWake(const std::string& json, bool* awake);

/** Tells the add-on whether the panel is awake, its page, and its Wi-Fi signal from 0 to 4, or -1 when that is not known. */
std::string panelState(bool awake, int page, int signal = -1);

/** When the panel is awake or in standby, and how bright it is. Until settings arrive it stays awake at full. */
struct PanelStandby {
    PanelSettings settings;
    bool hasSettings = false;
    bool isAwake = true;
    int64_t usedAtMs = 0;

    /** Settings come again on every reconnect, so they are no touch: only a new standby time restarts the wait. */
    void apply(const PanelSettings& next, int64_t nowMs);

    /** A touch, or the add-on's wake. True when the panel was in standby, so that a touch does not press a tile. */
    bool wake(int64_t nowMs);
    void sleep();

    /** Milliseconds until standby, or -1 when it is not coming. */
    int64_t remainingMs(int64_t nowMs) const;

    /** Goes to standby when it is time. A pairing code keeps the panel awake. */
    void tick(int64_t nowMs, bool isPairing);

    /** Percent of full. A pairing code is always at full. */
    int brightness(bool isPairing) const;
};

/** The saved pairing: the token, and the id of the add-on that gave it, empty when that is not known yet. */
struct PanelPairing {
    std::string token;
    std::string serverId;

    /**
     * Takes in a welcome. A pairing code drops the token only when it comes from the add-on that gave it, as on a
     * tablet: any other server leaves the pairing alone. True when the pairing has to be saved.
     */
    bool welcome(const std::string& newToken, const std::string& pairingCode, const std::string& welcomeServerId);
};

/** What the panel says about its connection, over the page. */
enum class PanelSign { NONE, CONNECTING, OFFLINE, REFUSED };

/** Decides which sign to show. A drop shorter than a few seconds shows none. */
struct PanelLink {
    bool isLost = false;
    int64_t lostAtMs = 0;

    /** [refusals] counts the times in a row the add-on closed the connection on the hello, without a welcome. */
    PanelSign sign(int64_t nowMs, bool wifiUp, bool welcomed, int refusals);
};

/** Draws [sign] at the top of the frame and returns what it covers, empty for none. */
PanelRect panelDrawSign(uint32_t* pixels, int width, int height, PanelSign sign);

bool panelDecodeBase64(const std::string& text, std::vector<uint8_t>* out);
