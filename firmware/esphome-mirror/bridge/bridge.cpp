#include "bridge.h"

#include <poll.h>

#include <chrono>
#include <cstdio>

namespace {

/** A change later than this after a touch has nothing to do with it. */
constexpr int ANSWER_LIMIT_MS = 5000;

template <typename... Values>
std::string words(const char* format, Values... values) {
    char text[240];
    std::snprintf(text, sizeof(text), format, values...);
    return text;
}

}  // namespace

Bridge::Bridge(const BridgeSettings& settings, const PanelPairing& pairing)
    : board(settings.key), server(settings.server), settings(settings), pairing(pairing) {}

void Bridge::begin() {
    board.log = log;
    board.onScreen = [this](const mirror::Hello& screen) { onScreen(screen); };
    board.onTouch = [this](const mirror::Touch& touch) { onTouch(touch); };
    board.onShown = [this](const mirror::Shown& shown, int64_t milliseconds) { onShown(shown, milliseconds); };
    server.onOpen = [this] {
        isWaiting = server.send(panelHello(settings.deviceId, settings.name, width, height, 1, pairing.token));
    };
    server.onText = [this](const std::string& json) { onText(json); };
    server.onGone = [this](bool wasClosed) {
        // A server that refuses the pairing closes the connection without a welcome.
        refusals = isWaiting && wasClosed ? refusals + 1 : 0;
        if (isWelcomed) log("server: connection lost");
        isWaiting = false;
        isWelcomed = false;
    };
    if (settings.width > 0) setSize(settings.width, settings.height);
}

void Bridge::setSize(int nextWidth, int nextHeight) {
    width = nextWidth;
    height = nextHeight;
    page = std::make_unique<Page>(width, height, [this](const std::string& text) {
        if (!server.send(text)) log("server: not connected, message dropped");
    });
    picture.clear();
    layoutFrame = 0;
    sentLayout = -1;
}

void Bridge::onScreen(const mirror::Hello& screen) {
    if (screen.width == width && screen.height == height) return;
    setSize(screen.width, screen.height);
    // The add-on draws for the size it was told, so it has to hear the new one.
    server.stream.close();
    isWaiting = false;
    isWelcomed = false;
    refusals = 0;
}

void Bridge::step(int waitMs) {
    pollfd watched[2];
    nfds_t count = 0;
    for (const Stream* stream : {&board.stream, &server.stream}) {
        if (!stream->isOpen()) continue;
        short wanted = stream->wantsToWrite() ? POLLIN | POLLOUT : POLLIN;
        watched[count++] = {stream->descriptor(), wanted, 0};
    }
    poll(watched, count, waitMs);
    std::string address = board.stream.isOpen() ? "" : boardAddress();
    if (board.stream.isOpen() || !address.empty()) board.step(address, nowMs());
    if (page == nullptr) return;
    server.step(nowMs());
    page->setSign(link.sign(nowMs(), true, isWelcomed, refusals));
    page->tick(nowMs());
    show();
}

void Bridge::onText(const std::string& json) {
    std::string type;
    std::string code;
    std::string slot;
    std::string encoded;
    std::string token;
    std::string serverId;
    int revision = 0;
    std::vector<std::tuple<std::string, std::string, std::string>> vars;
    if (!panelTakeMessage(json, &type, &code, &slot, &revision, &encoded, &vars, &token, &serverId)) return;
    if (type != "welcome") {
        page->message(type, json, nowMs());
        return;
    }
    isWaiting = false;
    isWelcomed = true;
    refusals = 0;
    log(code.empty() ? "server: connected" : "server: waiting to be paired");
    if (pairing.welcome(token, code, serverId)) savePairing(pairing);
    page->welcome(code);
}

void Bridge::onTouch(const mirror::Touch& touch) {
    if (!touch.isDown) {
        page->release(nowMs());
        return;
    }
    // Aimed at tiles that are no longer there, or not on the glass yet.
    bool isStale = sentLayout != page->layout || touch.frame < layoutFrame;
    if (isStale || touch.x >= width || touch.y >= height) {
        page->wake(nowMs());
        log("touch ignored: the page had just changed");
        return;
    }
    touchedAt = nowMs();
    framesSinceTouch = 0;
    page->press(touch.x, touch.y, nowMs());
}

void Bridge::show() {
    if (!board.isReady()) {
        shownLight = -1;
        return;
    }
    if (board.isFree() && (page->isChanged || board.needsPicture())) {
        auto started = std::chrono::steady_clock::now();
        page->draw(&picture);
        uint32_t frame = board.show(picture, nowMs());
        drawMs = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - started).count();
        // A new layout that looks the same is on the glass already.
        if (sentLayout != page->layout) layoutFrame = frame;
        sentLayout = page->layout;
    }
    if (shownLight != page->brightness) {
        shownLight = page->brightness;
        board.light(shownLight);
    }
}

void Bridge::onShown(const mirror::Shown& shown, int64_t milliseconds) {
    log(words(
        "frame %u: drawn and packed in %.1f ms, %.1f KB, on the glass after %lld ms (board: %.1f ms, unpacking %.1f, waiting for the glass %.1f)",
        shown.frame, drawMs, shown.bytes / 1024.0, static_cast<long long>(milliseconds), shown.total / 1000.0, shown.unpacking / 1000.0,
        shown.waitingForGlass / 1000.0
    ));
    int64_t since = nowMs() - touchedAt;
    if (touchedAt == 0 || since > ANSWER_LIMIT_MS || framesSinceTouch >= 2) return;
    framesSinceTouch++;
    log(words("%s %lld ms after the touch", framesSinceTouch == 1 ? "first change" : "next change", static_cast<long long>(since)));
}
