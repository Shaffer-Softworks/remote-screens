#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>
#include <string>

#include "mirror_protocol.h"
#include "secure.h"

/** The Wi-Fi network a board opens itself, so that somebody can tell it which one to join. */
struct Hotspot {
    std::string name;
    std::string password;
};

/**
 * What the board's own code needs from the hardware. The board has one of these, and the test on a computer another,
 * so both run the same [BoardLoop].
 */
class Hardware {
public:
    virtual ~Hardware() = default;

    virtual int64_t nowUs() = 0;
    virtual void fillRandom(uint8_t* bytes, size_t size) = 0;

    /** A free buffer of `mirror::STRIP_BYTES`, waiting until the glass is done with it. The same one until [show]. */
    virtual uint8_t* freeStrip() = 0;

    /** Sends the buffer that [freeStrip] gave last to the glass. It may still be on its way when this returns. */
    virtual void show(const mirror::StripHead& strip) = 0;

    /** Waits until everything sent is on the glass. */
    virtual void finish() = 0;
    virtual void light(int percent) = 0;

    /** Takes the next touch that is waiting. */
    virtual bool nextTouch(mirror::Touch* touch) = 0;

    /** The whole frame now on the glass, for the touches that follow. */
    virtual void frameShown(uint32_t frame) = 0;

    /** This board's address on the network, or empty without one. */
    virtual std::string address() = 0;

    /** The board's own network while it is open. Both are empty when it is not. */
    virtual Hotspot hotspot() { return {}; }

    /** Keeps the key over a restart. All zeros is none. False when it could not be written. */
    virtual bool saveKey(const mirror::Key& key) = 0;
    virtual void log(const std::string& line) = 0;
};

/**
 * Waits for the bridge, draws what it sends, and says on the glass when it is gone. Without a key it can only be paired.
 * With one, a finger that stays on the glass for ten seconds and then a tap make it forget the key, with or without a bridge.
 */
class BoardLoop {
public:
    /** [key] is the one that was saved, or all zeros. */
    BoardLoop(Hardware* hardware, const mirror::Key& key, int width, int height, mirror::Shape shape = mirror::Shape::RECTANGLE, bool hasTouch = true);
    ~BoardLoop();
    BoardLoop(const BoardLoop&) = delete;
    BoardLoop& operator=(const BoardLoop&) = delete;

    /** Opens the port the bridge connects to; 0 takes any free one. A test keeps it to its own computer. */
    bool listenOn(int port, bool isOwnComputerOnly = false);
    int port() const;

    /** Does what there is to do, or waits up to [waitMs] for it. True when something came in. */
    bool step(int waitMs);
    bool isConnected() const { return isTrusted; }
    bool isPaired() const { return mirror::isKey(key); }

    /** The code on the glass, or empty. Only the tests may look at it like this. */
    std::string shownCode() const { return question == Question::CODE ? exchange->code : ""; }

private:
    /** What the glass asks for, apart from the page and the notice that the bridge is gone. */
    enum class Question { NONE, CODE, CONFIRM, FORGET };

    void accept();
    void read();
    bool handle();
    bool prove();
    bool handlePairing();
    bool startPairing();
    bool reveal();
    bool confirm();
    void finishPairing();
    void ask(Question next, const std::string& words, const std::string& detail);
    void forget();
    bool answer(const mirror::Touch& touch);
    void keepTime();
    bool drawStrip();
    bool endFrame();
    bool send(mirror::Kind kind, const uint8_t* bytes, size_t size);
    void sendTouches();
    void drop(const char* reason);
    void keepNotice();

    Hardware* const hardware;
    mirror::Key key;
    const int width;
    const int height;

    int listener = -1;
    int bridge = -1;
    bool isTrusted = false;
    int64_t connectedAt = 0;
    int64_t heardAt = 0;
    mirror::Hello hello;

    uint8_t payload[mirror::PAYLOAD_LIMIT + mirror::SEAL_BYTES];
    uint8_t incoming[1460];
    mirror::MessageReader reader{payload};

    mirror::Cipher incomingCipher;
    mirror::Cipher outgoingCipher;

    /** There while the board is being paired. */
    std::unique_ptr<mirror::KeyExchange> exchange;
    mirror::Key salt{};
    int failedPairings = 0;
    int64_t nextPairingAt = 0;

    Question question = Question::NONE;
    int64_t askedAt = 0;

    /** When the finger that is on the glass came down, or 0. */
    int64_t pressedAt = 0;

    mirror::Shown frame;
    int64_t frameStartedAt = 0;

    int64_t lostAt = 0;
    bool hasPicture = false;
    std::string notice;
    std::string noticeDetail;
};
