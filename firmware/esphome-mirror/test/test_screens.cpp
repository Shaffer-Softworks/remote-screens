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
    World() {
        BridgeSettings settings;
        settings.server = "127.0.0.1:" + std::to_string(addon.port);
        settings.deviceId = "test";
        settings.key = testKey();
        bridge = std::make_unique<Bridge>(settings, PanelPairing{});
        bridge->nowMs = [this] { return nowUs / 1000; };
        bridge->log = [this](const std::string& line) { log += line + "\n"; };
        bridge->boardAddress = [this] { return boardPort == 0 ? "" : "127.0.0.1:" + std::to_string(boardPort); };
        bridge->savePairing = [](const PanelPairing&) {};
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
            bridge->step(0);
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
    check(world.log.find("480x480, round, no touch, version 2") != std::string::npos, "the bridge hears that it is round, without touch");
    world.hardware->touch(true, 10, 10);
    world.run(100);
    check(world.log.find("something unexpected") != std::string::npos, "a touch from a board without touch is not believed");
}

std::vector<uint8_t> written(const mirror::Hello& hello) {
    std::vector<uint8_t> bytes(hello.bytes());
    mirror::putHello(bytes.data(), hello);
    return bytes;
}

mirror::Hello helloOf(int width, int height, uint8_t version = mirror::VERSION) {
    mirror::Hello hello;
    hello.version = version;
    hello.width = width;
    hello.height = height;
    return hello;
}

void testHellos() {
    mirror::Hello got;
    auto isTaken = [&](const std::vector<uint8_t>& bytes) { return mirror::takeHello(bytes.data(), bytes.size(), &got); };
    check(isTaken(written(helloOf(320, 480))) && got.width == 320 && got.height == 480 && got.hasTouch, "a good hello is taken");
    check(isTaken(written(helloOf(320, 480, mirror::OLDEST_VERSION))) && got.hasTouch, "so is one of the oldest version");
    for (const auto& size : {std::pair<int, int>{0, 0}, {119, 480}, {320, 119}, {1025, 480}, {320, 1025}, {65535, 65535}}) {
        check(!isTaken(written(helloOf(size.first, size.second))), "a screen of " + std::to_string(size.first) + "x" + std::to_string(size.second) + " is refused");
    }
    const std::vector<uint8_t> good = written(helloOf(320, 480));
    size_t first = mirror::Hello::FIRST_BYTES;
    const std::pair<size_t, uint8_t> damages[] = {{0, 'X'}, {4, 0}, {4, 1}, {4, 3}, {first, 0}, {first, 2}, {first + 1, 2}, {first + 2, 2}};
    for (const auto& damage : damages) {
        std::vector<uint8_t> bytes = good;
        bytes[damage.first] = damage.second;
        check(!isTaken(bytes), "byte " + std::to_string(damage.first) + " cannot be " + std::to_string(damage.second));
    }
    for (size_t size = 0; size < good.size(); size++) {
        check(!isTaken({good.begin(), good.begin() + static_cast<std::ptrdiff_t>(size)}), "a hello of " + std::to_string(size) + " bytes is refused");
    }
}

/** Answers the bridge as a board would, with [hello], and gives what the bridge says of it. */
std::string answer(const mirror::Hello& hello) {
    World world;
    Door board;
    world.boardPort = board.port;
    for (int round = 0; round < 50 && !board.opened(); round++) world.run(10);
    if (!check(board.client >= 0, "the bridge calls the board")) return "";
    std::vector<uint8_t> bytes = written(hello);
    uint8_t header[mirror::HEADER_BYTES];
    mirror::putHeader(header, mirror::Kind::HELLO, bytes.size());
    board.say(std::string(header, header + sizeof(header)) + std::string(bytes.begin(), bytes.end()));
    world.run(50);
    std::string proof = board.heard();
    if (proof.size() != mirror::HEADER_BYTES + mirror::NONCE_BYTES + mirror::MAC_BYTES) return world.log;
    mirror::Nonce nonce;
    std::memcpy(nonce.data(), proof.data() + mirror::HEADER_BYTES, nonce.size());
    mirror::Mac mac = mirror::boardProof(testKey(), hello, nonce);
    mirror::putHeader(header, mirror::Kind::WELCOME, mac.size());
    board.say(std::string(header, header + sizeof(header)) + std::string(mac.begin(), mac.end()));
    world.run(50);
    return world.log;
}

void testVersions() {
    check(answer(helloOf(320, 480, mirror::OLDEST_VERSION)).find("320x480, version 1") != std::string::npos, "a board of the first version still works");
    check(answer(helloOf(480, 320)).find("480x320, version 2") != std::string::npos, "one of this version works");
    check(answer(helloOf(2000, 480)).find("cannot draw for") != std::string::npos, "one with too large a screen is refused");
    check(answer(helloOf(320, 480, 9)).find("cannot draw for") != std::string::npos, "one of a later version is refused");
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
    };
    for (const auto& test : tests) {
        int before = failures;
        test.second();
        std::cout << (failures == before ? "passed: " : "FAILED: ") << test.first << std::endl;
    }
    return failures == 0 ? 0 : 1;
}
