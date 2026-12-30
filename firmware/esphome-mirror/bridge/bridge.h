#pragma once

#include <cstdint>
#include <functional>
#include <memory>
#include <string>

#include "board_link.h"
#include "board_loop.h"
#include "calibration.h"
#include "page.h"
#include "server_link.h"
#include "signal_level.h"

struct BridgeSettings {
    std::string server;
    std::string name = "Mirror panel";
    std::string deviceId;

    /** All zeros for a panel that has not been paired. */
    mirror::Key key{};

    /** The size to tell the add-on before the board has been heard. With 0 the bridge waits for the board first. */
    int width = 0;
    int height = 0;

    /** How far the page is turned to the right, in degrees. */
    int rotation = 0;

    /** What a calibration came to. It is left alone when it was made for a glass of another size. */
    Correction correction{};
};

/**
 * A page that hangs turned to the right on the glass. It knows both shapes, and brings pixels and touches over. The board
 * gets a picture in its own shape, as ever, and turns only what it draws itself.
 */
class Turn {
public:
    /** For a glass of [glassWidth] by [glassHeight]. Any [degrees] but 90, 180 and 270 are 0. */
    Turn(int degrees, int glassWidth, int glassHeight);

    /** Puts what is drawn upright in [page] on the [glass]. */
    void toGlass(const Picture& page, Picture* glass) const;

    /** Where a touch of the glass is on the page. */
    mirror::Touch toPage(const mirror::Touch& touch) const;

    /** The other way round. */
    mirror::Touch toGlass(const mirror::Touch& touch) const;

    int degrees;
    int glassWidth;
    int glassHeight;

    /** The page's shape. */
    int width;
    int height;

    /** How far it is turned, as the board hears it. */
    int quarters() const { return degrees / 90; }
};

/** Is a panel to the add-on, and the source of the picture to the board. */
class Bridge {
public:
    std::function<int64_t()> nowMs;
    std::function<void(const std::string&)> log;

    /** Asked before each attempt to connect, so the address can change while the bridge runs. Empty for none yet. */
    std::function<std::string()> boardAddress;
    std::function<void(const PanelPairing&)> savePairing;

    /** Called when a calibration begins and when it has an outcome. */
    std::function<void(Calibration::Outcome)> onCalibration = [](Calibration::Outcome) {};
    std::function<void(const Correction&)> saveCorrection = [](const Correction&) {};

    Bridge(const BridgeSettings& settings, const PanelPairing& pairing);

    /** Prepares what the callbacks above are needed for. Call it once they are set. */
    void begin();

    /** Turns the page. The add-on hears of the new shape and sends the page again. The board stays connected. */
    void rotate(int degrees);

    /** Puts the crosses on the glass in place of the page. The correction stays as it is until all went well. */
    void calibrate();

    /** Brings the page back, with the correction as it was. */
    void stopCalibration();

    /** Uses [next] from now on. One that is not set takes the correction away. */
    void correct(const Correction& next) { correction = next; }

    /** Waits up to [waitMs] for something to do, and does it. */
    void step(int waitMs);

    BoardLink board;
    ServerLink server;

private:
    void onScreen(const mirror::Hello& screen);
    void setTurn(const Turn& next);
    void changeTurn(const Turn& next);
    void onText(const std::string& json);
    void onTouch(const mirror::Touch& onGlass);
    void keepCalibration();
    void endCalibration();
    void onShown(const mirror::Shown& shown, int64_t milliseconds);
    void show();

    /** Draws what the panel waits for. False while the glass has to stay as it is. */
    bool drawWait();

    const BridgeSettings settings;
    PanelPairing pairing;
    Turn turn;
    Correction correction;

    /** There while somebody calibrates the touch. The page goes on behind it, unseen. */
    std::unique_ptr<Calibration> calibration;
    bool hasToldOutcome = false;

    /** Whether the board tells where a finger moves to. The add-on leaves scrolling out of a page for one that does not. */
    bool canScroll = false;

    /** Whether it tells how strong its Wi-Fi signal is. The top bar has no Wi-Fi icon for one that does not. */
    bool hasSignal = false;
    SignalLevel signal;

    /** None until the size is known. */
    std::unique_ptr<Page> page;
    PanelLink link;
    bool isWaiting = false;
    bool isWelcomed = false;
    int refusals = 0;

    /** As the page is drawn, and the same for the glass when it is turned. */
    Picture picture;
    Picture turned;
    int shownLight = -1;

    /** Since when the board has been there without a page for it, or 0. */
    int64_t waitingSince = 0;
    Notice shownWait;

    /** The first frame with the tiles that are there now, or 0 while it still has to be sent. */
    uint32_t layoutFrame = 0;
    int sentLayout = -1;

    double drawMs = 0;
    int64_t touchedAt = 0;
    int framesSinceTouch = 0;
};
