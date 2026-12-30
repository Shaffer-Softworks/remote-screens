#include <algorithm>
#include <arpa/inet.h>
#include <fcntl.h>
#include <netinet/in.h>
#include <sys/socket.h>
#include <unistd.h>

#include <csignal>
#include <cstring>
#include <fstream>
#include <iostream>
#include <iterator>
#include <memory>

#include "bridge.h"
#include "notice.h"
#include "simulated_hardware.h"

/** What the bridge makes of boards with other screens. The rest is in the tests of the first bridge, which run too. */
namespace {

constexpr char KEY[] = "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff";

int failures = 0;

bool check(bool passed, const std::string& what) {
    if (!passed) {
        failures++;
        std::cerr << "FAILED: " << what << std::endl;
    }
    return passed;
}

mirror::Key testKey() {
    mirror::Key key;
    check(mirror::readKey(KEY, &key), "the test key is a key");
    return key;
}

/** A port of this computer that the test itself answers. */
struct Door {
    Door() {
        listener = socket(AF_INET, SOCK_STREAM, 0);
        sockaddr_in here = {};
        here.sin_family = AF_INET;
        here.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
        socklen_t size = sizeof(here);
        check(bind(listener, reinterpret_cast<sockaddr*>(&here), size) == 0 && listen(listener, 4) == 0, "a port opens");
        getsockname(listener, reinterpret_cast<sockaddr*>(&here), &size);
        port = ntohs(here.sin_port);
        fcntl(listener, F_SETFL, O_NONBLOCK);
    }
    ~Door() {
        if (client >= 0) close(client);
        close(listener);
    }

    /** True once, for each new connection. */
    bool opened() {
        int next = accept(listener, nullptr, nullptr);
        if (next < 0) return false;
        if (client >= 0) close(client);
        client = next;
        fcntl(client, F_SETFL, O_NONBLOCK);
        return true;
    }

    void say(const std::string& bytes) const { check(send(client, bytes.data(), bytes.size(), 0) == static_cast<ssize_t>(bytes.size()), "the test can answer"); }

    std::string heard() const {
        char bytes[4096];
        ssize_t count = recv(client, bytes, sizeof(bytes), 0);
        return count > 0 ? std::string(bytes, static_cast<size_t>(count)) : "";
    }

    int listener = -1;
    int client = -1;
    int port = 0;
};

/** The bridge with no size of its own, and an add-on that welcomes everybody. */
struct World {
    World() { startBridge(); }

    void startBridge() {
        BridgeSettings settings;
        settings.server = "127.0.0.1:" + std::to_string(addon.port);
        settings.deviceId = "test";
        settings.key = testKey();
        bridge = std::make_unique<Bridge>(settings, PanelPairing{});
        bridge->nowMs = [this] { return nowUs / 1000; };
        bridge->log = [this](const std::string& line) { log += line + "\n"; };
        bridge->boardAddress = [this] { return boardPort == 0 ? "" : "127.0.0.1:" + std::to_string(boardPort); };
        bridge->savePairing = [](const PanelPairing&) {};
        bridge->board.onStatus = [this](BoardStatus next) { status = next; };
        bridge->board.onKey = [](const mirror::Key&) {};
        bridge->begin();
    }

    void plugIn(int width, int height, mirror::Shape shape = mirror::Shape::RECTANGLE, bool hasTouch = true) {
        hardware = std::make_unique<SimulatedHardware>(width, height, [this] { return nowUs; });
        loop = std::make_unique<BoardLoop>(hardware.get(), testKey(), width, height, shape, hasTouch);
        check(loop->listenOn(0, true), "the board listens");
        boardPort = loop->port();
    }

    void run(int milliseconds) {
        for (int64_t end = nowUs + int64_t{milliseconds} * 1000; nowUs < end; nowUs += 10 * 1000) {
            if (bridge != nullptr) bridge->step(0);
            if (loop != nullptr) loop->step(1);
            if (addon.opened()) hellos.clear(), isUpgraded = false;
            if (addon.client < 0) continue;
            std::string came = addon.heard();
            if (!isUpgraded && came.find("GET /player") == 0) {
                isUpgraded = true;
                addon.say("HTTP/1.1 101 Switching Protocols\r\n\r\n");
            } else if (came.size() > 6) {
                hellos += unmasked(came);
            }
        }
    }

    /** The text of the first frame in [bytes], which is all that a hello needs. */
    static std::string unmasked(const std::string& bytes) {
        size_t start = (bytes[1] & 0x7F) == 127 ? 10 : 2;
        std::string text;
        for (size_t at = start + 4; at < bytes.size(); at++) text += static_cast<char>(bytes[at] ^ bytes[start + (at - start - 4) % 4]);
        return text;
    }

    bool saidSize(int width, int height) const {
        return hellos.find("\"widthDp\":" + std::to_string(width)) != std::string::npos &&
            hellos.find("\"heightDp\":" + std::to_string(height)) != std::string::npos;
    }

    int64_t nowUs = 1000 * 1000;
    Door addon;
    bool isUpgraded = false;
    std::string hellos;
    std::string log;
    BoardStatus status = BoardStatus::OFFLINE;
    int boardPort = 0;
    std::unique_ptr<SimulatedHardware> hardware;
    std::unique_ptr<BoardLoop> loop;
    std::unique_ptr<Bridge> bridge;
};

void testSizes() {
    World world;
    world.run(3000);
    check(world.addon.client < 0, "without a board the bridge does not call the add-on");
    const std::pair<int, int> sizes[] = {{320, 240}, {320, 480}, {480, 480}, {800, 480}, {1024, 600}, {1024, 1024}, {120, 120}};
    for (const auto& size : sizes) {
        world.plugIn(size.first, size.second);
        world.run(4000);
        std::string name = std::to_string(size.first) + "x" + std::to_string(size.second);
        check(world.saidSize(size.first, size.second), "the add-on hears " + name);
        check(world.hardware->pixelsShown >= int64_t{size.first} * size.second, "the whole screen of " + name + " is drawn");
        check(world.bridge->board.isReady(), name + " stays connected");
    }
}

void testKinds() {
    World world;
    world.plugIn(480, 480, mirror::Shape::ROUND, false);
    world.run(4000);
    check(world.log.find("480x480, round, no touch, version 3") != std::string::npos, "the bridge hears that it is round, without touch");
    world.hardware->touch(true, 10, 10);
    world.run(100);
    check(world.log.find("something unexpected") != std::string::npos, "a touch from a board without touch is not believed");
}

std::vector<uint8_t> written(const mirror::Hello& hello) {
    std::vector<uint8_t> bytes(mirror::Hello::BYTES);
    mirror::putHello(bytes.data(), hello);
    return bytes;
}

mirror::Hello helloOf(int width, int height, uint8_t version = mirror::VERSION) {
    mirror::Hello hello;
    hello.isPaired = true;
    hello.version = version;
    hello.width = width;
    hello.height = height;
    return hello;
}

void testHellos() {
    mirror::Hello got;
    auto isTaken = [&](const std::vector<uint8_t>& bytes) { return mirror::takeHello(bytes.data(), bytes.size(), &got); };
    check(isTaken(written(helloOf(320, 480))) && got.width == 320 && got.height == 480 && got.hasTouch, "a good hello is taken");
    for (int version : {1, 2, 4, 255}) {
        check(isTaken(written(helloOf(1, 1, static_cast<uint8_t>(version)))) && got.version == version, "of another version only the version counts");
    }
    for (const auto& size : {std::pair<int, int>{0, 0}, {119, 480}, {320, 119}, {1025, 480}, {320, 1025}, {65535, 65535}}) {
        check(!isTaken(written(helloOf(size.first, size.second))), "a screen of " + std::to_string(size.first) + "x" + std::to_string(size.second) + " is refused");
    }
    const std::vector<uint8_t> good = written(helloOf(320, 480));
    size_t first = mirror::Hello::FIRST_BYTES;
    const std::pair<size_t, uint8_t> damages[] = {{0, 'X'}, {4, 0}, {first, 0}, {first, 2}, {first + 1, 2}, {first + 2, 2}, {first + 3, 2}};
    for (const auto& damage : damages) {
        std::vector<uint8_t> bytes = good;
        bytes[damage.first] = damage.second;
        check(!isTaken(bytes), "byte " + std::to_string(damage.first) + " cannot be " + std::to_string(damage.second));
    }
    for (size_t size = 0; size < good.size(); size++) {
        check(!isTaken({good.begin(), good.begin() + static_cast<std::ptrdiff_t>(size)}), "a hello of " + std::to_string(size) + " bytes is refused");
    }
}

/** Answers the bridge with a hello of [size] bytes, and gives what the bridge makes of it. */
BoardStatus statusAfter(const mirror::Hello& hello, size_t size = mirror::Hello::BYTES) {
    World world;
    Door board;
    world.boardPort = board.port;
    for (int round = 0; round < 50 && !board.opened(); round++) world.run(10);
    if (!check(board.client >= 0, "the bridge calls the board")) return BoardStatus::OFFLINE;
    std::vector<uint8_t> bytes = written(hello);
    bytes.resize(size);
    uint8_t header[mirror::HEADER_BYTES];
    mirror::putHeader(header, mirror::Kind::HELLO, bytes.size());
    board.say(std::string(header, header + sizeof(header)) + std::string(bytes.begin(), bytes.end()));
    BoardStatus before = world.status;
    for (int round = 0; round < 200 && world.status == before; round++) world.run(10);
    return world.status;
}

void testVersions() {
    check(statusAfter(helloOf(320, 480, 1), mirror::Hello::FIRST_BYTES) == BoardStatus::NEEDS_UPDATE, "a board of version 1 needs an update");
    check(statusAfter(helloOf(320, 480, 2), mirror::Hello::SECOND_BYTES) == BoardStatus::NEEDS_UPDATE, "so does one of version 2");
    check(statusAfter(helloOf(320, 480, 4), 100) == BoardStatus::TOO_NEW, "for a later version the add-on needs one");
    check(statusAfter(helloOf(2000, 480)) == BoardStatus::NOT_A_PANEL, "one with too large a screen is refused");
}

/** Firmware from before a board could turn its notices hangs up on what it does not know, so it must not hear a turn. */
void testOldFirmware() {
    for (bool isNew : {false, true}) {
        World world;
        Door board;
        world.boardPort = board.port;
        world.bridge->rotate(90);
        world.bridge->board.pair();
        for (int round = 0; round < 50 && !board.opened(); round++) world.run(10);
        if (!check(board.client >= 0, "the bridge calls the board")) return;
        mirror::Hello hello = helloOf(320, 480);
        hello.isPaired = false;
        hello.hasAbilities = true;
        hello.abilities = mirror::Hello::TELLS_MOVES | (isNew ? mirror::Hello::TURNS_NOTICES : 0);
        std::vector<uint8_t> bytes(hello.size());
        mirror::putHello(bytes.data(), hello);
        uint8_t header[mirror::HEADER_BYTES];
        mirror::putHeader(header, mirror::Kind::HELLO, bytes.size());
        board.say(std::string(header, header + sizeof(header)) + std::string(bytes.begin(), bytes.end()));
        std::string heard;
        for (int round = 0; round < 50 && heard.empty(); round++) {
            world.run(10);
            heard = board.heard();
        }
        std::string expected{static_cast<char>(mirror::Kind::PAIR), 0, static_cast<char>(isNew ? 1 : 0), 0};
        if (isNew) expected += '\1';
        check(heard == expected, isNew ? "a board that can turn its notices hears how far" : "an older board hears nothing of a turn");
    }
}

/** The longest that each notice can have to say. */
const std::pair<const char*, Notice> NOTICES[] = {
    {"address", {Notice::Kind::ADDRESS, "192.168.200.200"}},
    {"code", {Notice::Kind::CODE, "408888", "", 84, 120}},
    {"confirm", {Notice::Kind::CONFIRM}},
    {"paired", {Notice::Kind::PAIRED}},
    {"hotspot", {Notice::Kind::HOTSPOT, "PANEL-DDDDDD", "WWWWWWWWWWWW"}},
    {"forget", {Notice::Kind::FORGET}},
    {"connecting", {Notice::Kind::CONNECTING, "192.168.200.200"}},
    {"offline", {Notice::Kind::OFFLINE}},
    {"start", {Notice::Kind::START}},
    {"reconnecting", {Notice::Kind::RECONNECTING}},
    {"loading", {Notice::Kind::LOADING}},
    {"choose a screen", {Notice::Kind::CHOOSE_SCREEN, "408888"}},
};
const std::pair<int, int> NOTICE_SIZES[] = {{320, 480}, {480, 320}, {480, 480}, {720, 720}, {800, 480}, {240, 240}, {240, 320}, {320, 240}, {1024, 600}};

bool isInside(const Area& inner, const Area& outer) {
    return inner.x >= outer.x && inner.y >= outer.y && inner.x + inner.width <= outer.x + outer.width &&
        inner.y + inner.height <= outer.y + outer.height;
}

bool isApart(const Area& one, const Area& other) {
    return one.x + one.width <= other.x || other.x + other.width <= one.x || one.y + one.height <= other.y || other.y + other.height <= one.y;
}

/** The whole text is on the glass, with all its letters, and nothing is in its way. */
void checkLayout(const NoticeLayout& layout, const std::string& name, int width, int height) {
    constexpr int MARGIN = 8;
    const Area safe{MARGIN, MARGIN, width - 2 * MARGIN, height - 2 * MARGIN};
    check(layout.fits, name + " fits");
    std::vector<Part> texts;
    for (const Part& part : layout.parts) {
        bool isGlass = part.area.width == width && part.area.height == height;
        check(isGlass || isInside(part.area, safe), name + " keeps away from the edge");
        if (part.kind != Part::Kind::TEXT) {
            // A box holds a text or leaves it alone, but does not cut through it.
            for (const Part& text : layout.parts) {
                if (text.kind == Part::Kind::TEXT) check(isInside(text.area, part.area) || isApart(text.area, part.area), name + " has no text over an edge");
            }
            continue;
        }
        for (char letter : part.words) check(findLetter(*part.font, letter) != nullptr, name + " has the letter " + letter);
        for (const Part& other : texts) check(isApart(part.area, other.area), name + " has no text over another");
        texts.push_back(part);
    }
    check(!texts.empty(), name + " says something");
    bool hasLogo = std::any_of(layout.parts.begin(), layout.parts.end(), [](const Part& part) { return part.kind == Part::Kind::LOGO; });
    check(hasLogo, name + " has the logo");
}

void testNotices() {
    for (const auto& size : NOTICE_SIZES) {
        for (const auto& known : NOTICES) {
            std::string name = std::string(known.first) + " at " + std::to_string(size.first) + "x" + std::to_string(size.second);
            checkLayout(layOut(known.second, size.first, size.second), name, size.first, size.second);
            // This one is only ever on a page.
            if (isMark(known.second)) continue;
            SimulatedHardware hardware(size.first, size.second, [] { return int64_t{0}; });
            drawNotice(&hardware, size.first, size.second, known.second);
            check(hardware.pixelsShown == int64_t{size.first} * size.second, name + " is drawn once, over the whole glass");
        }
    }
    // On the smallest glass that a hello can have not everything fits, but nothing is drawn outside it.
    for (const auto& known : NOTICES) {
        SimulatedHardware hardware(120, 120, [] { return int64_t{0}; });
        drawNotice(&hardware, 120, 120, known.second);
        if (isMark(known.second)) continue;
        check(hardware.pixelsShown == 120 * 120, std::string(known.first) + " is drawn at 120x120");
    }
}

void testNoticeClock() {
    for (const auto& size : NOTICE_SIZES) {
        std::string name = " at " + std::to_string(size.first) + "x" + std::to_string(size.second);
        SimulatedHardware hardware(size.first, size.second, [] { return int64_t{0}; });
        SimulatedHardware fresh(size.first, size.second, [] { return int64_t{0}; });
        Notice notice{Notice::Kind::CODE, "408888", "", 120, 120};
        drawNotice(&hardware, size.first, size.second, notice);
        for (int left : {119, 100, 99, 60, 59, 10, 9, 1, 0}) {
            notice.secondsLeft = left;
            hardware.pixelsShown = 0;
            drawClock(&hardware, size.first, size.second, notice);
            check(hardware.pixelsShown < size.first * size.second / 6, "only the time is drawn again" + name);
            drawNotice(&fresh, size.first, size.second, notice);
            check(hardware.glass == fresh.glass, "the time leaves nothing behind" + name);
        }
    }
}

/** Turned, a notice is what it is on a glass of that shape, seen from the side. */
void testTurnedNotices() {
    constexpr int DEGREES = 90;
    for (const auto& size : NOTICE_SIZES) {
        for (int quarters = 1; quarters < mirror::QUARTERS; quarters++) {
            Turn turn(quarters * DEGREES, size.first, size.second);
            for (const auto& known : NOTICES) {
                std::string name = std::string(known.first) + " at " + std::to_string(size.first) + "x" + std::to_string(size.second) + ", turned by " + std::to_string(quarters);
                SimulatedHardware upright(turn.width, turn.height, [] { return int64_t{0}; });
                SimulatedHardware hardware(size.first, size.second, [] { return int64_t{0}; });
                drawNotice(&upright, turn.width, turn.height, known.second);
                drawNotice(&hardware, size.first, size.second, known.second, quarters);
                Picture expected;
                turn.toGlass(upright.glass, &expected);
                check(hardware.glass == expected, name);
                if (known.second.secondsInAll == 0) continue;
                Notice later = known.second;
                later.secondsLeft--;
                hardware.pixelsShown = 0;
                drawClock(&hardware, size.first, size.second, later, quarters);
                check(hardware.pixelsShown < size.first * size.second / 6, "only the time is drawn again, " + name);
                drawNotice(&upright, turn.width, turn.height, later);
                turn.toGlass(upright.glass, &expected);
                check(hardware.glass == expected, "the time leaves nothing behind, " + name);
            }
        }
    }
}

void testNoticeOverPage() {
    World world;
    world.plugIn(320, 480);
    world.run(8000);
    // The add-on here sends none, so this is what the bridge says about that.
    Picture page = world.hardware->glass;
    check(world.hardware->frame > 0, "the bridge has drawn on the glass");
    world.bridge.reset();
    // The glass as it has to look with the mark of [notice] on the page.
    auto isOnlyChangedBy = [&](const Notice& notice) {
        SimulatedHardware expected(320, 480, [] { return int64_t{0}; });
        expected.glass = page;
        drawNotice(&expected, 320, 480, notice);
        return expected.glass != page && world.hardware->glass == expected.glass;
    };
    world.run(3000);
    check(world.hardware->glass == page, "a short drop shows nothing");
    world.run(3000);
    check(isOnlyChangedBy({Notice::Kind::RECONNECTING}), "a longer one shows a small mark on the page");
    world.hardware->network.clear();
    world.run(7000);
    check(isOnlyChangedBy({Notice::Kind::RECONNECTING}), "also without a network");
    world.hardware->network = "192.168.1.50";
    world.run(4000);
    SimulatedHardware fresh(320, 480, [] { return int64_t{0}; });
    drawNotice(&fresh, 320, 480, {Notice::Kind::CONNECTING, "192.168.1.50"});
    check(world.hardware->glass == fresh.glass, "after fifteen seconds that takes the whole glass, with the address");
    world.hardware->network.clear();
    world.run(100);
    world.hardware->ownNetwork = {"PANEL-12AB34", "ABCDEFGH2345"};
    world.run(100);
    drawNotice(&fresh, 320, 480, {Notice::Kind::HOTSPOT, "PANEL-12AB34", "ABCDEFGH2345"});
    check(world.hardware->glass == fresh.glass, "setting up the network takes the whole glass");
    world.hardware->ownNetwork = {};
    world.run(100);
    drawNotice(&fresh, 320, 480, {Notice::Kind::OFFLINE});
    check(world.hardware->glass == fresh.glass, "and leaves nothing behind");
    world.hardware->network = "192.168.1.50";
    world.startBridge();
    world.run(8000);
    check(world.hardware->glass == page, "the whole page is back with the bridge");
}

}  // namespace

int main() {
    std::signal(SIGPIPE, SIG_IGN);
    std::ifstream file(MIRROR_FONT_PATH, std::ios::binary);
    std::vector<uint8_t> font((std::istreambuf_iterator<char>(file)), std::istreambuf_iterator<char>());
    panelSetFont(font.data(), font.size());
    const std::pair<const char*, void (*)()> tests[] = {
        {"sizes", testSizes},
        {"kinds of screen", testKinds},
        {"hellos", testHellos},
        {"versions", testVersions},
        {"notices", testNotices},
        {"the time on a notice", testNoticeClock},
        {"a notice over a page", testNoticeOverPage},
        {"turned notices", testTurnedNotices},
        {"older firmware", testOldFirmware},
    };
    for (const auto& test : tests) {
        int before = failures;
        test.second();
        std::cout << (failures == before ? "passed: " : "FAILED: ") << test.first << std::endl;
    }
    return failures == 0 ? 0 : 1;
}
