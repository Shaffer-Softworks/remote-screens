#include "panel_pixels.h"

#include <stddef.h>

#define BYTE_MASK 0xFF
#define RED_5BIT_SHIFT 3
#define GREEN_6BIT_SHIFT 2
#define BLUE_5BIT_SHIFT 3
#define RGB565_RED_SHIFT 11
#define RGB565_GREEN_SHIFT 5
#define CHECKSUM_START 2166136261u
#define CHECKSUM_STEP 16777619u

uint32_t panel_copy_pixels(const uint32_t* pixels, uint16_t* display, int stride, int x, int y, int width, int height) {
    uint32_t checksum = CHECKSUM_START;
    for (int row = 0; row < height; row++) {
        size_t start = (size_t)(y + row) * (size_t)stride + (size_t)x;
        const uint32_t* src = pixels + start;
        uint16_t* dst = display + start;
        for (int col = 0; col < width; col++) {
            uint32_t pixel = src[col];
            uint32_t red = (pixel & BYTE_MASK) >> RED_5BIT_SHIFT;
            uint32_t green = ((pixel >> 8) & BYTE_MASK) >> GREEN_6BIT_SHIFT;
            uint32_t blue = ((pixel >> 16) & BYTE_MASK) >> BLUE_5BIT_SHIFT;
            uint16_t color = (uint16_t)((red << RGB565_RED_SHIFT) | (green << RGB565_GREEN_SHIFT) | blue);
            dst[col] = color;
            checksum = (checksum ^ color) * CHECKSUM_STEP;
        }
    }
    return checksum;
}
