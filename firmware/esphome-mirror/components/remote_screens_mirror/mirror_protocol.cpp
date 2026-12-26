#include "mirror_protocol.h"

#include <algorithm>
#include <cstring>
#include <vector>

namespace mirror {

namespace {

constexpr uint8_t MAGIC[4] = {'R', 'S', 'M', 'B'};

constexpr int SHORTEST_MATCH = 4;
constexpr int LENGTH_IN_TOKEN = 15;
constexpr int LENGTH_MORE = 255;
constexpr size_t FARTHEST_MATCH = 0xFFFF;

/** The LZ4 block layout ends with at least five bytes as they are, and starts no match in the last twelve. */
constexpr size_t LAST_LITERALS = 5;
constexpr size_t MATCH_MARGIN = 12;
constexpr int HASH_BITS = 12;
constexpr uint32_t HASH_FACTOR = 2654435761u;

constexpr size_t BLOCK_BYTES = 64;
constexpr size_t FIRST = Hello::FIRST_BYTES;

void putShort(uint8_t* out, int value) {
    out[0] = static_cast<uint8_t>(value);
    out[1] = static_cast<uint8_t>(value >> 8);
}

int takeShort(const uint8_t* bytes) {
    return bytes[0] | bytes[1] << 8;
}

/** Whether a message of this [kind] may have this length. Anything else ends the connection. */
bool isLengthRight(Kind kind, size_t length) {
    switch (kind) {
        case Kind::HELLO: return length == Hello::FIRST_BYTES || length == Hello::BYTES;
        case Kind::PROOF: return length == NONCE_BYTES + MAC_BYTES;
        case Kind::WELCOME: return length == MAC_BYTES;
        case Kind::STRIP: return length > STRIP_HEAD_BYTES && length <= PAYLOAD_LIMIT;
        case Kind::FRAME_END: return length == 4;
        case Kind::LIGHT: return length == 1;
        case Kind::PING: return length == 0;
        case Kind::TOUCH: return length == Touch::BYTES;
        case Kind::SHOWN: return length == Shown::BYTES;
        case Kind::PONG: return length == 0;
    }
    return false;
}

/** SHA-256, FIPS 180-4. */
class Sha256 {
public:
    void add(const uint8_t* bytes, size_t size) {
        total += size;
        while (size > 0) {
            size_t part = std::min(size, BLOCK_BYTES - used);
            std::memcpy(block + used, bytes, part);
            used += part;
            bytes += part;
            size -= part;
            if (used == BLOCK_BYTES) mix();
        }
    }

    Mac finish() {
        uint64_t bits = static_cast<uint64_t>(total) * 8;
        block[used++] = 0x80;
        if (used > BLOCK_BYTES - 8) {
            std::memset(block + used, 0, BLOCK_BYTES - used);
            mix();
        }
        std::memset(block + used, 0, BLOCK_BYTES - 8 - used);
        for (int index = 0; index < 8; index++) block[BLOCK_BYTES - 1 - index] = static_cast<uint8_t>(bits >> (8 * index));
        mix();
        Mac digest;
        for (size_t index = 0; index < MAC_BYTES; index++) {
            digest[index] = static_cast<uint8_t>(state[index / 4] >> (24 - 8 * (index % 4)));
        }
        return digest;
    }

private:
    static uint32_t turn(uint32_t value, int bits) { return value >> bits | value << (32 - bits); }

    void mix() {
        static constexpr uint32_t ROUND[64] = {
            0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
            0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
            0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
            0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
            0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
            0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
            0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
            0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
        };
        uint32_t words[64];
        for (int index = 0; index < 16; index++) {
            const uint8_t* at = block + index * 4;
            words[index] = static_cast<uint32_t>(at[0]) << 24 | static_cast<uint32_t>(at[1]) << 16 |
                static_cast<uint32_t>(at[2]) << 8 | at[3];
        }
        for (int index = 16; index < 64; index++) {
            uint32_t early = words[index - 15];
            uint32_t late = words[index - 2];
            words[index] = words[index - 16] + (turn(early, 7) ^ turn(early, 18) ^ early >> 3) + words[index - 7] +
                (turn(late, 17) ^ turn(late, 19) ^ late >> 10);
        }
        uint32_t v[8];
        std::memcpy(v, state, sizeof(v));
        for (int index = 0; index < 64; index++) {
            uint32_t first = v[7] + (turn(v[4], 6) ^ turn(v[4], 11) ^ turn(v[4], 25)) + ((v[4] & v[5]) ^ (~v[4] & v[6])) +
                ROUND[index] + words[index];
            uint32_t second = (turn(v[0], 2) ^ turn(v[0], 13) ^ turn(v[0], 22)) +
                ((v[0] & v[1]) ^ (v[0] & v[2]) ^ (v[1] & v[2]));
            std::memmove(v + 1, v, 7 * sizeof(uint32_t));
            v[4] += first;
            v[0] = first + second;
        }
        for (int index = 0; index < 8; index++) state[index] += v[index];
        used = 0;
    }

    uint32_t state[8] = {
        0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19,
    };
    uint8_t block[BLOCK_BYTES] = {};
    size_t used = 0;
    size_t total = 0;
};

Mac proof(char role, const Key& key, const Hello& hello, const Nonce& bridgeNonce) {
    uint8_t said[1 + Hello::BYTES + NONCE_BYTES];
    said[0] = static_cast<uint8_t>(role);
    putHello(said + 1, hello);
    std::memcpy(said + 1 + hello.bytes(), bridgeNonce.data(), NONCE_BYTES);
    return hmac(key, said, 1 + hello.bytes() + NONCE_BYTES);
}

/** Writes packed data and notices when it runs out of room. */
struct PackWriter {
    uint8_t* out;
    size_t capacity;
    size_t count = 0;
    bool isFull = false;

    void byte(int value) {
        if (count >= capacity) {
            isFull = true;
            return;
        }
        out[count++] = static_cast<uint8_t>(value);
    }

    void more(size_t length) {
        while (length >= LENGTH_MORE) {
            byte(LENGTH_MORE);
            length -= LENGTH_MORE;
        }
        byte(static_cast<int>(length));
    }

    /** [literals] bytes as they are, then a match of [match] bytes from [distance] back, or none at the end. */
    void sequence(const uint8_t* literal, size_t literals, size_t distance, size_t match) {
        size_t extra = match == 0 ? 0 : match - SHORTEST_MATCH;
        byte(static_cast<int>(std::min<size_t>(literals, LENGTH_IN_TOKEN) << 4 | std::min<size_t>(extra, LENGTH_IN_TOKEN)));
        if (literals >= LENGTH_IN_TOKEN) more(literals - LENGTH_IN_TOKEN);
        for (size_t index = 0; index < literals; index++) byte(literal[index]);
        if (match == 0) return;
        byte(static_cast<int>(distance & 0xFF));
        byte(static_cast<int>(distance >> 8));
        if (extra >= LENGTH_IN_TOKEN) more(extra - LENGTH_IN_TOKEN);
    }
};

/** Adds the length bytes that follow a full token. False when the data ends in them. */
bool readMore(const uint8_t* bytes, size_t size, size_t* at, size_t* length) {
    int part = LENGTH_MORE;
    while (part == LENGTH_MORE) {
        if (*at >= size) return false;
        part = bytes[(*at)++];
        *length += static_cast<size_t>(part);
    }
    return true;
}

}  // namespace

size_t StripHead::pixelBytes() const {
    return static_cast<size_t>(width) * static_cast<size_t>(height) * BYTES_PER_PIXEL;
}

bool StripHead::fits(int screenWidth, int screenHeight) const {
    return width > 0 && height > 0 && x + width <= screenWidth && y + height <= screenHeight && pixelBytes() <= STRIP_BYTES;
}

void putNumber(uint8_t* out, uint32_t value) {
    for (int index = 0; index < 4; index++) out[index] = static_cast<uint8_t>(value >> (8 * index));
}

uint32_t takeNumber(const uint8_t* bytes) {
    uint32_t value = 0;
    for (int index = 0; index < 4; index++) value |= static_cast<uint32_t>(bytes[index]) << (8 * index);
    return value;
}

void putHeader(uint8_t* out, Kind kind, size_t length) {
    out[0] = static_cast<uint8_t>(kind);
    out[1] = 0;
    putShort(out + 2, static_cast<int>(length));
}

void putHello(uint8_t* out, const Hello& hello) {
    std::memcpy(out, MAGIC, sizeof(MAGIC));
    out[4] = hello.version;
    putShort(out + 5, hello.width);
    putShort(out + 7, hello.height);
    std::memcpy(out + 9, hello.nonce.data(), NONCE_BYTES);
    if (hello.version == OLDEST_VERSION) return;
    out[FIRST] = static_cast<uint8_t>(hello.colors);
    out[FIRST + 1] = static_cast<uint8_t>(hello.shape);
    out[FIRST + 2] = hello.hasTouch ? 1 : 0;
}

bool takeHello(const uint8_t* bytes, size_t size, Hello* hello) {
    if (size < Hello::FIRST_BYTES || std::memcmp(bytes, MAGIC, sizeof(MAGIC)) != 0) return false;
    hello->version = bytes[4];
    if (hello->version < OLDEST_VERSION || hello->version > VERSION || size != hello->bytes()) return false;
    hello->width = takeShort(bytes + 5);
    hello->height = takeShort(bytes + 7);
    std::memcpy(hello->nonce.data(), bytes + 9, NONCE_BYTES);
    auto isSideRight = [](int side) { return side >= SHORTEST_SIDE && side <= SIDE_LIMIT; };
    if (!isSideRight(hello->width) || !isSideRight(hello->height)) return false;
    hello->colors = Colors::RGB565;
    hello->shape = Shape::RECTANGLE;
    hello->hasTouch = true;
    if (hello->version == OLDEST_VERSION) return true;
    const uint8_t* screen = bytes + FIRST;
    if (screen[0] != static_cast<uint8_t>(Colors::RGB565) || screen[1] > static_cast<uint8_t>(Shape::ROUND) || screen[2] > 1) return false;
    hello->shape = static_cast<Shape>(screen[1]);
    hello->hasTouch = screen[2] == 1;
    return true;
}

void putStripHead(uint8_t* out, const StripHead& strip) {
    putShort(out, strip.x);
    putShort(out + 2, strip.y);
    putShort(out + 4, strip.width);
    putShort(out + 6, strip.height);
    out[8] = static_cast<uint8_t>(strip.encoding);
}

bool takeStripHead(const uint8_t* bytes, size_t size, StripHead* strip) {
    if (size <= STRIP_HEAD_BYTES || bytes[8] > static_cast<uint8_t>(Encoding::LZ4)) return false;
    strip->x = takeShort(bytes);
    strip->y = takeShort(bytes + 2);
    strip->width = takeShort(bytes + 4);
    strip->height = takeShort(bytes + 6);
    strip->encoding = static_cast<Encoding>(bytes[8]);
    return true;
}

void putTouch(uint8_t* out, const Touch& touch) {
    out[0] = touch.isDown ? 1 : 0;
    putShort(out + 1, touch.x);
    putShort(out + 3, touch.y);
    putNumber(out + 5, touch.frame);
}

bool takeTouch(const uint8_t* bytes, size_t size, Touch* touch) {
    if (size != Touch::BYTES || bytes[0] > 1) return false;
    touch->isDown = bytes[0] == 1;
    touch->x = takeShort(bytes + 1);
    touch->y = takeShort(bytes + 3);
    touch->frame = takeNumber(bytes + 5);
    return true;
}

void putShown(uint8_t* out, const Shown& shown) {
    putNumber(out, shown.frame);
    putNumber(out + 4, shown.total);
    putNumber(out + 8, shown.unpacking);
    putNumber(out + 12, shown.waitingForGlass);
    putNumber(out + 16, shown.bytes);
}

bool takeShown(const uint8_t* bytes, size_t size, Shown* shown) {
    if (size != Shown::BYTES) return false;
    shown->frame = takeNumber(bytes);
    shown->total = takeNumber(bytes + 4);
    shown->unpacking = takeNumber(bytes + 8);
    shown->waitingForGlass = takeNumber(bytes + 12);
    shown->bytes = takeNumber(bytes + 16);
    return true;
}

void MessageReader::reset() {
    headerCount = 0;
    payloadCount = 0;
    length = 0;
    isReady = false;
}

MessageReader::Result MessageReader::take(const uint8_t** bytes, size_t* size) {
    if (isReady) reset();
    while (headerCount < HEADER_BYTES) {
        if (*size == 0) return Result::NEEDS_MORE;
        header[headerCount++] = **bytes;
        (*bytes)++;
        (*size)--;
        if (headerCount < HEADER_BYTES) continue;
        // Checked before any of the payload is taken in, so an oversized message never reaches the buffer.
        kind = static_cast<Kind>(header[0]);
        length = static_cast<size_t>(takeShort(header + 2));
        if (header[1] != 0 || !isLengthRight(kind, length)) return Result::BAD;
    }
    size_t part = std::min(*size, length - payloadCount);
    if (part > 0) std::memcpy(payload + payloadCount, *bytes, part);
    payloadCount += part;
    *bytes += part;
    *size -= part;
    if (payloadCount < length) return Result::NEEDS_MORE;
    isReady = true;
    return Result::READY;
}

size_t pack(const uint8_t* bytes, size_t size, uint8_t* out, size_t capacity) {
    PackWriter writer{out, capacity > 0 ? capacity - 1 : 0};
    std::vector<int> seen(size_t{1} << HASH_BITS, -1);
    size_t at = 0;
    size_t literal = 0;
    while (at + MATCH_MARGIN < size && !writer.isFull) {
        uint32_t next;
        std::memcpy(&next, bytes + at, sizeof(next));
        int& slot = seen[next * HASH_FACTOR >> (32 - HASH_BITS)];
        int earlier = slot;
        slot = static_cast<int>(at);
        bool matches = earlier >= 0 && at - static_cast<size_t>(earlier) <= FARTHEST_MATCH &&
            std::memcmp(bytes + earlier, bytes + at, SHORTEST_MATCH) == 0;
        if (!matches) {
            at++;
            continue;
        }
        size_t match = SHORTEST_MATCH;
        while (at + match < size - LAST_LITERALS && bytes[static_cast<size_t>(earlier) + match] == bytes[at + match]) match++;
        writer.sequence(bytes + literal, at - literal, at - static_cast<size_t>(earlier), match);
        at += match;
        literal = at;
    }
    writer.sequence(bytes + literal, size - literal, 0, 0);
    return writer.isFull ? 0 : writer.count;
}

size_t unpack(const uint8_t* bytes, size_t size, uint8_t* out, size_t capacity) {
    size_t at = 0;
    size_t count = 0;
    while (at < size) {
        int token = bytes[at++];
        size_t literals = static_cast<size_t>(token >> 4);
        if (literals == LENGTH_IN_TOKEN && !readMore(bytes, size, &at, &literals)) return 0;
        if (literals > size - at || literals > capacity - count) return 0;
        if (literals > 0) std::memcpy(out + count, bytes + at, literals);
        at += literals;
        count += literals;
        if (at == size) return count;
        if (size - at < 2) return 0;
        size_t distance = static_cast<size_t>(takeShort(bytes + at));
        at += 2;
        size_t match = static_cast<size_t>(token & LENGTH_IN_TOKEN);
        if (match == LENGTH_IN_TOKEN && !readMore(bytes, size, &at, &match)) return 0;
        match += SHORTEST_MATCH;
        if (distance == 0 || distance > count || match > capacity - count) return 0;
        // Byte by byte: a match may run into what it is writing.
        for (size_t index = 0; index < match; index++, count++) out[count] = out[count - distance];
    }
    // It has to end with bytes as they are.
    return 0;
}

Mac hmac(const Key& key, const uint8_t* bytes, size_t size) {
    static_assert(KEY_BYTES <= BLOCK_BYTES, "a longer key would have to be hashed first");
    uint8_t inner[BLOCK_BYTES];
    uint8_t outer[BLOCK_BYTES];
    for (size_t index = 0; index < BLOCK_BYTES; index++) {
        uint8_t part = index < KEY_BYTES ? key[index] : 0;
        inner[index] = part ^ 0x36;
        outer[index] = part ^ 0x5c;
    }
    Sha256 first;
    first.add(inner, sizeof(inner));
    first.add(bytes, size);
    Mac digest = first.finish();
    Sha256 second;
    second.add(outer, sizeof(outer));
    second.add(digest.data(), digest.size());
    return second.finish();
}

Mac bridgeProof(const Key& key, const Hello& hello, const Nonce& bridgeNonce) {
    return proof('B', key, hello, bridgeNonce);
}

Mac boardProof(const Key& key, const Hello& hello, const Nonce& bridgeNonce) {
    return proof('P', key, hello, bridgeNonce);
}

bool isSame(const uint8_t* left, const uint8_t* right, size_t size) {
    uint8_t difference = 0;
    for (size_t index = 0; index < size; index++) difference |= left[index] ^ right[index];
    return difference == 0;
}

bool readKey(const std::string& text, Key* key) {
    if (text.size() != 2 * KEY_BYTES) return false;
    uint8_t any = 0;
    for (size_t index = 0; index < text.size(); index++) {
        char letter = text[index];
        int digit = -1;
        if (letter >= '0' && letter <= '9') digit = letter - '0';
        if (letter >= 'a' && letter <= 'f') digit = letter - 'a' + 10;
        if (letter >= 'A' && letter <= 'F') digit = letter - 'A' + 10;
        if (digit < 0) return false;
        uint8_t& part = (*key)[index / 2];
        part = static_cast<uint8_t>(index % 2 == 0 ? digit << 4 : part | digit);
        any |= static_cast<uint8_t>(digit);
    }
    return any != 0;
}

}  // namespace mirror
