#pragma once

#include <string>
#include <vector>

#include "board_loop.h"
#include "painter.h"

/** How a notice looks on a glass of any size. The board draws its own, and the bridge those for the add-on. */
struct NoticeLayout {
    std::vector<Part> parts;

    /** The time that is left, and the bar above it. */
    Area clock;

    /** The box of a notice that leaves the rest of the glass alone. */
    Area box;

    /** False when the glass is too small for all of it. */
    bool fits = true;
};

/** Whether [notice] is a box over the page, and not a page of its own. */
bool isBox(const Notice& notice);

/** Places everything. With [isOnPage] a box stays at the top, over the page that is there. */
NoticeLayout layOut(const Notice& notice, int width, int height, bool isOnPage);

/** Draws [notice]. Only a box with [isOnPage] leaves the rest of the glass as it is. */
void drawNotice(Glass* glass, int width, int height, const Notice& notice, bool isOnPage);

/** Draws only the time that is left, so that nothing else flickers. */
void drawClock(Glass* glass, int width, int height, const Notice& notice);
