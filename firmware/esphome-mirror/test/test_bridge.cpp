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
#include <numeric>
#include <random>

#include "bridge.h"
#include "notice.h"
#include "simulated_hardware.h"

/** Runs the bridge, a small stand-in for the add-on and the board's own loop together, with one clock for all. */
namespace {

int failures = 0;

bool check(bool passed, const std::string& what) {
    if (!passed) {
        failures++;
        std::cerr << "FAILED: " << what << std::endl;
    }
    return passed;
}

std::vector<uint8_t> readFile(const std::string& path) {
    std::ifstream file(path, std::ios::binary);
    return std::vector<uint8_t>((std::istreambuf_iterator<char>(file)), std::istreambuf_iterator<char>());
}

std::string base64(const std::vector<uint8_t>& bytes) {
    static constexpr char DIGITS[] = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    std::string text;
    for (size_t index = 0; index < bytes.size(); index += 3) {
        uint32_t group = static_cast<uint32_t>(bytes[index]) << 16;
        if (index + 1 < bytes.size()) group |= static_cast<uint32_t>(bytes[index + 1]) << 8;
        if (index + 2 < bytes.size()) group |= bytes[index + 2];
        text += DIGITS[group >> 18 & 63];
        text += DIGITS[group >> 12 & 63];
        text += index + 1 < bytes.size() ? DIGITS[group >> 6 & 63] : '=';
        text += index + 2 < bytes.size() ? DIGITS[group & 63] : '=';
    }
    return text;
}

int listenLocally(int* port) {
    int handle = socket(AF_INET, SOCK_STREAM, 0);
    sockaddr_in here = {};
    here.sin_family = AF_INET;
    here.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    socklen_t size = sizeof(here);
    if (bind(handle, reinterpret_cast<sockaddr*>(&here), size) != 0 || listen(handle, 4) != 0) return -1;
    getsockname(handle, reinterpret_cast<sockaddr*>(&here), &size);
    *port = ntohs(here.sin_port);
    fcntl(handle, F_SETFL, O_NONBLOCK);
    return handle;
}

int connectLocally(int port) {
    int handle = socket(AF_INET, SOCK_STREAM, 0);
    sockaddr_in there = {};
    there.sin_family = AF_INET;
    there.sin_port = htons(static_cast<uint16_t>(port));
    there.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    if (connect(handle, reinterpret_cast<sockaddr*>(&there), sizeof(there)) != 0) return -1;
    fcntl(handle, F_SETFL, O_NONBLOCK);
    return handle;
}

/** The add-on's side of the WebSocket. */
class FakeServer {
public:
    FakeServer() { listener = listenLocally(&port); }
    ~FakeServer() {
        drop();
        close(listener);
    }

    void step() {
        if (client < 0) {
            client = accept(listener, nullptr, nullptr);
            if (client < 0) return;
            fcntl(client, F_SETFL, O_NONBLOCK);
        }
        char bytes[4096];
        ssize_t count = recv(client, bytes, sizeof(bytes), 0);
        if (count == 0) {
            drop();
            return;
        }
        if (count > 0) in.append(bytes, static_cast<size_t>(count));
        if (!isUpgraded) {
            size_t end = in.find("\r\n\r\n");
            if (end == std::string::npos) return;
            check(in.rfind("GET /player HTTP/1.1\r\n", 0) == 0, "the bridge asks for the player socket");
            in.erase(0, end + 4);
            isUpgraded = true;
            raw("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n\r\n");
        }
        while (takeFrame()) {
        }
    }

    void raw(const std::string& bytes) {
        size_t at = 0;
        while (at < bytes.size()) {
            ssize_t count = send(client, bytes.data() + at, bytes.size() - at, 0);
            if (count > 0) at += static_cast<size_t>(count);
            else if (errno != EAGAIN) return;
        }
    }

    static std::string frame(int first, const std::string& payload) {
        std::string out(1, static_cast<char>(first));
        if (payload.size() < 126) return out + static_cast<char>(payload.size()) + payload;
        out += static_cast<char>(127);
        for (int shift = 56; shift >= 0; shift -= 8) out += static_cast<char>(static_cast<uint64_t>(payload.size()) >> shift);
        return out + payload;
    }

    void say(const std::string& json) { raw(frame(0x81, json)); }

    void drop() {
        if (client >= 0) close(client);
        client = -1;
        isUpgraded = false;
        in.clear();
    }

    /** What came since the last call, with [part] in it. */
    int took(const std::string& part) {
        auto count = std::count_if(messages.begin(), messages.end(), [&](const std::string& text) { return text.find(part) != std::string::npos; });
        messages.clear();
        return static_cast<int>(count);
    }

    int port = 0;
    int pongs = 0;
    std::vector<std::string> messages;

private:
    bool takeFrame() {
        if (in.size() < 6) return false;
        auto byte = [&](size_t index) { return static_cast<uint8_t>(in[index]); };
        size_t length = byte(1) & 0x7F;
        size_t head = 2;
        if (length == 127) {
            if (in.size() < 14) return false;
            length = 0;
            for (size_t index = 2; index < 10; index++) length = length << 8 | byte(index);
            head = 10;
        }
        if (in.size() < head + 4 + length) return false;
        check((byte(1) & 0x80) != 0, "the bridge masks what it sends");
        std::string payload;
        for (size_t index = 0; index < length; index++) payload += static_cast<char>(byte(head + 4 + index) ^ byte(head + index % 4));
        int code = byte(0) & 0x0F;
        in.erase(0, head + 4 + length);
        if (code == 1) messages.push_back(payload);
        if (code == 9) raw(frame(0x8A, payload));
        if (code == 10) pongs++;
        return true;
    }

    int listener = -1;
    int client = -1;
    bool isUpgraded = false;
    std::string in;
};

constexpr char KEY[] = "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff";
constexpr char OTHER_KEY[] = "10112233445566778899aabbccddeeff00112233445566778899aabbccddeeff";

mirror::Key keyOf(const char* text) {
    mirror::Key key;
    check(mirror::readKey(text, &key), "the key is read");
    return key;
}

struct Pages {
    std::vector<uint8_t> bytes;
    PanelDocument document;
    explicit Pages(const char* path) : bytes(readFile(path)) {
        std::string error;
        check(document.load(bytes.data(), bytes.size(), &error), "the test page loads " + error);
        document.layout();
    }

    /** A place that runs an action starting with [prefix]. */
    std::pair<int, int> find(const std::string& prefix) {
        document.layout();
        for (int y = 2; y < document.height; y += 4) {
            for (int x = 2; x < document.width; x += 4) {
                if (document.hit(static_cast<float>(x), static_cast<float>(y)).rfind(prefix, 0) == 0) return {x, y};
            }
        }
        check(false, "the test page has " + prefix);
        return {0, 0};
    }

    /** The page drawn afresh by the panel's own code, as 16-bit pixels. */
    Picture direct(int page) const {
        PanelDocument fresh;
        std::string error;
        fresh.load(bytes.data(), bytes.size(), &error);
        fresh.setVar("page", "int", std::to_string(page));
        fresh.layout();
        fresh.dirty = PanelRect{0, 0, fresh.width, fresh.height};
        std::vector<uint32_t> pixels(static_cast<size_t>(fresh.width) * static_cast<size_t>(fresh.height), 0xFF000000u);
        PanelFrame frame;
        check(panelPaint(&fresh, pixels.data(), fresh.width, fresh.height, "", &frame), "the direct drawing works");
        Picture picture;
        for (uint32_t pixel : pixels) {
            picture.push_back(static_cast<uint16_t>((pixel & 0xF8) << 8 | (pixel >> 5 & 0x7E0) | (pixel >> 19 & 0x1F)));
        }
        return picture;
    }
};

struct World {
    /** With a page turned by [rotation], the glass has the shape that the test page then fits. */
    explicit World(const char* boardKey = KEY, int rotation = 0, const char* path = MIRROR_PAGES_PATH)
        : pages(path),
          rotation(rotation),
          width(rotation % 180 == 0 ? pages.document.width : pages.document.height),
          height(rotation % 180 == 0 ? pages.document.height : pages.document.width),
          hardware(width, height, [this] { return nowUs; }),
          loop(std::make_unique<BoardLoop>(&hardware, keyOf(boardKey), width, height)) {
        check(loop->listenOn(0, true), "the board listens");
        boardPort = loop->port();
        startBridge();
    }

    void startBridge() {
        BridgeSettings settings;
        settings.server = "127.0.0.1:" + std::to_string(server.port);
        settings.deviceId = "test";
        settings.key = keyOf(KEY);
        settings.width = width;
        settings.height = height;
        settings.rotation = rotation;
        settings.correction = correction;
        bridge = std::make_unique<Bridge>(settings, saved);
        bridge->nowMs = [this] { return nowUs / 1000; };
        bridge->log = [this](const std::string& line) { log.push_back(line); };
        bridge->boardAddress = [this] { return "127.0.0.1:" + std::to_string(boardPort); };
        bridge->savePairing = [this](const PanelPairing& pairing) { saved = pairing; };
        bridge->board.onStatus = [this](BoardStatus next) { status = next; };
        bridge->board.onKey = [](const mirror::Key&) {};
        bridge->begin();
    }

    void step() {
        if (bridge != nullptr) bridge->step(0);
        if (loop != nullptr) loop->step(1);
        server.step();
        nowUs += 10 * 1000;
    }

    bool until(const std::function<bool()>& isDone, const std::string& what, int limitMs = 20 * 1000) {
        int64_t end = nowUs + int64_t{limitMs} * 1000;
        while (nowUs < end) {
            if (isDone()) return true;
            step();
        }
        return check(isDone(), what);
    }

    void run(int milliseconds) {
        int64_t end = nowUs + int64_t{milliseconds} * 1000;
        while (nowUs < end) step();
    }

    /** The glass with [notice] on it, turned as the page is. */
    Picture wait(const Notice& notice) const {
        Turn turn(rotation, width, height);
        SimulatedHardware upright(turn.width, turn.height, [] { return int64_t{0}; });
        drawNotice(&upright, turn.width, turn.height, notice);
        Picture glass;
        turn.toGlass(upright.glass, &glass);
        return glass;
    }

    void sendPage() {
        server.say("{\"type\":\"document\",\"slot\":\"main\",\"revision\":7,\"data\":\"" + base64(pages.bytes) + "\"}");
    }

    /** The bridge greets the add-on again once it knows that the board can scroll. A page for the first greeting is lost. */
    bool greets(const std::string& at = "") {
        return until([&] { return server.took("\"panelScroll\"") > 0; }, "the bridge says hello, and that the panel scrolls" + at);
    }

    /** Connects everything, with the page on the glass. */
    bool begin() {
        if (!greets()) return false;
        server.say("{\"type\":\"welcome\",\"token\":\"secret\",\"serverId\":\"server\"}");
        sendPage();
        return until([&] { return hardware.glass == pages.direct(0); }, "the first page is on the glass, exactly as drawn directly");
    }

    bool hasLogged(const std::string& part) const {
        return std::any_of(log.begin(), log.end(), [&](const std::string& line) { return line.find(part) != std::string::npos; });
    }

    int64_t nowUs = 1000 * 1000;
    Pages pages;
    const int rotation;
    const int width;
    const int height;
    SimulatedHardware hardware;
    std::unique_ptr<BoardLoop> loop;
    int boardPort = 0;
    FakeServer server;
    std::unique_ptr<Bridge> bridge;
    PanelPairing saved;
    Correction correction;
    BoardStatus status = BoardStatus::OFFLINE;
    std::vector<std::string> log;
};

std::string hex(const mirror::Mac& mac) {
    std::string text;
    for (uint8_t part : mac) {
        text += "0123456789abcdef"[part >> 4];
        text += "0123456789abcdef"[part & 15];
    }
    return text;
}

void testProofs() {
    // Made with Python's hmac module.
    mirror::Key key = keyOf(KEY);
    std::string longer(200, 'a');
    auto of = [&](const std::string& text) { return hex(mirror::hmac(key, reinterpret_cast<const uint8_t*>(text.data()), text.size())); };
    check(of("") == "49f7d87dba406288bff865eea0fa16ad9ebdadd0d9868b9b9f478b3f7ca15624", "HMAC of nothing");
    check(of("what do ya want for nothing?") == "f88728429bfc49fe0469e1c1680d4a0296fa44aec2669416a3bd4aede19edcdb", "HMAC of a sentence");
    check(of(longer) == "71ce7d7fb4ca9cfa74ac0aa83f61182d994daeba722cc5e574c18a7b79baded9", "HMAC of several blocks");
    check(of(longer.substr(0, 55)) == "f20f233c019063072dcbf2b85684588c2d29e6940b7847c9ec2d18984c6c9981", "HMAC that just fits its padding");
    check(of(longer.substr(0, 56)) == "1ffd761edffd928c301e32315583781a642541cb4f760acff90b805563673547", "HMAC that just does not");
    mirror::Hello hello;
    mirror::Nonce nonce{};
    check(mirror::bridgeProof(key, hello, nonce) != mirror::boardProof(key, hello, nonce), "a proof cannot be sent back");
    mirror::Hello other = hello;
    other.nonce[0] = 1;
    check(mirror::bridgeProof(key, hello, nonce) != mirror::bridgeProof(key, other, nonce), "a proof is for one connection");
    mirror::Key ignored;
    check(!mirror::readKey("", &ignored) && !mirror::readKey(std::string(64, '0'), &ignored), "no key and an all-zero key are refused");
    check(!mirror::readKey(std::string(63, 'a'), &ignored) && !mirror::readKey(std::string(64, 'g'), &ignored), "a wrong key text is refused");
}

void testPacking() {
    std::mt19937 random(1);
    std::vector<uint8_t> packed(mirror::STRIP_BYTES);
    std::vector<uint8_t> back(mirror::STRIP_BYTES);
    for (int round = 0; round < 3000; round++) {
        std::vector<uint8_t> data(random() % mirror::STRIP_BYTES + 1);
        uint32_t variety = 1u << random() % 9;
        uint32_t run = 1 + random() % 40;
        uint8_t value = 0;
        for (size_t index = 0; index < data.size(); index++) {
            if (random() % run == 0) value = static_cast<uint8_t>(random() % variety);
            data[index] = value;
        }
        size_t size = mirror::pack(data.data(), data.size(), packed.data(), data.size());
        if (size == 0) continue;
        bool isSame = mirror::unpack(packed.data(), size, back.data(), data.size()) == data.size() && std::equal(data.begin(), data.end(), back.begin());
        if (!check(isSame, "packed data comes back whole")) return;
        // Exactly sized copies, so that the sanitizer sees any step outside them.
        std::vector<uint8_t> damaged(packed.begin(), packed.begin() + static_cast<std::ptrdiff_t>(random() % size));
        std::vector<uint8_t> room(data.size());
        mirror::unpack(damaged.data(), damaged.size(), room.data(), room.size());
        damaged.assign(packed.begin(), packed.begin() + static_cast<std::ptrdiff_t>(size));
        for (int hit = 0; hit < 4; hit++) damaged[random() % size] = static_cast<uint8_t>(random());
        check(mirror::unpack(damaged.data(), damaged.size(), room.data(), room.size()) <= room.size(), "damaged data stays in its buffer");
        std::vector<uint8_t> tight(data.size() - 1);
        check(mirror::unpack(packed.data(), size, tight.data(), tight.size()) == 0, "data that does not fit is refused");
    }
}

void testChangedParts() {
    constexpr int WIDTH = 320;
    constexpr int HEIGHT = 470;
    std::mt19937 random(2);
    Picture before(WIDTH * HEIGHT);
    for (int round = 0; round < 200; round++) {
        Picture after = before;
        for (uint32_t spot = random() % 6; spot > 0; spot--) {
            int x = static_cast<int>(random() % WIDTH);
            int y = static_cast<int>(random() % HEIGHT);
            int right = std::min<int>(WIDTH, x + 1 + static_cast<int>(random() % 100));
            int bottom = std::min<int>(HEIGHT, y + 1 + static_cast<int>(random() % 100));
            for (int row = y; row < bottom; row++) {
                for (int column = x; column < right; column++) after[static_cast<size_t>(row * WIDTH + column)] = static_cast<uint16_t>(random());
            }
        }
        Picture glass = round % 10 == 0 ? Picture(before.size(), 0xABCD) : before;
        std::vector<int> times(before.size());
        for (const mirror::StripHead& strip : changedStrips(round % 10 == 0 ? Picture() : before, after, WIDTH, HEIGHT)) {
            if (!check(strip.fits(WIDTH, HEIGHT), "each strip fits")) return;
            for (int y = strip.y; y < strip.y + strip.height; y++) {
                for (int x = strip.x; x < strip.x + strip.width; x++) {
                    glass[static_cast<size_t>(y * WIDTH + x)] = after[static_cast<size_t>(y * WIDTH + x)];
                    times[static_cast<size_t>(y * WIDTH + x)]++;
                }
            }
        }
        if (!check(glass == after, "the strips make the new picture")) return;
        if (!check(*std::max_element(times.begin(), times.end()) <= 1, "no pixel is sent twice")) return;
        before = after;
    }
    check(changedStrips(before, before, WIDTH, HEIGHT).empty(), "nothing is sent for the same picture");
}

void testPageAndTaps() {
    World world;
    if (!world.begin()) return;
    check(world.saved.token == "secret", "the pairing is saved");
    world.hardware.pixelsShown = 0;
    auto lamp = world.pages.find("lamp|");
    world.hardware.touch(true, lamp.first, lamp.second);
    world.until([&] { return world.hardware.pixelsShown > 0; }, "the pressed tile lights up at once", 200);
    check(world.hardware.pixelsShown < world.width * world.height / 2, "only the tile is sent, not the page");
    check(world.hardware.glass != world.pages.direct(0), "the pressed tile looks different");
    world.step();
    check(world.server.took("\"action\"") == 1, "the tap reaches the add-on once");
    world.hardware.touch(false, lamp.first, lamp.second);
    world.until([&] { return world.hardware.glass == world.pages.direct(0); }, "the tile goes back after the release", 500);
    check(world.server.took("\"action\"") == 0, "a release does nothing more");
    world.hardware.touch(true, lamp.first, lamp.second);
    world.run(2500);
    check(world.hardware.glass == world.pages.direct(0), "a lost release does not leave the tile lit");
    world.server.raw(FakeServer::frame(0x89, "are you there"));
    world.run(100);
    check(world.server.pongs == 1, "a ping of the add-on is answered");
    check(world.hasLogged("after the touch"), "the time from the touch to the glass is logged");
}

/** Where a place on the upright page is on a glass that it hangs turned on. Not made from [Turn], which it checks. */
std::pair<int, int> onGlass(int degrees, int pageWidth, int pageHeight, int x, int y) {
    if (degrees == 90) return {pageHeight - 1 - y, x};
    if (degrees == 180) return {pageWidth - 1 - x, pageHeight - 1 - y};
    if (degrees == 270) return {y, pageWidth - 1 - x};
    return {x, y};
}

/** Fingers on a page that scrolls, on a glass that hangs in any of the four ways. */
void testSwipes() {
    for (int degrees : {0, 90, 180, 270}) {
        std::string at = " at " + std::to_string(degrees) + " degrees";
        World world(KEY, degrees, MIRROR_SCROLL_PATH);
        PanelDocument& page = world.pages.document;
        auto glassOf = [&] {
            page.layout();
            page.dirty = PanelRect{0, 0, page.width, page.height};
            std::vector<uint32_t> pixels(static_cast<size_t>(page.width) * static_cast<size_t>(page.height), 0xFF000000u);
            PanelFrame frame;
            panelPaint(&page, pixels.data(), page.width, page.height, "", &frame);
            Picture upright;
            for (uint32_t pixel : pixels) upright.push_back(static_cast<uint16_t>((pixel & 0xF8) << 8 | (pixel >> 5 & 0x7E0) | (pixel >> 19 & 0x1F)));
            Picture glass;
            Turn(degrees, world.width, world.height).toGlass(upright, &glass);
            return glass;
        };
        auto shows = [&](const std::string& what) { world.until([&] { return world.hardware.glass == glassOf(); }, what + at, 1000); };
        auto down = [&](int x, int y) {
            auto finger = onGlass(degrees, page.width, page.height, x, y);
            world.hardware.touch(true, finger.first, finger.second);
        };
        auto up = [&](int x, int y) {
            auto finger = onGlass(degrees, page.width, page.height, x, y);
            world.hardware.touch(false, finger.first, finger.second);
        };
        auto move = [&](int x, int y) {
            auto finger = onGlass(degrees, page.width, page.height, x, y);
            world.hardware.move(finger.first, finger.second);
        };
        if (!world.greets(at)) return;
        world.server.say("{\"type\":\"welcome\",\"token\":\"secret\",\"serverId\":\"server\"}");
        world.sendPage();
        shows("the page is there");
        world.server.took("");
        const int x = 60;
        const int y = 200;
        int column = page.scrollerAt(x, y, false, 1);
        int row = page.scrollerAt(x, 30, true, 1);

        // A swipe up, seen while the finger is still down, and once for each finger.
        down(x, y);
        world.run(60);
        check(world.hardware.glass != glassOf(), "the button lights up at once" + at);
        move(x, y - 14);
        move(x, y - 40);
        page.scroll(column, 1);
        shows("a swipe up shows what comes later");
        move(x, y - 120);
        up(x, y - 150);
        world.run(300);
        check(world.hardware.glass == glassOf(), "one swipe is one jump" + at);
        check(world.server.took("\"action\"") == 0, "a swipe presses nothing" + at);

        // A tap, on what is there now.
        std::string action = page.hit(x, 30);
        down(x, 30);
        world.run(100);
        check(world.server.took("\"action\"") == 0, "a tap waits for the finger to go" + at);
        up(x + 4, 33);
        world.run(100);
        check(world.server.took(action) == 1, "a tap lands where the finger is after a swipe" + at);
        world.run(300);
        check(world.hardware.glass == glassOf(), "the button goes back" + at);

        // The same page again, and a value, leave it where it is.
        world.sendPage();
        world.run(300);
        check(world.hardware.glass == glassOf(), "a page that is built again stays where it was" + at);

        // Fast, with only the release to go by.
        down(x, 60);
        up(x, 200);
        page.scroll(column, -1);
        shows("a swipe down goes back");

        // A touchscreen that feels pressure wanders under a finger that stays where it is.
        std::string wandered = page.hit(x, 130);
        down(x, 130);
        move(x + 9, 149);
        move(x - 15, 122);
        up(x + 12, 147);
        world.run(300);
        check(!wandered.empty() && world.server.took(wandered) == 1, "a tap that wanders a little is a tap" + at);
        check(world.hardware.glass == glassOf(), "and nothing moves" + at);

        // Sideways only in the row.
        down(x + 100, 30);
        up(x, 34);
        page.scroll(row, 1);
        shows("the row goes sideways");
        down(x + 100, 200);
        up(x, 200);
        world.run(300);
        check(world.hardware.glass == glassOf() && world.server.took("\"action\"") == 0, "the column does not" + at);

        // A slider takes the step where the finger lets go.
        page.scroll(column, 1);
        down(x, y);
        up(x, y - 60);
        shows("down to the slider");
        std::pair<int, int> slider = world.pages.find("sx|");
        std::string step = page.hit(200, static_cast<float>(slider.second + 20));
        down(slider.first, slider.second + 20);
        move(120, slider.second + 22);
        up(200, slider.second + 20);
        world.run(300);
        check(step.rfind("sx|", 0) == 0 && world.server.took(step) == 1, "a slider follows the finger" + at);

        // A finger that lands before the jump is on the glass was not aimed at what comes.
        down(x, y);
        up(x, y - 60);
        down(x, 40);
        up(x, 40);
        page.scroll(page.scrollerAt(x, y, false, 1), 1);
        world.run(400);
        check(world.hardware.glass == glassOf() && world.server.took("\"action\"") == 0, "a tap during a jump presses nothing" + at);
        check(world.hasLogged("touch ignored"), "and is logged" + at);

        // Another page starts at its top, and so does this one when it comes back.
        for (int next : {1, 0}) {
            std::pair<int, int> tab = world.pages.find("_|page|" + std::to_string(next));
            down(tab.first, tab.second);
            up(tab.first, tab.second);
            page.setVar("page", "int", std::to_string(next));
            page.resetScrolls();
            page.scrolls.clear();
            shows("page " + std::to_string(next) + " starts at its top");
        }
    }
}

// Made with the code from before there were abilities.
constexpr char OLD_PROOF[] = "d9ce014b7525ace4bd74c5f5473bdeb7de21e19a18f28afcb578761e051d339d";
constexpr char OLD_SESSION[] = "df39128b6e11d5858e09872448ff7d81e2dc12edcbb437b96acf487c9b649fe1";

/** A greeting without abilities is what the first boards of this version say. Its proof and keys must not change. */
void testOldGreeting() {
    mirror::Key key = keyOf(KEY);
    mirror::Nonce nonce{};
    nonce[3] = 9;
    mirror::Hello old;
    old.width = 320;
    old.height = 480;
    old.hasTouch = true;
    old.nonce[0] = 7;
    std::vector<uint8_t> said(old.size());
    mirror::putHello(said.data(), old);
    check(said.size() == mirror::Hello::BYTES, "it has the old length");
    mirror::Hello got;
    check(mirror::takeHello(said.data(), said.size(), &got) && !got.tellsMoves(), "it is taken, and tells no moves");
    check(hex(mirror::boardProof(key, got, nonce)) == OLD_PROOF, "its proof is as before");
    check(hex(mirror::sessionKeys(key, got, nonce).toBoard) == OLD_SESSION, "and so are its keys");

    mirror::Hello next = old;
    next.hasAbilities = true;
    next.abilities = mirror::Hello::TELLS_MOVES | 0x80;
    said.resize(next.size());
    mirror::putHello(said.data(), next);
    check(mirror::takeHello(said.data(), said.size(), &got) && got.tellsMoves() && got.abilities == next.abilities, "abilities are read, unknown ones too");
    check(mirror::boardProof(key, got, nonce) != mirror::boardProof(key, old, nonce), "and are part of the proof");
    said.push_back(0);
    check(!mirror::takeHello(said.data(), said.size(), &got), "a longer one is refused");
}

void testTouchDuringPageChange() {
    World world;
    if (!world.begin()) return;
    auto turn = world.pages.find("_|page|1");
    auto lamp = world.pages.find("lamp|");
    world.server.took("");
    // Both before the new page is on the glass: the second was aimed at a tile of the old one.
    world.hardware.touch(true, turn.first, turn.second);
    world.hardware.touch(false, turn.first, turn.second);
    world.hardware.touch(true, lamp.first, lamp.second);
    world.until([&] { return world.hardware.glass == world.pages.direct(1); }, "the tap turns the page");
    world.run(100);
    std::vector<std::string> said = world.server.messages;
    check(world.server.took("\"action\"") == 0, "a touch on the old page presses nothing");
    check(std::any_of(said.begin(), said.end(), [](const std::string& text) { return text.find("\"page\"") != std::string::npos; }), "the add-on hears of the page");
    check(world.hasLogged("touch ignored"), "the ignored touch is logged");
    // A new page from the add-on while a finger comes down.
    world.sendPage();
    world.hardware.touch(true, lamp.first, lamp.second);
    world.bridge->step(0);
    world.bridge->step(0);
    world.run(300);
    check(world.server.took("\"action\"") == 0, "a touch while a page arrives presses nothing");
    world.hardware.touch(true, lamp.first, lamp.second);
    world.run(100);
    check(world.server.took("\"action\"") == 1, "the next touch works, also when the new page looks the same");
}

void testDrops() {
    World world;
    if (!world.begin()) return;
    // The bridge restarts quickly.
    world.bridge.reset();
    world.run(1000);
    check(world.hardware.glass == world.pages.direct(0), "a short drop leaves the page alone");
    world.startBridge();
    world.server.drop();
    if (!world.begin()) return;
    check(world.saved.token == "secret", "the pairing is still there");
    // The bridge stays away.
    world.bridge.reset();
    world.server.drop();
    world.run(5000);
    check(world.hardware.glass != world.pages.direct(0), "a mark appears when the bridge stays away");
    world.run(11 * 1000);
    Picture connecting = world.hardware.glass;
    world.hardware.network.clear();
    world.run(100);
    check(world.hardware.glass != connecting, "without a network the notice is another one");
    world.hardware.network = "192.168.1.50";
    world.hardware.brightness = 0;
    world.hardware.touch(true, 5, 5);
    world.run(100);
    check(world.hardware.brightness == 100, "a touch lights a dark notice");
    world.startBridge();
    if (!world.begin()) return;
    // The board restarts, and forgets its picture.
    world.loop.reset();
    std::fill(world.hardware.glass.begin(), world.hardware.glass.end(), uint16_t{0});
    world.loop = std::make_unique<BoardLoop>(&world.hardware, keyOf(KEY), world.width, world.height);
    check(world.loop->listenOn(0, true), "the board listens again");
    world.boardPort = world.loop->port();
    world.until([&] { return world.hardware.glass == world.pages.direct(0); }, "the whole page is sent after the board restarts, at its new address");
    // The add-on goes away and comes back.
    world.server.drop();
    world.server.took("");
    world.until([&] { return world.server.took("\"token\":\"secret\"") > 0; }, "the bridge comes back to the add-on with its pairing");
    world.server.say("{\"type\":\"welcome\",\"serverId\":\"server\"}");
    world.run(500);
    check(world.hardware.glass == world.pages.direct(0), "the page stays");
}

void testSilence() {
    World world;
    if (!world.begin()) return;
    // A bridge that hangs: the connection is open, but nothing comes.
    auto bridge = std::move(world.bridge);
    world.run(7000);
    check(std::find(world.hardware.lines.begin(), world.hardware.lines.end(), "bridge dropped: silent") != world.hardware.lines.end(), "the board drops a silent bridge");
    world.bridge = std::move(bridge);
    world.run(2000);
    check(world.hardware.glass == world.pages.direct(0) && world.bridge->board.isReady(), "it is taken back when it goes on");
    world.log.clear();
    // A board that hangs.
    auto loop = std::move(world.loop);
    world.run(7000);
    check(world.hasLogged("board: silent"), "the bridge drops a silent board");
    world.loop = std::move(loop);
    world.run(8000);
    check(world.bridge->board.isReady(), "the bridge comes back to it");
    // Idle, both stay connected.
    world.log.clear();
    world.run(30 * 1000);
    for (const std::string& line : world.log) check(false, "nothing is dropped or sent while nothing happens: " + line);
}

void testStandby() {
    World world;
    if (!world.begin()) return;
    world.server.say("{\"type\":\"settings\",\"settings\":{\"brightness\":70,\"standbyMinutes\":1}}");
    world.until([&] { return world.hardware.brightness == 70; }, "the brightness of the add-on is used");
    world.run(61 * 1000);
    check(world.hardware.brightness == 0, "the panel goes to standby");
    check(world.server.took("\"awake\":false") == 1, "the add-on hears of it");
    auto lamp = world.pages.find("lamp|");
    world.hardware.touch(true, lamp.first, lamp.second);
    world.until([&] { return world.hardware.brightness == 70; }, "a touch wakes it", 200);
    world.run(50);
    check(world.server.took("\"action\"") == 0, "the touch that wakes it presses nothing");
}

/** The add-on sends the night's brightness when night begins, and the day's when it ends. */
void testNight() {
    World world;
    if (!world.begin()) return;
    const std::string day = "{\"type\":\"settings\",\"settings\":{\"brightness\":70,\"standbyMinutes\":1}}";
    const std::string night = "{\"type\":\"settings\",\"settings\":{\"brightness\":5,\"standbyMinutes\":1}}";
    world.server.say(day);
    world.until([&] { return world.hardware.brightness == 70; }, "by day it has the day's brightness");
    world.server.say(night);
    world.until([&] { return world.hardware.brightness == 5; }, "it dims when night begins");
    auto lamp = world.pages.find("lamp|");
    world.hardware.touch(true, lamp.first, lamp.second);
    world.until([&] { return world.server.took("lamp|") == 1; }, "a tap at night works as by day", 500);
    world.hardware.touch(false, lamp.first, lamp.second);
    world.run(100);
    check(world.hardware.brightness == 5, "and leaves it dimmed");
    world.run(61 * 1000);
    check(world.hardware.brightness == 0, "it goes to standby at night too");
    world.server.say(day);
    world.run(1000);
    check(world.hardware.brightness == 0, "the end of the night does not wake it");
    world.server.say(night);
    world.run(1000);
    world.hardware.touch(true, lamp.first, lamp.second);
    world.until([&] { return world.hardware.brightness == 5; }, "a touch wakes it to the night's brightness", 200);
}

void testTurn() {
    constexpr int GLASS_WIDTH = 32;
    constexpr int GLASS_HEIGHT = 48;
    std::mt19937 random(3);
    for (int degrees : {0, 90, 180, 270, 45}) {
        Turn turn(degrees, GLASS_WIDTH, GLASS_HEIGHT);
        bool isSideways = degrees == 90 || degrees == 270;
        check(turn.width == (isSideways ? GLASS_HEIGHT : GLASS_WIDTH) && turn.height == (isSideways ? GLASS_WIDTH : GLASS_HEIGHT), "a page on its side is wide");
        Picture page(GLASS_WIDTH * GLASS_HEIGHT);
        std::iota(page.begin(), page.end(), uint16_t{0});
        std::shuffle(page.begin(), page.end(), random);
        Picture glass;
        turn.toGlass(page, &glass);
        for (int y = 0; y < turn.height; y++) {
            for (int x = 0; x < turn.width; x++) {
                auto [glassX, glassY] = onGlass(degrees, turn.width, turn.height, x, y);
                bool isThere = glass[static_cast<size_t>(glassY * GLASS_WIDTH + glassX)] == page[static_cast<size_t>(y * turn.width + x)];
                mirror::Touch touch = turn.toPage({true, glassX, glassY, 9});
                bool isTouched = touch.isDown && touch.x == x && touch.y == y && touch.frame == 9;
                if (!check(isThere && isTouched, "each place of the page, corners too, is where it is seen, at " + std::to_string(degrees))) return;
            }
        }
    }
}

void testRotation() {
    for (int degrees : {90, 180, 270}) {
        std::string at = " at " + std::to_string(degrees) + " degrees";
        World world;
        if (!world.begin()) return;
        // The test page has one shape, so sideways the glass is the other way round.
        auto glassOf = [&](const Picture& page) {
            Picture glass;
            Turn(degrees, world.width, world.height).toGlass(page, &glass);
            return glass;
        };
        std::string wide = "\"widthDp\":" + std::to_string(degrees == 180 ? world.width : world.height);
        world.server.took("");
        world.bridge->rotate(degrees);
        std::string hello;
        bool isHeard = world.until([&] {
            for (const std::string& text : world.server.messages) {
                if (text.find("\"hello\"") != std::string::npos) hello = text;
            }
            return !hello.empty();
        }, "the add-on hears of it" + at);
        if (!isHeard) return;
        check(hello.find(wide) != std::string::npos, "it hears the new shape" + at + ": " + hello);
        check(hello.find("\"token\":\"secret\"") != std::string::npos, "the pairing stays" + at);
        check(world.bridge->board.isReady() && world.status == BoardStatus::CONNECTED, "the board stays connected" + at);
        world.server.say("{\"type\":\"welcome\",\"serverId\":\"server\"}");
        world.sendPage();
        if (degrees != 180) continue;
        world.until([&] { return world.hardware.glass == glassOf(world.pages.direct(0)); }, "the page is on the glass" + at);
        auto lamp = world.pages.find("lamp|");
        auto finger = onGlass(degrees, world.width, world.height, lamp.first, lamp.second);
        world.server.took("");
        world.hardware.pixelsShown = 0;
        world.hardware.touch(true, finger.first, finger.second);
        world.until([&] { return world.hardware.pixelsShown > 0; }, "the tile lights up" + at, 200);
        check(world.hardware.pixelsShown < world.width * world.height / 2, "only the tile is sent" + at);
        world.step();
        check(world.server.took("lamp|") == 1, "the tap reaches the tile under the finger" + at);
        world.hardware.touch(false, finger.first, finger.second);
        world.until([&] { return world.hardware.glass == glassOf(world.pages.direct(0)); }, "the tile goes back" + at, 500);
        world.server.took("");
        world.bridge->rotate(degrees);
        world.run(500);
        check(world.server.took("\"hello\"") == 0, "the same rotation again changes nothing");
        world.bridge->rotate(0);
        world.until([&] { return world.server.took("\"hello\"") > 0; }, "it turns back");
        world.server.say("{\"type\":\"welcome\",\"serverId\":\"server\"}");
        world.sendPage();
        world.until([&] { return world.hardware.glass == world.pages.direct(0); }, "the page is upright again");
    }
}

/** The page is as wide as the glass is high, so the whole of it is seen, and each corner can be touched. */
void testSideways() {
    for (int degrees : {90, 270}) {
        World world(KEY, degrees);
        std::string at = " at " + std::to_string(degrees) + " degrees";
        auto isShown = [&] {
            Picture glass;
            Turn(degrees, world.hardware.width, world.pages.document.width).toGlass(world.pages.direct(0), &glass);
            return world.hardware.glass == glass;
        };
        if (!world.greets(at)) return;
        world.server.say("{\"type\":\"welcome\",\"token\":\"secret\",\"serverId\":\"server\"}");
        world.sendPage();
        if (!world.until(isShown, "a page on its side is on the glass" + at)) return;
        auto lamp = world.pages.find("lamp|");
        auto finger = onGlass(degrees, world.pages.document.width, world.pages.document.height, lamp.first, lamp.second);
        world.server.took("");
        world.hardware.touch(true, finger.first, finger.second);
        world.run(50);
        check(world.server.took("lamp|") == 1, "the tap reaches the tile under the finger" + at);
        world.hardware.touch(false, finger.first, finger.second);
        world.until(isShown, "the tile goes back" + at, 500);
    }
}

/** While a page is on its way the glass keeps the one it has, and says something only when that takes long. */
void testWaiting() {
    World world;
    if (!world.begin()) return;
    const Picture page = world.hardware.glass;
    auto isUntouched = [&](int milliseconds) {
        world.hardware.pixelsShown = 0;
        world.run(milliseconds);
        return world.hardware.pixelsShown == 0 && world.hardware.glass == page;
    };
    // The bridge starts again, as with an update of the add-on.
    world.hardware.brightness = 7;
    world.bridge.reset();
    world.server.drop();
    world.startBridge();
    world.until([&] { return world.status == BoardStatus::CONNECTED; }, "the board is back");
    check(isUntouched(4500), "without a page nothing is drawn");
    check(world.hardware.brightness == 7, "and the light stays as it is");
    world.server.took("");
    world.hardware.touch(true, 50, 50);
    world.run(100);
    world.hardware.touch(false, 50, 50);
    world.run(1000);
    check(world.server.took("\"action\"") == 0, "a tap on the old page does nothing");
    check(world.hardware.glass == world.wait({Notice::Kind::LOADING}), "after five seconds it says that the page is loading");
    check(world.hardware.brightness == 100, "with light to read it");
    world.server.say("{\"type\":\"welcome\",\"serverId\":\"server\"}");
    world.sendPage();
    world.until([&] { return world.hardware.glass == page; }, "until the page is there");

    // The board connects again to a bridge that has the page.
    world.loop.reset();
    std::fill(world.hardware.glass.begin(), world.hardware.glass.end(), uint16_t{0});
    world.loop = std::make_unique<BoardLoop>(&world.hardware, keyOf(KEY), world.width, world.height);
    world.loop->listenOn(0, true);
    world.boardPort = world.loop->port();
    world.until([&] { return world.hardware.glass == page; }, "then the page comes at once", 3000);

    // The add-on takes the screen away, and gives another one before anybody can notice.
    world.server.say("{\"type\":\"welcome\",\"pairingCode\":\"123456\",\"serverId\":\"server\"}");
    check(isUntouched(3000), "a code is not shown at once");
    world.sendPage();
    check(isUntouched(8000), "nor after the next page came");

    for (int degrees : {90, 180, 270}) {
        World turned;
        if (!turned.begin()) return;
        Picture before = turned.hardware.glass;
        turned.hardware.pixelsShown = 0;
        turned.bridge->rotate(degrees);
        turned.run(4000);
        check(turned.hardware.pixelsShown == 0 && turned.hardware.glass == before, "turning keeps the page until the next one is there");
    }
    World sideways(KEY, 90);
    sideways.until([&] { return sideways.status == BoardStatus::CONNECTED; }, "a turned board connects");
    sideways.run(6000);
    check(sideways.hardware.glass == sideways.wait({Notice::Kind::LOADING}), "the message is turned as the page is");
}

void testRefusal() {
    World world;
    for (int round = 0; round < 3; round++) {
        if (!world.greets()) return;
        world.server.raw(FakeServer::frame(0x88, "\x03\xf0"));
        world.run(100);
        world.server.drop();
    }
    Picture refused = world.hardware.glass;
    world.until([&] { return world.server.took("\"hello\"") > 0; }, "the bridge keeps trying");
    world.server.say("{\"type\":\"welcome\",\"pairingCode\":\"123456\",\"serverId\":\"server\"}");
    world.run(6000);
    check(world.hardware.glass != refused, "a pairing code is shown");
    check(world.hardware.glass == world.wait({Notice::Kind::CHOOSE_SCREEN, "123456"}), "with what to do with it");
    std::string whole = "{\"type\":\"document\",\"slot\":\"main\",\"revision\":7,\"data\":\"" + base64(world.pages.bytes) + "\"}";
    // In fragments, with a ping in between.
    world.server.raw(FakeServer::frame(0x01, whole.substr(0, 1000)) + FakeServer::frame(0x89, "") + FakeServer::frame(0x80, whole.substr(1000)));
    world.until([&] { return world.hardware.glass == world.pages.direct(0); }, "a page in fragments is put together");
    // Longer than any message may be.
    std::string head = "\x81\x7f";
    head += std::string(4, '\0') + std::string("\x7f\0\0\0", 4);
    world.server.raw(head);
    world.until([&] { return world.server.took("\"hello\"") > 0; }, "an oversized message ends the connection, and it comes back");
    check(world.hasLogged("server: a message is over the limit"), "and the log says why");
}

/** A screen with many pages is more than 256 KB, which was once too much. */
void testLargeScreen() {
    constexpr size_t PADDING_BYTES = 1024 * 1024;
    constexpr size_t PIECE_BYTES = 32 * 1024;
    World world;
    if (!world.greets()) return;
    world.server.say("{\"type\":\"welcome\",\"token\":\"secret\",\"serverId\":\"server\"}");
    std::string whole = FakeServer::frame(
        0x81,
        "{\"type\":\"document\",\"slot\":\"main\",\"revision\":7,\"padding\":\"" + std::string(PADDING_BYTES, 'x') + "\",\"data\":\"" +
            base64(world.pages.bytes) + "\"}"
    );
    for (size_t at = 0; at < whole.size() && !world.hasLogged("connection lost"); at += PIECE_BYTES) {
        world.server.raw(whole.substr(at, PIECE_BYTES));
        world.step();
    }
    world.until([&] { return world.hardware.glass == world.pages.direct(0); }, "a large screen is on the glass", 3000);
    check(!world.hasLogged("connection lost"), "over the same connection");
}

/** A stranger, or a broken bridge, at the board's door. */
struct Visitor {
    explicit Visitor(World* world) : world(world), handle(connectLocally(world->boardPort)) {}
    ~Visitor() { close(handle); }

    void say(const std::vector<uint8_t>& bytes) const {
        size_t at = 0;
        while (at < bytes.size()) {
            ssize_t count = send(handle, bytes.data() + at, bytes.size() - at, 0);
            if (count > 0) at += static_cast<size_t>(count);
            else if (errno != EAGAIN) return;
            world->step();
        }
    }

    void say(mirror::Kind kind, const std::vector<uint8_t>& payload) { say(message(kind, payload)); }

    /** As it goes over the network: sealed, once the board let the visitor in. */
    std::vector<uint8_t> message(mirror::Kind kind, const std::vector<uint8_t>& payload) {
        std::vector<uint8_t> bytes(mirror::HEADER_BYTES + payload.size() + (isInside ? mirror::SEAL_BYTES : 0));
        mirror::putHeader(bytes.data(), kind, bytes.size() - mirror::HEADER_BYTES);
        std::copy(payload.begin(), payload.end(), bytes.begin() + mirror::HEADER_BYTES);
        if (isInside) check(cipher.seal(bytes.data(), bytes.data() + mirror::HEADER_BYTES, payload.size()), "the message is sealed");
        return bytes;
    }

    /** Whether the board closes the connection within [limitMs]. */
    bool isDropped(int limitMs) const {
        char bytes[512];
        for (int waited = 0; waited < limitMs; waited += 10) {
            world->step();
            ssize_t count = recv(handle, bytes, sizeof(bytes), 0);
            if (count == 0 || (count < 0 && errno != EAGAIN)) return true;
        }
        return false;
    }

    /** Proves that it has [key]. */
    void enter(const mirror::Key& key, uint8_t version = mirror::VERSION) {
        std::vector<uint8_t> got(mirror::HEADER_BYTES + mirror::Hello::FULL_BYTES);
        size_t count = 0;
        for (int round = 0; round < 100 && count < got.size(); round++) {
            world->step();
            ssize_t more = recv(handle, got.data() + count, got.size() - count, 0);
            if (more > 0) count += static_cast<size_t>(more);
        }
        mirror::Hello hello;
        check(mirror::takeHello(got.data() + mirror::HEADER_BYTES, mirror::Hello::FULL_BYTES, &hello), "the board says hello");
        hello.version = version;
        mirror::Nonce nonce{};
        mirror::Mac proof = mirror::bridgeProof(key, hello, nonce);
        std::vector<uint8_t> said(nonce.begin(), nonce.end());
        said.insert(said.end(), proof.begin(), proof.end());
        say(mirror::Kind::PROOF, said);
        isInside = cipher.begin(mirror::sessionKeys(key, hello, nonce).toBoard);
    }

    World* world;
    int handle;
    mirror::Cipher cipher;
    bool isInside = false;
};

std::vector<uint8_t> strip(int x, int y, int width, int height, mirror::Encoding encoding, size_t dataBytes) {
    std::vector<uint8_t> bytes(mirror::STRIP_HEAD_BYTES + dataBytes, 0x5A);
    mirror::putStripHead(bytes.data(), {x, y, width, height, encoding});
    return bytes;
}

void testStrangers() {
    World world;
    world.bridge.reset();
    world.run(50);
    Picture before = world.hardware.glass;
    auto isTouched = [&] { return world.hardware.glass != before; };
    check(Visitor(&world).isDropped(4000), "a stranger that says nothing is dropped");
    {
        Visitor visitor(&world);
        visitor.enter(keyOf(OTHER_KEY));
        check(visitor.isDropped(200), "another key is dropped");
    }
    {
        Visitor visitor(&world);
        visitor.enter(keyOf(KEY), mirror::VERSION + 1);
        check(visitor.isDropped(200), "a proof for another version is dropped");
    }
    {
        Visitor visitor(&world);
        visitor.say(mirror::Kind::STRIP, strip(0, 0, 10, 10, mirror::Encoding::RAW, 200));
        check(visitor.isDropped(200) && !isTouched(), "nobody draws without a proof");
    }
    {
        Visitor visitor(&world);
        visitor.say({'G', 'E', 'T', ' ', '/', '\r', '\n'});
        check(visitor.isDropped(200), "a web browser is dropped");
    }
    using mirror::Encoding;
    using mirror::Kind;
    int right = world.width;
    int bottom = world.height;
    const std::vector<std::pair<std::string, std::pair<Kind, std::vector<uint8_t>>>> bad = {
        {"a strip past the right edge", {Kind::STRIP, strip(right - 5, 0, 10, 10, Encoding::RAW, 200)}},
        {"a strip past the bottom", {Kind::STRIP, strip(0, bottom - 5, 10, 10, Encoding::RAW, 200)}},
        {"a strip of 65535", {Kind::STRIP, strip(65535, 65535, 65535, 65535, Encoding::RAW, 200)}},
        {"a strip larger than the buffer", {Kind::STRIP, strip(0, 0, 100, 100, Encoding::LZ4, 200)}},
        {"an empty strip", {Kind::STRIP, strip(0, 0, 0, 10, Encoding::RAW, 1)}},
        {"a strip with too few pixels", {Kind::STRIP, strip(0, 0, 10, 10, Encoding::RAW, 199)}},
        {"a strip with too many pixels", {Kind::STRIP, strip(0, 0, 10, 10, Encoding::RAW, 201)}},
        {"a damaged strip", {Kind::STRIP, strip(0, 0, 10, 10, Encoding::LZ4, 40)}},
        {"an unknown encoding", {Kind::STRIP, strip(0, 0, 10, 10, static_cast<Encoding>(7), 200)}},
        {"an oversized strip", {Kind::STRIP, strip(0, 0, 10, 10, Encoding::RAW, mirror::STRIP_BYTES + 1)}},
        {"a message for the bridge", {Kind::TOUCH, std::vector<uint8_t>(mirror::Touch::BYTES)}},
        {"a light above full", {Kind::LIGHT, {101}}},
        {"an unknown message", {static_cast<Kind>(99), {1}}},
    };
    for (const auto& item : bad) {
        Visitor visitor(&world);
        visitor.enter(keyOf(KEY));
        visitor.say(item.second.first, item.second.second);
        check(visitor.isDropped(200) && !isTouched(), item.first + " is refused");
    }
    {
        Visitor visitor(&world);
        visitor.enter(keyOf(KEY));
        std::vector<uint8_t> whole = strip(0, 0, 10, 10, Encoding::RAW, 200);
        std::vector<uint8_t> message = visitor.message(Kind::STRIP, whole);
        message.resize(50);
        visitor.say(message);
        world.run(50);
    }
    world.run(50);
    check(!isTouched(), "half a strip draws nothing");
    check(std::find(world.hardware.lines.begin(), world.hardware.lines.end(), "bridge dropped: cut off inside a message") != world.hardware.lines.end(), "a cut-off message is noticed");
    std::mt19937 random(3);
    for (int round = 0; round < 200; round++) {
        Visitor visitor(&world);
        if (round % 2 == 0) visitor.enter(keyOf(KEY));
        std::vector<uint8_t> noise(random() % 300);
        for (uint8_t& part : noise) part = static_cast<uint8_t>(random() % (round % 3 == 0 ? 20 : 256));
        if (round % 4 == 0) {
            visitor.say(static_cast<Kind>(random() % 40), noise);
        } else {
            visitor.say(noise);
        }
        world.step();
    }
    world.startBridge();
    world.begin();
}

void testWrongKey() {
    World world(OTHER_KEY);
    world.run(3000);
    check(world.hasLogged("did not accept our key"), "a board with another key is reported");
    check(!world.bridge->board.isReady(), "and gets no picture");
    check(world.status == BoardStatus::PAIRED_ELSEWHERE, "the add-on hears why");
}

void testAddresses() {
    Stream stream;
    std::string problem;
    for (const char* address : {"8.8.8.8", "172.32.0.1:80", "11.0.0.1", "192.169.0.1", "0.0.0.0"}) {
        check(!stream.open(address, 80, &problem), std::string(address) + " is refused");
    }
    for (const char* address : {"", ":80", "127.0.0.1:0", "127.0.0.1:70000"}) {
        check(!stream.open(address, 80, &problem), "a wrong address is refused");
    }
}

}  // namespace

/** An alert or a banner as the add-on sends it. The board of these tests is larger than what they are drawn for. */
struct Notifications {
    Pages alert{MIRROR_ALERTS "/alert.rc"};
    Pages plain{MIRROR_ALERTS "/alert_plain.rc"};
    Pages banner{MIRROR_ALERTS "/banner.rc"};

    /** As the panel lays them out, for [Pages::find]. */
    Notifications() {
        for (Pages* drawing : {&alert, &plain, &banner}) drawing->document.wrapsText = true;
    }

    static std::string alertOf(const Pages& drawing, int revision, const std::string& rest = "") {
        return "{\"type\":\"document\",\"slot\":\"alert\",\"rev\":" + std::to_string(revision) + rest + ",\"data\":\"" + base64(drawing.bytes) + "\"}";
    }
    std::string bannerOf(const std::string& id, int timeout) const {
        return "{\"type\":\"notification_banner\",\"id\":\"" + id + "\",\"title\":\"T\",\"timeout\":" + std::to_string(timeout) +
            ",\"document\":\"" + base64(banner.bytes) + "\"}";
    }
};

void tap(World* world, std::pair<int, int> at) {
    world->hardware.touch(true, at.first, at.second);
    world->run(150);
    world->hardware.touch(false, at.first, at.second);
    world->run(150);
}

void testAlerts() {
    World world;
    Notifications sent;
    if (!world.begin()) return;
    const Picture page = world.pages.direct(0);
    auto isPage = [&] { return world.hardware.glass == page; };
    auto lamp = world.pages.find("lamp|");
    world.server.took("");

    world.server.say(Notifications::alertOf(sent.alert, 3));
    world.until([&] { return !isPage(); }, "an alert comes over the page", 500);
    world.run(200);
    Picture first = world.hardware.glass;
    world.run(30 * 1000);
    check(world.hardware.glass == first, "an alert without an end stays");
    tap(&world, sent.alert.find("alert|button|1"));
    bool isButton = std::any_of(world.server.messages.begin(), world.server.messages.end(), [](const std::string& text) {
        return text.find("\"slot\":\"alert\"") != std::string::npos && text.find("\"rev\":3") != std::string::npos && text.find("alert|button|1") != std::string::npos;
    });
    check(isButton && world.server.took("\"action\"") == 1, "a button reaches the add-on once, with its slot and revision");
    world.server.say("{\"type\":\"close\",\"slot\":\"alert\"}");
    world.until(isPage, "the add-on closes the alert and the page is back", 500);

    world.server.say(Notifications::alertOf(sent.plain, 4, ",\"timeout\":5"));
    world.until([&] { return !isPage(); }, "a second alert comes", 500);
    world.server.say("{\"type\":\"vars\",\"vars\":[]}");
    world.run(4000);
    check(!isPage() && world.server.took("_|close") == 0, "it stays for its time");
    world.until(isPage, "it closes by itself", 1500);
    world.run(50);
    check(world.server.took("_|close") == 1, "the add-on hears that it closed by itself");

    // Drawn again, as when the theme changes: its time goes on, and it does not come back once it has closed.
    world.server.say(Notifications::alertOf(sent.plain, 5, ",\"timeout\":5"));
    world.run(3000);
    world.server.say(Notifications::alertOf(sent.alert, 6, ",\"restartTimeout\":false"));
    world.run(1000);
    check(!isPage(), "the alert drawn again is there");
    world.until(isPage, "it still closes at its own time", 1500);
    world.server.say(Notifications::alertOf(sent.alert, 7, ",\"restartTimeout\":false"));
    world.run(300);
    check(isPage(), "what closed by itself does not come back");

    // Several at once: the last one is on show, and nothing is left behind it.
    world.server.took("");
    for (int revision = 8; revision < 12; revision++) world.server.say(Notifications::alertOf(revision % 2 == 0 ? sent.plain : sent.alert, revision));
    world.run(500);
    check(world.hardware.glass == first, "the last of several alerts is on show");
    tap(&world, sent.alert.find("alert|dismiss"));
    check(world.server.took("\"rev\":11") == 1, "the cross closes the last one");
    check(isPage(), "it closes at once, without waiting for the add-on");
    tap(&world, lamp);
    check(world.server.took("lamp|") == 1, "the page takes taps again");
    world.until(isPage, "the tile goes back", 500);

    world.server.say(Notifications::alertOf(sent.plain, 12));
    world.run(300);
    world.server.drop();
    world.run(300);
    check(!isPage(), "an alert stays when the add-on is gone");
    world.until([&] { return world.server.took("\"hello\"") > 0; }, "the bridge connects again");
    world.server.say("{\"type\":\"welcome\",\"serverId\":\"server\"}");
    world.sendPage();
    world.until(isPage, "the add-on that comes back begins without it");
}

void testAlertsInTheDark() {
    World world;
    Notifications sent;
    if (!world.begin()) return;
    world.server.say("{\"type\":\"settings\",\"settings\":{\"brightness\":70,\"standbyMinutes\":1}}");
    world.run(61 * 1000);
    check(world.hardware.brightness == 0, "the panel is in standby");
    world.server.say(Notifications::alertOf(sent.alert, 3, ",\"wakeOnShow\":false"));
    world.run(300);
    check(world.hardware.brightness == 0, "a silent alert leaves it dark");
    world.server.took("");
    tap(&world, sent.alert.find("alert|button|0"));
    check(world.hardware.brightness == 70 && world.server.took("\"action\"") == 0, "the touch that wakes it presses no button");
    tap(&world, sent.alert.find("alert|button|0"));
    check(world.server.took("alert|button|0") == 1, "the next one does");
    world.server.say("{\"type\":\"close\",\"slot\":\"alert\"}");
    world.run(61 * 1000);
    check(world.hardware.brightness == 0, "the panel is in standby again");
    world.server.say(Notifications::alertOf(sent.alert, 4));
    world.until([&] { return world.hardware.brightness == 70; }, "an alert wakes it", 300);
}

void testBanners() {
    World world;
    Notifications sent;
    if (!world.begin()) return;
    const Picture page = world.pages.direct(0);
    auto isPage = [&] { return world.hardware.glass == page; };
    int width = world.width;
    auto lamp = world.pages.find("lamp|");
    world.server.took("");
    world.server.say(sent.bannerOf("one", 10));
    world.until([&] { return !isPage(); }, "a banner comes over the page", 500);
    size_t below = static_cast<size_t>(width) * static_cast<size_t>(sent.banner.document.height);
    check(std::equal(page.begin() + static_cast<long>(below), page.end(), world.hardware.glass.begin() + static_cast<long>(below)), "the page is still there around it");
    world.until(isPage, "it closes by itself", 10 * 1000);
    world.run(50);
    check(world.server.took("\"id\":\"one\"") == 1, "the add-on hears of it once");

    world.server.say(sent.bannerOf("two", 60));
    world.run(300);
    auto beside = lamp;
    for (int y = sent.banner.document.height; y < world.height && beside == lamp; y += 4) {
        if (world.pages.document.hit(static_cast<float>(lamp.first), static_cast<float>(y)).rfind("lamp|", 0) == 0) beside.second = y;
    }
    if (beside != lamp) {
        tap(&world, beside);
        check(world.server.took("lamp|") == 1, "a tap beside the banner is for the page");
        check(!isPage(), "and leaves the banner");
    }
    tap(&world, sent.banner.find("banner|button|0"));
    check(world.server.took("\"id\":\"two\",\"button\":0") == 1, "its button reaches the add-on");
    world.until(isPage, "and closes it", 300);

    world.server.say(sent.bannerOf("three", 60));
    world.server.say(sent.bannerOf("four", 60));
    world.run(300);
    tap(&world, sent.banner.find("banner|dismiss"));
    bool isPlain = std::any_of(world.server.messages.begin(), world.server.messages.end(), [](const std::string& text) {
        return text.find("\"id\":\"four\"") != std::string::npos && text.find("button") == std::string::npos;
    });
    check(isPlain && world.server.took("notification_action") == 1, "a tap on the last of two closes it");
    world.until(isPage, "nothing is left of either", 300);

    world.server.say(sent.bannerOf("five", 60));
    world.run(300);
    world.server.say("{\"type\":\"notification_clear\"}");
    world.until(isPage, "the add-on clears it", 300);
    world.server.say(sent.bannerOf("six", 60));
    world.run(300);
    world.server.say(Notifications::alertOf(sent.alert, 3));
    world.run(300);
    world.server.say("{\"type\":\"close\",\"slot\":\"alert\"}");
    world.until(isPage, "an alert takes the place of a banner", 300);
}

std::string cardOf(const Pages& card, int revision, const std::string& vars = "") {
    return "{\"type\":\"document\",\"slot\":\"overlay\",\"rev\":" + std::to_string(revision) + ",\"vars\":[" + vars + "],\"data\":\"" + base64(card.bytes) + "\"}";
}

/** A card, which is as large as the page it opens over. */
void testCards() {
    World world(KEY, 0, MIRROR_ALERTS "/links.rc");
    Pages card{MIRROR_ALERTS "/card.rc"};
    Notifications sent;
    card.document.wrapsText = true;
    world.server.say("{\"type\":\"settings\",\"settings\":{\"brightness\":70,\"standbyMinutes\":1}}");
    if (!world.begin()) return;
    const Picture page = world.pages.direct(0);
    auto isPage = [&] { return world.hardware.glass == page; };
    auto swipeUp = [&] {
        world.hardware.touch(true, 100, 200);
        world.run(60);
        world.hardware.move(100, 120);
        world.run(60);
        world.hardware.touch(false, 100, 120);
        world.run(400);
    };
    auto back = card.find("_|close");
    world.server.took("");

    world.server.say(cardOf(card, 3));
    world.until([&] { return !isPage(); }, "a card comes over the page", 500);
    world.run(200);
    Picture first = world.hardware.glass;
    tap(&world, card.find("e:light.living_room|toggle"));
    bool isKey = std::any_of(world.server.messages.begin(), world.server.messages.end(), [](const std::string& text) {
        return text.find("\"slot\":\"overlay\"") != std::string::npos && text.find("\"rev\":3") != std::string::npos;
    });
    check(isKey && world.server.took("e:light.living_room|toggle") == 1, "its key reaches the add-on once, with its slot and revision");
    world.run(500);

    // A value for the card, which the page does not know.
    std::string name = "{\"name\":\"e.light.living_room.name\",\"type\":\"s\",\"value\":\"Desk\"}";
    world.server.say("{\"type\":\"vars\",\"vars\":[" + name + "]}");
    world.until([&] { return world.hardware.glass != first; }, "a new value changes the card", 500);

    // It scrolls, and stays there when it is built again.
    world.server.say(cardOf(card, 4));
    world.until([&] { return world.hardware.glass == first; }, "the card built again is as it was", 500);
    swipeUp();
    Picture scrolled = world.hardware.glass;
    check(scrolled != first && world.server.took("\"action\"") == 0, "a swipe scrolls the card and presses nothing");
    world.server.say(cardOf(card, 5));
    world.run(300);
    check(world.hardware.glass == scrolled, "the card built again stays where it is");

    // What comes over it leaves it open.
    world.server.say(sent.bannerOf("b", 5));
    world.until([&] { return world.hardware.glass != scrolled; }, "a banner comes over the card", 500);
    world.until([&] { return world.hardware.glass == scrolled; }, "and leaves the card", 6500);
    world.server.say(Notifications::alertOf(sent.alert, 8));
    world.until([&] { return world.hardware.glass != scrolled; }, "an alert comes over the card", 500);
    world.run(200);
    tap(&world, sent.alert.find("alert|dismiss"));
    world.until([&] { return world.hardware.glass == scrolled; }, "the card is there after the alert", 500);
    world.server.took("");

    tap(&world, back);
    check(isPage(), "its key goes back to the page at once");
    check(world.server.took("_|close") == 1, "the add-on hears that it closed");
    tap(&world, back);
    check(world.server.took("_|close") == 0, "the page has no such key");

    world.server.say(cardOf(card, 9));
    world.until([&] { return world.hardware.glass == first; }, "a card opens where it begins", 500);
    world.server.say("{\"type\":\"close\",\"slot\":\"overlay\"}");
    world.until(isPage, "the add-on closes it", 500);

    world.server.say(cardOf(card, 10));
    world.run(300);
    world.server.took("");
    world.server.say("{\"type\":\"settings\",\"settings\":{\"brightness\":70,\"standbyMinutes\":1}}");
    world.run(62 * 1000);
    check(world.hardware.brightness == 0 && world.server.took("_|close") == 1, "it closes when the panel goes dark");
    tap(&world, back);
    world.until(isPage, "whoever wakes the panel finds the page", 500);

    world.server.say(cardOf(card, 11));
    world.run(300);
    check(!isPage(), "a card is there again");
    world.server.drop();
    world.until([&] { return world.server.took("\"hello\"") > 0; }, "the bridge connects again");
    world.server.say("{\"type\":\"welcome\",\"serverId\":\"server\"}");
    world.sendPage();
    world.until(isPage, "the add-on that comes back begins without it");
}

/** The album art of a media card. The add-on sends it by itself, after the card. */
void testPictures() {
    World world(KEY, 0, MIRROR_ALERTS "/links.rc");
    Pages card{MIRROR_ALERTS "/media.rc"};
    const std::string name = "art.card.media_player.living_room";
    std::vector<uint8_t> art = readFile(MIRROR_ALERTS "/art.jpg");
    if (!world.begin() || !check(!art.empty() && card.document.pictureRoom(name) != nullptr, "the test card has a picture")) return;
    auto bitmapOf = [&](const std::vector<uint8_t>& bytes) {
        return "{\"type\":\"bitmap\",\"name\":\"" + name + "\",\"data\":\"" + base64(bytes) + "\"}";
    };
    const Picture page = world.hardware.glass;

    world.server.say(bitmapOf(art));
    world.run(200);
    check(world.hardware.glass == page, "a picture without a card changes nothing");

    world.server.say(cardOf(card, 3));
    world.run(500);
    const Picture bare = world.hardware.glass;
    check(bare != page, "a media card comes over the page");
    world.server.say(bitmapOf(art));
    world.until([&] { return world.hardware.glass != bare; }, "its picture comes later", 500);
    world.run(300);
    const Picture full = world.hardware.glass;
    int left = world.width;
    int top = world.height;
    int right = 0;
    int bottom = 0;
    for (int y = 0; y < world.height; y++) {
        for (int x = 0; x < world.width; x++) {
            size_t at = static_cast<size_t>(y) * static_cast<size_t>(world.width) + static_cast<size_t>(x);
            if (full[at] == bare[at]) continue;
            left = std::min(left, x);
            top = std::min(top, y);
            right = std::max(right, x + 1);
            bottom = std::max(bottom, y + 1);
        }
    }
    const PanelPictureRoom* room = card.document.pictureRoom(name);
    check(right - left == room->width && bottom - top == room->height, "the picture fills its room and nothing else");

    // The add-on does not send it again with a card that is built again.
    world.server.say(cardOf(card, 4));
    world.run(500);
    check(world.hardware.glass == full, "the card built again still has its picture");

    std::vector<uint8_t> huge = art;
    for (size_t at = 2; at + 9 < huge.size() && huge[at] == 0xFF; at += 2 + static_cast<size_t>(huge[at + 2] << 8 | huge[at + 3])) {
        if (huge[at + 1] == 0xC0) huge[at + 5] = 0x20;
    }
    check(huge != art, "the size in the picture is changed");
    for (const std::vector<uint8_t>& bad : {huge, std::vector<uint8_t>{1, 2, 3}, std::vector<uint8_t>(art.begin(), art.begin() + 40)}) {
        world.server.say(bitmapOf(bad));
        world.until([&] { return world.hardware.glass == bare; }, "a picture that is too large or broken leaves the room empty", 500);
        world.server.say(bitmapOf(art));
        world.until([&] { return world.hardware.glass == full; }, "the next good one is shown", 500);
    }

    world.server.say("{\"type\":\"close\",\"slot\":\"overlay\"}");
    world.until([&] { return world.hardware.glass == page; }, "the card closes", 500);
    world.server.say(cardOf(card, 5));
    world.run(500);
    check(world.hardware.glass == bare, "nothing is kept of a closed card");
}

/** What a tap does without the add-on: to another page, back, and to another tab. */
void testLinks() {
    World world(KEY, 0, MIRROR_ALERTS "/links.rc");
    if (!world.begin()) return;
    world.server.took("");
    tap(&world, world.pages.find("_|page|1"));
    world.until([&] { return world.hardware.glass == world.pages.direct(1); }, "a key goes to its page", 500);
    check(world.server.took("\"action\"") == 0, "the page turns without the add-on");
    world.pages.document.setVar("page", "int", "1");
    tap(&world, world.pages.find("_|back|0"));
    world.until([&] { return world.hardware.glass == world.pages.direct(0); }, "the key in the bar goes back", 500);
    check(world.server.took("\"action\"") == 0, "going back needs no add-on either");

    world.pages.document.setVar("page", "int", "0");
    world.pages.document.layout();
    std::pair<int, int> second{0, 0};
    for (int x = 2; x < world.width; x += 4) {
        for (int y = 2; y < world.height; y += 4) {
            std::string action = world.pages.document.hit(static_cast<float>(x), static_cast<float>(y));
            if (action.rfind("_|set|", 0) == 0 && action.back() == '1') second = {x, y};
        }
    }
    check(second.first > 0, "the test page has a second tab");
    tap(&world, second);
    world.run(300);
    Picture other = world.hardware.glass;
    check(other != world.pages.direct(0) && world.server.took("\"action\"") == 0, "a tab opens without the add-on");
    world.sendPage();
    world.run(300);
    check(world.hardware.glass == other, "the page built again keeps its tab");
}

/** While its board is gone nobody sees an alert, so its time stands still. */
void testAlertsWithoutTheBoard() {
    World world;
    Notifications sent;
    if (!world.begin()) return;
    const Picture page = world.pages.direct(0);
    auto isPage = [&] { return world.hardware.glass == page; };
    world.server.say(Notifications::alertOf(sent.alert, 3, ",\"timeout\":20"));
    world.run(1000);
    world.server.took("");
    world.loop.reset();
    world.run(25 * 1000);
    check(world.server.took("_|close") == 0, "it does not run out while the board is gone");
    world.loop = std::make_unique<BoardLoop>(&world.hardware, keyOf(KEY), world.width, world.height);
    check(world.loop->listenOn(world.boardPort, true), "the board is back");
    world.until([&] { return world.status == BoardStatus::CONNECTED; }, "the bridge finds it", 60 * 1000);
    world.run(1000);
    check(!isPage(), "the alert is still there");
    world.until(isPage, "and then runs out", 25 * 1000);
}

/** A touchscreen that says a place too far in, and somebody who taps the crosses. All places are on the glass. */
struct Taps {
    explicit Taps(World* world) : world(world) {
        world->bridge->onCalibration = [this](Calibration::Outcome next) { outcomes.push_back(next); };
        world->bridge->saveCorrection = [this](const Correction& next) { kept = next.text(); };
    }

    /** What the board says about a finger at a place. */
    std::pair<int, int> said(std::pair<int, int> at) const {
        return {static_cast<int>(at.first * 0.86) + world->width / 20, static_cast<int>(at.second * 0.9) + world->height / 25};
    }

    void tap(std::pair<int, int> at) {
        auto wrong = said(at);
        world->hardware.touch(true, wrong.first, wrong.second);
        world->run(60);
        world->hardware.move(wrong.first + 3, wrong.second - 3);
        world->run(60);
        world->hardware.touch(false, wrong.first, wrong.second);
        world->run(150);
    }

    /** The crosses as they are on the glass, in their order. */
    std::vector<std::pair<int, int>> crosses(int degrees) const {
        int width = degrees % 180 == 0 ? world->width : world->height;
        int height = degrees % 180 == 0 ? world->height : world->width;
        std::vector<std::pair<int, int>> places;
        for (const auto& place : Calibration::targets(width, height)) places.push_back(onGlass(degrees, width, height, place.first, place.second));
        return places;
    }

    bool isLast(Calibration::Outcome wanted) const { return !outcomes.empty() && outcomes.back() == wanted; }

    World* world;
    std::vector<Calibration::Outcome> outcomes;
    std::string kept;
};

void testCalibration() {
    for (int degrees : {0, 90, 180, 270}) {
        World world(KEY, degrees);
        std::string at = " at " + std::to_string(degrees) + " degrees";
        PanelDocument& page = world.pages.document;
        Picture shown;
        Turn(degrees, world.width, world.height).toGlass(world.pages.direct(0), &shown);
        auto isPage = [&] { return world.hardware.glass == shown; };
        if (!world.greets(at)) return;
        world.server.say("{\"type\":\"welcome\",\"token\":\"secret\",\"serverId\":\"server\"}");
        world.sendPage();
        if (!world.until(isPage, "the page is on the glass" + at)) return;
        Taps taps(&world);
        world.server.took("");
        world.bridge->calibrate();
        world.run(200);
        check(!isPage() && world.hardware.brightness == 100, "a cross takes the place of the page" + at);
        auto crosses = taps.crosses(degrees);
        for (size_t number = 0; number < crosses.size(); number++) {
            check(taps.kept.empty() && taps.isLast(Calibration::Outcome::RUNNING), "nothing changes before the last cross" + at);
            auto [x, y] = crosses[number];
            check(world.hardware.glass[static_cast<size_t>(y * world.width + x)] == 0xEFBE, "the cross is where it is tapped" + at);
            Picture before = world.hardware.glass;
            taps.tap(crosses[number]);
            check(world.hardware.glass != before, "the next one comes" + at);
        }
        check(taps.isLast(Calibration::Outcome::DONE), "the calibration is done" + at);
        check(world.server.took("\"action\"") == 0, "the page got none of the taps" + at);
        world.until(isPage, "the page comes back" + at, 5000);
        check(taps.outcomes.size() == 2, "it says so once" + at);

        // A finger at each corner of the page comes out near there.
        Correction correction;
        if (!check(Correction::read(taps.kept, &correction), "what is kept can be read: " + taps.kept)) return;
        check(correction.text() == taps.kept, "and stays the same");
        for (int x : {10, world.width / 2, world.width - 10}) {
            for (int y : {10, world.height / 2, world.height - 10}) {
                auto wrong = taps.said({x, y});
                mirror::Touch right = correction.apply({true, wrong.first, wrong.second});
                check(std::abs(right.x - x) <= 4 && std::abs(right.y - y) <= 4, "a tap lands where it should" + at);
            }
        }
        auto lamp = world.pages.find("lamp|");
        taps.tap(onGlass(degrees, page.width, page.height, lamp.first, lamp.second));
        check(world.server.took("lamp|") == 1, "a tile gets the tap that is on it" + at);

        // As after a restart of the add-on, with what was kept.
        auto tapsLamp = [&] {
            world.server.took("");
            taps.tap(onGlass(degrees, page.width, page.height, lamp.first, lamp.second));
            return world.server.took("lamp|") == 1;
        };
        world.correction = correction;
        world.startBridge();
        if (!world.greets(at)) return;
        world.server.say("{\"type\":\"welcome\",\"serverId\":\"server\"}");
        world.sendPage();
        world.until(isPage, "the page is back after a restart" + at);
        world.run(500);
        check(tapsLamp(), "a kept correction is used after a restart" + at);
    }
}

/** Whatever goes wrong, the page comes back and the touch is as it was. */
void testBrokenCalibration() {
    World world;
    Notifications sent;
    if (!world.begin()) return;
    const Picture page = world.pages.direct(0);
    auto isPage = [&] { return world.hardware.glass == page; };
    auto lamp = world.pages.find("lamp|");
    Taps taps(&world);
    auto crosses = taps.crosses(0);
    auto begins = [&] {
        world.bridge->calibrate();
        world.run(200);
        check(!isPage() && taps.isLast(Calibration::Outcome::RUNNING), "a calibration begins");
    };
    auto ends = [&](Calibration::Outcome wanted, const std::string& what) {
        world.until([&] { return taps.isLast(wanted); }, what, 65 * 1000);
        world.until(isPage, "the page comes back: " + what, 5000);
        world.server.took("");
        world.hardware.touch(true, lamp.first, lamp.second);
        world.run(100);
        world.hardware.touch(false, lamp.first, lamp.second);
        world.run(400);
        check(world.server.took("lamp|") == 1 && taps.kept.empty(), "the touch is as it was: " + what);
    };

    begins();
    taps.tap(crosses[0]);
    world.bridge->stopCalibration();
    ends(Calibration::Outcome::STOPPED, "stopped from the editor");

    begins();
    ends(Calibration::Outcome::STOPPED, "nobody taps");

    begins();
    for (int count = 0; count < 5; count++) taps.tap(crosses[0]);
    ends(Calibration::Outcome::FAILED, "all taps in one place");

    begins();
    for (int number : {0, 1, 2, 4, 3}) taps.tap(crosses[static_cast<size_t>(number)]);
    ends(Calibration::Outcome::FAILED, "taps in the wrong order");

    begins();
    for (int number : {0, 1, 2, 3, 4, 0}) taps.tap(crosses[static_cast<size_t>(number)]);
    ends(Calibration::Outcome::FAILED, "the check is missed");

    begins();
    Picture first = world.hardware.glass;
    world.hardware.touch(true, 40, 60);
    world.run(50);
    world.hardware.move(200, 300);
    world.run(50);
    world.hardware.touch(false, 200, 300);
    world.run(200);
    check(world.hardware.glass == first, "a swipe is no tap");
    // Two taps faster than the next cross comes: the second was meant for the first one.
    for (int count = 0; count < 2; count++) {
        world.hardware.touch(true, 48, 72);
        world.hardware.touch(false, 48, 72);
    }
    world.run(200);
    Picture second = world.hardware.glass;
    world.bridge->stopCalibration();
    begins();
    taps.tap({48, 72});
    check(world.hardware.glass == second, "a finger that bounces counts once");
    world.server.say(Notifications::alertOf(sent.alert, 3));
    world.until([&] { return taps.isLast(Calibration::Outcome::STOPPED); }, "an alert ends it", 1000);
    world.run(300);
    Picture alert = world.hardware.glass;
    world.bridge->calibrate();
    world.run(300);
    check(taps.isLast(Calibration::Outcome::STOPPED) && world.hardware.glass == alert, "and none begins over an alert");
}

void testCorrections() {
    Correction correction;
    for (const char* text : {
             "", "320 480", "320 480 1 0 0 0 1", "0 0 1 0 0 0 1 0", "320 480 0 0 0 0 1 0", "320 480 -1 0 319 0 1 0", "320 480 1 0 200 0 1 0",
             "320 480 1 0.5 0 0 1 0", "320 480 nan 0 0 0 1 0", "320 480 1 0 inf 0 1 0", "320 480 9 0 -1280 0 1 0",
         }) {
        check(!Correction::read(text, &correction) && !correction.isSet(), std::string("refused: ") + text);
    }
    check(Correction::read("320 480 1.1 0 -16 0 0.9 20", &correction) && correction.isSet(), "a right one is taken");
    mirror::Touch edge = correction.apply({true, 0, 479, 7, true});
    check(edge.x == 0 && edge.y == 451 && edge.frame == 7 && edge.isMove, "it stays on the glass, and the rest of the touch is kept");
    for (int side : {120, 240, 480, 800}) {
        for (int other : {120, 320, 480, 1280}) {
            SimulatedHardware hardware(side, other, [] { return int64_t{0}; });
            Calibration calibration(side, other, [](const mirror::Touch& touch) { return touch; }, 0);
            calibration.draw(&hardware);
            check(hardware.pixelsShown == side * other, "the crosses fit any glass");
        }
    }
}

void testSignalLevels() {
    const std::pair<int, int> steps[] = {
        // The first counts as it is, as on a tablet.
        {-60, 3}, {-66, 3},
        // Below a limit, but not clearly.
        {-67, 3}, {-70, 3}, {-71, 2}, {-67, 2}, {-66, 3},
        // Up as soon as it is there, and down past several levels at once.
        {-55, 4}, {-59, 4}, {-60, 3}, {-91, 1}, {-93, 0}, {-120, 0}, {-88, 1}, {-30, 4},
    };
    SignalLevel signal;
    check(signal.level() == -1, "without a signal there is no level");
    for (const auto& step : steps) {
        signal.take(step.first);
        check(signal.level() == step.second, "the level at " + std::to_string(step.first) + " dBm is " + std::to_string(signal.level()));
    }
}

void testSignal() {
    World world(KEY, 0, MIRROR_ALERTS "/signal.rc");
    check(world.greets(), "the bridge greets");
    world.server.say("{\"type\":\"welcome\",\"token\":\"secret\",\"serverId\":\"server\"}");
    world.sendPage();
    world.until([&] { return world.server.took("\"wifi\":3") == 1; }, "the add-on hears of the signal", 1000);
    auto told = [](int level) {
        return "{\"type\":\"vars\",\"vars\":[{\"name\":\"sys.wifi\",\"type\":\"string\",\"value\":\"" + std::to_string(level) + "\"}]}";
    };
    const Picture without = world.hardware.glass;
    world.server.say(told(3));
    world.run(300);
    const Picture three = world.hardware.glass;
    check(three != without, "the page shows it");
    // What moved aside for the number is drawn again, too.
    PanelDocument fresh;
    std::string error;
    fresh.load(world.pages.bytes.data(), world.pages.bytes.size(), &error);
    fresh.setVar("sys.wifi", "string", "3");
    fresh.layout();
    fresh.dirty = PanelRect{0, 0, fresh.width, fresh.height};
    std::vector<uint32_t> pixels(three.size(), 0xFF000000u);
    PanelFrame frame;
    check(panelPaint(&fresh, pixels.data(), fresh.width, fresh.height, "", &frame), "the direct drawing works");
    Picture direct;
    for (uint32_t pixel : pixels) direct.push_back(static_cast<uint16_t>((pixel & 0xF8) << 8 | (pixel >> 5 & 0x7E0) | (pixel >> 19 & 0x1F)));
    check(three == direct, "exactly as drawn directly");

    // A signal that only wavers costs the panel nothing.
    int64_t before = world.hardware.pixelsShown;
    for (int strength : {-62, -68, -57, -70, 0}) {
        world.hardware.strength = strength;
        world.run(SIGNAL_EVERY_MS + 100);
    }
    check(world.server.took("\"state\"") == 0 && world.hardware.pixelsShown == before, "a signal that wavers is not told or drawn");
    world.hardware.strength = -85;
    world.until([&] { return world.server.took("\"wifi\":1") == 1; }, "a clearly weaker one is told", SIGNAL_EVERY_MS + 1000);
    before = world.hardware.pixelsShown;
    world.server.say(told(1));
    world.run(300);
    int64_t drawn = world.hardware.pixelsShown - before;
    check(drawn > 0 && drawn <= 4 * 16 * 16, "only the number is sent, " + std::to_string(drawn) + " pixels");

    // It goes along with everything else that the add-on hears, and the add-on hears it again after it was away.
    world.server.say("{\"type\":\"settings\",\"settings\":{\"standbyMinutes\":1}}");
    world.server.say("{\"type\":\"wake\",\"awake\":false}");
    world.until([&] { return world.server.took("\"awake\":false,\"page\":0,\"wifi\":1") == 1; }, "standby keeps the signal", 1000);
    world.server.drop();
    if (!world.greets(" again")) return;
    world.server.say("{\"type\":\"welcome\",\"serverId\":\"server\"}");
    world.until([&] { return world.server.took("\"wifi\":1") == 1; }, "it is told again to an add-on that was away", 1000);
}

/** Older firmware hangs up on what it does not know, so it must not be asked. */
void testNoSignal() {
    World world;
    world.loop.reset();
    world.hardware.hasWifi = false;
    world.loop = std::make_unique<BoardLoop>(&world.hardware, keyOf(KEY), world.width, world.height);
    check(world.loop->listenOn(0, true), "the board listens");
    world.boardPort = world.loop->port();
    if (!world.begin()) return;
    world.server.took("");
    world.run(2 * SIGNAL_EVERY_MS);
    check(world.server.took("\"state\"") == 0, "a board that does not know its signal tells none");
    check(world.loop->isConnected() && world.status == BoardStatus::CONNECTED, "and stays connected");
}

/** With a word it runs only the tests that have it in their names. */
int main(int count, char** arguments) {
    std::signal(SIGPIPE, SIG_IGN);
    std::vector<uint8_t> font = readFile(MIRROR_FONT_PATH);
    panelSetFont(font.data(), font.size());
    const std::pair<const char*, void (*)()> tests[] = {
        {"proofs", testProofs},
        {"packing", testPacking},
        {"changed parts", testChangedParts},
        {"page and taps", testPageAndTaps},
        {"swipes", testSwipes},
        {"old greeting", testOldGreeting},
        {"touch during a page change", testTouchDuringPageChange},
        {"dropped connections", testDrops},
        {"silence", testSilence},
        {"standby", testStandby},
        {"signal levels", testSignalLevels},
        {"signal", testSignal},
        {"no signal", testNoSignal},
        {"night", testNight},
        {"turning", testTurn},
        {"rotation", testRotation},
        {"a page on its side", testSideways},
        {"calibration", testCalibration},
        {"broken off", testBrokenCalibration},
        {"corrections", testCorrections},
        {"waiting for a page", testWaiting},
        {"refusal and long messages", testRefusal},
        {"a large screen", testLargeScreen},
        {"strangers and bad messages", testStrangers},
        {"alerts", testAlerts},
        {"alerts in the dark", testAlertsInTheDark},
        {"banners", testBanners},
        {"alerts without the board", testAlertsWithoutTheBoard},
        {"cards", testCards},
        {"pictures", testPictures},
        {"links between pages", testLinks},
        {"wrong key", testWrongKey},
        {"addresses", testAddresses},
    };
    for (const auto& test : tests) {
        if (count > 1 && std::strstr(test.first, arguments[1]) == nullptr) continue;
        int before = failures;
        test.second();
        std::cout << (failures == before ? "passed: " : "FAILED: ") << test.first << std::endl;
    }
    return failures == 0 ? 0 : 1;
}
