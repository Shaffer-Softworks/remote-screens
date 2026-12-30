#pragma once

#include <cstdint>
#include <functional>
#include <string>
#include <utility>
#include <vector>

#include "board_loop.h"
#include "mirror_protocol.h"

/**
 * Where a finger really is, worked out from where the board says it is. Both are places on the glass, so it holds
 * whichever way the page is turned. The board does not know of it.
 */
struct Correction {
    /** The glass it was made for, or 0 for a correction that changes nothing. */
    int width = 0;
    int height = 0;

    /** The real x is `xx * x + xy * y + x0`, and y the same way. */
    double xx = 1;
    double xy = 0;
    double x0 = 0;
    double yx = 0;
    double yy = 1;
    double y0 = 0;

    bool isSet() const { return width > 0; }

    /** False for one that no touchscreen needs. With it nobody could use the panel. */
    bool isSane() const;

    mirror::Touch apply(const mirror::Touch& touch) const;

    /** As the add-on keeps it: the size, then the six numbers of the two formulas. */
    std::string text() const;

    /** Leaves [correction] alone and returns false when [text] is not one, or not a sane one. */
    static bool read(const std::string& text, Correction* correction);
};

/**
 * Shows one cross after the other, and works out the [Correction] from the taps on them. A last cross, tapped with that
 * correction, has to come out right too. Nothing changes until then.
 */
class Calibration {
public:
    enum class Outcome {
        RUNNING,
        DONE,

        /** The taps were not where the crosses are, or do not fit together. */
        FAILED,

        /** Nobody tapped for a while. */
        STOPPED,
    };

    using ToGlass = std::function<mirror::Touch(const mirror::Touch&)>;

    /** For a page of [width] by [height]. [toGlass] tells where a place on the page is on the glass. */
    Calibration(int width, int height, const ToGlass& toGlass, int64_t nowMs);

    /** Takes a touch as the board says it, without any correction. An older board does not say where a finger let go. */
    void touch(const mirror::Touch& touch, int64_t nowMs, bool hasPlace = true);
    void tick(int64_t nowMs);

    /** Draws the cross that is to be tapped now, or what came of it. */
    void draw(Glass* glass);

    /** What [draw] gave last is sent as [frame]. Taps on an older one do not count. */
    void sent(uint32_t frame) { sentFrame = frame; }

    Outcome outcome() const { return result; }

    /** Whether the page can come back. What came of it stays on the glass for a moment. */
    bool isOver(int64_t nowMs) const { return result == Outcome::STOPPED || (result != Outcome::RUNNING && nowMs >= endsAt); }

    /** What the taps gave, once the outcome is DONE. */
    const Correction& correction() const { return found; }

    /** Where the crosses are on the page, in the order in which they come. The last one is the check. */
    static std::vector<std::pair<int, int>> targets(int width, int height);

    bool isChanged = true;

private:
    void take(double x, double y, int64_t nowMs);
    void finish(Outcome next, int64_t nowMs);
    bool solve();

    const int width;
    const int height;
    const std::vector<std::pair<int, int>> places;

    /** The same places on the glass. */
    std::vector<mirror::Touch> wanted;
    std::vector<std::pair<double, double>> taps;

    /** How far off a tap may be. */
    double tolerance;

    /** Where the finger that is down was so far. */
    std::vector<mirror::Touch> finger;
    uint32_t sentFrame = 0;
    int64_t endsAt;
    Outcome result = Outcome::RUNNING;
    Correction found;
};
