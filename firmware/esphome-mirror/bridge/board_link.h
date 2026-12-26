#pragma once

#include <cstdint>
#include <functional>
#include <string>
#include <vector>

#include "mirror_protocol.h"
#include "page.h"
#include "stream.h"

/** The parts of a [width] by [height] picture that differ, each small enough for one strip. */
std::vector<mirror::StripHead> changedStrips(const Picture& before, const Picture& after, int width, int height);

/** The connection to the board. It sends one frame at a time, and connects again by itself. */
class BoardLink {
public:
    std::function<void(const mirror::Touch&)> onTouch;

    /** Called with what the board says of its screen, before it gets a picture. */
    std::function<void(const mirror::Hello&)> onScreen;

    /** Called when a frame is on the glass, with the milliseconds since it was sent. */
    std::function<void(const mirror::Shown&, int64_t milliseconds)> onShown;
    std::function<void(const std::string&)> log;

    explicit BoardLink(const mirror::Key& key);

    void step(const std::string& address, int64_t nowMs);

    bool isReady() const { return state == State::READY; }

    /** Whether the board can take another frame now. */
    bool isFree() const { return isReady() && !isSending; }

    /** Whether the board has no frame of this connection yet. */
    bool needsPicture() const { return shownPicture.empty(); }

    /** Sends what changed. Returns the frame's number, or 0 when nothing did. */
    uint32_t show(const Picture& picture, int64_t nowMs);
    void light(int percent);
    Stream stream;

private:
    enum class State { CLOSED, WAITING_FOR_HELLO, WAITING_FOR_WELCOME, READY };

    bool handle(int64_t nowMs);
    void send(mirror::Kind kind, const uint8_t* bytes, size_t size);
    void drop(const std::string& reason, int64_t nowMs);

    const mirror::Key key;
    State state = State::CLOSED;
    mirror::Hello hello;
    mirror::Nonce nonce{};
    std::vector<uint8_t> payload;
    mirror::MessageReader reader;
    Picture shownPicture;
    uint32_t lastFrame = 0;
    bool isSending = false;
    int64_t sentAt = 0;
    int64_t heardAt = 0;
    int64_t pingAt = 0;
    int64_t retryAt = 0;
    std::string lastProblem;
};
