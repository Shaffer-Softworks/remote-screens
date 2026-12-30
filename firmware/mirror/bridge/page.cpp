#include "page.h"

#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <cstring>
#include <iostream>

namespace {

constexpr int PAGE_UNKNOWN = -1;

/** What a tile does that the panel does by itself, without the add-on. A number or a name follows the first three. */
constexpr char PAGE_TURN[] = "_|page|";
constexpr char PAGE_BACK[] = "_|back|";
constexpr char CHOICE[] = "_|set|";
constexpr char NOTHING[] = "_|noop";
constexpr char CLOSE[] = "_|close";
constexpr char PAGE_VARIABLE[] = "page";
constexpr char ALERT_SLOT[] = "alert";
constexpr char CARD_SLOT[] = "overlay";

/** What an alert's cross does. */
constexpr char ALERT_DISMISS[] = "alert|dismiss";

/** What a banner's tiles do: the number of a button follows the first. */
constexpr char BANNER_BUTTON[] = "banner|button|";
constexpr char BANNER_DISMISS[] = "banner|dismiss";

/** More than the largest card has. */
constexpr size_t PICTURES_MOST = 4;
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

/**
 * A finger that moved this far, in pixels, swiped. Less is a tap: a touchscreen that feels pressure wanders by up to 19
 * pixels under a finger that stays where it is.
 */
constexpr int SWIPE_LEAST = 24;

/** What a slider's steps do, in the middle of "tile|verb|value". The finger may slide from one to the next. */
constexpr const char* SLIDER_VERBS[] = {
    "|brightness|", "|percentage|", "|position|", "|tilt|", "|volume|", "|value|", "|humidity|", "|temperature|",
};

/** The part of [action] that all steps of one slider share, or nothing when it is no slider's. */
std::string sliderOf(const std::string& action) {
    for (const char* verb : SLIDER_VERBS) {
        size_t at = action.find(verb);
        if (at == std::string::npos || action.find('|') != at) continue;
        size_t value = at + std::strlen(verb);
        // The keys beside a slider do the same with a step up or down.
        bool isStep = value < action.size() && (action[value] == '+' || action[value] == '-');
        return isStep ? std::string{} : action.substr(0, value);
    }
    return {};
}

/** What of [sight] is also in [scroll]. */
PanelRect within(const PanelRect& sight, const PanelScroll& scroll) {
    int left = std::max(sight.x, static_cast<int>(std::ceil(scroll.x)));
    int top = std::max(sight.y, static_cast<int>(std::ceil(scroll.y)));
    int right = std::min(sight.x + sight.w, static_cast<int>(scroll.x + scroll.w));
    int bottom = std::min(sight.y + sight.h, static_cast<int>(scroll.y + scroll.h));
    return {left, top, std::max(0, right - left), std::max(0, bottom - top)};
}

/** The node that [PanelDocument::hit] takes its action from: the smallest one under the finger. */
void findTile(const PanelDocument& document, const PanelNode& node, float x, float y, PanelRect sight, const PanelNode** best, PanelRect* bestSight) {
    if (!node.shown) return;
    bool isUnder = x >= node.x && y >= node.y && x < node.x + node.w && y < node.y + node.h;
    if (!node.action.empty() && isUnder && node.w * node.h > 0 && (*best == nullptr || node.w * node.h < (*best)->w * (*best)->h)) {
        *best = &node;
        *bestSight = sight;
    }
    if (document.cutsOff(node, x, y)) return;
    auto scroll = node.scrolls ? document.scrolls.find(node.id) : document.scrolls.end();
    if (scroll != document.scrolls.end()) sight = within(sight, scroll->second);
    for (const PanelNode& child : node.children) findTile(document, child, x, y, sight, best, bestSight);
}

uint32_t lighten(uint32_t pixel) {
    uint32_t result = pixel & 0xFF000000u;
    for (int shift = 0; shift < 24; shift += 8) {
        uint32_t part = pixel >> shift & 0xFF;
        result |= (part + (255 - part) * PRESS_WHITE / 256) << shift;
    }
    return result;
}

bool startsWith(const std::string& text, const char* start) {
    return text.compare(0, std::strlen(start), start) == 0;
}

bool isPageTurn(const std::string& action) {
    return startsWith(action, PAGE_TURN) || startsWith(action, PAGE_BACK);
}

/** [over] on top of [under], which is opaque. */
uint32_t blend(uint32_t under, uint32_t over) {
    uint32_t alpha = over >> 24;
    if (alpha == 0xFF) return over;
    if (alpha == 0) return under;
    uint32_t result = 0xFF000000u;
    for (int shift = 0; shift < 24; shift += 8) {
        uint32_t part = (over >> shift & 0xFF) * alpha + (under >> shift & 0xFF) * (0xFF - alpha);
        result |= (part + 0x7F) / 0xFF << shift;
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
        takeDocument(json, nowMs);
        return;
    }
    if (type == "notification_banner") {
        takeBanner(json, nowMs);
        return;
    }
    if (type == "notification_clear") {
        close(&banner);
        return;
    }
    if (type == "close") {
        std::string slot;
        if (!panelTakeClose(json, &slot)) return;
        if (slot == ALERT_SLOT) close(&alert);
        if (slot == CARD_SLOT) close(&card);
        return;
    }
    if (type == "bitmap") {
        takePicture(json);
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
        PanelVars vars;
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
    reportedSignal = -1;
    // The add-on begins afresh: it knows of no card, alert or banner here.
    close(&card);
    close(&alert);
    close(&banner);
    if (code.empty()) return;
    isReady = false;
    pairingCode = code;
    isChanged = true;
    clearPress();
    layout++;
}

bool Page::Overlay::load(const std::string& encoded) {
    std::vector<uint8_t> bytes;
    std::string problem = "bad encoding";
    if (!panelDecodeBase64(encoded, &bytes) || !document.load(bytes.data(), bytes.size(), &problem)) {
        std::cerr << "overlay rejected: " << problem << std::endl;
        return false;
    }
    document.wrapsText = true;
    document.layout();
    return true;
}

void Page::open(Overlay* overlay, Overlay next) {
    *overlay = std::move(next);
    overlay->isOpen = true;
    isFollowing = false;
    clearPress();
    isChanged = true;
    layout++;
}

void Page::close(Overlay* overlay) {
    if (!overlay->isOpen) return;
    *overlay = Overlay{};
    if (overlay == &card) cardPictures.clear();
    isFollowing = false;
    clearPress();
    isChanged = true;
    layout++;
}

void Page::takeAlert(const std::string& json, const std::string& encoded, int nextRevision, int64_t nowMs) {
    PanelAlert settings;
    Overlay next;
    if (!panelTakeAlert(json, &settings)) return;
    // The same alert drawn again, but it has just closed by itself here.
    if (!settings.restartsTimeout && !alert.isOpen) return;
    if (!next.load(encoded)) return;
    if (!settings.restartsTimeout) next.endsAt = alert.endsAt;
    else next.startTimer(settings.timeout, nowMs);
    next.revision = nextRevision;
    close(&banner);
    open(&alert, std::move(next));
    if (settings.wakesPanel) standby.wake(nowMs);
}

void Page::takeCard(const std::string& encoded, int nextRevision, const PanelVars& vars) {
    Overlay next;
    if (!isReady || !next.load(encoded)) return;
    for (const auto& var : vars) next.document.setVar(std::get<0>(var), std::get<1>(var), std::get<2>(var));
    next.document.layout();
    for (const auto& picture : cardPictures) next.document.setPicture(picture.first, picture.second);
    // The same card built again, as when a light has other effects.
    if (card.isOpen) next.document.keepScrolls(card.document);
    next.revision = nextRevision;
    open(&card, std::move(next));
}

void Page::takePicture(const std::string& json) {
    std::string name;
    std::string encoded;
    if (!card.isOpen || !panelTakePicture(json, &name, &encoded)) return;
    const PanelPictureRoom* room = card.document.pictureRoom(name);
    if (room == nullptr) return;
    std::vector<uint8_t> bytes;
    std::shared_ptr<const PanelPicture> picture;
    // The add-on makes it as large as its room. A room larger than the panel is not one that the panel can use.
    if (panelDecodeBase64(encoded, &bytes)) {
        picture = panelReadPicture(bytes, std::min(room->width, width), std::min(room->height, height));
    }
    if (picture == nullptr) std::cerr << "picture rejected" << std::endl;
    if (cardPictures.size() >= PICTURES_MOST && cardPictures.count(name) == 0) cardPictures.clear();
    // Without the new one, what was there would be of the song before.
    cardPictures[name] = picture;
    if (card.document.setPicture(name, picture)) isChanged = true;
}

void Page::leaveCard() {
    if (!card.isOpen) return;
    send(panelAction(card.revision, CLOSE, page, CARD_SLOT));
    close(&card);
}

void Page::takeBanner(const std::string& json, int64_t nowMs) {
    PanelBanner settings;
    Overlay next;
    if (!panelTakeBanner(json, &settings) || settings.document.empty() || !next.load(settings.document)) return;
    next.startTimer(settings.timeout, nowMs);
    bannerId = settings.id;
    open(&banner, std::move(next));
}

void Page::answerBanner(int button) {
    close(&banner);
    send(panelNotificationAction(bannerId, button));
}

const Page::Overlay* Page::overlayAt(int x, int y) const {
    if (alert.isOpen) return &alert;
    PanelRect sight;
    return banner.isOpen && tileAt(banner.document, x, y, &sight) != nullptr ? &banner : nullptr;
}

void Page::takeDocument(const std::string& json, int64_t nowMs) {
    std::string type;
    std::string code;
    std::string slot;
    std::string encoded;
    int nextRevision = 0;
    PanelVars vars;
    if (!panelTakeMessage(json, &type, &code, &slot, &nextRevision, &encoded, &vars)) return;
    if (slot == ALERT_SLOT) {
        takeAlert(json, encoded, nextRevision, nowMs);
        return;
    }
    if (slot == CARD_SLOT) {
        takeCard(encoded, nextRevision, vars);
        return;
    }
    if (slot != "main") return;
    std::vector<uint8_t> bytes;
    PanelDocument next;
    std::string problem = "bad encoding";
    if (!panelDecodeBase64(encoded, &bytes) || !next.load(bytes.data(), bytes.size(), &problem)) {
        std::cerr << "page rejected: " << problem << std::endl;
        return;
    }
    // Drawing it lays it out again.
    next.wrapsText = true;
    PanelDocument before = std::move(document);
    int pageBefore = isReady ? page : PAGE_UNKNOWN;
    document = std::move(next);
    revision = nextRevision;
    isReady = true;
    isChanged = true;
    clearPress();
    layout++;
    page = document.page();
    applyVars(vars);
    for (const auto& choice : choices) document.setVar(choice.first, "int", choice.second);
    if (page == pageBefore) document.keepScrolls(before);
    // Drawn before the add-on heard of the last page turn.
    if (reportedPage != PAGE_UNKNOWN && reportedPage != page) {
        reportedPage = page;
        send(panelPage(page));
    }
}

bool Page::applyVars(const PanelVars& vars) {
    bool anyChanged = false;
    for (const auto& var : vars) {
        if (card.isOpen && card.document.setVar(std::get<0>(var), std::get<1>(var), std::get<2>(var))) {
            // A longer name can move everything under it.
            card.document.dirty = PanelRect{0, 0, width, height};
            anyChanged = true;
        }
        if (!document.setVar(std::get<0>(var), std::get<1>(var), std::get<2>(var))) continue;
        anyChanged = true;
        if (std::get<0>(var) == PAGE_VARIABLE) document.dirty = PanelRect{0, 0, width, height};
    }
    if (document.page() != page) {
        page = document.page();
        document.resetScrolls();
        isFollowing = false;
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

const PanelNode* Page::tileAt(const PanelDocument& shown, int x, int y, PanelRect* sight) const {
    const PanelNode* tile = nullptr;
    PanelRect all{0, 0, width, height};
    for (const PanelNode& root : shown.roots) {
        findTile(shown, root, static_cast<float>(x), static_cast<float>(y), all, &tile, sight);
    }
    return tile;
}

void Page::turnTo(int next) {
    applyVars({{PAGE_VARIABLE, "int", std::to_string(std::max(0, next))}});
    reportedPage = page;
    send(panelPage(page));
}

void Page::setChoice(const std::string& choice) {
    size_t end = choice.find('|');
    if (end == std::string::npos) return;
    std::string name = choice.substr(0, end);
    choices[name] = std::to_string(std::atoi(choice.c_str() + end + 1));
    applyVars({{name, "int", choices[name]}});
}

void Page::act(const std::string& action) {
    if (banner.isOpen && startsWith(action, BANNER_BUTTON)) {
        answerBanner(std::max(0, std::atoi(action.c_str() + std::strlen(BANNER_BUTTON))));
        return;
    }
    if (banner.isOpen && startsWith(action, BANNER_DISMISS)) {
        answerBanner(-1);
        return;
    }
    if (alert.isOpen) {
        send(panelAction(alert.revision, action, page, ALERT_SLOT));
        // The add-on closes it too, but the cross has to work without it.
        if (startsWith(action, ALERT_DISMISS)) close(&alert);
        return;
    }
    if (startsWith(action, NOTHING)) return;
    if (card.isOpen) {
        if (startsWith(action, CLOSE)) leaveCard();
        else send(panelAction(card.revision, action, page, CARD_SLOT));
        return;
    }
    if (isPageTurn(action)) {
        turnTo(std::atoi(action.c_str() + action.rfind('|') + 1));
        return;
    }
    if (startsWith(action, CHOICE)) {
        setChoice(action.substr(std::strlen(CHOICE)));
        return;
    }
    send(panelAction(revision, action, page));
}

void Page::press(int x, int y, int64_t nowMs, bool canTap) {
    isFollowing = false;
    waitingAction.clear();
    // The touch that wakes the panel presses nothing: it was dark.
    if (wake(nowMs) || !hasPicture()) return;
    const Overlay* overlay = overlayAt(x, y);
    if (overlay == nullptr && !isReady) return;
    // Nothing scrolls in an alert or a banner, nor under a finger that landed on one.
    isFollowing = overlay == nullptr;
    downX = x;
    downY = y;
    if (!canTap) return;
    PanelRect sight;
    const PanelNode* tile = tileAt(overlay == nullptr ? surface() : overlay->document, x, y, &sight);
    if (tile == nullptr) return;
    std::string action = tile->action;
    float atX = static_cast<float>(x);
    float atY = static_cast<float>(y);
    bool scrolls = surface().scrollerAt(atX, atY, false, 0) != 0 || surface().scrollerAt(atX, atY, true, 0) != 0;
    bool waits = overlay == nullptr && scrolls;
    if (!waits && (isPageTurn(action) || startsWith(action, CLOSE))) {
        act(action);
        return;
    }
    isPressed = true;
    pressedSight = sight;
    left = tile->x;
    top = tile->y;
    right = tile->x + tile->w;
    bottom = tile->y + tile->h;
    radius = std::min(tile->radius, std::min(tile->w, tile->h) / 2);
    pressedAt = nowMs;
    clearAt = nowMs + PRESS_LONGEST_MS;
    isChanged = true;
    if (waits) waitingAction = action;
    else act(action);
}

void Page::move(int x, int y, int64_t nowMs) {
    if (!isFollowing || !isReady) return;
    int across = x - downX;
    int down = y - downY;
    bool isRow = std::abs(across) > std::abs(down);
    int length = isRow ? across : down;
    if (std::abs(length) < SWIPE_LEAST) return;
    // Content follows the finger, so a swipe up shows what comes later.
    int direction = length < 0 ? 1 : -1;
    int id = surface().scrollerAt(static_cast<float>(downX), static_cast<float>(downY), isRow, direction);
    if (id != 0) {
        surface().scroll(id, direction);
        clearPress();
        isFollowing = false;
        isChanged = true;
        // What is under a finger that lands before this is on the glass is not what somebody aimed at.
        layout++;
        return;
    }
    if (waitingAction.empty()) return;
    // A slider takes a finger that slides along it. Anything else is not pressed by one that wanders off.
    if (isRow && !sliderOf(waitingAction).empty()) clearAt = nowMs + PRESS_LONGEST_MS;
    else clearPress();
}

void Page::release(int x, int y, int64_t nowMs) {
    move(x, y, nowMs);
    std::string action = waitingAction;
    std::string slider = sliderOf(action);
    if (!slider.empty()) {
        PanelRect sight;
        const PanelNode* tile = tileAt(surface(), x, y, &sight);
        if (tile != nullptr && sliderOf(tile->action) == slider) action = tile->action;
    }
    release(nowMs);
    if (!action.empty()) act(action);
}

void Page::release(int64_t nowMs) {
    isFollowing = false;
    waitingAction.clear();
    if (isPressed) clearAt = std::max(nowMs, pressedAt + PRESS_SHORTEST_MS);
}

void Page::clearPress() {
    if (isPressed) isChanged = true;
    isPressed = false;
    waitingAction.clear();
}

void Page::tick(int64_t nowMs) {
    if (isPressed && nowMs >= clearAt) clearPress();
    for (Overlay* overlay : {&alert, &banner}) {
        if (!overlay->isOpen || overlay->endsAt == 0) continue;
        if (!isSeen) overlay->endsAt += nowMs - tickedAt;
        if (nowMs < overlay->endsAt) continue;
        if (overlay == &banner) {
            answerBanner(-1);
            continue;
        }
        send(panelAction(alert.revision, CLOSE, page, ALERT_SLOT));
        close(&alert);
    }
    tickedAt = nowMs;
    standby.tick(nowMs, !isReady);
    brightness = standby.brightness(!isReady);
    if (!isReady || (reportedAwake == standby.isAwake && reportedSignal == signal)) return;
    bool fellAsleep = reportedAwake && !standby.isAwake;
    reportedAwake = standby.isAwake;
    reportedSignal = signal;
    if (fellAsleep) leaveCard();
    // Whoever wakes it finds the page as it begins.
    if (fellAsleep && document.resetScrolls()) {
        isFollowing = false;
        isChanged = true;
        layout++;
    }
    send(panelState(reportedAwake, page, signal));
}

void Page::drawOverlay(Overlay* overlay) {
    if (!overlay->isDrawn) {
        overlay->pixels.assign(composed.size(), 0);
        PanelFrame frame;
        if (!panelPaint(&overlay->document, overlay->pixels.data(), width, height, "", &frame)) std::cerr << "drawing failed" << std::endl;
        overlay->isDrawn = true;
    }
    std::transform(composed.begin(), composed.end(), overlay->pixels.begin(), composed.begin(), blend);
}

void Page::draw(Picture* picture) {
    isChanged = false;
    if (alert.isOpen) {
        composed.assign(pixels.size(), PAIR_PAPER);
    } else if (isReady) {
        std::vector<uint32_t>& shown = card.isOpen ? card.pixels : pixels;
        shown.resize(pixels.size(), PAIR_PAPER);
        surface().layout();
        PanelFrame frame;
        if (!panelPaint(&surface(), shown.data(), width, height, "", &frame)) std::cerr << "drawing failed" << std::endl;
        composed = shown;
    } else {
        composed.assign(pixels.size(), PAIR_PAPER);
        const char* words = pairingCode.empty() ? "PAIR" : pairingCode.c_str();
        panelDrawText(composed.data(), width, height, width, words, PAIR_LEFT, height / 2, PAIR_SCALE, PAIR_INK);
    }
    if (alert.isOpen) drawOverlay(&alert);
    else if (banner.isOpen) drawOverlay(&banner);
    if (isPressed) {
        int lastY = std::min(pressedSight.y + pressedSight.h, static_cast<int>(bottom));
        int lastX = std::min(pressedSight.x + pressedSight.w, static_cast<int>(right));
        for (int y = std::max(pressedSight.y, static_cast<int>(top)); y < lastY; y++) {
            for (int x = std::max(pressedSight.x, static_cast<int>(left)); x < lastX; x++) {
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
