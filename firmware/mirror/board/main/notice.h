#pragma once

#include <string>

#include "board_loop.h"

/** Says [words], and smaller [detail], in a box at the top of the glass. Letters, digits, dots and spaces only. */
void drawNotice(Hardware* hardware, int width, const std::string& words, const std::string& detail);

/** Makes the whole glass black. */
void clearGlass(Hardware* hardware, int width, int height);
