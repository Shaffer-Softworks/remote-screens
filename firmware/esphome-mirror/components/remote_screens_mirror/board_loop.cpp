#include "board_loop.h"

#include <arpa/inet.h>
#include <fcntl.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <sys/select.h>
#include <sys/socket.h>
#include <unistd.h>

#include <algorithm>
#include <cerrno>
#include <cstring>

#include "notice.h"

namespace {

constexpr int US_PER_MS = 1000;
constexpr int MS_PER_SECOND = 1000;
constexpr int SEND_LIMIT_SECONDS = 2;

/** Longer than a restart of the bridge, so a short drop shows nothing. After that there is a small mark on the page. */
constexpr int MARK_AFTER_MS = 4000;

/** Only a longer break gets a notice that somebody has to do something with. */
constexpr int NOTICE_AFTER_MS = 15 * 1000;
constexpr int FULL_LIGHT = 100;

/** After each attempt that came to nothing the next one has to wait twice as long, up to the limit. */
constexpr int FIRST_WAIT_MS = 5 * 1000;
constexpr int WAIT_LIMIT_MS = 5 * 60 * 1000;
constexpr int WAIT_DOUBLINGS = 6;

constexpr int FORGET_HOLD_MS = 10 * 1000;
constexpr int FORGET_LIMIT_MS = 10 * 1000;

/** A tap counts only when the question was there long enough to read. */
constexpr int QUESTION_REST_MS = 700;

}  // namespace

BoardLoop::BoardLoop(Hardware* hardware, const mirror::Key& key, int width, int height, mirror::Shape shape, bool hasTouch, int turn)
    : hardware(hardware), key(key), width(width), height(height), turn(turn >= 0 && turn < mirror::QUARTERS ? turn : 0), savedTurn(this->turn) {
    hello.width = width;
    hello.height = height;
    hello.shape = shape;
    hello.hasTouch = hasTouch;
    hello.hasAbilities = true;
    hello.abilities = mirror::Hello::TELLS_MOVES | mirror::Hello::TURNS_NOTICES;
    if (hardware->hasSignal()) hello.abilities |= mirror::Hello::TELLS_SIGNAL;
    hello.isPaired = isPaired();
    startedAt = hardware->nowUs();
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
    // Nor does one get in while the board asks whether to forget it.
    bool isShut = bridge < 0 && question == Question::FORGET;
    int watched = bridge >= 0 ? bridge : listener;
    fd_set readable;
    FD_ZERO(&readable);
    FD_SET(watched, &readable);
    timeval wait = {0, waitMs * US_PER_MS};
    int ready = select(isShut ? 0 : watched + 1, isShut ? nullptr : &readable, nullptr, nullptr, &wait);
    if (ready > 0 && bridge < 0) {
        accept();
    } else if (ready > 0) {
        read();
    }
    sendTouches();
    int64_t now = hardware->nowUs();
    if (bridge >= 0 && !isTrusted && exchange == nullptr && now - connectedAt > int64_t{mirror::HANDSHAKE_LIMIT_MS} * US_PER_MS) {
        drop("no proof in time");
    } else if (bridge >= 0 && now - heardAt > int64_t{mirror::SILENCE_LIMIT_MS} * US_PER_MS) {
        drop("silent");
    }
    keepTime();
    keepClock();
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
    reader.isSealed = false;
    hello.isPaired = isPaired();
    hardware->fillRandom(hello.nonce.data(), hello.nonce.size());
    uint8_t said[mirror::Hello::FULL_BYTES];
    mirror::putHello(said, hello);
    if (!send(mirror::Kind::HELLO, said, hello.size())) drop("could not say hello");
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
    if (!isTrusted) return isPaired() ? reader.kind == mirror::Kind::PROOF && prove() : handlePairing();
    if (!incomingCipher.open(reader.head(), reader.payload, reader.length)) return false;
    switch (reader.kind) {
        case mirror::Kind::STRIP: return drawStrip();
        case mirror::Kind::FRAME_END: return endFrame();
        case mirror::Kind::PING: return send(mirror::Kind::PONG, nullptr, 0);
        case mirror::Kind::ASK_SIGNAL: return tellSignal();
        case mirror::Kind::LIGHT:
            if (reader.payload[0] > FULL_LIGHT) return false;
            hardware->light(reader.payload[0]);
            return true;
        case mirror::Kind::TURN: {
            if (!takeTurn()) return false;
            // The storage wears out, so only a new one goes there.
            if (turn == savedTurn) return true;
            if (hardware->saveTurn(turn)) savedTurn = turn;
            else hardware->log("the turn could not be saved");
            return true;
        }
        default: return false;
    }
}

bool BoardLoop::takeTurn() {
    if (reader.payload[0] >= mirror::QUARTERS) return false;
    turn = reader.payload[0];
    return true;
}

bool BoardLoop::tellSignal() {
    auto strength = static_cast<uint8_t>(std::clamp(-hardware->signal(), 0, UINT8_MAX));
    return send(mirror::Kind::SIGNAL, &strength, mirror::SIGNAL_BYTES);
}

bool BoardLoop::prove() {
    mirror::Nonce theirs;
    std::memcpy(theirs.data(), reader.payload, theirs.size());
    mirror::Mac expected = mirror::bridgeProof(key, hello, theirs);
    if (!mirror::isSame(expected.data(), reader.payload + theirs.size(), expected.size())) return false;
    mirror::Mac ours = mirror::boardProof(key, hello, theirs);
    if (!send(mirror::Kind::WELCOME, ours.data(), ours.size())) return false;
    // The WELCOME went out as it is. All that follows is sealed.
    mirror::SessionKeys keys = mirror::sessionKeys(key, hello, theirs);
    bool isReady = incomingCipher.begin(keys.toBoard) && outgoingCipher.begin(keys.toBridge);
    mirror::wipe(&keys, sizeof(keys));
    if (!isReady) return false;
    reader.isSealed = true;
    isTrusted = true;
    hardware->log("bridge connected");
    // Touches from before were for nobody.
    mirror::Touch old;
    while (hardware->nextTouch(&old)) {
    }
    hardware->frameShown(0);
    return true;
}

bool BoardLoop::handlePairing() {
    switch (reader.kind) {
        case mirror::Kind::PAIR: return exchange == nullptr && startPairing();
        case mirror::Kind::OFFER: return exchange != nullptr && question == Question::NONE && reveal();
        case mirror::Kind::CONFIRM: return question == Question::CODE && confirm();
        case mirror::Kind::PING: return exchange != nullptr && send(mirror::Kind::PONG, nullptr, 0);
        default: return false;
    }
}

bool BoardLoop::startPairing() {
    // Without touch nobody could say yes to it here.
    if (!hello.hasTouch) return false;
    // Not saved yet: anybody on the network can say this.
    if (reader.length > 0 && !takeTurn()) return false;
    int64_t wait = nextPairingAt - hardware->nowUs();
    if (wait > 0) {
        uint8_t seconds[4];
        mirror::putNumber(seconds, static_cast<uint32_t>(wait / (1000 * US_PER_MS) + 1));
        send(mirror::Kind::WAIT, seconds, sizeof(seconds));
        return false;
    }
    exchange = std::make_unique<mirror::KeyExchange>();
    hardware->fillRandom(salt.data(), salt.size());
    if (!exchange->begin([this](uint8_t* bytes, size_t size) { hardware->fillRandom(bytes, size); })) return false;
    mirror::Mac promise = mirror::KeyExchange::commitment(exchange->ours(), salt);
    return send(mirror::Kind::COMMIT, promise.data(), promise.size());
}

bool BoardLoop::reveal() {
    mirror::PublicKey theirs;
    std::memcpy(theirs.data(), reader.payload, theirs.size());
    mirror::PublicKey ours = exchange->ours();
    auto random = [this](uint8_t* bytes, size_t size) { hardware->fillRandom(bytes, size); };
    if (!exchange->finish(hello, ours, theirs, salt, true, random)) return false;
    uint8_t said[2 * mirror::KEY_BYTES];
    std::memcpy(said, ours.data(), ours.size());
    std::memcpy(said + ours.size(), salt.data(), salt.size());
    if (!send(mirror::Kind::REVEAL, said, sizeof(said))) return false;
    ask(Question::CODE, codeNotice());
    return true;
}

bool BoardLoop::confirm() {
    if (!mirror::isSame(exchange->bridgeConfirm.data(), reader.payload, mirror::MAC_BYTES)) return false;
    ask(Question::CONFIRM, {Notice::Kind::CONFIRM});
    return true;
}

void BoardLoop::finishPairing() {
    if (!hardware->saveKey(exchange->key)) {
        drop("the key could not be saved");
        return;
    }
    key = exchange->key;
    failedPairings = 0;
    // When this gets lost the bridge still has the key, and finds out when it connects again.
    send(mirror::Kind::PAIRED, exchange->boardConfirm.data(), exchange->boardConfirm.size());
    exchange.reset();
    drop("paired");
    // The bridge has to connect again before the first page comes.
    notice = {Notice::Kind::PAIRED};
    startedAt = hardware->nowUs();
    drawNotice(hardware, width, height, notice, turn);
}

Notice BoardLoop::codeNotice() const {
    constexpr int IN_ALL = mirror::PAIRING_LIMIT_MS / MS_PER_SECOND;
    int64_t passed = (hardware->nowUs() - connectedAt) / (int64_t{MS_PER_SECOND} * US_PER_MS);
    return {Notice::Kind::CODE, exchange->code, "", static_cast<int>(std::max(int64_t{0}, IN_ALL - passed)), IN_ALL};
}

void BoardLoop::ask(Question next, const Notice& asked) {
    question = next;
    askedAt = hardware->nowUs();
    hasPicture = false;
    drawNotice(hardware, width, height, asked, turn);
    shownSeconds = asked.secondsLeft;
    hardware->light(FULL_LIGHT);
    // Whatever comes after this has to be drawn on an empty glass.
    notice = {};
}

void BoardLoop::forget() {
    if (!hardware->saveKey(mirror::Key{})) {
        hardware->log("the key could not be removed");
        return;
    }
    mirror::wipe(key.data(), key.size());
    hardware->log("the key is forgotten");
}

bool BoardLoop::answer(const mirror::Touch& touch) {
    pressedAt = touch.isDown ? hardware->nowUs() : 0;
    if (question == Question::NONE) return false;
    bool isTap = touch.isDown && hardware->nowUs() - askedAt > int64_t{QUESTION_REST_MS} * US_PER_MS;
    if (!isTap) return true;
    // A finger that says yes does not begin to ask for something else.
    pressedAt = 0;
    if (question == Question::CONFIRM) {
        finishPairing();
    } else if (question == Question::FORGET) {
        forget();
        question = Question::NONE;
    }
    return true;
}

void BoardLoop::keepTime() {
    int64_t now = hardware->nowUs();
    if (question == Question::NONE && isPaired() && pressedAt != 0 && now - pressedAt > int64_t{FORGET_HOLD_MS} * US_PER_MS) {
        pressedAt = 0;
        drop("somebody holds the glass");
        ask(Question::FORGET, {Notice::Kind::FORGET});
    }
    if (question == Question::FORGET && now - askedAt > int64_t{FORGET_LIMIT_MS} * US_PER_MS) {
        question = Question::NONE;
        // The bridge was sent away for the question, and comes back with the page.
        startedAt = now;
    }
    if (exchange != nullptr && now - connectedAt > int64_t{mirror::PAIRING_LIMIT_MS} * US_PER_MS) drop("not paired in time");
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
    notice = {};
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
    constexpr size_t LIMIT = 2 * mirror::KEY_BYTES;
    uint8_t message[mirror::HEADER_BYTES + LIMIT + mirror::SEAL_BYTES];
    if (size > LIMIT) return false;
    size_t seal = isTrusted ? mirror::SEAL_BYTES : 0;
    mirror::putHeader(message, kind, size + seal);
    if (size > 0) std::memcpy(message + mirror::HEADER_BYTES, bytes, size);
    if (isTrusted && !outgoingCipher.seal(message, message + mirror::HEADER_BYTES, size)) return false;
    size_t total = mirror::HEADER_BYTES + size + seal;
    return ::send(bridge, message, total, 0) == static_cast<ssize_t>(total);
}

void BoardLoop::sendTouches() {
    mirror::Touch touch;
    while (hardware->nextTouch(&touch)) {
        // A finger that slides says yes to nothing, and does not start to hold anew.
        if (touch.isMove ? question != Question::NONE : answer(touch)) continue;
        if (bridge < 0 || !isTrusted) {
            // In standby the glass is dark, and then nobody could read the notice.
            if (notice.kind != Notice::Kind::NONE && touch.isDown) hardware->light(FULL_LIGHT);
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
    if (exchange != nullptr) {
        exchange.reset();
        int wait = std::min(WAIT_LIMIT_MS, FIRST_WAIT_MS << std::min(failedPairings, WAIT_DOUBLINGS));
        failedPairings++;
        nextPairingAt = hardware->nowUs() + int64_t{wait} * US_PER_MS;
    }
    mirror::wipe(salt.data(), salt.size());
    question = Question::NONE;
    hardware->finish();
}

void BoardLoop::keepClock() {
    if (question != Question::CODE) return;
    Notice now = codeNotice();
    if (now.secondsLeft == shownSeconds) return;
    shownSeconds = now.secondsLeft;
    drawClock(hardware, width, height, now, turn);
}

Notice BoardLoop::nextNotice() const {
    int64_t gone = (hardware->nowUs() - (hasPicture ? lostAt : startedAt)) / US_PER_MS;
    if (hasPicture && gone < NOTICE_AFTER_MS) return gone < MARK_AFTER_MS ? notice : Notice{Notice::Kind::RECONNECTING};
    std::string address = hardware->address();
    Hotspot hotspot = hardware->hotspot();
    if (address.empty() && !hotspot.name.empty()) return {Notice::Kind::HOTSPOT, hotspot.name, hotspot.password};
    if (!address.empty() && !isPaired()) return {Notice::Kind::ADDRESS, address};
    if (!hasPicture && gone < NOTICE_AFTER_MS) return {notice.kind == Notice::Kind::PAIRED ? Notice::Kind::PAIRED : Notice::Kind::START};
    return address.empty() ? Notice{Notice::Kind::OFFLINE} : Notice{Notice::Kind::CONNECTING, address};
}

void BoardLoop::keepNotice() {
    // A stranger that tries the door does not hide the notice.
    if (isTrusted || question != Question::NONE) return;
    Notice next = nextNotice();
    if (next == notice) return;
    bool isFirst = !hasPicture && notice.kind == Notice::Kind::NONE;
    drawNotice(hardware, width, height, next, turn);
    if (isFirst) hardware->light(FULL_LIGHT);
    // A notice of its own takes the place of the page.
    if (!isMark(next)) hasPicture = false;
    notice = next;
}
