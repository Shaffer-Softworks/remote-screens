#pragma once

/*
 * Stands in for ThorVG's own tvgAllocator.h, which says it is meant to be customized. The build includes this file
 * before every ThorVG source, and the guard below then leaves the upstream one out, so the checkout is not patched.
 */
#define _TVG_ALLOCATOR_H_

#include <cstddef>
#include <cstdlib>

#include "panel_memory.h"

namespace tvg {

template <typename T = void>
static inline T* malloc(size_t size) {
    return static_cast<T*>(panelMemory(size));
}

template <typename T = void>
static inline T* calloc(size_t count, size_t size) {
    return static_cast<T*>(panelMemoryCleared(count, size));
}

template <typename T = void>
static inline T* realloc(T* memory, size_t size) {
    return static_cast<T*>(panelMemoryResized(memory, size));
}

template <typename T = void>
static inline void free(T* memory) {
    std::free(memory);
}

}  // namespace tvg
