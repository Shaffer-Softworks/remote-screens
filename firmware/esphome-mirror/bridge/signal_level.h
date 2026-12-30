#pragma once

/**
 * A Wi-Fi signal as a number from 0 to 4, at the same strengths as on a tablet. A signal is never still, so it has to get
 * clearly weaker before the number goes down. Otherwise the panel would be drawn again and again for nothing.
 */
class SignalLevel {
public:
    /** [strength] is in dBm. */
    void take(int strength);

    /** -1 until the first [take]. */
    int level() const { return current; }

private:
    int current = -1;
};
