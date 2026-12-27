#pragma once

#include <cstdint>
#include <functional>
#include <string>
#include <vector>

#include "panel_player.h"

/** One frame as the board shows it: RGB565 in this computer's own byte order, row by row. */
using Picture = std::vector<uint16_t>;

/** What the panel shows and does, as `main.cpp` of the panel firmware does it, but without the hardware. */
class Page {
public:
    /** [send] takes a message for the add-on. */
    Page(int width, int height, std::function<void(const std::string&)> send);

    /** Takes a message from the add-on. A welcome is not for here, but for [welcome]. */
    void message(const std::string& type, const std::string& json, int64_t nowMs);
    void welcome(const std::string& pairingCode);
    void setSign(PanelSign next);

    /** A finger landed. Shows the tile as pressed and runs its action. */
    void press(int x, int y, int64_t nowMs);
    void release(int64_t nowMs);

    /** Wakes from standby, without pressing anything. True when it was in standby. */
    bool wake(int64_t nowMs);
    void tick(int64_t nowMs);

    /** Draws everything into [picture]. */
    void draw(Picture* picture);

    /** False until the add-on sent a page. Then [draw] has only the [code] to show. */
    bool hasDocument() const { return isReady; }

    /** With this the add-on asks somebody to give the panel a screen. Empty when it does not. */
    const std::string& code() const { return pairingCode; }

    /** True when [draw] would give something new since the last time. */
    bool isChanged = true;

    /** Goes up when other tiles take the place of the ones on show. */
    int layout = 0;
    int brightness = 100;

private:
    void takeDocument(const std::string& json);
    bool applyVars(const std::vector<std::tuple<std::string, std::string, std::string>>& vars);
    void clearPress();

    const int width;
    const int height;
    const std::function<void(const std::string&)> send;

    PanelDocument document;
    std::vector<uint32_t> pixels;
    std::vector<uint32_t> composed;
    int revision = 0;
    bool isReady = false;
    int page = 0;
    int reportedPage;
    bool reportedAwake = true;
    std::string pairingCode;
    PanelSign sign = PanelSign::NONE;
    PanelStandby standby;

    bool isPressed = false;
    float left = 0;
    float top = 0;
    float right = 0;
    float bottom = 0;
    float radius = 0;
    int64_t pressedAt = 0;
    int64_t clearAt = 0;
};
