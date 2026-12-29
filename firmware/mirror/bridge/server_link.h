#pragma once

#include <cstdint>
#include <functional>
#include <string>

#include "stream.h"

/** The WebSocket connection to the add-on. It connects again by itself. */
class ServerLink {
public:
    /** Called with each text message. */
    std::function<void(const std::string&)> onText;

    /** Called when the connection is ready for the hello. */
    std::function<void()> onOpen;

    /** Called when it is gone. True when the server closed it properly, which is how it refuses a panel. */
    std::function<void(bool wasClosed)> onGone;

    /** Called with why this side is about to end the connection, for the log. */
    std::function<void(const std::string&)> onProblem;

    explicit ServerLink(std::string address);

    void step(int64_t nowMs);

    /** False when there is no connection, and then [text] is lost. */
    bool send(const std::string& text);
    Stream stream;

private:
    void frame(int code, const std::string& payload);
    bool readFrames(int64_t nowMs);
    void drop(bool wasClosed, int64_t nowMs);

    const std::string address;
    bool isUpgraded = false;
    std::string message;
    int64_t openedAt = 0;
    int64_t heardAt = 0;
    int64_t pingAt = 0;
    int64_t retryAt = 0;
};
