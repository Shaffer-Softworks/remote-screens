#pragma once

#include <cstddef>
#include <cstdint>

/** Random bytes from the system, fit for keys. The Linux of the add-on has no arc4random. */
void fillRandom(uint8_t* bytes, size_t size);

#if defined(__linux__)
/** For the parts of the first bridge, which use these. */
void arc4random_buf(void* bytes, size_t size);
uint32_t arc4random_uniform(uint32_t limit);
#endif
