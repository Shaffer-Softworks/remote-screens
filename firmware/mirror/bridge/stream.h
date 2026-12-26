#pragma once

#include <cstddef>
#include <cstdint>
#include <string>

/** A TCP connection to a device on the local network. It never waits: [service] does what can be done at once. */
class Stream {
public:
    Stream() = default;
    ~Stream();
    Stream(const Stream&) = delete;
    Stream& operator=(const Stream&) = delete;

    /** Starts to connect to "host" or "host:port". Refuses addresses outside private networks. */
    bool open(const std::string& address, int defaultPort, std::string* problem);
    void close();
    bool isOpen() const { return handle >= 0; }
    bool isConnected() const { return handle >= 0 && !isConnecting; }

    /** Finishes connecting, sends what waits and reads what came. False once the connection is gone. */
    bool service();

    /** Queues bytes to send. */
    void write(const void* bytes, size_t size);

    int descriptor() const { return handle; }
    bool wantsToWrite() const { return isConnecting || sentCount < outgoing.size(); }

    /** What came in and was not taken yet. */
    std::string incoming;

private:
    bool sendWaiting();
    int handle = -1;
    bool isConnecting = false;
    std::string outgoing;
    size_t sentCount = 0;
};
