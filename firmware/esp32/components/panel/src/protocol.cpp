#include "panel_memory.h"
#include "panel_player.h"

#include <cJSON.h>

#include <algorithm>
#include <cctype>
#include <cstdlib>

namespace {

constexpr int GLYPH_WIDTH = 5;
constexpr int GLYPH_HEIGHT = 7;
constexpr int CHANNEL_MASK = 0xFF;
constexpr int PROTOCOL_VERSION = 1;
constexpr int MAX_PERCENT = 100;
constexpr int MAX_STANDBY_MINUTES = 240;
constexpr int MAX_TIMEOUT_S = 24 * 60 * 60;
constexpr int DEFAULT_BANNER_TIMEOUT_S = 10;

const uint8_t* glyph(char letter) {
    static const uint8_t DIGITS[][GLYPH_HEIGHT] = {
        {0x0E, 0x11, 0x13, 0x15, 0x19, 0x11, 0x0E},
        {0x04, 0x0C, 0x04, 0x04, 0x04, 0x04, 0x0E},
        {0x0E, 0x11, 0x01, 0x02, 0x04, 0x08, 0x1F},
        {0x1E, 0x01, 0x01, 0x0E, 0x01, 0x01, 0x1E},
        {0x02, 0x06, 0x0A, 0x12, 0x1F, 0x02, 0x02},
        {0x1F, 0x10, 0x1E, 0x01, 0x01, 0x11, 0x0E},
        {0x06, 0x08, 0x10, 0x1E, 0x11, 0x11, 0x0E},
        {0x1F, 0x01, 0x02, 0x04, 0x08, 0x08, 0x08},
        {0x0E, 0x11, 0x11, 0x0E, 0x11, 0x11, 0x0E},
        {0x0E, 0x11, 0x11, 0x0F, 0x01, 0x02, 0x0C},
    };
    static const uint8_t LETTERS[][GLYPH_HEIGHT] = {
        {0x0E, 0x11, 0x11, 0x1F, 0x11, 0x11, 0x11},
        {0x1E, 0x11, 0x11, 0x1E, 0x11, 0x11, 0x1E},
        {0x0E, 0x11, 0x10, 0x10, 0x10, 0x11, 0x0E},
        {0x1E, 0x11, 0x11, 0x11, 0x11, 0x11, 0x1E},
        {0x1F, 0x10, 0x10, 0x1E, 0x10, 0x10, 0x1F},
        {0x1F, 0x10, 0x10, 0x1E, 0x10, 0x10, 0x10},
        {0x0E, 0x11, 0x10, 0x17, 0x11, 0x11, 0x0F},
        {0x11, 0x11, 0x11, 0x1F, 0x11, 0x11, 0x11},
        {0x0E, 0x04, 0x04, 0x04, 0x04, 0x04, 0x0E},
        {0x01, 0x01, 0x01, 0x01, 0x11, 0x11, 0x0E},
        {0x11, 0x12, 0x14, 0x18, 0x14, 0x12, 0x11},
        {0x10, 0x10, 0x10, 0x10, 0x10, 0x10, 0x1F},
        {0x11, 0x1B, 0x15, 0x15, 0x11, 0x11, 0x11},
        {0x11, 0x19, 0x15, 0x13, 0x11, 0x11, 0x11},
        {0x0E, 0x11, 0x11, 0x11, 0x11, 0x11, 0x0E},
        {0x1E, 0x11, 0x11, 0x1E, 0x10, 0x10, 0x10},
        {0x0E, 0x11, 0x11, 0x11, 0x15, 0x12, 0x0D},
        {0x1E, 0x11, 0x11, 0x1E, 0x14, 0x12, 0x11},
        {0x0F, 0x10, 0x10, 0x0E, 0x01, 0x01, 0x1E},
        {0x1F, 0x04, 0x04, 0x04, 0x04, 0x04, 0x04},
        {0x11, 0x11, 0x11, 0x11, 0x11, 0x11, 0x0E},
        {0x11, 0x11, 0x11, 0x11, 0x11, 0x0A, 0x04},
        {0x11, 0x11, 0x11, 0x15, 0x15, 0x15, 0x0A},
        {0x11, 0x11, 0x0A, 0x04, 0x0A, 0x11, 0x11},
        {0x11, 0x11, 0x0A, 0x04, 0x04, 0x04, 0x04},
        {0x1F, 0x01, 0x02, 0x04, 0x08, 0x10, 0x1F},
    };
    unsigned char value = static_cast<unsigned char>(letter);
    if (value >= 'a' && value <= 'z') value = static_cast<unsigned char>(value - 'a' + 'A');
    if (value >= '0' && value <= '9') return DIGITS[value - '0'];
    if (value >= 'A' && value <= 'Z') return LETTERS[value - 'A'];
    return nullptr;
}

/** Has cJSON take its memory where the task does. Only messages from the add-on go through cJSON. */
const bool usesPanelMemory = [] {
    cJSON_Hooks hooks{panelMemory, std::free};
    cJSON_InitHooks(&hooks);
    return true;
}();

/** Owns a cJSON tree, so every return frees it. */
struct Json {
    explicit Json(cJSON* root) : root(root) {}
    ~Json() { cJSON_Delete(root); }
    Json(const Json&) = delete;
    Json& operator=(const Json&) = delete;

    cJSON* root;
};

/** [message] as one line. cJSON escapes quotes, backslashes and control characters. */
std::string printed(const Json& message) {
    char* text = cJSON_PrintUnformatted(message.root);
    if (text == nullptr) return {};
    std::string out(text);
    cJSON_free(text);
    return out;
}

/** Copies the string at [key] of [object] itself, never of anything inside it. */
bool readString(const cJSON* object, const char* key, std::string* out) {
    const cJSON* item = cJSON_GetObjectItemCaseSensitive(object, key);
    if (!cJSON_IsString(item) || item->valuestring == nullptr) return false;
    if (out != nullptr) *out = item->valuestring;
    return true;
}

/** The whole number at [key] of [object] inside the range, or [fallback] when there is none. */
int readInt(const cJSON* object, const char* key, int fallback, int least, int most) {
    const cJSON* item = cJSON_GetObjectItemCaseSensitive(object, key);
    return cJSON_IsNumber(item) ? std::clamp(item->valueint, least, most) : fallback;
}

int base64Value(char letter) {
    if (letter >= 'A' && letter <= 'Z') return letter - 'A';
    if (letter >= 'a' && letter <= 'z') return letter - 'a' + 26;
    if (letter >= '0' && letter <= '9') return letter - '0' + 52;
    if (letter == '+') return 62;
    if (letter == '/') return 63;
    return -1;
}

}  // namespace

void panelDrawText(uint32_t* pixels, int width, int height, int stride, const char* text, int originX, int originY, int scale, uint32_t abgr) {
    if (pixels == nullptr || text == nullptr || scale < 1) return;
    int cursor = originX;
    for (const char* letter = text; *letter != '\0'; letter++) {
        const uint8_t* rows = glyph(*letter);
        if (rows != nullptr) {
            for (int row = 0; row < GLYPH_HEIGHT; row++) {
                for (int column = 0; column < GLYPH_WIDTH; column++) {
                    if ((rows[row] & (1 << (GLYPH_WIDTH - 1 - column))) == 0) continue;
                    for (int y = 0; y < scale; y++) {
                        int pixelY = originY + row * scale + y;
                        if (pixelY < 0 || pixelY >= height) continue;
                        for (int x = 0; x < scale; x++) {
                            int pixelX = cursor + column * scale + x;
                            if (pixelX < 0 || pixelX >= width) continue;
                            pixels[pixelY * stride + pixelX] = abgr;
                        }
                    }
                }
            }
        }
        cursor += (GLYPH_WIDTH + 1) * scale;
    }
}

std::string panelHello(
    const std::string& deviceId,
    const std::string& deviceName,
    int widthDp,
    int heightDp,
    float density,
    const std::string& token,
    bool canScroll,
    bool canNotify,
    bool canOpenCards,
    bool canShowPictures,
    bool hasSignal
) {
    Json message(cJSON_CreateObject());
    cJSON_AddStringToObject(message.root, "type", "hello");
    cJSON_AddNumberToObject(message.root, "protocol", PROTOCOL_VERSION);
    cJSON_AddStringToObject(message.root, "deviceId", deviceId.c_str());
    cJSON_AddStringToObject(message.root, "deviceName", deviceName.c_str());
    if (!token.empty()) cJSON_AddStringToObject(message.root, "token", token.c_str());
    cJSON_AddNumberToObject(message.root, "widthDp", widthDp);
    cJSON_AddNumberToObject(message.root, "heightDp", heightDp);
    cJSON_AddNumberToObject(message.root, "density", density);
    cJSON_AddNumberToObject(message.root, "appVersion", 1);
    cJSON* capabilities = cJSON_AddArrayToObject(message.root, "capabilities");
    cJSON_AddItemToArray(capabilities, cJSON_CreateString("panel"));
    if (canScroll) cJSON_AddItemToArray(capabilities, cJSON_CreateString("panelScroll"));
    if (canNotify) cJSON_AddItemToArray(capabilities, cJSON_CreateString("notifications"));
    if (canOpenCards) cJSON_AddItemToArray(capabilities, cJSON_CreateString("panelCards"));
    if (canShowPictures) cJSON_AddItemToArray(capabilities, cJSON_CreateString("panelPictures"));
    if (hasSignal) cJSON_AddItemToArray(capabilities, cJSON_CreateString("panelSignal"));
    return printed(message);
}

std::string panelAction(int revision, const std::string& metadata, int page, const char* slot) {
    Json message(cJSON_CreateObject());
    cJSON_AddStringToObject(message.root, "type", "action");
    cJSON_AddStringToObject(message.root, "slot", slot);
    cJSON_AddNumberToObject(message.root, "rev", revision);
    cJSON_AddStringToObject(message.root, "metadata", metadata.c_str());
    cJSON_AddNumberToObject(message.root, "page", page);
    return printed(message);
}

std::string panelNotificationAction(const std::string& id, int button) {
    Json message(cJSON_CreateObject());
    cJSON_AddStringToObject(message.root, "type", "notification_action");
    cJSON_AddStringToObject(message.root, "id", id.c_str());
    if (button >= 0) cJSON_AddNumberToObject(message.root, "button", button);
    return printed(message);
}

std::string panelPage(int index) {
    Json message(cJSON_CreateObject());
    cJSON_AddStringToObject(message.root, "type", "page");
    cJSON_AddNumberToObject(message.root, "index", index);
    return printed(message);
}

std::string panelState(bool awake, int page, int signal) {
    Json message(cJSON_CreateObject());
    cJSON_AddStringToObject(message.root, "type", "state");
    cJSON_AddBoolToObject(message.root, "awake", awake);
    cJSON_AddNumberToObject(message.root, "page", page);
    if (signal >= 0) cJSON_AddNumberToObject(message.root, "wifi", signal);
    return printed(message);
}

bool panelTakeSettings(const std::string& json, PanelSettings* settings) {
    Json message(cJSON_ParseWithLength(json.c_str(), json.size()));
    const cJSON* sent = cJSON_GetObjectItemCaseSensitive(message.root, "settings");
    if (!cJSON_IsObject(sent)) return false;
    PanelSettings read;
    read.brightness = readInt(sent, "brightness", read.brightness, 1, MAX_PERCENT);
    read.standbyMinutes = readInt(sent, "standbyMinutes", read.standbyMinutes, 0, MAX_STANDBY_MINUTES);
    read.standbyBrightness = readInt(sent, "standbyBrightness", read.standbyBrightness, 0, MAX_PERCENT);
    read.standbyScreenOff = cJSON_IsTrue(cJSON_GetObjectItemCaseSensitive(sent, "standbyScreenOff"));
    *settings = read;
    return true;
}

bool panelTakeAlert(const std::string& json, PanelAlert* alert) {
    Json message(cJSON_ParseWithLength(json.c_str(), json.size()));
    if (!cJSON_IsObject(message.root)) return false;
    alert->timeout = readInt(message.root, "timeout", 0, 0, MAX_TIMEOUT_S);
    alert->wakesPanel = !cJSON_IsFalse(cJSON_GetObjectItemCaseSensitive(message.root, "wakeOnShow"));
    alert->restartsTimeout = !cJSON_IsFalse(cJSON_GetObjectItemCaseSensitive(message.root, "restartTimeout"));
    return true;
}

bool panelTakeBanner(const std::string& json, PanelBanner* banner) {
    Json message(cJSON_ParseWithLength(json.c_str(), json.size()));
    if (!readString(message.root, "id", &banner->id)) return false;
    if (!readString(message.root, "document", &banner->document)) banner->document.clear();
    banner->timeout = readInt(message.root, "timeout", DEFAULT_BANNER_TIMEOUT_S, 0, MAX_TIMEOUT_S);
    return true;
}

bool panelTakePicture(const std::string& json, std::string* name, std::string* encoded) {
    Json message(cJSON_ParseWithLength(json.c_str(), json.size()));
    return readString(message.root, "name", name) && readString(message.root, "data", encoded);
}

bool panelTakeClose(const std::string& json, std::string* slot) {
    Json message(cJSON_ParseWithLength(json.c_str(), json.size()));
    return readString(message.root, "slot", slot);
}

bool panelTakeWake(const std::string& json, bool* awake) {
    Json message(cJSON_ParseWithLength(json.c_str(), json.size()));
    const cJSON* sent = cJSON_GetObjectItemCaseSensitive(message.root, "awake");
    if (!cJSON_IsBool(sent)) return false;
    *awake = cJSON_IsTrue(sent);
    return true;
}

bool panelDecodeBase64(const std::string& text, std::vector<uint8_t>* out) {
    out->clear();
    int accumulator = 0;
    int bits = 0;
    for (char letter : text) {
        if (std::isspace(static_cast<unsigned char>(letter)) || letter == '=') continue;
        int value = base64Value(letter);
        if (value < 0) return false;
        accumulator = (accumulator << 6) | value;
        bits += 6;
        if (bits >= 8) {
            bits -= 8;
            out->push_back(static_cast<uint8_t>((accumulator >> bits) & CHANNEL_MASK));
        }
    }
    return !out->empty();
}

bool panelTakeMessage(
    const std::string& json,
    std::string* type,
    std::string* pairingCode,
    std::string* slot,
    int* revision,
    std::string* documentBase64,
    std::vector<std::tuple<std::string, std::string, std::string>>* vars,
    std::string* token,
    std::string* serverId
) {
    Json message(cJSON_ParseWithLength(json.c_str(), json.size()));
    if (!readString(message.root, "type", type)) return false;
    if (*type == "welcome") {
        readString(message.root, "pairingCode", pairingCode);
        readString(message.root, "token", token);
        readString(message.root, "serverId", serverId);
    }
    if (*type == "document") {
        readString(message.root, "slot", slot);
        const cJSON* rev = cJSON_GetObjectItemCaseSensitive(message.root, "rev");
        if (cJSON_IsNumber(rev) && revision != nullptr) *revision = rev->valueint;
        readString(message.root, "data", documentBase64);
    }
    if ((*type == "vars" || *type == "document") && vars != nullptr) {
        // Only the message's own list: `predictions` holds more of them, for taps that have not happened.
        const cJSON* list = cJSON_GetObjectItemCaseSensitive(message.root, "vars");
        const cJSON* item = nullptr;
        cJSON_ArrayForEach(item, list) {
            std::string name;
            std::string varType;
            std::string value;
            if (!readString(item, "name", &name) || !readString(item, "type", &varType) || !readString(item, "value", &value)) continue;
            vars->emplace_back(std::move(name), std::move(varType), std::move(value));
        }
    }
    return true;
}
