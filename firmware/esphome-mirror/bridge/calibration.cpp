#include "calibration.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <iterator>

#include "painter.h"

namespace {

/** Without a tap for this long the page comes back, and nothing has changed. */
constexpr int PATIENCE_MS = 60 * 1000;
constexpr int RESULT_MS = 3000;

/** In hundredths of a side. At the very edge a touchscreen is at its worst, and a finger does not fit. */
constexpr int EDGE = 15;
constexpr int CHECK_X = 75;
constexpr int HALF = 50;
constexpr int WHOLE = 100;

/** Of the shorter side. A touchscreen that feels pressure can be off by nearly this much from one tap to the next. */
constexpr double TOLERANCE = 0.1;

constexpr double SMALLEST_SCALE = 0.5;
constexpr double LARGEST_SCALE = 2;
constexpr double LARGEST_SLANT = 0.3;

/** How far it may move the middle of the glass, as a part of each side. */
constexpr double LARGEST_SHIFT = 0.25;

constexpr uint32_t PAGE = 0x0F1316;
constexpr uint32_t INK = 0xF2F5F6;
constexpr uint32_t QUIET = 0xA9B4BA;
constexpr uint32_t ACCENT = 0x14C4A8;

/** For a glass with a shorter side from [from]. */
struct Look {
    int from;
    const Font* title;
    const Font* small;
    int arm;
    int thickness;
};

constexpr Look LOOKS[] = {
    {700, &FONT_30, &FONT_20, 34, 5},
    {460, &FONT_24, &FONT_18, 26, 5},
    {300, &FONT_20, &FONT_14, 18, 3},
    {0, &FONT_18, &FONT_12, 13, 3},
};

const Look& lookFor(int side) {
    return *std::find_if(std::begin(LOOKS), std::prev(std::end(LOOKS)), [side](const Look& look) { return side >= look.from; });
}

/** The three numbers for which `a * x + b * y + c` comes closest to [wanted] at all of [from]. False when there are none. */
bool closest(const std::vector<std::pair<double, double>>& from, const std::vector<double>& wanted, double* a, double* b, double* c) {
    auto count = static_cast<double>(from.size());
    double meanX = 0;
    double meanY = 0;
    double meanWanted = 0;
    for (size_t at = 0; at < from.size(); at++) {
        meanX += from[at].first / count;
        meanY += from[at].second / count;
        meanWanted += wanted[at] / count;
    }
    double xx = 0;
    double xy = 0;
    double yy = 0;
    double xWanted = 0;
    double yWanted = 0;
    for (size_t at = 0; at < from.size(); at++) {
        double x = from[at].first - meanX;
        double y = from[at].second - meanY;
        double next = wanted[at] - meanWanted;
        xx += x * x;
        xy += x * y;
        yy += y * y;
        xWanted += x * next;
        yWanted += y * next;
    }
    double divisor = xx * yy - xy * xy;
    // All taps in one place, or on one line.
    if (divisor < 1) return false;
    *a = (xWanted * yy - yWanted * xy) / divisor;
    *b = (yWanted * xx - xWanted * xy) / divisor;
    *c = meanWanted - *a * meanX - *b * meanY;
    return true;
}

}  // namespace

bool Correction::isSane() const {
    // Written so that a number that is none does not pass.
    auto isScale = [](double value) { return value >= SMALLEST_SCALE && value <= LARGEST_SCALE; };
    auto isSlant = [](double value) { return std::abs(value) <= LARGEST_SLANT; };
    double x = width / 2.0;
    double y = height / 2.0;
    bool isNear = std::abs(xx * x + xy * y + x0 - x) <= LARGEST_SHIFT * width && std::abs(yx * x + yy * y + y0 - y) <= LARGEST_SHIFT * height;
    return width > 0 && height > 0 && isScale(xx) && isScale(yy) && isSlant(xy) && isSlant(yx) && isNear;
}

mirror::Touch Correction::apply(const mirror::Touch& touch) const {
    if (!isSet()) return touch;
    mirror::Touch right = touch;
    right.x = std::clamp(static_cast<int>(std::lround(xx * touch.x + xy * touch.y + x0)), 0, width - 1);
    right.y = std::clamp(static_cast<int>(std::lround(yx * touch.x + yy * touch.y + y0)), 0, height - 1);
    return right;
}

std::string Correction::text() const {
    char said[200];
    std::snprintf(said, sizeof(said), "%d %d %.6f %.6f %.6f %.6f %.6f %.6f", width, height, xx, xy, x0, yx, yy, y0);
    return said;
}

bool Correction::read(const std::string& text, Correction* correction) {
    Correction next;
    int count = std::sscanf(
        text.c_str(), "%d %d %lf %lf %lf %lf %lf %lf", &next.width, &next.height, &next.xx, &next.xy, &next.x0, &next.yx, &next.yy, &next.y0
    );
    if (count != 8 || !next.isSane()) return false;
    *correction = next;
    return true;
}

std::vector<std::pair<int, int>> Calibration::targets(int width, int height) {
    std::vector<std::pair<int, int>> places;
    constexpr std::pair<int, int> PARTS[] = {
        {EDGE, EDGE}, {WHOLE - EDGE, EDGE}, {HALF, HALF}, {EDGE, WHOLE - EDGE}, {WHOLE - EDGE, WHOLE - EDGE}, {CHECK_X, HALF},
    };
    for (const auto& part : PARTS) places.emplace_back(width * part.first / WHOLE, height * part.second / WHOLE);
    return places;
}

Calibration::Calibration(int width, int height, const ToGlass& toGlass, int64_t nowMs)
    : width(width), height(height), places(targets(width, height)), tolerance(TOLERANCE * std::min(width, height)), endsAt(nowMs + PATIENCE_MS) {
    for (const auto& place : places) wanted.push_back(toGlass({true, place.first, place.second}));
    // The corner across from the first one says how large the glass is, and whether it is on its side.
    mirror::Touch first = toGlass({true, 0, 0});
    mirror::Touch last = toGlass({true, width - 1, height - 1});
    found.width = std::abs(last.x - first.x) + 1;
    found.height = std::abs(last.y - first.y) + 1;
}

void Calibration::touch(const mirror::Touch& touch, int64_t nowMs, bool hasPlace) {
    if (result != Outcome::RUNNING) return;
    if (touch.isDown && !touch.isMove) {
        finger.clear();
        // Meant for the cross before this one, as when a finger bounces.
        if (sentFrame == 0 || touch.frame < sentFrame) return;
    } else if (finger.empty()) {
        return;
    }
    if (hasPlace) finger.push_back(touch);
    if (touch.isDown) return;
    double x = 0;
    double y = 0;
    for (const mirror::Touch& place : finger) {
        x += static_cast<double>(place.x) / static_cast<double>(finger.size());
        y += static_cast<double>(place.y) / static_cast<double>(finger.size());
    }
    bool isTap = std::all_of(finger.begin(), finger.end(), [&](const mirror::Touch& place) { return std::hypot(place.x - x, place.y - y) <= tolerance; });
    finger.clear();
    // A finger that slid away has to try again.
    if (isTap) take(x, y, nowMs);
}

void Calibration::take(double x, double y, int64_t nowMs) {
    size_t at = taps.size();
    endsAt = nowMs + PATIENCE_MS;
    sentFrame = 0;
    isChanged = true;
    if (at + 1 == places.size()) {
        double offX = found.xx * x + found.xy * y + found.x0 - wanted[at].x;
        double offY = found.yx * x + found.yy * y + found.y0 - wanted[at].y;
        finish(std::hypot(offX, offY) <= tolerance ? Outcome::DONE : Outcome::FAILED, nowMs);
        return;
    }
    taps.emplace_back(x, y);
    if (taps.size() + 1 == places.size() && !solve()) finish(Outcome::FAILED, nowMs);
}

bool Calibration::solve() {
    std::vector<double> wantedX;
    std::vector<double> wantedY;
    for (size_t at = 0; at < taps.size(); at++) {
        wantedX.push_back(wanted[at].x);
        wantedY.push_back(wanted[at].y);
    }
    if (!closest(taps, wantedX, &found.xx, &found.xy, &found.x0) || !closest(taps, wantedY, &found.yx, &found.yy, &found.y0)) return false;
    for (size_t at = 0; at < taps.size(); at++) {
        double offX = found.xx * taps[at].first + found.xy * taps[at].second + found.x0 - wantedX[at];
        double offY = found.yx * taps[at].first + found.yy * taps[at].second + found.y0 - wantedY[at];
        if (std::hypot(offX, offY) > tolerance) return false;
    }
    return found.isSane();
}

void Calibration::finish(Outcome next, int64_t nowMs) {
    result = next;
    endsAt = nowMs + RESULT_MS;
    isChanged = true;
}

void Calibration::tick(int64_t nowMs) {
    if (result == Outcome::RUNNING && nowMs >= endsAt) finish(Outcome::STOPPED, nowMs);
}

void Calibration::draw(Glass* glass) {
    const Look& look = lookFor(std::min(width, height));
    std::vector<Part> parts;
    auto box = [&](int x, int y, int boxWidth, int boxHeight, uint32_t color) {
        parts.push_back({Part::Kind::BOX, {x, y, boxWidth, boxHeight}, color, 0, nullptr, ""});
    };
    auto words = [&](const Font& font, const std::string& said, int y, uint32_t color) {
        int length = widthOf(font, said);
        parts.push_back({Part::Kind::TEXT, {(width - length) / 2, y, length, font.lineHeight}, color, 0, &font, said});
    };
    box(0, 0, width, height, PAGE);
    // The words keep clear of every cross.
    int above = height * 33 / WHOLE - look.title->lineHeight / 2;
    int below = height * 63 / WHOLE - look.small->lineHeight / 2;
    if (result == Outcome::RUNNING) {
        size_t at = taps.size();
        int x = places[at].first;
        int y = places[at].second;
        int half = look.thickness / 2;
        box(x - look.arm, y - half, 2 * look.arm + 1, look.thickness, ACCENT);
        box(x - half, y - look.arm, look.thickness, 2 * look.arm + 1, ACCENT);
        box(x - half, y - half, look.thickness, look.thickness, INK);
        words(*look.title, "Tap the cross", above, INK);
        words(*look.small, std::to_string(at + 1) + " of " + std::to_string(places.size()), below, QUIET);
        words(*look.small, "To stop, wait a minute.", below + look.small->lineHeight, QUIET);
    } else {
        bool isDone = result == Outcome::DONE;
        words(*look.title, isDone ? "Touch is calibrated" : "That did not work", above, INK);
        words(*look.small, isDone ? "Your page is on its way." : "Try again from the editor.", below, QUIET);
    }
    paint(glass, parts, {0, 0, width, height});
    isChanged = false;
}
