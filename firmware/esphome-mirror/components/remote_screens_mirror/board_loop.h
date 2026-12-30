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

/** Something that the board itself says on the glass. */
struct Notice {
    enum class Kind {
        NONE,
        /** The three steps of pairing. A board that has a key never shows them. */
        ADDRESS,
        CODE,
        CONFIRM,
        PAIRED,
        HOTSPOT,
        FORGET,
        /** The board was turned on, and the first page is not there yet. */
        START,
        /** A mark on the page, for a short break. */
        RECONNECTING,
        CONNECTING,
        OFFLINE,
        /** These two are drawn by the bridge, when the add-on has no page for it. */
        LOADING,
        CHOOSE_SCREEN,
    };

    bool operator==(const Notice& other) const {
        return kind == other.kind && value == other.value && detail == other.detail && secondsLeft == other.secondsLeft;
    }

    Kind kind = Kind::NONE;

    /** The address, a code or the name of the board's own network. */
    std::string value{};

    /** The password of that network. */
    std::string detail{};

    /** Until the code ends, out of [secondsInAll]. */
    int secondsLeft = 0;
    int secondsInAll = 0;
};

/** Where pictures go, one strip after the other. */
class Glass {
public:
    virtual ~Glass() = default;

    /** A free buffer of `mirror::STRIP_BYTES`, waiting until the glass is done with it. The same one until [show]. */
    virtual uint8_t* freeStrip() = 0;

    /** Sends the buffer that [freeStrip] gave last to the glass. It may still be on its way when this returns. */
    virtual void show(const mirror::StripHead& strip) = 0;

    /** Waits until everything sent is on the glass. */
    virtual void finish() = 0;
};

/**
 * What the board's own code needs from the hardware. The board has one of these, and the test on a computer another,
 * so both run the same [BoardLoop].
 */
class Hardware : public Glass {
public:
    virtual int64_t nowUs() = 0;
    virtual void fillRandom(uint8_t* bytes, size_t size) = 0;
    virtual void light(int percent) = 0;

    /** Takes the next touch that is waiting. */
    virtual bool nextTouch(mirror::Touch* touch) = 0;

    /** The whole frame now on the glass, for the touches that follow. */
    virtual void frameShown(uint32_t frame) = 0;

    /** This board's address on the network, or empty without one. */
    virtual std::string address() = 0;

    /** The board's own network while it is open. Both are empty when it is not. */
    virtual Hotspot hotspot() { return {}; }

    /** Whether the board uses Wi-Fi, and so can tell its [signal]. It stays the same. */
    virtual bool hasSignal() { return false; }

    /** How strong the Wi-Fi signal is, in dBm and so below zero, or 0 when that is not known now. */
    virtual int signal() { return 0; }

    /** Keeps the key over a restart. All zeros is none. False when it could not be written. */
    virtual bool saveKey(const mirror::Key& key) = 0;

    /** Keeps how far the page is turned, in quarters to the right. */
    virtual bool saveTurn(int quarters) = 0;
    virtual void log(const std::string& line) = 0;
};

/**
 * Waits for the bridge, draws what it sends, and says on the glass when it is gone. Without a key it can only be paired.
 * With one, a finger that stays on the glass for ten seconds and then a tap make it forget the key, with or without a bridge.
 */
class BoardLoop {
public:
    /** [key] is the one that was saved, or all zeros, and [turn] the last that was saved. */
    BoardLoop(
        Hardware* hardware,
        const mirror::Key& key,
        int width,
        int height,
        mirror::Shape shape = mirror::Shape::RECTANGLE,
        bool hasTouch = true,
        int turn = 0
    );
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
    void ask(Question next, const Notice& asked);
    Notice codeNotice() const;
    void forget();
    bool answer(const mirror::Touch& touch);
    void keepTime();
    bool takeTurn();
    bool tellSignal();
    bool drawStrip();
    bool endFrame();
    bool send(mirror::Kind kind, const uint8_t* bytes, size_t size);
    void sendTouches();
    void drop(const char* reason);
    void keepClock();
    void keepNotice();
    Notice nextNotice() const;

    Hardware* const hardware;
    mirror::Key key;
    const int width;
    const int height;

    /** How far the notices are turned, in quarters to the right, and what of that is kept over a restart. */
    int turn;
    int savedTurn;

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

    /** What the glass says about the connection. A question is not kept here. */
    Notice notice;

    /** Since when the first page has been on its way. For a while the glass then only says so. */
    int64_t startedAt = 0;
    int shownSeconds = 0;
};
