#include "signal_level.h"

namespace {

/** The weakest signal for 1, 2, 3 and 4, in dBm. Android's `calculateSignalLevel` comes to the same with five levels. */
constexpr int WEAKEST[] = {-88, -77, -66, -55};

/** This much weaker than that, and the level goes down. */
constexpr int MARGIN = 4;

int levelOf(int strength) {
    int level = 0;
    for (int weakest : WEAKEST) level += strength >= weakest ? 1 : 0;
    return level;
}

}  // namespace

void SignalLevel::take(int strength) {
    int next = levelOf(strength);
    if (next < current) {
        // As far down as it would be with the margin, and no further.
        int eased = levelOf(strength + MARGIN);
        next = eased < current ? eased : current;
    }
    current = next;
}
