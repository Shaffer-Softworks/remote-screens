#include "random.h"

#include <sys/random.h>
#include <unistd.h>

#include <algorithm>
#include <cstdlib>

namespace {

/** The most that the system gives in one go. */
constexpr size_t PART_LIMIT = 256;

}  // namespace

void fillRandom(uint8_t* bytes, size_t size) {
    while (size > 0) {
        size_t part = std::min(size, PART_LIMIT);
        // A bridge that cannot get random bytes must not go on with others.
        if (getentropy(bytes, part) != 0) std::abort();
        bytes += part;
        size -= part;
    }
}

#if defined(__linux__)
void arc4random_buf(void* bytes, size_t size) {
    fillRandom(static_cast<uint8_t*>(bytes), size);
}

uint32_t arc4random_uniform(uint32_t limit) {
    if (limit < 2) return 0;
    // The numbers below this would make the low results more likely.
    uint32_t skipped = -limit % limit;
    uint32_t value = 0;
    do {
        fillRandom(reinterpret_cast<uint8_t*>(&value), sizeof(value));
    } while (value < skipped);
    return value % limit;
}
#endif
