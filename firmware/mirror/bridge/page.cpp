#include "page.h"

#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <iostream>

namespace {

constexpr int PAGE_UNKNOWN = -1;
constexpr char PAGE_TURN[] = "_|page|";
constexpr char PAGE_VARIABLE[] = "page";
constexpr uint32_t PAIR_PAPER = 0xFF101418u;
constexpr uint32_t PAIR_INK = 0xFFFFFFFFu;
constexpr int PAIR_SCALE = 4;
constexpr int PAIR_LEFT = 16;

/** Long enough to be seen, also on a quick tap. */
constexpr int PRESS_SHORTEST_MS = 120;

/** In case the release never comes. */
constexpr int PRESS_LONGEST_MS = 2000;

/** How much white goes over a pressed tile, out of 256. */
constexpr uint32_t PRESS_WHITE = 56;

/** The node that [PanelDocument::hit] takes its action from: the smallest one under the finger. */
void findTile(const PanelNode& node, float x, float y, const PanelNode** best) {
    if (!node.shown) return;
    bool isUnder = x >= node.x && y >= node.y && x < node.x + node.w && y < node.y + node.h;
    if (!node.action.empty() && isUnder && node.w * node.h > 0 && (*best == nullptr || node.w * node.h < (*best)->w * (*best)->h)) {
        *best = &node;
    }
    for (const PanelNode& child : node.children) findTile(child, x, y, best);
}

uint32_t lighten(uint32_t pixel) {
    uint32_t result = pixel & 0xFF000000u;
    for (int shift = 0; shift < 24; shift += 8) {
        uint32_t part = pixel >> shift & 0xFF;
        result |= (part + (255 - part) * PRESS_WHITE / 256) << shift;
    }
    return result;
}

/** RGB565 from a pixel with red in the lowest byte. */
uint16_t pack565(uint32_t pixel) {
    uint32_t red = pixel & 0xFF;
    uint32_t green = pixel >> 8 & 0xFF;
    uint32_t blue = pixel >> 16 & 0xFF;
    return static_cast<uint16_t>((red >> 3) << 11 | (green >> 2) << 5 | blue >> 3);
}

}  // namespace

Page::Page(int width, int height, std::function<void(const std::string&)> send)
    : width(width),
      height(height),
      send(std::move(send)),
      pixels(static_cast<size_t>(width) * static_cast<size_t>(height), PAIR_PAPER),
      reportedPage(PAGE_UNKNOWN) {}

void Page::message(const std::string& type, const std::string& json, int64_t nowMs) {
    if (type == "document") {
        takeDocument(json);
        return;
    }
    if (type == "settings") {
        PanelSettings settings;
        if (panelTakeSettings(json, &settings)) standby.apply(settings, nowMs);
        return;
    }
    if (type == "vars" && isReady) {
        std::string ignored;
        int number = 0;
        std::vector<std::tuple<std::string, std::string, std::string>> vars;
        if (panelTakeMessage(json, &ignored, &ignored, &ignored, &number, &ignored, &vars)) applyVars(vars);
        return;
    }
    bool isAwake = true;
    if (type == "identify" || (type == "wake" && panelTakeWake(json, &isAwake))) {
        if (isAwake) {
            standby.wake(nowMs);
        } else {
            standby.sleep();
        }
    }
}

void Page::welcome(const std::string& code) {
    reportedPage = PAGE_UNKNOWN;
    reportedAwake = true;
    if (code.empty()) return;
    isReady = false;
    pairingCode = code;
    isChanged = true;
    clearPress();
    layout++;
}

void Page::takeDocument(const std::string& json) {
    std::string type;
    std::string code;
    std::string slot;
    std::string encoded;
    int nextRevision = 0;
    std::vector<std::tuple<std::string, std::string, std::string>> vars;
    if (!panelTakeMessage(json, &type, &code, &slot, &nextRevision, &encoded, &vars) || slot != "main") return;
    std::vector<uint8_t> bytes;
    PanelDocument next;
    std::string problem = "bad encoding";
    if (!panelDecodeBase64(encoded, &bytes) || !next.load(bytes.data(), bytes.size(), &problem)) {
        std::cerr << "page rejected: " << problem << std::endl;
        return;
    }
    document = std::move(next);
    revision = nextRevision;
    isReady = true;
    isChanged = true;
    clearPress();
    layout++;
    page = document.page();
    applyVars(vars);
    // Drawn before the add-on heard of the last page turn.
    if (reportedPage != PAGE_UNKNOWN && reportedPage != page) {
        reportedPage = page;
        send(panelPage(page));
    }
}

bool Page::applyVars(const std::vector<std::tuple<std::string, std::string, std::string>>& vars) {
    bool anyChanged = false;
    for (const auto& var : vars) {
        if (!document.setVar(std::get<0>(var), std::get<1>(var), std::get<2>(var))) continue;
        anyChanged = true;
        if (std::get<0>(var) == PAGE_VARIABLE) document.dirty = PanelRect{0, 0, width, height};
    }
    if (document.page() != page) {
        page = document.page();
        clearPress();
        layout++;
    }
    isChanged = isChanged || anyChanged;
    return anyChanged;
}

void Page::setSign(PanelSign next) {
    if (next == sign) return;
    sign = next;
    isChanged = true;
}

bool Page::wake(int64_t nowMs) {
    return standby.wake(nowMs);
}

void Page::press(int x, int y, int64_t nowMs) {
    // The touch that wakes the panel presses nothing: it was dark.
    if (wake(nowMs) || !isReady) return;
    const PanelNode* tile = nullptr;
    for (const PanelNode& root : document.roots) findTile(root, static_cast<float>(x), static_cast<float>(y), &tile);
    if (tile == nullptr) return;
    std::string action = tile->action;
    if (action.compare(0, sizeof(PAGE_TURN) - 1, PAGE_TURN) == 0) {
        applyVars({{PAGE_VARIABLE, "int", std::to_string(std::max(0, std::atoi(action.c_str() + sizeof(PAGE_TURN) - 1)))}});
        reportedPage = page;
        send(panelPage(page));
        return;
    }
    isPressed = true;
    left = tile->x;
    top = tile->y;
    right = tile->x + tile->w;
    bottom = tile->y + tile->h;
    radius = std::min(tile->radius, std::min(tile->w, tile->h) / 2);
    pressedAt = nowMs;
    clearAt = nowMs + PRESS_LONGEST_MS;
    isChanged = true;
    send(panelAction(revision, action, page));
}

void Page::release(int64_t nowMs) {
    if (isPressed) clearAt = std::max(nowMs, pressedAt + PRESS_SHORTEST_MS);
}

void Page::clearPress() {
    if (isPressed) isChanged = true;
    isPressed = false;
}

void Page::tick(int64_t nowMs) {
    if (isPressed && nowMs >= clearAt) clearPress();
    standby.tick(nowMs, !isReady);
    brightness = standby.brightness(!isReady);
    if (!isReady || reportedAwake == standby.isAwake) return;
    reportedAwake = standby.isAwake;
    send(panelState(reportedAwake, page));
}

void Page::draw(Picture* picture) {
    isChanged = false;
    if (isReady) {
        document.layout();
        PanelFrame frame;
        if (!panelPaint(&document, pixels.data(), width, height, "", &frame)) std::cerr << "drawing failed" << std::endl;
        composed = pixels;
    } else {
        composed.assign(pixels.size(), PAIR_PAPER);
        const char* words = pairingCode.empty() ? "PAIR" : pairingCode.c_str();
        panelDrawText(composed.data(), width, height, width, words, PAIR_LEFT, height / 2, PAIR_SCALE, PAIR_INK);
    }
    if (isPressed) {
        for (int y = std::max(0, static_cast<int>(top)); y < std::min(height, static_cast<int>(bottom)); y++) {
            for (int x = std::max(0, static_cast<int>(left)); x < std::min(width, static_cast<int>(right)); x++) {
                float outsideX = std::max({left + radius - x - 0.5f, x + 0.5f - (right - radius), 0.0f});
                float outsideY = std::max({top + radius - y - 0.5f, y + 0.5f - (bottom - radius), 0.0f});
                if (std::hypot(outsideX, outsideY) > radius) continue;
                uint32_t& pixel = composed[static_cast<size_t>(y) * static_cast<size_t>(width) + static_cast<size_t>(x)];
                pixel = lighten(pixel);
            }
        }
    }
    panelDrawSign(composed.data(), width, height, sign);
    picture->resize(composed.size());
    std::transform(composed.begin(), composed.end(), picture->begin(), pack565);
}
