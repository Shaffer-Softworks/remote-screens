#pragma once

#include <cstddef>

/**
 * Memory for drawing and for taking pages apart. It comes from PSRAM, on a board that has it, while the calling task
 * holds a [PanelLargeMemory]; otherwise it is ordinary memory. ThorVG, cJSON and, because ThorVG replaces it, the
 * global `new` all come here. Release it with `std::free`.
 */
void* panelMemory(size_t bytes);
void* panelMemoryCleared(size_t count, size_t bytes);
void* panelMemoryResized(void* memory, size_t bytes);

/**
 * Sends this task's allocations to PSRAM for as long as it exists. A page needs more small blocks than the internal
 * memory can spare, and Wi-Fi and the drivers have nowhere else to go. Other tasks are not affected.
 */
class PanelLargeMemory {
public:
    PanelLargeMemory();
    ~PanelLargeMemory();
    PanelLargeMemory(const PanelLargeMemory&) = delete;
    PanelLargeMemory& operator=(const PanelLargeMemory&) = delete;

private:
    bool before;
};

#ifndef ESP_PLATFORM
/** The blocks asked for so far under a [PanelLargeMemory], for the tests. */
size_t panelLargeBlocks();
#endif
