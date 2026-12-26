#pragma once

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/**
 * Copies a [width] x [height] area at [x], [y] of [pixels] to the same place in [display], as 16-bit color. Both are
 * [stride] pixels wide. Returns a checksum of what was written, to compare a panel's picture with the host's.
 */
uint32_t panel_copy_pixels(const uint32_t* pixels, uint16_t* display, int stride, int x, int y, int width, int height);

#ifdef __cplusplus
}
#endif
