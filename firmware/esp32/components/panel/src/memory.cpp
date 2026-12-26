#include "panel_memory.h"

#include <atomic>
#include <cstdlib>

#ifdef ESP_PLATFORM
#include "esp_heap_caps.h"
#endif

namespace {

thread_local bool isLarge = false;

/**
 * Whether any task has asked yet. Global objects call `new` before the first task starts, and then there is no
 * [isLarge] to read: on the board that is a crash at every start. So this ordinary flag is read first.
 */
std::atomic<bool> isUsed{false};

bool wantsLarge() {
    return isUsed.load(std::memory_order_relaxed) && isLarge;
}

#ifdef ESP_PLATFORM
constexpr int PSRAM_FIRST = MALLOC_CAP_SPIRAM | MALLOC_CAP_8BIT;
#else
std::atomic<size_t> largeBlocks{0};
#endif

}  // namespace

PanelLargeMemory::PanelLargeMemory() : before(isLarge) {
    isUsed = true;
    isLarge = true;
}

PanelLargeMemory::~PanelLargeMemory() {
    isLarge = before;
}

#ifdef ESP_PLATFORM

void* panelMemory(size_t bytes) {
    if (!wantsLarge()) return std::malloc(bytes);
    return heap_caps_malloc_prefer(bytes, 2, PSRAM_FIRST, MALLOC_CAP_DEFAULT);
}

void* panelMemoryCleared(size_t count, size_t bytes) {
    if (!wantsLarge()) return std::calloc(count, bytes);
    return heap_caps_calloc_prefer(count, bytes, 2, PSRAM_FIRST, MALLOC_CAP_DEFAULT);
}

void* panelMemoryResized(void* memory, size_t bytes) {
    if (!wantsLarge()) return std::realloc(memory, bytes);
    return heap_caps_realloc_prefer(memory, bytes, 2, PSRAM_FIRST, MALLOC_CAP_DEFAULT);
}

#else

void* panelMemory(size_t bytes) {
    if (wantsLarge()) largeBlocks++;
    return std::malloc(bytes);
}

void* panelMemoryCleared(size_t count, size_t bytes) {
    if (wantsLarge()) largeBlocks++;
    return std::calloc(count, bytes);
}

void* panelMemoryResized(void* memory, size_t bytes) {
    if (wantsLarge()) largeBlocks++;
    return std::realloc(memory, bytes);
}

size_t panelLargeBlocks() {
    return largeBlocks;
}

#endif
