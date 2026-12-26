#pragma once

#include <cstdint>
#include <functional>
#include <memory>
#include <string>

#include "board_link.h"
#include "page.h"
#include "server_link.h"

struct BridgeSettings {
    std::string server;
    std::string name = "Mirror panel";
    std::string deviceId;

    /** All zeros for a panel that has not been paired. */
    mirror::Key key{};

    /** The size to tell the add-on before the board has been heard. With 0 the bridge waits for the board first. */
    int width = 0;
    int height = 0;
};

/** Is a panel to the add-on, and the source of the picture to the board. */
class Bridge {
public:
    std::function<int64_t()> nowMs;
    std::function<void(const std::string&)> log;

    /** Asked before each attempt to connect, so the address can change while the bridge runs. Empty for none yet. */
    std::function<std::string()> boardAddress;
    std::function<void(const PanelPairing&)> savePairing;

    Bridge(const BridgeSettings& settings, const PanelPairing& pairing);

    /** Prepares what the callbacks above are needed for. Call it once they are set. */
    void begin();

    /** Waits up to [waitMs] for something to do, and does it. */
    void step(int waitMs);

    BoardLink board;
    ServerLink server;

private:
    void onScreen(const mirror::Hello& screen);
    void setSize(int nextWidth, int nextHeight);
    void onText(const std::string& json);
    void onTouch(const mirror::Touch& touch);
    void onShown(const mirror::Shown& shown, int64_t milliseconds);
    void show();

    const BridgeSettings settings;
    PanelPairing pairing;
    int width = 0;
    int height = 0;

    /** None until the size is known. */
    std::unique_ptr<Page> page;
    PanelLink link;
    bool isWaiting = false;
    bool isWelcomed = false;
    int refusals = 0;

    Picture picture;
    int shownLight = -1;

    /** The first frame with the tiles that are there now, or 0 while it still has to be sent. */
    uint32_t layoutFrame = 0;
    int sentLayout = -1;

    double drawMs = 0;
    int64_t touchedAt = 0;
    int framesSinceTouch = 0;
};
