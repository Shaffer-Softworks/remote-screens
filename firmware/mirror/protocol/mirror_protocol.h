#pragma once

#include <array>
#include <cstddef>
#include <cstdint>
#include <string>

/**
 * What the bridge and a mirror board say to each other. Both are built from this file.
 *
 * The board listens and the bridge connects, so the bridge's own address may change. Every message is a kind, a zero
 * byte, a 16-bit length and that many bytes. Numbers are little-endian, pixels are RGB565 with the high byte first.
 *
 *     board   HELLO      magic, version, size, nonce
 *     bridge  PROOF      nonce, HMAC of both nonces and the HELLO
 *     board   WELCOME    HMAC the other way round
 *     bridge  STRIP...   then FRAME_END; the next frame waits for the SHOWN of this one
 *     board   TOUCH      with the frame that was on the glass
 *
 * The key keeps strangers out. It does not hide the picture: the messages themselves are not encrypted.
 */
namespace mirror {

constexpr uint8_t VERSION = 1;
constexpr int DEFAULT_PORT = 18300;

constexpr size_t HEADER_BYTES = 4;
constexpr size_t STRIP_HEAD_BYTES = 9;

/** The most pixel data one strip unpacks to. The board has two buffers of this size. */
constexpr size_t STRIP_BYTES = 8192;
constexpr size_t PAYLOAD_LIMIT = STRIP_HEAD_BYTES + STRIP_BYTES;
constexpr int BYTES_PER_PIXEL = 2;
constexpr int SIDE_LIMIT = 1024;

constexpr size_t KEY_BYTES = 32;
constexpr size_t NONCE_BYTES = 16;
constexpr size_t MAC_BYTES = 32;

/** The bridge pings this often. Either side drops a connection that has been silent for [SILENCE_LIMIT_MS]. */
constexpr int PING_EVERY_MS = 2000;
constexpr int SILENCE_LIMIT_MS = 6000;

/** A stranger that connects and says nothing keeps the board busy no longer than this. */
constexpr int HANDSHAKE_LIMIT_MS = 3000;

using Key = std::array<uint8_t, KEY_BYTES>;
using Nonce = std::array<uint8_t, NONCE_BYTES>;
using Mac = std::array<uint8_t, MAC_BYTES>;

enum class Kind : uint8_t {
    HELLO = 1,
    PROOF = 2,
    WELCOME = 3,
    STRIP = 16,
    FRAME_END = 17,
    LIGHT = 18,
    PING = 19,
    TOUCH = 32,
    SHOWN = 33,
    PONG = 34,
};

enum class Encoding : uint8_t { RAW = 0, PACKED = 1 };

struct Hello {
    static constexpr size_t BYTES = 4 + 1 + 2 + 2 + NONCE_BYTES;
    uint8_t version = VERSION;
    int width = 0;
    int height = 0;
    Nonce nonce{};
};

struct StripHead {
    int x = 0;
    int y = 0;
    int width = 0;
    int height = 0;
    Encoding encoding = Encoding::RAW;

    size_t pixelBytes() const;

    /** Whether it lies on a [screenWidth] by [screenHeight] glass and fits a strip buffer. */
    bool fits(int screenWidth, int screenHeight) const;
};

struct Touch {
    static constexpr size_t BYTES = 1 + 2 + 2 + 4;
    bool isDown = false;
    int x = 0;
    int y = 0;

    /** The last whole frame on the glass at the time, or 0 for none. */
    uint32_t frame = 0;
};

/** What a frame cost the board. Times are in microseconds. */
struct Shown {
    static constexpr size_t BYTES = 5 * 4;
    uint32_t frame = 0;

    /** From its first byte until the last pixel was on the glass. */
    uint32_t total = 0;
    uint32_t unpacking = 0;
    uint32_t waitingForGlass = 0;
    uint32_t bytes = 0;
};

void putHeader(uint8_t* out, Kind kind, size_t length);
void putHello(uint8_t* out, const Hello& hello);
bool takeHello(const uint8_t* bytes, size_t size, Hello* hello);
void putStripHead(uint8_t* out, const StripHead& strip);
bool takeStripHead(const uint8_t* bytes, size_t size, StripHead* strip);
void putTouch(uint8_t* out, const Touch& touch);
bool takeTouch(const uint8_t* bytes, size_t size, Touch* touch);
void putShown(uint8_t* out, const Shown& shown);
bool takeShown(const uint8_t* bytes, size_t size, Shown* shown);
void putNumber(uint8_t* out, uint32_t value);
uint32_t takeNumber(const uint8_t* bytes);

/** Puts messages together from bytes as they come in, into a buffer of [PAYLOAD_LIMIT] bytes that it is given. */
class MessageReader {
public:
    enum class Result { NEEDS_MORE, READY, BAD };

    explicit MessageReader(uint8_t* buffer) : payload(buffer) {}

    /** Takes what it can use from [bytes]. After READY, [kind], [payload] and [length] hold until the next call. */
    Result take(const uint8_t** bytes, size_t* size);
    void reset();

    Kind kind = Kind::PING;
    uint8_t* const payload;
    size_t length = 0;

    /** Whether part of a message has come in. */
    bool isInside() const { return !isReady && (headerCount > 0 || payloadCount > 0); }

private:
    uint8_t header[HEADER_BYTES] = {};
    size_t headerCount = 0;
    size_t payloadCount = 0;
    bool isReady = false;
};

/** Packs [size] bytes in the LZ4 block layout. Returns 0 when that takes [capacity] bytes or more. */
size_t pack(const uint8_t* bytes, size_t size, uint8_t* out, size_t capacity);

/** Undoes [pack] with no memory but [out]. Returns the size, or 0 when the data is damaged or does not fit. */
size_t unpack(const uint8_t* bytes, size_t size, uint8_t* out, size_t capacity);

Mac hmac(const Key& key, const uint8_t* bytes, size_t size);

/** Proves that the bridge has the key, for this HELLO only. */
Mac bridgeProof(const Key& key, const Hello& hello, const Nonce& bridgeNonce);

/** Proves that the board has it too. */
Mac boardProof(const Key& key, const Hello& hello, const Nonce& bridgeNonce);

/** Compares in the same time whatever the difference is. */
bool isSame(const uint8_t* left, const uint8_t* right, size_t size);

/** Reads 64 hexadecimal digits. An all-zero key is refused, as it is what an empty setting would give. */
bool readKey(const std::string& text, Key* key);

}  // namespace mirror
