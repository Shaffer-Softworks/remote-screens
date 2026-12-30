#pragma once

#include <deque>
#include <functional>
#include <vector>

#include "board_loop.h"
#include "page.h"
#include "random.h"

/** The board's glass, touch and clock, in memory. */
class SimulatedHardware : public Hardware {
public:
    SimulatedHardware(int width, int height, std::function<int64_t()> clock)
        : width(width), glass(static_cast<size_t>(width) * static_cast<size_t>(height)), clock(std::move(clock)) {}

    int64_t nowUs() override { return clock(); }
    void fillRandom(uint8_t* bytes, size_t size) override { ::fillRandom(bytes, size); }
    uint8_t* freeStrip() override { return strip; }
    void show(const mirror::StripHead& area) override {
        const uint8_t* in = strip;
        for (int y = area.y; y < area.y + area.height; y++) {
            for (int x = area.x; x < area.x + area.width; x++, in += mirror::BYTES_PER_PIXEL) {
                glass.at(static_cast<size_t>(y) * static_cast<size_t>(width) + static_cast<size_t>(x)) =
                    static_cast<uint16_t>(in[0] << 8 | in[1]);
            }
        }
        pixelsShown += area.width * area.height;
    }
    void finish() override {}
    void light(int percent) override { brightness = percent; }
    bool nextTouch(mirror::Touch* touch) override {
        if (touches.empty()) return false;
        *touch = touches.front();
        touches.pop_front();
        return true;
    }
    void frameShown(uint32_t number) override { frame = number; }
    std::string address() override { return network; }
    Hotspot hotspot() override { return ownNetwork; }
    bool hasSignal() override { return hasWifi; }
    int signal() override { return strength; }
    void log(const std::string& line) override { lines.push_back(line); }
    bool saveKey(const mirror::Key& next) override {
        if (canSave) key = next;
        return canSave;
    }

    bool saveTurn(int next) override {
        if (canSave) turn = next;
        turnsSaved++;
        return canSave;
    }

    /** Presses or lets go, as the finger would with the frame on the glass. */
    void touch(bool isDown, int x, int y) { touches.push_back({isDown, x, y, frame}); }
    void move(int x, int y) { touches.push_back({true, x, y, frame, true}); }

    const int width;
    Picture glass;
    uint32_t frame = 0;
    int brightness = 0;
    int64_t pixelsShown = 0;
    std::string network = "192.168.1.50";
    Hotspot ownNetwork;

    /** Set this before there is a [BoardLoop]. */
    bool hasWifi = true;
    int strength = -60;

    /** What is left after a restart. */
    mirror::Key key{};
    int turn = 0;
    int turnsSaved = 0;
    bool canSave = true;
    std::deque<mirror::Touch> touches;
    std::vector<std::string> lines;

private:
    const std::function<int64_t()> clock;
    uint8_t strip[mirror::STRIP_BYTES] = {};
};
