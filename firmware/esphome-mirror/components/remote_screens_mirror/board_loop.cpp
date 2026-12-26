#include "board_loop.h"

#include <arpa/inet.h>
#include <fcntl.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <sys/select.h>
#include <sys/socket.h>
#include <unistd.h>

#include <cerrno>
#include <cstring>

#include "notice.h"

namespace {

constexpr int US_PER_MS = 1000;
constexpr int SEND_LIMIT_SECONDS = 2;

/** Longer than a restart of the bridge, so a short drop shows nothing. */
constexpr int NOTICE_AFTER_MS = 4000;
constexpr int FULL_LIGHT = 100;

constexpr char WAITING[] = "CONNECTING";
constexpr char NO_NETWORK[] = "OFFLINE";

}  // namespace

BoardLoop::BoardLoop(Hardware* hardware, const mirror::Key& key, int width, int height, mirror::Shape shape, bool hasTouch)
    : hardware(hardware), key(key), width(width), height(height) {
    hello.width = width;
    hello.height = height;
    hello.shape = shape;
    hello.hasTouch = hasTouch;
}

BoardLoop::~BoardLoop() {
    if (bridge >= 0) close(bridge);
    if (listener >= 0) close(listener);
}

bool BoardLoop::listenOn(int port, bool isOwnComputerOnly) {
    listener = socket(AF_INET, SOCK_STREAM, 0);
    if (listener < 0) return false;
    int on = 1;
    setsockopt(listener, SOL_SOCKET, SO_REUSEADDR, &on, sizeof(on));
    sockaddr_in here = {};
    here.sin_family = AF_INET;
    here.sin_port = htons(static_cast<uint16_t>(port));
    here.sin_addr.s_addr = htonl(isOwnComputerOnly ? INADDR_LOOPBACK : INADDR_ANY);
    if (bind(listener, reinterpret_cast<sockaddr*>(&here), sizeof(here)) == 0 && listen(listener, 1) == 0) return true;
    close(listener);
    listener = -1;
    return false;
}

int BoardLoop::port() const {
    sockaddr_in here = {};
    socklen_t size = sizeof(here);
    if (getsockname(listener, reinterpret_cast<sockaddr*>(&here), &size) != 0) return 0;
    return ntohs(here.sin_port);
}

bool BoardLoop::step(int waitMs) {
    // One bridge at a time: while there is one, others wait in the queue of the listening socket.
    int watched = bridge >= 0 ? bridge : listener;
    fd_set readable;
    FD_ZERO(&readable);
    FD_SET(watched, &readable);
    timeval wait = {0, waitMs * US_PER_MS};
    int ready = select(watched + 1, &readable, nullptr, nullptr, &wait);
    if (ready > 0 && bridge < 0) {
        accept();
    } else if (ready > 0) {
        read();
    }
    sendTouches();
    int64_t now = hardware->nowUs();
    if (bridge >= 0 && !isTrusted && now - connectedAt > int64_t{mirror::HANDSHAKE_LIMIT_MS} * US_PER_MS) {
        drop("no proof in time");
    } else if (bridge >= 0 && now - heardAt > int64_t{mirror::SILENCE_LIMIT_MS} * US_PER_MS) {
        drop("silent");
    }
    keepNotice();
    return ready > 0;
}

void BoardLoop::accept() {
    bridge = ::accept(listener, nullptr, nullptr);
    if (bridge < 0) return;
    int on = 1;
    setsockopt(bridge, IPPROTO_TCP, TCP_NODELAY, &on, sizeof(on));
    timeval limit = {SEND_LIMIT_SECONDS, 0};
    setsockopt(bridge, SOL_SOCKET, SO_SNDTIMEO, &limit, sizeof(limit));
    connectedAt = hardware->nowUs();
    heardAt = connectedAt;
    isTrusted = false;
    frameStartedAt = 0;
    reader.reset();
    hardware->fillRandom(hello.nonce.data(), hello.nonce.size());
    uint8_t said[mirror::Hello::BYTES];
    mirror::putHello(said, hello);
    if (!send(mirror::Kind::HELLO, said, sizeof(said))) drop("could not say hello");
}

void BoardLoop::read() {
    ssize_t count = recv(bridge, incoming, sizeof(incoming), MSG_DONTWAIT);
    if (count < 0 && (errno == EAGAIN || errno == EWOULDBLOCK || errno == EINTR)) return;
    if (count <= 0) {
        drop(reader.isInside() ? "cut off inside a message" : "closed");
        return;
    }
    heardAt = hardware->nowUs();
    const uint8_t* bytes = incoming;
    size_t size = static_cast<size_t>(count);
    while (bridge >= 0) {
        mirror::MessageReader::Result result = reader.take(&bytes, &size);
        if (result == mirror::MessageReader::Result::NEEDS_MORE) return;
        if (result == mirror::MessageReader::Result::BAD || !handle()) {
            drop(isTrusted ? "bad message" : "not our bridge");
        }
    }
}

bool BoardLoop::handle() {
    if (!isTrusted) return reader.kind == mirror::Kind::PROOF && prove();
    switch (reader.kind) {
        case mirror::Kind::STRIP: return drawStrip();
        case mirror::Kind::FRAME_END: return endFrame();
        case mirror::Kind::PING: return send(mirror::Kind::PONG, nullptr, 0);
        case mirror::Kind::LIGHT:
            if (reader.payload[0] > FULL_LIGHT) return false;
            hardware->light(reader.payload[0]);
            return true;
        default: return false;
    }
}

bool BoardLoop::prove() {
    mirror::Nonce theirs;
    std::memcpy(theirs.data(), reader.payload, theirs.size());
    mirror::Mac expected = mirror::bridgeProof(key, hello, theirs);
    if (!mirror::isSame(expected.data(), reader.payload + theirs.size(), expected.size())) return false;
    mirror::Mac ours = mirror::boardProof(key, hello, theirs);
    if (!send(mirror::Kind::WELCOME, ours.data(), ours.size())) return false;
    isTrusted = true;
    hardware->log("bridge connected");
    // Touches from before were for nobody.
    mirror::Touch old;
    while (hardware->nextTouch(&old)) {
    }
    hardware->frameShown(0);
    return true;
}

bool BoardLoop::drawStrip() {
    mirror::StripHead strip;
    if (!mirror::takeStripHead(reader.payload, reader.length, &strip) || !strip.fits(width, height)) return false;
    int64_t started = hardware->nowUs();
    if (frameStartedAt == 0) {
        frameStartedAt = started;
        frame = {};
    }
    const uint8_t* data = reader.payload + mirror::STRIP_HEAD_BYTES;
    size_t size = reader.length - mirror::STRIP_HEAD_BYTES;
    size_t expected = strip.pixelBytes();
    uint8_t* out = hardware->freeStrip();
    int64_t free = hardware->nowUs();
    size_t count = 0;
    if (strip.encoding == mirror::Encoding::LZ4) {
        count = mirror::unpack(data, size, out, expected);
    } else if (size == expected) {
        std::memcpy(out, data, size);
        count = size;
    }
    if (count != expected) return false;
    int64_t unpacked = hardware->nowUs();
    hardware->show(strip);
    hasPicture = true;
    notice.clear();
    frame.waitingForGlass += static_cast<uint32_t>(free - started);
    frame.unpacking += static_cast<uint32_t>(unpacked - free);
    frame.bytes += static_cast<uint32_t>(reader.length + mirror::HEADER_BYTES);
    return true;
}

bool BoardLoop::endFrame() {
    int64_t started = hardware->nowUs();
    if (frameStartedAt == 0) frame = {};
    hardware->finish();
    int64_t ended = hardware->nowUs();
    frame.frame = mirror::takeNumber(reader.payload);
    frame.waitingForGlass += static_cast<uint32_t>(ended - started);
    frame.total = frameStartedAt == 0 ? 0 : static_cast<uint32_t>(ended - frameStartedAt);
    frameStartedAt = 0;
    hardware->frameShown(frame.frame);
    uint8_t said[mirror::Shown::BYTES];
    mirror::putShown(said, frame);
    return send(mirror::Kind::SHOWN, said, sizeof(said));
}

bool BoardLoop::send(mirror::Kind kind, const uint8_t* bytes, size_t size) {
    // Only short messages leave the board, so each goes out in one piece.
    uint8_t message[mirror::HEADER_BYTES + mirror::MAC_BYTES];
    if (size > mirror::MAC_BYTES) return false;
    mirror::putHeader(message, kind, size);
    if (size > 0) std::memcpy(message + mirror::HEADER_BYTES, bytes, size);
    size_t total = mirror::HEADER_BYTES + size;
    return ::send(bridge, message, total, 0) == static_cast<ssize_t>(total);
}

void BoardLoop::sendTouches() {
    mirror::Touch touch;
    while (hardware->nextTouch(&touch)) {
        if (bridge < 0 || !isTrusted) {
            // In standby the glass is dark, and then nobody could read the notice.
            if (!notice.empty() && touch.isDown) hardware->light(FULL_LIGHT);
            continue;
        }
        uint8_t said[mirror::Touch::BYTES];
        mirror::putTouch(said, touch);
        if (!send(mirror::Kind::TOUCH, said, sizeof(said))) drop("could not send a touch");
    }
}

void BoardLoop::drop(const char* reason) {
    if (bridge < 0) return;
    hardware->log(std::string("bridge dropped: ") + reason);
    close(bridge);
    bridge = -1;
    if (isTrusted) lostAt = hardware->nowUs();
    isTrusted = false;
    hardware->finish();
}

void BoardLoop::keepNotice() {
    // A stranger that tries the door does not hide the notice.
    if (isTrusted) return;
    if (hasPicture && hardware->nowUs() - lostAt < int64_t{NOTICE_AFTER_MS} * US_PER_MS) return;
    std::string address = hardware->address();
    std::string words = address.empty() ? NO_NETWORK : WAITING;
    if (words == notice && address == noticeAddress) return;
    if (!hasPicture && notice.empty()) {
        clearGlass(hardware, width, height);
        hardware->light(FULL_LIGHT);
    }
    drawNotice(hardware, width, words, address);
    notice = words;
    noticeAddress = address;
}
