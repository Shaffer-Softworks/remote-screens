#include "board_link.h"

#include <algorithm>
#include <cstdlib>
#include <cstring>

namespace {

constexpr int RETRY_MS = 1000;

/** The picture is compared in squares of this size. */
constexpr int CELL = 16;
constexpr int STRIP_PIXELS = static_cast<int>(mirror::STRIP_BYTES) / mirror::BYTES_PER_PIXEL;

bool isCellSame(const Picture& before, const Picture& after, int width, int x, int y, int right, int bottom) {
    for (int row = y; row < bottom; row++) {
        auto start = static_cast<std::ptrdiff_t>(row) * width;
        if (!std::equal(after.begin() + start + x, after.begin() + start + right, before.begin() + start + x)) return false;
    }
    return true;
}

}  // namespace

std::vector<mirror::StripHead> changedStrips(const Picture& before, const Picture& after, int width, int height) {
    // Changed squares next to each other make a run, and the same run in the next row makes it taller.
    std::vector<PanelRect> areas;
    size_t aboveStart = 0;
    for (int y = 0; y < height; y += CELL) {
        int bottom = std::min(height, y + CELL);
        size_t rowStart = areas.size();
        std::vector<PanelRect> runs;
        for (int x = 0; x < width; x += CELL) {
            int right = std::min(width, x + CELL);
            if (!before.empty() && isCellSame(before, after, width, x, y, right, bottom)) continue;
            if (!runs.empty() && runs.back().x + runs.back().w == x) {
                runs.back().w = right - runs.back().x;
            } else {
                runs.push_back({x, y, right - x, bottom - y});
            }
        }
        size_t nextStart = rowStart;
        for (const PanelRect& run : runs) {
            auto above = std::find_if(areas.begin() + static_cast<std::ptrdiff_t>(aboveStart), areas.end(), [&](const PanelRect& area) {
                return area.x == run.x && area.w == run.w && area.y + area.h == y;
            });
            if (above != areas.end()) {
                above->h += run.h;
                nextStart = std::min(nextStart, static_cast<size_t>(above - areas.begin()));
            } else {
                areas.push_back(run);
            }
        }
        aboveStart = nextStart;
    }
    std::vector<mirror::StripHead> strips;
    for (const PanelRect& area : areas) {
        int rows = STRIP_PIXELS / area.w;
        for (int y = 0; y < area.h; y += rows) {
            strips.push_back({area.x, area.y + y, area.w, std::min(rows, area.h - y), mirror::Encoding::RAW});
        }
    }
    return strips;
}

BoardLink::BoardLink(const mirror::Key& key, int width, int height)
    : key(key), width(width), height(height), payload(mirror::PAYLOAD_LIMIT), reader(payload.data()) {}

void BoardLink::step(const std::string& address, int64_t nowMs) {
    if (state == State::CLOSED) {
        if (nowMs < retryAt) return;
        retryAt = nowMs + RETRY_MS;
        std::string problem;
        if (!stream.open(address, mirror::DEFAULT_PORT, &problem)) {
            if (problem != lastProblem) log("board: " + problem);
            lastProblem = problem;
            return;
        }
        state = State::WAITING_FOR_HELLO;
        reader.reset();
        shownPicture.clear();
        isSending = false;
        heardAt = nowMs;
        pingAt = nowMs + mirror::PING_EVERY_MS;
    }
    size_t before = stream.incoming.size();
    bool isAlive = stream.service();
    if (stream.incoming.size() > before) heardAt = nowMs;
    std::string came;
    came.swap(stream.incoming);
    const auto* bytes = reinterpret_cast<const uint8_t*>(came.data());
    size_t size = came.size();
    while (size > 0) {
        mirror::MessageReader::Result result = reader.take(&bytes, &size);
        if (result == mirror::MessageReader::Result::NEEDS_MORE) break;
        if (result == mirror::MessageReader::Result::BAD) {
            drop("it sent a bad message", nowMs);
            return;
        }
        if (!handle(nowMs)) return;
    }
    if (!isAlive) {
        // The board closes on a wrong proof without a word.
        drop(state == State::WAITING_FOR_WELCOME ? "it did not accept our key" : "not reachable", nowMs);
        return;
    }
    if (nowMs - heardAt > mirror::SILENCE_LIMIT_MS) {
        drop("silent", nowMs);
        return;
    }
    if (isReady() && nowMs >= pingAt) {
        pingAt = nowMs + mirror::PING_EVERY_MS;
        send(mirror::Kind::PING, nullptr, 0);
    }
}

bool BoardLink::handle(int64_t nowMs) {
    if (state == State::WAITING_FOR_HELLO) {
        if (reader.kind != mirror::Kind::HELLO || !mirror::takeHello(reader.payload, reader.length, &hello)) {
            drop("it is not a mirror board", nowMs);
            return false;
        }
        if (hello.version != mirror::VERSION || hello.width != width || hello.height != height) {
            drop(
                "it speaks version " + std::to_string(hello.version) + " and has " + std::to_string(hello.width) + "x" +
                    std::to_string(hello.height) + " pixels",
                nowMs
            );
            return false;
        }
        arc4random_buf(nonce.data(), nonce.size());
        mirror::Mac proof = mirror::bridgeProof(key, hello, nonce);
        uint8_t said[mirror::NONCE_BYTES + mirror::MAC_BYTES];
        std::memcpy(said, nonce.data(), nonce.size());
        std::memcpy(said + nonce.size(), proof.data(), proof.size());
        send(mirror::Kind::PROOF, said, sizeof(said));
        state = State::WAITING_FOR_WELCOME;
        return true;
    }
    if (state == State::WAITING_FOR_WELCOME) {
        mirror::Mac expected = mirror::boardProof(key, hello, nonce);
        if (reader.kind != mirror::Kind::WELCOME || !mirror::isSame(expected.data(), reader.payload, expected.size())) {
            drop("it does not have our key", nowMs);
            return false;
        }
        state = State::READY;
        lastProblem.clear();
        log("board connected");
        return true;
    }
    if (reader.kind == mirror::Kind::PONG) return true;
    mirror::Touch touch;
    if (reader.kind == mirror::Kind::TOUCH && mirror::takeTouch(reader.payload, reader.length, &touch)) {
        onTouch(touch);
        return true;
    }
    mirror::Shown shown;
    if (reader.kind == mirror::Kind::SHOWN && mirror::takeShown(reader.payload, reader.length, &shown) && isSending &&
        shown.frame == lastFrame) {
        isSending = false;
        onShown(shown, nowMs - sentAt);
        return true;
    }
    drop("it sent something unexpected", nowMs);
    return false;
}

uint32_t BoardLink::show(const Picture& picture, int64_t nowMs) {
    std::vector<mirror::StripHead> strips = changedStrips(shownPicture, picture, width, height);
    if (strips.empty()) return 0;
    std::vector<uint8_t> pixels(mirror::STRIP_BYTES);
    std::vector<uint8_t> message(mirror::PAYLOAD_LIMIT);
    for (mirror::StripHead& strip : strips) {
        uint8_t* out = pixels.data();
        for (int y = strip.y; y < strip.y + strip.height; y++) {
            for (int x = strip.x; x < strip.x + strip.width; x++) {
                uint16_t pixel = picture[static_cast<size_t>(y) * static_cast<size_t>(width) + static_cast<size_t>(x)];
                *out++ = static_cast<uint8_t>(pixel >> 8);
                *out++ = static_cast<uint8_t>(pixel);
            }
        }
        size_t size = strip.pixelBytes();
        size_t packed = mirror::pack(pixels.data(), size, message.data() + mirror::STRIP_HEAD_BYTES, size);
        strip.encoding = packed > 0 ? mirror::Encoding::PACKED : mirror::Encoding::RAW;
        if (packed == 0) std::memcpy(message.data() + mirror::STRIP_HEAD_BYTES, pixels.data(), size);
        mirror::putStripHead(message.data(), strip);
        send(mirror::Kind::STRIP, message.data(), mirror::STRIP_HEAD_BYTES + (packed > 0 ? packed : size));
    }
    // Never 0, which is what the board says before it has a frame.
    lastFrame = lastFrame == UINT32_MAX ? 1 : lastFrame + 1;
    uint8_t number[4];
    mirror::putNumber(number, lastFrame);
    send(mirror::Kind::FRAME_END, number, sizeof(number));
    shownPicture = picture;
    isSending = true;
    sentAt = nowMs;
    return lastFrame;
}

void BoardLink::light(int percent) {
    auto value = static_cast<uint8_t>(std::clamp(percent, 0, 100));
    send(mirror::Kind::LIGHT, &value, 1);
}

void BoardLink::send(mirror::Kind kind, const uint8_t* bytes, size_t size) {
    uint8_t header[mirror::HEADER_BYTES];
    mirror::putHeader(header, kind, size);
    stream.write(header, sizeof(header));
    if (size > 0) stream.write(bytes, size);
}

void BoardLink::drop(const std::string& reason, int64_t nowMs) {
    if (reason != lastProblem) log("board: " + reason);
    lastProblem = reason;
    stream.close();
    state = State::CLOSED;
    isSending = false;
    shownPicture.clear();
    retryAt = nowMs + RETRY_MS;
}
