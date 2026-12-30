#include "board_link.h"

#include <algorithm>
#include <cstring>

#include "random.h"

namespace {

constexpr int RETRY_MS = 1000;

/** A board that we cannot use now is asked again less often, as it can only talk to one bridge at a time. */
constexpr int REFUSED_RETRY_MS = 5000;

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
        // Some displays take only an even number of rows.
        int rows = STRIP_PIXELS / area.w & ~1;
        for (int y = 0; y < area.h; y += rows) {
            strips.push_back({area.x, area.y + y, area.w, std::min(rows, area.h - y), mirror::Encoding::RAW});
        }
    }
    return strips;
}

BoardLink::BoardLink(const mirror::Key& key)
    : key(key), payload(mirror::PAYLOAD_LIMIT + mirror::SEAL_BYTES), reader(payload.data()) {}

BoardLink::~BoardLink() {
    mirror::wipe(key.data(), key.size());
}

void BoardLink::setStatus(BoardStatus next) {
    if (hasSaidStatus && next == lastStatus) return;
    hasSaidStatus = true;
    lastStatus = next;
    onStatus(next);
}

void BoardLink::pair() {
    wantsPairing = true;
    retryAt = 0;
}

void BoardLink::step(const std::string& address, int64_t nowMs) {
    if (state == State::CLOSED) {
        if (nowMs < retryAt) return;
        retryAt = nowMs + RETRY_MS;
        std::string problem;
        if (!stream.open(address, mirror::DEFAULT_PORT, &problem)) {
            if (problem != lastProblem) log("board: " + problem);
            lastProblem = problem;
            setStatus(BoardStatus::OFFLINE);
            return;
        }
        state = State::WAITING_FOR_HELLO;
        reader.reset();
        reader.isSealed = false;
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
        if (state == State::WAITING_FOR_WELCOME) {
            refuse(BoardStatus::PAIRED_ELSEWHERE, "it did not accept our key", nowMs);
        } else if (isPairing()) {
            refuse(BoardStatus::PAIRING_FAILED, "it ended the pairing", nowMs);
        } else {
            drop("not reachable", nowMs);
        }
        return;
    }
    if (nowMs - heardAt > mirror::SILENCE_LIMIT_MS) {
        if (isPairing()) {
            refuse(BoardStatus::PAIRING_FAILED, "silent", nowMs);
        } else {
            drop("silent", nowMs);
        }
        return;
    }
    if ((isReady() || isPairing()) && nowMs >= pingAt) {
        pingAt = nowMs + mirror::PING_EVERY_MS;
        send(mirror::Kind::PING, nullptr, 0);
    }
    if (isReady() && hello.tellsSignal() && nowMs >= signalAt) {
        signalAt = nowMs + SIGNAL_EVERY_MS;
        send(mirror::Kind::ASK_SIGNAL, nullptr, 0);
    }
}

bool BoardLink::meet(int64_t nowMs) {
    if (reader.kind != mirror::Kind::HELLO || !mirror::takeHello(reader.payload, reader.length, &hello)) {
        refuse(BoardStatus::NOT_A_PANEL, "it is not a panel, or one with a screen we cannot draw for", nowMs);
        return false;
    }
    if (hello.version != mirror::VERSION) {
        bool isOld = hello.version < mirror::VERSION;
        refuse(
            isOld ? BoardStatus::NEEDS_UPDATE : BoardStatus::TOO_NEW,
            "its firmware speaks version " + std::to_string(hello.version) + " and this add-on version " + std::to_string(mirror::VERSION) +
                (isOld ? ", so the panel needs an update" : ", so the add-on needs an update"),
            nowMs
        );
        return false;
    }
    if (!hello.isPaired) return startPairing(nowMs);
    if (!mirror::isKey(key)) {
        refuse(BoardStatus::PAIRED_ELSEWHERE, "it is paired already", nowMs);
        return false;
    }
    wantsPairing = false;
    fillRandom(nonce.data(), nonce.size());
    mirror::Mac proof = mirror::bridgeProof(key, hello, nonce);
    uint8_t said[mirror::NONCE_BYTES + mirror::MAC_BYTES];
    std::memcpy(said, nonce.data(), nonce.size());
    std::memcpy(said + nonce.size(), proof.data(), proof.size());
    send(mirror::Kind::PROOF, said, sizeof(said));
    state = State::WAITING_FOR_WELCOME;
    return true;
}

bool BoardLink::welcome(int64_t nowMs) {
    mirror::Mac expected = mirror::boardProof(key, hello, nonce);
    if (reader.kind != mirror::Kind::WELCOME || !mirror::isSame(expected.data(), reader.payload, expected.size())) {
        refuse(BoardStatus::PAIRED_ELSEWHERE, "it does not have our key", nowMs);
        return false;
    }
    mirror::SessionKeys keys = mirror::sessionKeys(key, hello, nonce);
    bool isSealed = outgoingCipher.begin(keys.toBoard) && incomingCipher.begin(keys.toBridge);
    mirror::wipe(&keys, sizeof(keys));
    if (!isSealed) {
        drop("the messages cannot be sealed", nowMs);
        return false;
    }
    reader.isSealed = true;
    state = State::READY;
    lastProblem.clear();
    setStatus(BoardStatus::CONNECTED);
    log(
        "board connected: " + std::to_string(hello.width) + "x" + std::to_string(hello.height) +
        (hello.shape == mirror::Shape::ROUND ? ", round" : "") + (hello.hasTouch ? "" : ", no touch") + ", version " +
        std::to_string(hello.version)
    );
    turn(turnedBy);
    signalAt = nowMs;
    onScreen(hello);
    return true;
}

bool BoardLink::startPairing(int64_t nowMs) {
    if (!hello.hasTouch) {
        refuse(BoardStatus::NO_TOUCH, "it has no touch, which pairing needs", nowMs);
        return false;
    }
    if (!wantsPairing) {
        // What the last attempt came to says more than that it is not paired.
        bool wasTried = lastStatus == BoardStatus::WRONG_CODE || lastStatus == BoardStatus::PAIRING_FAILED ||
            lastStatus == BoardStatus::HAS_TO_WAIT;
        refuse(wasTried ? lastStatus : BoardStatus::UNPAIRED, "it is not paired", nowMs);
        return false;
    }
    wantsPairing = false;
    exchange = std::make_unique<mirror::KeyExchange>();
    if (!exchange->begin(fillRandom)) {
        refuse(BoardStatus::PAIRING_FAILED, "no key could be made", nowMs);
        return false;
    }
    send(mirror::Kind::PAIR, &turnedBy, hello.turnsNotices() ? sizeof(turnedBy) : 0);
    state = State::WAITING_FOR_COMMIT;
    return true;
}

bool BoardLink::takeCommit(int64_t nowMs) {
    if (reader.kind == mirror::Kind::WAIT) {
        secondsToWait = static_cast<int>(std::min<uint32_t>(mirror::takeNumber(reader.payload), 3600));
        refuse(BoardStatus::HAS_TO_WAIT, "it takes a next attempt in " + std::to_string(secondsToWait) + " s", nowMs);
        return false;
    }
    if (reader.kind != mirror::Kind::COMMIT) {
        refuse(BoardStatus::PAIRING_FAILED, "it sent something unexpected", nowMs);
        return false;
    }
    // Only now does it get our half, as its own is settled.
    std::memcpy(commitment.data(), reader.payload, commitment.size());
    send(mirror::Kind::OFFER, exchange->ours().data(), exchange->ours().size());
    state = State::WAITING_FOR_REVEAL;
    return true;
}

bool BoardLink::takeReveal(int64_t nowMs) {
    mirror::PublicKey theirs;
    mirror::Key salt;
    bool isReveal = reader.kind == mirror::Kind::REVEAL;
    if (isReveal) {
        std::memcpy(theirs.data(), reader.payload, theirs.size());
        std::memcpy(salt.data(), reader.payload + theirs.size(), salt.size());
        mirror::Mac promised = mirror::KeyExchange::commitment(theirs, salt);
        isReveal = mirror::isSame(promised.data(), commitment.data(), promised.size()) &&
            exchange->finish(hello, theirs, exchange->ours(), salt, false, fillRandom);
    }
    if (!isReveal) {
        refuse(BoardStatus::PAIRING_FAILED, "its key is not the one it promised", nowMs);
        return false;
    }
    state = State::WAITING_FOR_CODE;
    setStatus(BoardStatus::WAITING_FOR_CODE);
    return true;
}

void BoardLink::typeCode(const std::string& code, int64_t nowMs) {
    if (state != State::WAITING_FOR_CODE) return;
    const std::string& right = exchange->code;
    bool isRight = code.size() == right.size() &&
        mirror::isSame(reinterpret_cast<const uint8_t*>(code.data()), reinterpret_cast<const uint8_t*>(right.data()), right.size());
    if (!isRight) {
        refuse(BoardStatus::WRONG_CODE, "the code was wrong", nowMs);
        return;
    }
    key = exchange->key;
    onKey(key);
    send(mirror::Kind::CONFIRM, exchange->bridgeConfirm.data(), exchange->bridgeConfirm.size());
    state = State::WAITING_FOR_TAP;
    setStatus(BoardStatus::WAITING_FOR_TAP);
}

bool BoardLink::handle(int64_t nowMs) {
    if (isPairing() && reader.kind == mirror::Kind::PONG) return true;
    switch (state) {
        case State::WAITING_FOR_HELLO: return meet(nowMs);
        case State::WAITING_FOR_WELCOME: return welcome(nowMs);
        case State::WAITING_FOR_COMMIT: return takeCommit(nowMs);
        case State::WAITING_FOR_REVEAL: return takeReveal(nowMs);
        case State::WAITING_FOR_TAP: {
            bool isPaired = reader.kind == mirror::Kind::PAIRED &&
                mirror::isSame(exchange->boardConfirm.data(), reader.payload, mirror::MAC_BYTES);
            if (isPaired) {
                drop("paired", nowMs);
            } else {
                refuse(BoardStatus::PAIRING_FAILED, "it sent something unexpected", nowMs);
            }
            return false;
        }
        case State::WAITING_FOR_CODE:
        case State::CLOSED:
            refuse(BoardStatus::PAIRING_FAILED, "it sent something unexpected", nowMs);
            return false;
        case State::READY: break;
    }
    if (!incomingCipher.open(reader.head(), reader.payload, reader.length)) {
        drop("a message was not sealed with our key", nowMs);
        return false;
    }
    if (reader.kind == mirror::Kind::PONG) return true;
    if (reader.kind == mirror::Kind::SIGNAL && hello.tellsSignal()) {
        // For a moment it may not know, as while it changes to another access point.
        if (reader.payload[0] != 0) onSignal(-reader.payload[0]);
        return true;
    }
    mirror::Touch touch;
    if (reader.kind == mirror::Kind::TOUCH && hello.hasTouch && mirror::takeTouch(reader.payload, reader.length, &touch)) {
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
    std::vector<mirror::StripHead> strips = changedStrips(shownPicture, picture, hello.width, hello.height);
    if (strips.empty()) return 0;
    std::vector<uint8_t> pixels(mirror::STRIP_BYTES);
    std::vector<uint8_t> message(mirror::PAYLOAD_LIMIT);
    for (mirror::StripHead& strip : strips) {
        uint8_t* out = pixels.data();
        for (int y = strip.y; y < strip.y + strip.height; y++) {
            for (int x = strip.x; x < strip.x + strip.width; x++) {
                uint16_t pixel = picture[static_cast<size_t>(y) * static_cast<size_t>(hello.width) + static_cast<size_t>(x)];
                *out++ = static_cast<uint8_t>(pixel >> 8);
                *out++ = static_cast<uint8_t>(pixel);
            }
        }
        size_t size = strip.pixelBytes();
        size_t packed = mirror::pack(pixels.data(), size, message.data() + mirror::STRIP_HEAD_BYTES, size);
        strip.encoding = packed > 0 ? mirror::Encoding::LZ4 : mirror::Encoding::RAW;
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

void BoardLink::turn(int quarters) {
    turnedBy = static_cast<uint8_t>(quarters);
    if (isReady() && hello.turnsNotices()) send(mirror::Kind::TURN, &turnedBy, sizeof(turnedBy));
}

void BoardLink::send(mirror::Kind kind, const uint8_t* bytes, size_t size) {
    size_t seal = isReady() ? mirror::SEAL_BYTES : 0;
    std::vector<uint8_t> message(mirror::HEADER_BYTES + size + seal);
    mirror::putHeader(message.data(), kind, size + seal);
    if (size > 0) std::memcpy(message.data() + mirror::HEADER_BYTES, bytes, size);
    // One that is not sealed would only make the board hang up, so leaving it out does no harm.
    if (isReady() && !outgoingCipher.seal(message.data(), message.data() + mirror::HEADER_BYTES, size)) return;
    stream.write(message.data(), message.size());
}

void BoardLink::refuse(BoardStatus why, const std::string& reason, int64_t nowMs) {
    drop(reason, nowMs);
    retryAt = nowMs + REFUSED_RETRY_MS;
    setStatus(why);
}

void BoardLink::drop(const std::string& reason, int64_t nowMs) {
    if (reason != lastProblem) log("board: " + reason);
    lastProblem = reason;
    stream.close();
    if (state == State::READY) setStatus(BoardStatus::OFFLINE);
    state = State::CLOSED;
    exchange.reset();
    isSending = false;
    shownPicture.clear();
    retryAt = nowMs + RETRY_MS;
}
