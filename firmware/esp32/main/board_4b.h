#pragma once

/** The display in pixels. A frame never reaches past it. */
#define BOARD_WIDTH 720
#define BOARD_HEIGHT 720

#ifdef __cplusplus
extern "C" {
#endif

void board_bringup(void);

/** Backlight in percent of full; 0 turns it off. */
void board_backlight(int percent);

#ifdef __cplusplus
}
#endif
