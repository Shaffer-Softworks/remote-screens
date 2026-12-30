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

    /** The mark, which leaves the rest of the glass alone. */
    Area box;

    /** False when the glass is too small for all of it. */
    bool fits = true;
};

/** Whether [notice] is a mark on the page that is there, and not a page of its own. */
bool isMark(const Notice& notice);

/** Places everything on something of this size, upright. */
NoticeLayout layOut(const Notice& notice, int width, int height);

/** Draws [notice], turned to the right by [quarters]. Only a mark leaves the rest of the glass as it is. */
void drawNotice(Glass* glass, int width, int height, const Notice& notice, int quarters = 0);

/** Draws only the time that is left, so that nothing else flickers. */
void drawClock(Glass* glass, int width, int height, const Notice& notice, int quarters = 0);
