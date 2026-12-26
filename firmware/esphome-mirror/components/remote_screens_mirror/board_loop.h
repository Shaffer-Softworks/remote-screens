#pragma once

#include <cstddef>
#include <cstdint>
#include <string>

#include "mirror_protocol.h"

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
    virtual void log(const std::string& line) = 0;
};

/** Waits for the bridge, draws what it sends, and says on the glass when it is gone. */
class BoardLoop {
public:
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

private:
    void accept();
    void read();
    bool handle();
    bool prove();
    bool drawStrip();
    bool endFrame();
    bool send(mirror::Kind kind, const uint8_t* bytes, size_t size);
    void sendTouches();
    void drop(const char* reason);
    void keepNotice();

    Hardware* const hardware;
    const mirror::Key key;
    const int width;
    const int height;

    int listener = -1;
    int bridge = -1;
    bool isTrusted = false;
    int64_t connectedAt = 0;
    int64_t heardAt = 0;
    mirror::Hello hello;

    uint8_t payload[mirror::PAYLOAD_LIMIT];
    uint8_t incoming[1460];
    mirror::MessageReader reader{payload};

    mirror::Shown frame;
    int64_t frameStartedAt = 0;

    int64_t lostAt = 0;
    bool hasPicture = false;
    std::string notice;
    std::string noticeAddress;
};
