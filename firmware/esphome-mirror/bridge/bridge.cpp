#include "bridge.h"

#include <poll.h>

#include <chrono>
#include <cstdio>

#include "notice.h"

namespace {

/** A change later than this after a touch has nothing to do with it. */
constexpr int ANSWER_LIMIT_MS = 5000;

/** A page takes less, also after a restart of the add-on. Until then the glass keeps the page that it has. */
constexpr int WAIT_LIMIT_MS = 5000;
constexpr int FULL_LIGHT = 100;

template <typename... Values>
std::string words(const char* format, Values... values) {
    char text[240];
    std::snprintf(text, sizeof(text), format, values...);
    return text;
}

/** Takes the strips of a notice into a picture. */
class PictureGlass : public Glass {
public:
    PictureGlass(Picture* picture, int width) : picture(picture), width(width), strip(mirror::STRIP_BYTES) {}

    uint8_t* freeStrip() override { return strip.data(); }
    void show(const mirror::StripHead& area) override {
        const uint8_t* in = strip.data();
        for (int y = area.y; y < area.y + area.height; y++) {
            for (int x = area.x; x < area.x + area.width; x++, in += mirror::BYTES_PER_PIXEL) {
                (*picture)[static_cast<size_t>(y) * static_cast<size_t>(width) + static_cast<size_t>(x)] = static_cast<uint16_t>(in[0] << 8 | in[1]);
            }
        }
    }
    void finish() override {}

private:
    Picture* const picture;
    const int width;
    std::vector<uint8_t> strip;
};

}  // namespace

Turn::Turn(int wanted, int glassWidth, int glassHeight)
    : degrees(wanted == 90 || wanted == 180 || wanted == 270 ? wanted : 0), glassWidth(glassWidth), glassHeight(glassHeight) {
    bool isSideways = degrees == 90 || degrees == 270;
    width = isSideways ? glassHeight : glassWidth;
    height = isSideways ? glassWidth : glassHeight;
}

mirror::Touch Turn::toPage(const mirror::Touch& touch) const {
    mirror::Touch upright = touch;
    if (degrees == 90) {
        upright.x = touch.y;
        upright.y = glassWidth - 1 - touch.x;
    } else if (degrees == 180) {
        upright.x = glassWidth - 1 - touch.x;
        upright.y = glassHeight - 1 - touch.y;
    } else if (degrees == 270) {
        upright.x = glassHeight - 1 - touch.y;
        upright.y = touch.x;
    }
    return upright;
}

mirror::Touch Turn::toGlass(const mirror::Touch& touch) const {
    mirror::Touch turned = touch;
    if (degrees == 90) {
        turned.x = glassWidth - 1 - touch.y;
        turned.y = touch.x;
    } else if (degrees == 180) {
        turned.x = glassWidth - 1 - touch.x;
        turned.y = glassHeight - 1 - touch.y;
    } else if (degrees == 270) {
        turned.x = touch.y;
        turned.y = glassHeight - 1 - touch.x;
    }
    return turned;
}

void Turn::toGlass(const Picture& page, Picture* glass) const {
    glass->resize(page.size());
    size_t next = 0;
    mirror::Touch at;
    for (at.y = 0; at.y < glassHeight; at.y++) {
        for (at.x = 0; at.x < glassWidth; at.x++) {
            mirror::Touch from = toPage(at);
            (*glass)[next++] = page[static_cast<size_t>(from.y) * static_cast<size_t>(width) + static_cast<size_t>(from.x)];
        }
    }
}

Bridge::Bridge(const BridgeSettings& settings, const PanelPairing& pairing)
    : board(settings.key), server(settings.server), settings(settings), pairing(pairing), turn(settings.rotation, 0, 0), correction(settings.correction) {}

void Bridge::begin() {
    board.turn(turn.quarters());
    board.log = log;
    board.onScreen = [this](const mirror::Hello& screen) { onScreen(screen); };
    board.onTouch = [this](const mirror::Touch& touch) { onTouch(touch); };
    board.onSignal = [this](int strength) {
        signal.take(strength);
        if (page != nullptr) page->setSignal(signal.level());
    };
    board.onShown = [this](const mirror::Shown& shown, int64_t milliseconds) { onShown(shown, milliseconds); };
    server.onOpen = [this] {
        isWaiting = server.send(panelHello(settings.deviceId, settings.name, turn.width, turn.height, 1, pairing.token, canScroll, true, true, true, hasSignal));
    };
    server.onText = [this](const std::string& json) { onText(json); };
    server.onProblem = [this](const std::string& problem) { log("server: " + problem); };
    server.onGone = [this](bool wasClosed) {
        // A server that refuses the pairing closes the connection without a welcome.
        refusals = isWaiting && wasClosed ? refusals + 1 : 0;
        if (isWelcomed) log("server: connection lost");
        isWaiting = false;
        isWelcomed = false;
    };
    if (settings.width > 0) setTurn(Turn(turn.degrees, settings.width, settings.height));
}

void Bridge::setTurn(const Turn& next) {
    stopCalibration();
    turn = next;
    page = std::make_unique<Page>(turn.width, turn.height, [this](const std::string& text) {
        if (!server.send(text)) log("server: not connected, message dropped");
    });
    page->setSignal(signal.level());
    picture.clear();
    layoutFrame = 0;
    sentLayout = -1;
    waitingSince = 0;
    shownWait = {};
}

void Bridge::onScreen(const mirror::Hello& screen) {
    bool isKnown = screen.width == turn.glassWidth && screen.height == turn.glassHeight;
    if (isKnown && screen.tellsMoves() == canScroll && screen.tellsSignal() == hasSignal) return;
    canScroll = screen.tellsMoves();
    hasSignal = screen.tellsSignal();
    changeTurn(Turn(turn.degrees, screen.width, screen.height));
}

void Bridge::rotate(int degrees) {
    Turn next(degrees, turn.glassWidth, turn.glassHeight);
    if (next.degrees == turn.degrees) return;
    board.turn(next.quarters());
    if (page == nullptr) {
        turn = next;
    } else {
        changeTurn(next);
    }
}

void Bridge::changeTurn(const Turn& next) {
    setTurn(next);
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
    keepCalibration();
    page->setSeen(board.isReady() && calibration == nullptr);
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

void Bridge::calibrate() {
    if (page == nullptr || !board.isReady() || page->hasAlert()) {
        onCalibration(Calibration::Outcome::STOPPED);
        return;
    }
    calibration = std::make_unique<Calibration>(turn.width, turn.height, [this](const mirror::Touch& touch) { return turn.toGlass(touch); }, nowMs());
    hasToldOutcome = false;
    page->wake(nowMs());
    onCalibration(Calibration::Outcome::RUNNING);
}

void Bridge::stopCalibration() {
    if (calibration == nullptr) return;
    if (!hasToldOutcome) onCalibration(Calibration::Outcome::STOPPED);
    endCalibration();
}

void Bridge::keepCalibration() {
    if (calibration == nullptr) return;
    // Somebody has to see an alert at once.
    if (!board.isReady() || page->hasAlert()) {
        stopCalibration();
        return;
    }
    calibration->tick(nowMs());
    Calibration::Outcome outcome = calibration->outcome();
    if (outcome != Calibration::Outcome::RUNNING && !hasToldOutcome) {
        hasToldOutcome = true;
        if (outcome == Calibration::Outcome::DONE) {
            correction = calibration->correction();
            saveCorrection(correction);
        }
        onCalibration(outcome);
    }
    if (calibration->isOver(nowMs())) endCalibration();
}

void Bridge::endCalibration() {
    calibration.reset();
    if (page == nullptr) return;
    // The glass has none of the page, so touches wait until it is back. The same goes for a notice.
    page->isChanged = true;
    picture.clear();
    sentLayout = -1;
    shownWait = {};
}

void Bridge::onTouch(const mirror::Touch& raw) {
    if (calibration != nullptr) {
        page->wake(nowMs());
        calibration->touch(raw, nowMs(), raw.isDown || canScroll);
        return;
    }
    bool fits = correction.width == turn.glassWidth && correction.height == turn.glassHeight;
    mirror::Touch touch = turn.toPage(fits ? correction.apply(raw) : raw);
    if (!touch.isDown || touch.isMove) {
        int before = page->layout;
        if (touch.isMove) page->move(touch.x, touch.y, nowMs());
        else page->release(touch.x, touch.y, nowMs());
        if (page->layout == before) return;
        touchedAt = nowMs();
        framesSinceTouch = 0;
        return;
    }
    // Aimed at tiles that are no longer there, or not on the glass yet.
    bool isStale = sentLayout != page->layout || touch.frame < layoutFrame;
    if (isStale || touch.x < 0 || touch.y < 0 || touch.x >= turn.width || touch.y >= turn.height) {
        // It may still be the next swipe of somebody in a hurry.
        page->press(touch.x, touch.y, nowMs(), false);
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
        waitingSince = 0;
        return;
    }
    if (calibration != nullptr) {
        // As bright as it gets, whatever the time of day.
        if (shownLight != FULL_LIGHT) board.light(shownLight = FULL_LIGHT);
        if (!board.isFree() || !(calibration->isChanged || board.needsPicture())) return;
        picture.resize(static_cast<size_t>(turn.width) * static_cast<size_t>(turn.height));
        PictureGlass glass(&picture, turn.width);
        calibration->draw(&glass);
        if (turn.degrees != 0) turn.toGlass(picture, &turned);
        calibration->sent(board.show(turn.degrees != 0 ? turned : picture, nowMs()));
        return;
    }
    bool hasPage = page->hasPicture();
    if (hasPage) {
        // After an alert without a page behind it, the notice comes back at once.
        if (page->hasDocument()) waitingSince = 0;
        shownWait = {};
    } else if (!drawWait()) {
        // Nor does its light change: the page may be dimmed for the night.
        return;
    }
    if (board.isFree() && (page->isChanged || board.needsPicture())) {
        auto started = std::chrono::steady_clock::now();
        if (hasPage) page->draw(&picture);
        page->isChanged = false;
        if (turn.degrees != 0) turn.toGlass(picture, &turned);
        uint32_t frame = board.show(turn.degrees != 0 ? turned : picture, nowMs());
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

bool Bridge::drawWait() {
    if (waitingSince == 0) waitingSince = nowMs();
    if (nowMs() - waitingSince < WAIT_LIMIT_MS) return false;
    Notice next = page->code().empty() ? Notice{Notice::Kind::LOADING} : Notice{Notice::Kind::CHOOSE_SCREEN, page->code()};
    if (next == shownWait) return true;
    shownWait = next;
    picture.resize(static_cast<size_t>(turn.width) * static_cast<size_t>(turn.height));
    PictureGlass glass(&picture, turn.width);
    drawNotice(&glass, turn.width, turn.height, next);
    page->isChanged = true;
    return true;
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
