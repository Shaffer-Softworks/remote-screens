#include "panel_player.h"

#include <algorithm>

namespace {

constexpr int FULL = 100;
constexpr int64_t MS_PER_MINUTE = 60 * 1000;

}  // namespace

void PanelStandby::apply(const PanelSettings& next, int64_t nowMs) {
    bool restarts = !hasSettings || next.standbyMinutes != settings.standbyMinutes;
    hasSettings = true;
    settings = next;
    if (settings.standbyMinutes == 0) isAwake = true;
    if (restarts) usedAtMs = nowMs;
}

bool PanelStandby::wake(int64_t nowMs) {
    bool wasAsleep = !isAwake;
    isAwake = true;
    usedAtMs = nowMs;
    return wasAsleep;
}

void PanelStandby::sleep() {
    // Without settings there is no standby brightness to go to.
    if (hasSettings) isAwake = false;
}

int64_t PanelStandby::remainingMs(int64_t nowMs) const {
    if (!hasSettings || !isAwake || settings.standbyMinutes == 0) return -1;
    return std::max<int64_t>(0, usedAtMs + settings.standbyMinutes * MS_PER_MINUTE - nowMs);
}

void PanelStandby::tick(int64_t nowMs, bool isPairing) {
    if (isPairing) {
        wake(nowMs);
        return;
    }
    if (remainingMs(nowMs) == 0) sleep();
}

int PanelStandby::brightness(bool isPairing) const {
    if (isPairing || !hasSettings) return FULL;
    if (isAwake) return settings.brightness;
    return settings.standbyScreenOff ? 0 : settings.standbyBrightness;
}
