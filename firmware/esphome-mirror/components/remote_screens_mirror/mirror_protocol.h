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
 *     board   HELLO      magic, version, size, nonce, what kind of screen it is, and whether it has a key
 *
 * With a key on both sides:
 *
 *     bridge  PROOF      nonce, HMAC of both nonces and the HELLO
 *     board   WELCOME    HMAC the other way round
 *     bridge  STRIP...   then FRAME_END; the next frame waits for the SHOWN of this one
 *     board   TOUCH      with the frame that was on the glass; where a finger moves to only if the HELLO said so
 *     bridge  TURN       how far the page is turned, for the board's own notices; only if the HELLO said that it can
 *     bridge  ASK_SIGNAL now and then, only if the HELLO said that the board knows; the board answers with a SIGNAL
 *
 * From WELCOME on every message is sealed, see [mirror::Cipher]: its length counts [SEAL_BYTES] more, and one that was
 * changed, left out or repeated ends the connection. A board without a key can only be paired, see [mirror::KeyExchange]:
 *
 *     bridge  PAIR       with the same turn behind it, if the HELLO said that it can
 *     board   COMMIT     hash of its public key and a salt, or WAIT with the seconds until it takes a next attempt
 *     bridge  OFFER      its public key
 *     board   REVEAL     its public key and the salt; now the glass shows the code
 *     bridge  CONFIRM    once somebody typed the same code in the editor
 *     board   PAIRED     once somebody tapped the glass; both hang up, and connect again with the key
 */
namespace mirror {

/** Versions 1 and 2 had a key that was built in, and did not seal the messages. The bridge only recognizes them. */
constexpr uint8_t VERSION = 3;
constexpr int DEFAULT_PORT = 18300;

constexpr size_t HEADER_BYTES = 4;
constexpr size_t STRIP_HEAD_BYTES = 9;

/** The most pixel data one strip unpacks to. The board has two buffers of this size. */
constexpr size_t STRIP_BYTES = 8192;
constexpr size_t PAYLOAD_LIMIT = STRIP_HEAD_BYTES + STRIP_BYTES;
constexpr int BYTES_PER_PIXEL = 2;

/** The shortest and longest side of a screen that a page can be drawn for. */
constexpr int SHORTEST_SIDE = 120;
constexpr int SIDE_LIMIT = 1024;

constexpr size_t KEY_BYTES = 32;
constexpr size_t NONCE_BYTES = 16;
constexpr size_t MAC_BYTES = 32;
constexpr size_t SEAL_BYTES = 16;

/** The bridge pings this often. Either side drops a connection that has been silent for [SILENCE_LIMIT_MS]. */
constexpr int PING_EVERY_MS = 2000;
constexpr int SILENCE_LIMIT_MS = 6000;

/** A stranger that connects and says nothing keeps the board busy no longer than this. */
constexpr int HANDSHAKE_LIMIT_MS = 3000;

/** How long the glass shows a code. */
constexpr int PAIRING_LIMIT_MS = 120 * 1000;

/** A turn is a number of quarters to the right, less than this. */
constexpr int QUARTERS = 4;

using Key = std::array<uint8_t, KEY_BYTES>;
using Nonce = std::array<uint8_t, NONCE_BYTES>;
using Mac = std::array<uint8_t, MAC_BYTES>;

enum class Kind : uint8_t {
    HELLO = 1,
    PROOF = 2,
    WELCOME = 3,
    PAIR = 4,
    COMMIT = 5,
    OFFER = 6,
    REVEAL = 7,
    CONFIRM = 8,
    PAIRED = 9,
    WAIT = 10,
    STRIP = 16,
    FRAME_END = 17,
    LIGHT = 18,
    PING = 19,
    TURN = 20,
    ASK_SIGNAL = 21,
    TOUCH = 32,
    SHOWN = 33,
    PONG = 34,
    SIGNAL = 35,
};

enum class Encoding : uint8_t { RAW = 0, LZ4 = 1 };

enum class Colors : uint8_t { RGB565 = 1 };
enum class Shape : uint8_t { RECTANGLE = 0, ROUND = 1 };

struct Hello {
    /** The part that every version starts with. */
    static constexpr size_t FIRST_BYTES = 4 + 1 + 2 + 2 + NONCE_BYTES;
    static constexpr size_t SECOND_BYTES = FIRST_BYTES + 3;
    static constexpr size_t BYTES = SECOND_BYTES + 1;

    /** With [abilities] behind it, which the first boards of this version left out. */
    static constexpr size_t FULL_BYTES = BYTES + 1;

    /** Bits of [abilities]. A bridge leaves alone what it does not know. */
    static constexpr uint8_t TELLS_MOVES = 1;
    static constexpr uint8_t TURNS_NOTICES = 2;
    static constexpr uint8_t TELLS_SIGNAL = 4;
    uint8_t version = VERSION;
    int width = 0;
    int height = 0;
    Nonce nonce{};
    Colors colors = Colors::RGB565;
    Shape shape = Shape::RECTANGLE;
    bool hasTouch = true;
    bool isPaired = false;
    bool hasAbilities = false;
    uint8_t abilities = 0;

    size_t size() const { return hasAbilities ? FULL_BYTES : BYTES; }

    /** Whether it says where a finger moves to, and where it let go. */
    bool tellsMoves() const { return hasAbilities && hasTouch && (abilities & TELLS_MOVES) != 0; }

    /** Whether it can turn what it draws itself, and wants to hear how far. */
    bool turnsNotices() const { return hasAbilities && (abilities & TURNS_NOTICES) != 0; }

    /** Whether it is on Wi-Fi, and answers when it is asked how strong the signal is. */
    bool tellsSignal() const { return hasAbilities && (abilities & TELLS_SIGNAL) != 0; }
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

    /** A finger that was down already is now here. */
    bool isMove = false;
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

/** What a SIGNAL holds: the strength in dBm without its minus sign, or 0 when the board does not know it now. */
constexpr size_t SIGNAL_BYTES = 1;

void putHeader(uint8_t* out, Kind kind, size_t length);
/** Writes [Hello::BYTES] bytes. */
/** Writes [Hello::size] bytes. */
void putHello(uint8_t* out, const Hello& hello);

/** Refuses a size or a screen that this code does not know. Of another version it takes only the version. */
bool takeHello(const uint8_t* bytes, size_t size, Hello* hello);
void putStripHead(uint8_t* out, const StripHead& strip);
bool takeStripHead(const uint8_t* bytes, size_t size, StripHead* strip);
void putTouch(uint8_t* out, const Touch& touch);
bool takeTouch(const uint8_t* bytes, size_t size, Touch* touch);
void putShown(uint8_t* out, const Shown& shown);
bool takeShown(const uint8_t* bytes, size_t size, Shown* shown);
void putNumber(uint8_t* out, uint32_t value);
uint32_t takeNumber(const uint8_t* bytes);

/** Puts messages together from bytes as they come in, into a buffer of [PAYLOAD_LIMIT] + [SEAL_BYTES] that it is given. */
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

    /** Whether the messages that follow are sealed. [length] then leaves out the seal, which is behind the payload. */
    bool isSealed = false;
    const uint8_t* head() const { return header; }

    /** Whether part of a message has come in. */
    bool isInside() const { return !isReady && (headerCount > 0 || payloadCount > 0); }

private:
    uint8_t header[HEADER_BYTES] = {};
    size_t headerCount = 0;
    size_t payloadCount = 0;
    size_t wireLength = 0;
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
