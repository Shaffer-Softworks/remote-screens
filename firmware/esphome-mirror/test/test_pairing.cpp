#include <arpa/inet.h>
#include <fcntl.h>
#include <netinet/in.h>
#include <sys/socket.h>
#include <unistd.h>

#include <algorithm>
#include <csignal>
#include <cstring>
#include <fstream>
#include <iostream>
#include <iterator>
#include <memory>

#include "bridge.h"
#include "notice.h"
#include "random.h"
#include "simulated_hardware.h"

/** Pairs a board with the bridge, and tries what somebody on the same network could do to that and to what follows. */
namespace {

constexpr int WIDTH = 320;
constexpr int HEIGHT = 480;

int failures = 0;

bool check(bool passed, const std::string& what) {
    if (!passed) {
        failures++;
        std::cerr << "FAILED: " << what << std::endl;
    }
    return passed;
}

sockaddr_in localPort(int port) {
    sockaddr_in here = {};
    here.sin_family = AF_INET;
    here.sin_port = htons(static_cast<uint16_t>(port));
    here.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    return here;
}

int callPort(int port) {
    int handle = socket(AF_INET, SOCK_STREAM, 0);
    sockaddr_in there = localPort(port);
    if (!check(connect(handle, reinterpret_cast<sockaddr*>(&there), sizeof(there)) == 0, "a port answers")) return -1;
    fcntl(handle, F_SETFL, O_NONBLOCK);
    return handle;
}

struct Message {
    mirror::Kind kind;
    std::vector<uint8_t> payload;
};

/** One end of a connection, as messages. */
struct Wire {
    ~Wire() { hangUp(); }

    void hangUp() {
        if (handle >= 0) close(handle);
        handle = -1;
        waiting.clear();
    }

    void say(const Message& message) const {
        std::vector<uint8_t> bytes(mirror::HEADER_BYTES);
        mirror::putHeader(bytes.data(), message.kind, message.payload.size());
        bytes.insert(bytes.end(), message.payload.begin(), message.payload.end());
        if (handle >= 0) send(handle, bytes.data(), bytes.size(), 0);
    }

    /** False when there is no whole message now. */
    bool hear(Message* message) {
        uint8_t bytes[4096];
        ssize_t count = handle < 0 ? -1 : recv(handle, bytes, sizeof(bytes), 0);
        if (count == 0) isOver = true;
        if (count > 0) waiting.insert(waiting.end(), bytes, bytes + count);
        if (waiting.size() < mirror::HEADER_BYTES) return false;
        size_t end = mirror::HEADER_BYTES + (waiting[2] | static_cast<size_t>(waiting[3]) << 8);
        if (waiting.size() < end) return false;
        message->kind = static_cast<mirror::Kind>(waiting[0]);
        message->payload.assign(waiting.begin() + mirror::HEADER_BYTES, waiting.begin() + static_cast<std::ptrdiff_t>(end));
        waiting.erase(waiting.begin(), waiting.begin() + static_cast<std::ptrdiff_t>(end));
        return true;
    }

    int handle = -1;
    bool isOver = false;
    std::vector<uint8_t> waiting;
};

/** Sits between the bridge and the board. What goes by can be changed, dropped or repeated. */
struct Middle {
    using Change = std::function<std::vector<Message>(const Message&)>;

    explicit Middle(int boardPort) : boardPort(boardPort) {
        listener = socket(AF_INET, SOCK_STREAM, 0);
        sockaddr_in here = localPort(0);
        socklen_t size = sizeof(here);
        check(bind(listener, reinterpret_cast<sockaddr*>(&here), size) == 0 && listen(listener, 4) == 0, "the one in the middle listens");
        getsockname(listener, reinterpret_cast<sockaddr*>(&here), &size);
        port = ntohs(here.sin_port);
        fcntl(listener, F_SETFL, O_NONBLOCK);
    }
    ~Middle() { close(listener); }

    void step() {
        int next = accept(listener, nullptr, nullptr);
        if (next >= 0) {
            fcntl(next, F_SETFL, O_NONBLOCK);
            bridge.hangUp();
            board.hangUp();
            bridge.handle = next;
            board.handle = callPort(boardPort);
            bridge.isOver = board.isOver = false;
        }
        pass(&bridge, &board, toBoard);
        pass(&board, &bridge, toBridge);
        if (bridge.isOver || board.isOver) {
            bridge.hangUp();
            board.hangUp();
        }
    }

    static void pass(Wire* from, Wire* to, const Change& change) {
        Message message;
        while (from->hear(&message)) {
            for (const Message& changed : change ? change(message) : std::vector<Message>{message}) to->say(changed);
        }
    }

    const int boardPort;
    int listener;
    int port = 0;
    Wire bridge;
    Wire board;
    Change toBoard;
    Change toBridge;
};

struct World {
    explicit World(bool hasTouch = true) : hasTouch(hasTouch), hardware(WIDTH, HEIGHT, [this] { return nowUs; }) {
        startBoard();
        startBridge();
    }

    void startBoard() {
        loop = std::make_unique<BoardLoop>(&hardware, hardware.key, WIDTH, HEIGHT, mirror::Shape::RECTANGLE, hasTouch, hardware.turn);
        check(loop->listenOn(0, true), "the board listens");
        port = loop->port();
    }

    void startBridge() {
        BridgeSettings settings;
        settings.server = "127.0.0.1:9";
        settings.deviceId = "test";
        settings.key = kept;
        settings.rotation = rotation;
        bridge = std::make_unique<Bridge>(settings, PanelPairing{});
        bridge->nowMs = [this] { return nowUs / 1000; };
        bridge->log = [](const std::string&) {};
        bridge->boardAddress = [this] { return "127.0.0.1:" + std::to_string(port); };
        bridge->savePairing = [](const PanelPairing&) {};
        bridge->board.onStatus = [this](BoardStatus next) { statuses.push_back(next); };
        bridge->board.onKey = [this](const mirror::Key& key) { kept = key; };
        bridge->begin();
        auto onTouch = bridge->board.onTouch;
        bridge->board.onTouch = [this, onTouch](const mirror::Touch& touch) {
            touches++;
            onTouch(touch);
        };
    }

    /** Lets everything go through [middle] from now on. */
    void route(Middle* next) {
        middle = next;
        port = middle->port;
    }

    void run(int milliseconds) {
        for (int64_t end = nowUs + int64_t{milliseconds} * 1000; nowUs < end; nowUs += 10 * 1000) {
            if (bridge != nullptr) bridge->step(0);
            if (middle != nullptr) middle->step();
            loop->step(1);
        }
    }

    /** Lets time go by in which nothing happens. */
    void pass(int seconds) {
        nowUs += int64_t{std::max(0, seconds)} * 1000 * 1000;
        run(20);
    }

    bool until(BoardStatus status, const std::string& what, int limitMs = 20 * 1000) {
        for (int waited = 0; waited < limitMs && bridge->board.status() != status; waited += 10) run(10);
        return check(bridge->board.status() == status, what);
    }

    /** Until the board shows a code. */
    bool showCode() {
        bridge->board.pair();
        return until(BoardStatus::WAITING_FOR_CODE, "the panel shows a code") && check(loop->shownCode().size() == 6, "of six digits");
    }

    void type(const std::string& code) { bridge->board.typeCode(code, nowUs / 1000); }
    std::string wrongCode() const { return loop->shownCode() == "000000" ? "000001" : "000000"; }

    void tap() {
        hardware.touch(true, 50, 50);
        run(50);
        hardware.touch(false, 50, 50);
        run(50);
    }

    bool pair() {
        if (!showCode()) return false;
        type(loop->shownCode());
        run(1000);
        tap();
        return until(BoardStatus::CONNECTED, "the panel is connected after pairing");
    }

    bool hasLogged(const std::string& line) const { return std::find(hardware.lines.begin(), hardware.lines.end(), line) != hardware.lines.end(); }

    const bool hasTouch;
    int64_t nowUs = 1000 * 1000;
    SimulatedHardware hardware;
    std::unique_ptr<BoardLoop> loop;
    std::unique_ptr<Bridge> bridge;
    Middle* middle = nullptr;
    int port = 0;

    /** What the add-on has saved. */
    mirror::Key kept{};
    std::vector<BoardStatus> statuses;
    int rotation = 0;
    int touches = 0;
};

std::vector<uint8_t> bytesOf(const std::string& hex) {
    std::vector<uint8_t> bytes;
    for (size_t at = 0; at < hex.size(); at += 2) bytes.push_back(static_cast<uint8_t>(std::stoi(hex.substr(at, 2), nullptr, 16)));
    return bytes;
}

void testSeals() {
    mirror::Key key;
    check(mirror::readKey(std::string(62, '0') + "01", &key), "the key is read");
    uint8_t header[mirror::HEADER_BYTES] = {1, 0, 26, 0};
    const std::string text = "ten bytes!";
    // Made with Python's cryptography module, for the counters 0 and 1.
    const std::string expected[] = {"2df2038faa1b3faa2300677da6c01c8701854f24b83ae7761be2", "ad9d12737473cb97923a2408f9428a3ca145b52d36f224e7a154"};
    mirror::Cipher sender;
    check(sender.begin(key), "the cipher starts");
    std::vector<std::vector<uint8_t>> sealed;
    for (const std::string& right : expected) {
        std::vector<uint8_t> bytes(text.begin(), text.end());
        bytes.resize(text.size() + mirror::SEAL_BYTES);
        check(sender.seal(header, bytes.data(), text.size()) && bytes == bytesOf(right), "a message is sealed as another program does it");
        sealed.push_back(bytes);
    }
    auto isOpened = [&](std::vector<uint8_t> bytes, const uint8_t* head, mirror::Cipher* receiver) {
        return receiver->open(head, bytes.data(), text.size()) && std::equal(text.begin(), text.end(), bytes.begin());
    };
    mirror::Cipher receiver;
    receiver.begin(key);
    check(isOpened(sealed[0], header, &receiver) && isOpened(sealed[1], header, &receiver), "both are opened in order");
    receiver.begin(key);
    check(isOpened(sealed[0], header, &receiver) && !isOpened(sealed[0], header, &receiver), "none is opened twice");
    check(!isOpened(sealed[1], header, &receiver), "after a wrong one nothing is opened");
    receiver.begin(key);
    check(!isOpened(sealed[1], header, &receiver), "none can be left out");
    for (size_t at = 0; at < sealed[0].size(); at++) {
        std::vector<uint8_t> bytes = sealed[0];
        bytes[at] ^= 1;
        receiver.begin(key);
        check(!isOpened(bytes, header, &receiver), "a change to byte " + std::to_string(at) + " is noticed");
    }
    uint8_t otherHeader[mirror::HEADER_BYTES] = {2, 0, 26, 0};
    receiver.begin(key);
    check(!isOpened(sealed[0], otherHeader, &receiver), "so is a change to the header");
    mirror::Cipher unused;
    check(!isOpened(sealed[0], header, &unused), "without a key nothing is opened");
}

void testSessions() {
    mirror::Key key;
    mirror::readKey(std::string(64, '1'), &key);
    mirror::Hello hello;
    mirror::Nonce nonce{};
    mirror::SessionKeys first = mirror::sessionKeys(key, hello, nonce);
    check(first.toBoard != first.toBridge, "each direction has its own key");
    nonce[0] = 1;
    check(mirror::sessionKeys(key, hello, nonce).toBoard != first.toBoard, "the bridge's nonce changes the keys");
    nonce[0] = 0;
    hello.nonce[0] = 1;
    check(mirror::sessionKeys(key, hello, nonce).toBoard != first.toBoard, "so does the board's");
}

void testExchange() {
    mirror::Hello hello;
    mirror::Key salt;
    fillRandom(salt.data(), salt.size());
    mirror::KeyExchange board;
    mirror::KeyExchange bridge;
    check(board.begin(fillRandom) && bridge.begin(fillRandom) && board.ours() != bridge.ours(), "both make a key");
    mirror::PublicKey boardKey = board.ours();
    mirror::PublicKey bridgeKey = bridge.ours();
    check(board.finish(hello, boardKey, bridgeKey, salt, true, fillRandom), "the board finishes");
    check(bridge.finish(hello, boardKey, bridgeKey, salt, false, fillRandom), "the bridge finishes");
    check(board.key == bridge.key && mirror::isKey(board.key) && board.code == bridge.code, "they agree");
    check(board.bridgeConfirm == bridge.bridgeConfirm && board.boardConfirm == bridge.boardConfirm, "on the proofs too");
    check(board.bridgeConfirm != board.boardConfirm && board.key != board.bridgeConfirm, "which are not the key");
    // Points that would make the secret the same for everybody.
    for (uint8_t low : {0, 1}) {
        mirror::PublicKey weak{};
        weak[0] = low;
        mirror::KeyExchange victim;
        victim.begin(fillRandom);
        check(!victim.finish(hello, victim.ours(), weak, salt, true, fillRandom), "a weak key is refused");
    }
}

void testPairing() {
    World world;
    world.until(BoardStatus::UNPAIRED, "a new panel is not paired");
    check(!world.loop->isPaired() && world.loop->shownCode().empty(), "and shows no code by itself");
    if (!world.showCode()) return;
    check(!mirror::isKey(world.kept), "no key is kept before the code is typed");
    world.type(world.loop->shownCode());
    world.run(50);
    check(world.bridge->board.status() == BoardStatus::WAITING_FOR_TAP, "then somebody has to tap");
    world.tap();
    check(!world.loop->isPaired(), "a tap before the question could be read does not count");
    world.run(5000);
    check(!world.loop->isPaired(), "nothing happens without a tap");
    world.tap();
    check(world.loop->isPaired() && world.hardware.key == world.kept && mirror::isKey(world.kept), "both keep the same key");
    world.until(BoardStatus::CONNECTED, "and connect with it");
    world.run(30 * 1000);
    check(world.bridge->board.isReady(), "the connection lasts");
    // Both restart, with what they kept.
    world.bridge.reset();
    world.loop.reset();
    world.startBoard();
    world.startBridge();
    world.until(BoardStatus::CONNECTED, "they know each other after a restart");
    world.kept[0] ^= 1;
    world.startBridge();
    world.until(BoardStatus::PAIRED_ELSEWHERE, "another key is not let in");
    world.kept = {};
    world.startBridge();
    world.bridge->board.pair();
    world.run(10 * 1000);
    check(world.bridge->board.status() == BoardStatus::PAIRED_ELSEWHERE && world.loop->shownCode().empty(), "a paired panel cannot be paired again");
}

void testLimits() {
    World world;
    int waits[10];
    for (int& wait : waits) {
        if (!world.showCode()) return;
        world.type(world.wrongCode());
        check(world.bridge->board.status() == BoardStatus::WRONG_CODE, "a wrong code is refused");
        world.run(200);
        check(world.loop->shownCode().empty() && !world.loop->isPaired(), "and the panel takes its code away");
        world.type("123456");
        world.bridge->board.pair();
        world.until(BoardStatus::HAS_TO_WAIT, "the next attempt has to wait", 1000);
        wait = world.bridge->board.waitSeconds();
        // A second too early it still says no.
        world.pass(wait - 2);
        world.bridge->board.pair();
        world.run(200);
        check(world.bridge->board.status() == BoardStatus::HAS_TO_WAIT && world.bridge->board.waitSeconds() <= 2, "for as long as it said");
        world.pass(3);
    }
    check(waits[0] == 5 && waits[1] == 10 && waits[2] == 20, "each wait is twice the one before");
    check(waits[8] == 300 && waits[9] == 300, "up to five minutes");
    check(world.pair(), "the right code still works after that");

    World slow;
    if (!slow.showCode()) return;
    std::string code = slow.loop->shownCode();
    for (int waited = 0; waited < mirror::PAIRING_LIMIT_MS - 8000; waited += 1000) slow.pass(1);
    check(!slow.loop->shownCode().empty(), "a code stays for two minutes");
    slow.pass(10);
    slow.run(100);
    check(slow.loop->shownCode().empty(), "a code does not stay for ever");
    check(slow.bridge->board.status() == BoardStatus::PAIRING_FAILED, "the add-on hears that it is over");

    // A panel that loses its power says nothing more.
    World silent;
    if (!silent.showCode()) return;
    for (int second = 0; second < 20 && silent.bridge->board.status() == BoardStatus::WAITING_FOR_CODE; second++) {
        silent.nowUs += 1000 * 1000;
        silent.bridge->step(1);
    }
    check(silent.bridge->board.status() == BoardStatus::PAIRING_FAILED, "nobody is asked for the code of a panel that is gone");
    slow.type(code);
    slow.run(500);
    check(!slow.loop->isPaired() && !mirror::isKey(slow.kept), "an old code does nothing");
}

void testHotspot() {
    // Only a panel without a network shows its own, and it goes away once there is one.
    SimulatedHardware hardware(WIDTH, HEIGHT, [] { return int64_t{0}; });
    hardware.network.clear();
    BoardLoop loop(&hardware, mirror::Key{}, WIDTH, HEIGHT);
    if (!check(loop.listenOn(0, true), "the board listens")) return;
    auto shown = [&] {
        loop.step(0);
        return hardware.glass;
    };
    Picture offline = shown();
    hardware.ownNetwork = {"PANEL-12AB34", "ABCDEFGH2345"};
    Picture open = shown();
    check(open != offline, "the panel shows its own network");
    hardware.ownNetwork.password = "ABCDEFGH2346";
    check(shown() != open, "with the password");
    hardware.network = "192.168.1.50";
    Picture online = shown();
    hardware.ownNetwork = {};
    check(shown() == online, "and not once it has joined one");
}

/** What the glass shows at each step, and that the time and the last step come and go by themselves. */
void testNotices() {
    World world;
    auto isShown = [&](const Notice& notice, const std::string& what) {
        SimulatedHardware fresh(WIDTH, HEIGHT, [] { return int64_t{0}; });
        drawNotice(&fresh, WIDTH, HEIGHT, notice);
        check(world.hardware.glass == fresh.glass, what);
    };
    const Notice address{Notice::Kind::ADDRESS, world.hardware.network};
    world.run(100);
    isShown(address, "first the address");
    if (!world.showCode()) return;
    const std::string code = world.loop->shownCode();
    isShown({Notice::Kind::CODE, code, "", 120, 120}, "then the code");
    world.run(5000);
    isShown({Notice::Kind::CODE, code, "", 115, 120}, "with the time that is left");
    world.hardware.pixelsShown = 0;
    world.run(1000);
    check(world.hardware.pixelsShown > 0 && world.hardware.pixelsShown < WIDTH * HEIGHT / 6, "only the time is drawn again");
    world.type(code);
    world.run(500);
    isShown({Notice::Kind::CONFIRM}, "then the question");
    world.run(1000);
    world.bridge->board.onStatus = [](BoardStatus) {};
    world.hardware.touch(true, 50, 50);
    world.loop->step(1);
    isShown({Notice::Kind::PAIRED}, "a tap says that it is paired");
    world.hardware.touch(false, 50, 50);
    world.bridge.reset();
    world.run(12 * 1000);
    isShown({Notice::Kind::PAIRED}, "until the bridge is back");
    world.run(4000);
    isShown({Notice::Kind::CONNECTING, world.hardware.network}, "or takes too long");
    for (const std::string& line : world.hardware.lines) check(line.find(code) == std::string::npos, "the code is not in the log");

    // With a key the steps are gone for good, also after a restart without a network, a bridge or a page.
    std::fill(world.hardware.glass.begin(), world.hardware.glass.end(), uint16_t{0});
    world.startBoard();
    world.run(100);
    isShown({Notice::Kind::START}, "a paired panel starts with a plain screen");
    world.hardware.network.clear();
    world.run(5000);
    isShown({Notice::Kind::START}, "that waits for the network");
    world.run(11 * 1000);
    isShown({Notice::Kind::OFFLINE}, "and then says what is missing");
    world.hardware.network = "192.168.1.50";
    world.run(100);
    const Notice connecting{Notice::Kind::CONNECTING, "192.168.1.50"};
    isShown(connecting, "a paired panel does not ask to be added");
    Wire stranger;
    stranger.handle = callPort(world.port);
    world.run(100);
    stranger.say({mirror::Kind::PAIR, {}});
    world.run(1000);
    check(world.loop->shownCode().empty(), "nor does it show a code to whoever asks");
    isShown(connecting, "whatever a stranger says");

    World slow;
    if (!slow.showCode()) return;
    for (int second = 0; second < 125; second++) slow.run(1000);
    SimulatedHardware fresh(WIDTH, HEIGHT, [] { return int64_t{0}; });
    drawNotice(&fresh, WIDTH, HEIGHT, address);
    check(slow.hardware.glass == fresh.glass, "when the time is up the address is back");
}

void testStrangerPairs() {
    // Somebody else pairs first, and knows the code because it is their own.
    World world;
    world.bridge.reset();
    Wire stranger;
    stranger.handle = callPort(world.port);
    Message heard;
    auto hear = [&](mirror::Kind kind) {
        for (int round = 0; round < 100; round++) {
            world.run(10);
            if (stranger.hear(&heard)) return check(heard.kind == kind, "the stranger hears the next message");
        }
        return check(false, "the stranger hears something");
    };
    if (!hear(mirror::Kind::HELLO)) return;
    mirror::Hello hello;
    mirror::takeHello(heard.payload.data(), heard.payload.size(), &hello);
    stranger.say({mirror::Kind::PAIR, {}});
    if (!hear(mirror::Kind::COMMIT)) return;
    mirror::KeyExchange exchange;
    exchange.begin(fillRandom);
    stranger.say({mirror::Kind::OFFER, {exchange.ours().begin(), exchange.ours().end()}});
    if (!hear(mirror::Kind::REVEAL)) return;
    mirror::PublicKey theirs;
    mirror::Key salt;
    std::copy_n(heard.payload.begin(), theirs.size(), theirs.begin());
    std::copy_n(heard.payload.begin() + mirror::KEY_BYTES, salt.size(), salt.begin());
    exchange.finish(hello, theirs, exchange.ours(), salt, false, fillRandom);
    stranger.say({mirror::Kind::CONFIRM, {exchange.bridgeConfirm.begin(), exchange.bridgeConfirm.end()}});
    for (int second = 0; second < 5; second++) {
        stranger.say({mirror::Kind::PING, {}});
        world.run(1000);
    }
    check(!world.loop->isPaired(), "a stranger who knows the code still needs a tap on the glass");

    // A proof that is made up.
    World other;
    if (!other.showCode()) return;
    Middle middle(other.port);
    check(!other.loop->isPaired(), "a code alone pairs nothing");
}

void testMiddle() {
    // Has its own exchange with each side, which is what the code is there to show.
    World world;
    Middle middle(world.port);
    mirror::KeyExchange toBoard;
    mirror::KeyExchange toBridge;
    mirror::Hello hello;
    mirror::Key salt;
    mirror::PublicKey bridgeKey{};
    toBoard.begin(fillRandom);
    toBridge.begin(fillRandom);
    fillRandom(salt.data(), salt.size());
    middle.toBridge = [&](const Message& message) -> std::vector<Message> {
        if (message.kind == mirror::Kind::HELLO) mirror::takeHello(message.payload.data(), message.payload.size(), &hello);
        if (message.kind == mirror::Kind::COMMIT) {
            mirror::Mac mine = mirror::KeyExchange::commitment(toBridge.ours(), salt);
            return {{message.kind, {mine.begin(), mine.end()}}};
        }
        if (message.kind == mirror::Kind::REVEAL) {
            std::vector<uint8_t> mine(toBridge.ours().begin(), toBridge.ours().end());
            mine.insert(mine.end(), salt.begin(), salt.end());
            return {{message.kind, mine}};
        }
        return {message};
    };
    middle.toBoard = [&](const Message& message) -> std::vector<Message> {
        if (message.kind != mirror::Kind::OFFER) return {message};
        std::copy_n(message.payload.begin(), bridgeKey.size(), bridgeKey.begin());
        return {{message.kind, {toBoard.ours().begin(), toBoard.ours().end()}}};
    };
    world.route(&middle);
    if (!world.showCode()) return;
    toBridge.finish(hello, toBridge.ours(), bridgeKey, salt, true, fillRandom);
    check(toBridge.code != world.loop->shownCode(), "with somebody in the middle the panel shows another code than the add-on expects");
    world.type(world.loop->shownCode());
    check(world.bridge->board.status() == BoardStatus::WRONG_CODE && !mirror::isKey(world.kept), "so the code from the panel is refused");

    // Waits with its own half until it has seen the other. The promise does not fit then.
    World late;
    Middle changer(late.port);
    changer.toBridge = [&](const Message& message) -> std::vector<Message> {
        if (message.kind != mirror::Kind::REVEAL) return {message};
        Message changed = message;
        changed.payload.back() ^= 1;
        return {changed};
    };
    late.route(&changer);
    late.bridge->board.pair();
    late.until(BoardStatus::PAIRING_FAILED, "a half other than the promised one is refused");
}

void testTampering() {
    World world;
    if (!world.pair()) return;
    Middle middle(world.port);
    std::vector<Message> seen;
    int changes = 0;
    enum class Trick { NONE, CHANGE, REPEAT, LEAVE_OUT, MAKE_UP, OLD } trick = Trick::NONE;
    middle.toBridge = [&](const Message& message) -> std::vector<Message> {
        if (message.kind != mirror::Kind::TOUCH) return {message};
        seen.push_back(message);
        if (trick == Trick::NONE || changes > 0) return {message};
        changes++;
        Message changed = message;
        switch (trick) {
            case Trick::CHANGE: changed.payload[1] ^= 1; return {changed};
            case Trick::REPEAT: return {message, message};
            case Trick::LEAVE_OUT: return {};
            case Trick::MAKE_UP: return {{message.kind, std::vector<uint8_t>(mirror::Touch::BYTES)}};
            case Trick::OLD: return {seen.front()};
            case Trick::NONE: break;
        }
        return {message};
    };
    world.route(&middle);
    world.startBridge();
    world.until(BoardStatus::CONNECTED, "it connects through the middle");
    world.run(500);
    world.touches = 0;
    world.tap();
    check(world.touches == 2, "a tap that is left alone arrives, down and up");
    check(!seen.empty() && seen.front().payload.size() == mirror::Touch::BYTES + mirror::SEAL_BYTES, "and is sealed on its way");
    check(seen.front().payload[0] > 1 || seen.front().payload[1] != 50, "so nobody can read where it was");
    const std::pair<Trick, int> tricks[] = {{Trick::CHANGE, 0}, {Trick::REPEAT, 1}, {Trick::LEAVE_OUT, 0}, {Trick::MAKE_UP, 0}, {Trick::OLD, 0}};
    for (const auto& next : tricks) {
        trick = next.first;
        changes = 0;
        world.touches = 0;
        size_t before = world.statuses.size();
        world.hardware.touch(true, 50, 50);
        world.run(20);
        world.hardware.touch(false, 50, 50);
        world.run(200);
        std::string name = "trick " + std::to_string(static_cast<int>(trick));
        check(world.touches == next.second, name + " presses nothing more than was pressed");
        bool wasDropped = std::find(world.statuses.begin() + static_cast<std::ptrdiff_t>(before), world.statuses.end(), BoardStatus::OFFLINE) != world.statuses.end();
        check(wasDropped, name + " ends the connection");
        world.until(BoardStatus::CONNECTED, "it connects again after " + name);
        world.run(300);
    }
    // The other way: a picture that somebody changed.
    int strips = 0;
    middle.toBoard = [&](const Message& message) -> std::vector<Message> {
        if (message.kind != mirror::Kind::STRIP || strips++ > 0) return {message};
        Message changed = message;
        changed.payload[mirror::STRIP_HEAD_BYTES] ^= 1;
        return {changed};
    };
    world.startBridge();
    world.hardware.lines.clear();
    // No add-on sends a page here, so the first picture says so, after five seconds.
    world.run(7000);
    check(world.hasLogged("bridge dropped: bad message"), "a changed picture is not drawn");
}

void testForgetting() {
    World world;
    if (!world.pair()) return;
    mirror::Key first = world.kept;
    auto hold = [&](int milliseconds) {
        world.hardware.touch(true, 50, 50);
        world.run(milliseconds);
        world.hardware.touch(false, 50, 50);
        world.run(50);
    };
    hold(9000);
    check(world.bridge->board.isReady(), "holding the glass for nine seconds does nothing");
    hold(11000);
    check(world.loop->isPaired(), "after ten it only asks");
    world.run(12 * 1000);
    check(world.loop->isPaired(), "and without an answer it keeps its key");
    world.until(BoardStatus::CONNECTED, "it goes on where it was");
    hold(11000);
    world.run(1000);
    world.tap();
    check(!world.loop->isPaired() && !mirror::isKey(world.hardware.key), "a tap makes it forget");
    world.until(BoardStatus::UNPAIRED, "the add-on hears that it is not paired any more");
    // And without a bridge.
    check(world.pair() && world.kept != first, "it can be paired again, with another key");
    world.bridge.reset();
    world.run(8000);
    hold(11000);
    world.run(1000);
    world.tap();
    check(!world.loop->isPaired(), "it forgets without an add-on too");
}

/** The glass with [notice] on it, turned by [quarters]. */
Picture noticeOf(const Notice& notice, int quarters) {
    SimulatedHardware expected(WIDTH, HEIGHT, [] { return int64_t{0}; });
    drawNotice(&expected, WIDTH, HEIGHT, notice, quarters);
    return expected.glass;
}

/** What the board draws itself is turned as the page is, from the code on and also after a restart. */
void testTurning() {
    World world;
    world.run(100);
    const Notice address{Notice::Kind::ADDRESS, world.hardware.network};
    check(world.hardware.glass == noticeOf(address, 0), "a new panel is not turned");
    world.bridge->rotate(90);
    if (!world.showCode()) return;
    world.type(world.loop->shownCode());
    world.run(1000);
    check(world.hardware.glass == noticeOf({Notice::Kind::CONFIRM}, 1), "the question is turned as the page will be");
    check(world.hardware.turnsSaved == 0, "but a stranger could have said that, so it is not kept");
    world.tap();
    if (!world.until(BoardStatus::CONNECTED, "it is paired")) return;
    world.run(100);
    check(world.hardware.turn == 1 && world.hardware.turnsSaved == 1, "the bridge says it again, and now it is kept");
    world.bridge->rotate(270);
    world.run(100);
    check(world.hardware.turn == 3 && world.bridge->board.isReady(), "a new turn is kept too");
    world.bridge.reset();
    world.loop.reset();
    world.startBoard();
    world.run(100);
    check(world.hardware.glass == noticeOf({Notice::Kind::START}, 3), "after a restart it is still turned");
    world.run(20 * 1000);
    check(world.hardware.glass == noticeOf({Notice::Kind::CONNECTING, world.hardware.network}, 3), "also without a connection");
    int saved = world.hardware.turnsSaved;
    world.rotation = 270;
    world.startBridge();
    world.until(BoardStatus::CONNECTED, "the bridge is back");
    world.run(100);
    check(world.hardware.turnsSaved == saved, "the same turn is not written again");
}

void testMishaps() {
    // The last message gets lost: the board has the key, and the add-on kept it before.
    World lost;
    Middle middle(lost.port);
    middle.toBridge = [](const Message& message) {
        return message.kind == mirror::Kind::PAIRED ? std::vector<Message>{} : std::vector<Message>{message};
    };
    lost.route(&middle);
    lost.pair();

    World untouchable(false);
    untouchable.bridge->board.pair();
    untouchable.until(BoardStatus::NO_TOUCH, "a board without touch is not paired");

    World full;
    if (!full.showCode()) return;
    full.hardware.canSave = false;
    full.type(full.loop->shownCode());
    full.run(1000);
    full.tap();
    check(!full.loop->isPaired(), "a key that cannot be saved is not used");
    full.until(BoardStatus::PAIRING_FAILED, "and the add-on hears it");
}

}  // namespace

int main() {
    std::signal(SIGPIPE, SIG_IGN);
    std::ifstream file(MIRROR_FONT_PATH, std::ios::binary);
    std::vector<uint8_t> font((std::istreambuf_iterator<char>(file)), std::istreambuf_iterator<char>());
    panelSetFont(font.data(), font.size());
    const std::pair<const char*, void (*)()> tests[] = {
        {"seals", testSeals},
        {"sessions", testSessions},
        {"key exchange", testExchange},
        {"pairing", testPairing},
        {"limits", testLimits},
        {"the panel's own network", testHotspot},
        {"what the glass says", testNotices},
        {"a stranger who pairs", testStrangerPairs},
        {"somebody in the middle", testMiddle},
        {"tampering", testTampering},
        {"forgetting", testForgetting},
        {"mishaps", testMishaps},
        {"turning", testTurning},
    };
    for (const auto& test : tests) {
        int before = failures;
        test.second();
        std::cout << (failures == before ? "passed: " : "FAILED: ") << test.first << std::endl;
    }
    return failures == 0 ? 0 : 1;
}
