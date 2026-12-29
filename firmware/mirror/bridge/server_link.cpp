#include "server_link.h"

#include <array>
#include <cstdlib>

namespace {

constexpr int DEFAULT_PORT = 80;
constexpr int RETRY_MS = 2000;
constexpr int OPEN_LIMIT_MS = 10 * 1000;
constexpr int PING_EVERY_MS = 15 * 1000;
constexpr int SILENCE_LIMIT_MS = 40 * 1000;

/**
 * All pages of a screen come in one message. This runs beside the server and not on a board, so there is room for a screen
 * with many pages.
 */
constexpr size_t MESSAGE_LIMIT = 4 * 1024 * 1024;
constexpr size_t REPLY_LIMIT = 8 * 1024;
constexpr size_t CONTROL_LIMIT = 125;

constexpr int CONTINUATION = 0;
constexpr int TEXT = 1;
constexpr int CLOSE = 8;
constexpr int PING = 9;
constexpr int PONG = 10;
constexpr int LAST_FRAME = 0x80;
constexpr int MASKED = 0x80;
constexpr int SHORT_LENGTH = 126;
constexpr int LONG_LENGTH = 127;

std::string randomKey() {
    static constexpr char DIGITS[] = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    // 16 bytes in base64: 21 free digits, one with only its top two bits, and the padding.
    std::string key;
    for (int index = 0; index < 21; index++) key += DIGITS[arc4random_uniform(64)];
    key += "AQgw"[arc4random_uniform(4)];
    return key + "==";
}

}  // namespace

ServerLink::ServerLink(std::string address) : address(std::move(address)) {}

void ServerLink::step(int64_t nowMs) {
    if (!stream.isOpen()) {
        if (nowMs < retryAt) return;
        retryAt = nowMs + RETRY_MS;
        std::string problem;
        if (!stream.open(address, DEFAULT_PORT, &problem)) {
            onGone(false);
            return;
        }
        isUpgraded = false;
        message.clear();
        openedAt = nowMs;
        heardAt = nowMs;
        pingAt = nowMs + PING_EVERY_MS;
        std::string request = "GET /player HTTP/1.1\r\nHost: " + address +
            "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: " + randomKey() +
            "\r\n\r\n";
        stream.write(request.data(), request.size());
    }
    size_t before = stream.incoming.size();
    bool isAlive = stream.service();
    if (stream.incoming.size() > before) heardAt = nowMs;
    if (!isUpgraded) {
        size_t end = stream.incoming.find("\r\n\r\n");
        bool isRefused = end != std::string::npos && stream.incoming.compare(0, 12, "HTTP/1.1 101") != 0;
        if (isRefused || stream.incoming.size() > REPLY_LIMIT || nowMs - openedAt > OPEN_LIMIT_MS) isAlive = false;
        if (isAlive && end != std::string::npos) {
            stream.incoming.erase(0, end + 4);
            isUpgraded = true;
            onOpen();
        }
    }
    if (isUpgraded && !readFrames(nowMs)) return;
    if (!isAlive || nowMs - heardAt > SILENCE_LIMIT_MS) {
        drop(false, nowMs);
        return;
    }
    if (isUpgraded && nowMs >= pingAt) {
        pingAt = nowMs + PING_EVERY_MS;
        frame(PING, {});
    }
}

/** Handles each whole frame that came in. False when that ended the connection. */
bool ServerLink::readFrames(int64_t nowMs) {
    std::string& in = stream.incoming;
    size_t start = 0;
    auto byte = [&](size_t index) { return static_cast<uint64_t>(static_cast<uint8_t>(in[start + index])); };
    while (in.size() - start >= 2) {
        int code = static_cast<int>(byte(0)) & 0x0F;
        bool isLast = (byte(0) & LAST_FRAME) != 0;
        uint64_t length = byte(1) & 0x7F;
        size_t extra = length == SHORT_LENGTH ? 2 : length == LONG_LENGTH ? 8 : 0;
        if ((byte(1) & MASKED) != 0) {
            // A server never masks.
            drop(false, nowMs);
            return false;
        }
        if (in.size() - start < 2 + extra) break;
        if (extra > 0) length = 0;
        for (size_t index = 0; index < extra; index++) length = length << 8 | byte(2 + index);
        bool isControl = code >= CLOSE;
        if (length > (isControl ? CONTROL_LIMIT : MESSAGE_LIMIT - message.size())) {
            if (!isControl) {
                onProblem("a message is over the limit of " + std::to_string(MESSAGE_LIMIT / 1024) + " KB, give this panel a smaller screen");
            }
            drop(false, nowMs);
            return false;
        }
        if (in.size() - start < 2 + extra + length) break;
        std::string payload = in.substr(start + 2 + extra, static_cast<size_t>(length));
        start += 2 + extra + static_cast<size_t>(length);
        if (code == CLOSE) {
            drop(true, nowMs);
            return false;
        }
        if (code == PING) frame(PONG, payload);
        if (code != TEXT && code != CONTINUATION) continue;
        message += payload;
        if (!isLast) continue;
        std::string whole;
        whole.swap(message);
        onText(whole);
    }
    in.erase(0, start);
    return true;
}

bool ServerLink::send(const std::string& text) {
    if (!isUpgraded || !stream.isConnected()) return false;
    frame(TEXT, text);
    return true;
}

void ServerLink::frame(int code, const std::string& payload) {
    std::string out;
    out += static_cast<char>(LAST_FRAME | code);
    if (payload.size() < SHORT_LENGTH) {
        out += static_cast<char>(MASKED | static_cast<int>(payload.size()));
    } else {
        out += static_cast<char>(MASKED | LONG_LENGTH);
        for (int shift = 56; shift >= 0; shift -= 8) out += static_cast<char>(static_cast<uint64_t>(payload.size()) >> shift);
    }
    std::array<uint8_t, 4> mask;
    arc4random_buf(mask.data(), mask.size());
    for (uint8_t part : mask) out += static_cast<char>(part);
    for (size_t index = 0; index < payload.size(); index++) {
        out += static_cast<char>(static_cast<uint8_t>(payload[index]) ^ mask[index % mask.size()]);
    }
    stream.write(out.data(), out.size());
}

void ServerLink::drop(bool wasClosed, int64_t nowMs) {
    stream.close();
    isUpgraded = false;
    retryAt = nowMs + RETRY_MS;
    onGone(wasClosed);
}
