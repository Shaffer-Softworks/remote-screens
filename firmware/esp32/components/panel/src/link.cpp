#include "panel_player.h"

#include <algorithm>
#include <cstring>

namespace {

/** Longer than one retry of the socket, so a short drop never shows. */
constexpr int64_t SIGN_DELAY_MS = 8000;

/** The add-on closing on the hello once can be a restart. Twice in a row is a refusal. */
constexpr int REFUSAL_LIMIT = 2;

constexpr int LETTER_WIDTH = 6;
constexpr int LETTER_HEIGHT = 7;
constexpr int LARGEST_SCALE = 3;
constexpr int SIGN_TOP = 12;
constexpr int SIGN_PADDING = 10;
constexpr int SIGN_BORDER = 2;
constexpr uint32_t SIGN_FILL = 0xFF101418u;
constexpr uint32_t SIGN_INK = 0xFFFFFFFFu;

void fill(uint32_t* pixels, int stride, const PanelRect& rect, uint32_t color) {
    for (int row = rect.y; row < rect.y + rect.h; row++) {
        std::fill_n(pixels + static_cast<size_t>(row) * static_cast<size_t>(stride) + rect.x, rect.w, color);
    }
}

}  // namespace

bool PanelPairing::welcome(const std::string& newToken, const std::string& pairingCode, const std::string& welcomeServerId) {
    if (!newToken.empty()) {
        bool changed = token != newToken || serverId != welcomeServerId;
        token = newToken;
        serverId = welcomeServerId;
        return changed;
    }
    if (token.empty() || welcomeServerId.empty()) return false;
    if (pairingCode.empty()) {
        bool changed = serverId != welcomeServerId;
        serverId = welcomeServerId;
        return changed;
    }
    if (serverId != welcomeServerId) return false;
    token.clear();
    serverId.clear();
    return true;
}

PanelSign PanelLink::sign(int64_t nowMs, bool wifiUp, bool welcomed, int refusals) {
    if (welcomed) {
        isLost = false;
        return PanelSign::NONE;
    }
    if (!isLost) {
        isLost = true;
        lostAtMs = nowMs;
    }
    if (wifiUp && refusals >= REFUSAL_LIMIT) return PanelSign::REFUSED;
    if (nowMs - lostAtMs < SIGN_DELAY_MS) return PanelSign::NONE;
    return wifiUp ? PanelSign::CONNECTING : PanelSign::OFFLINE;
}

PanelRect panelDrawSign(uint32_t* pixels, int width, int height, PanelSign sign) {
    const char* words = nullptr;
    switch (sign) {
        case PanelSign::NONE: return {};
        case PanelSign::CONNECTING: words = "CONNECTING"; break;
        case PanelSign::OFFLINE: words = "OFFLINE"; break;
        case PanelSign::REFUSED: words = "REMOVE THIS PANEL IN THE EDITOR TO PAIR AGAIN"; break;
    }
    int letters = static_cast<int>(std::strlen(words));
    int edge = SIGN_PADDING + SIGN_BORDER;
    int scale = LARGEST_SCALE;
    while (scale > 1 && letters * LETTER_WIDTH * scale + 2 * edge > width) scale--;
    PanelRect box;
    box.w = letters * LETTER_WIDTH * scale + 2 * edge;
    box.h = LETTER_HEIGHT * scale + 2 * edge;
    box.x = (width - box.w) / 2;
    box.y = SIGN_TOP;
    if (pixels == nullptr || box.x < 0 || box.y + box.h > height) return {};
    fill(pixels, width, box, SIGN_INK);
    PanelRect inside{box.x + SIGN_BORDER, box.y + SIGN_BORDER, box.w - 2 * SIGN_BORDER, box.h - 2 * SIGN_BORDER};
    fill(pixels, width, inside, SIGN_FILL);
    panelDrawText(pixels, width, height, width, words, box.x + edge, box.y + edge, scale, SIGN_INK);
    return box;
}
