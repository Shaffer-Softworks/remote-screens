#pragma once

#include <cstdint>

/** The Shaffer Softworks mark, which is as wide as it is high: lines over a darker field, on whatever is below it. */
struct Logo {
    /** What a run of up to [LONGEST] pixels is, in the two high bits. The low ones say how many more follow. */
    static constexpr int CLEAR = 0;
    static constexpr int FIELD = 1;
    static constexpr int LINE = 2;
    static constexpr int LONGEST = 64;

    /** From here on a number is one pixel at an edge, with a shade from 0 to 15 of one thing over another. */
    static constexpr int LINE_ON_CLEAR = 192;
    static constexpr int LINE_ON_FIELD = 208;
    static constexpr int FIELD_ON_CLEAR = 224;

    int size;

    /** Where each row begins in [runs]. */
    const uint16_t* rows;
    const uint8_t* runs;
};

/** Named by their size in pixels. */
extern const Logo LOGO_20;
extern const Logo LOGO_24;
extern const Logo LOGO_28;
extern const Logo LOGO_30;
extern const Logo LOGO_36;
extern const Logo LOGO_40;
extern const Logo LOGO_52;
extern const Logo LOGO_72;
extern const Logo LOGO_96;
extern const Logo LOGO_112;
extern const Logo LOGO_132;
extern const Logo LOGO_160;
extern const Logo LOGO_200;
extern const Logo LOGO_260;
