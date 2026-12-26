#include "stream.h"

#include <arpa/inet.h>
#include <fcntl.h>
#include <netdb.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <poll.h>
#include <sys/socket.h>
#include <unistd.h>

#include <cerrno>
#include <cstdlib>

namespace {

constexpr size_t READ_BYTES = 64 * 1024;
constexpr int LAST_PORT = 65535;

struct Network {
    uint32_t address;
    int bits;
};

/** This computer, the private networks, and addresses that devices give themselves. */
constexpr Network LOCAL[] = {{0x7F000000, 8}, {0x0A000000, 8}, {0xAC100000, 12}, {0xC0A80000, 16}, {0xA9FE0000, 16}};

bool isLocal(uint32_t address) {
    for (const Network& network : LOCAL) {
        if ((address ^ network.address) >> (32 - network.bits) == 0) return true;
    }
    return false;
}

bool wouldWait(int error) {
    return error == EAGAIN || error == EWOULDBLOCK || error == EINTR;
}

}  // namespace

Stream::~Stream() {
    close();
}

bool Stream::open(const std::string& address, int defaultPort, std::string* problem) {
    close();
    size_t colon = address.rfind(':');
    std::string host = address.substr(0, colon);
    int port = colon == std::string::npos ? defaultPort : std::atoi(address.c_str() + colon + 1);
    if (host.empty() || port <= 0 || port > LAST_PORT) {
        *problem = "not an address: " + address;
        return false;
    }
    addrinfo hints = {};
    hints.ai_family = AF_INET;
    hints.ai_socktype = SOCK_STREAM;
    addrinfo* found = nullptr;
    if (getaddrinfo(host.c_str(), nullptr, &hints, &found) != 0 || found == nullptr) {
        *problem = "no device called " + host;
        return false;
    }
    sockaddr_in there = *reinterpret_cast<sockaddr_in*>(found->ai_addr);
    freeaddrinfo(found);
    there.sin_port = htons(static_cast<uint16_t>(port));
    if (!isLocal(ntohl(there.sin_addr.s_addr))) {
        *problem = host + " is not on the local network";
        return false;
    }
    handle = socket(AF_INET, SOCK_STREAM, 0);
    if (handle < 0) {
        *problem = "no socket";
        return false;
    }
    int on = 1;
    setsockopt(handle, IPPROTO_TCP, TCP_NODELAY, &on, sizeof(on));
    fcntl(handle, F_SETFL, fcntl(handle, F_GETFL) | O_NONBLOCK);
    if (connect(handle, reinterpret_cast<sockaddr*>(&there), sizeof(there)) != 0) {
        if (errno != EINPROGRESS) {
            close();
            *problem = "cannot reach " + address;
            return false;
        }
        isConnecting = true;
    }
    return true;
}

void Stream::close() {
    if (handle >= 0) ::close(handle);
    handle = -1;
    isConnecting = false;
    incoming.clear();
    outgoing.clear();
    sentCount = 0;
}

void Stream::write(const void* bytes, size_t size) {
    outgoing.append(static_cast<const char*>(bytes), size);
}

bool Stream::sendWaiting() {
    while (sentCount < outgoing.size()) {
        ssize_t count = send(handle, outgoing.data() + sentCount, outgoing.size() - sentCount, 0);
        if (count < 0) return wouldWait(errno);
        sentCount += static_cast<size_t>(count);
    }
    outgoing.clear();
    sentCount = 0;
    return true;
}

bool Stream::service() {
    if (handle < 0) return false;
    if (isConnecting) {
        pollfd ready = {handle, POLLOUT, 0};
        if (poll(&ready, 1, 0) <= 0) return true;
        int error = 0;
        socklen_t size = sizeof(error);
        if (getsockopt(handle, SOL_SOCKET, SO_ERROR, &error, &size) != 0 || error != 0) return false;
        isConnecting = false;
    }
    if (!sendWaiting()) return false;
    char bytes[READ_BYTES];
    ssize_t count = recv(handle, bytes, sizeof(bytes), 0);
    if (count < 0) return wouldWait(errno);
    if (count == 0) return false;
    incoming.append(bytes, static_cast<size_t>(count));
    return true;
}
