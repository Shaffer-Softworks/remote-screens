#include "panel_memory.h"
#include "panel_pixels.h"
#include "panel_player.h"

#include "expression.h"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <fstream>
#include <iostream>
#include <string>
#include <thread>
#include <vector>

namespace {

int inkCount(const std::vector<uint32_t>& pixels) {
    int ink = 0;
    for (uint32_t pixel : pixels) {
        if ((pixel & 0x00FFFFFFu) != 0) ink++;
    }
    return ink;
}

void dump(const PanelNode& node, int indent) {
    if (node.w > 0 || !node.action.empty() || node.op == 124 || node.op == 239) {
        std::cout << std::string(static_cast<size_t>(indent), ' ')
                  << node.op << " @" << static_cast<int>(node.x) << "," << static_cast<int>(node.y)
                  << " " << static_cast<int>(node.w) << "x" << static_cast<int>(node.h);
        if (!node.action.empty()) std::cout << " [" << node.action << "]";
        std::cout << "\n";
    }
    for (const PanelNode& child : node.children) dump(child, indent + 2);
}

bool writePpm(const std::string& path, const std::vector<uint32_t>& pixels, int width, int height) {
    std::ofstream out(path, std::ios::binary);
    if (!out) return false;
    out << "P6\n" << width << " " << height << "\n255\n";
    for (uint32_t pixel : pixels) {
        char channels[3] = {
            static_cast<char>(pixel & 0xFF),
            static_cast<char>((pixel >> 8) & 0xFF),
            static_cast<char>((pixel >> 16) & 0xFF),
        };
        out.write(channels, 3);
    }
    return static_cast<bool>(out);
}

std::string hitSomewhere(const PanelDocument& document) {
    for (int y = 0; y < document.height; y += 4) {
        for (int x = 0; x < document.width; x += 4) {
            std::string action = document.hit(static_cast<float>(x), static_cast<float>(y));
            if (action.find('|') != std::string::npos) return action;
        }
    }
    return {};
}

using Vars = std::vector<std::tuple<std::string, std::string, std::string>>;

bool check(bool passed, const std::string& what) {
    if (!passed) std::cerr << "FAILED: " << what << "\n";
    return passed;
}

/** One message from the add-on, taken apart. */
struct Taken {
    bool read = false;
    std::string type;
    std::string code;
    std::string slot;
    int revision = 0;
    std::string data;
    Vars vars;
};

Taken take(const std::string& json) {
    Taken taken;
    taken.read = panelTakeMessage(json, &taken.type, &taken.code, &taken.slot, &taken.revision, &taken.data, &taken.vars);
    return taken;
}

std::vector<uint8_t> readFile(const std::string& path) {
    std::ifstream input(path, std::ios::binary);
    return std::vector<uint8_t>((std::istreambuf_iterator<char>(input)), std::istreambuf_iterator<char>());
}

/** Writes Remote Compose operations, high byte first. */
struct Writer {
    std::vector<uint8_t> bytes;

    Writer& op(int code) {
        bytes.push_back(static_cast<uint8_t>(code));
        return *this;
    }

    Writer& word(uint32_t value) {
        for (int shift = 24; shift >= 0; shift -= 8) bytes.push_back(static_cast<uint8_t>((value >> shift) & 0xFF));
        return *this;
    }

    Writer& number(float value) {
        uint32_t bits = 0;
        std::memcpy(&bits, &value, sizeof(bits));
        return word(bits);
    }

    Writer& header(int width, int height) {
        return op(0).word(1).word(0).word(0).word(static_cast<uint32_t>(width)).word(static_cast<uint32_t>(height)).word(0).word(0);
    }

    Writer& named(int id, int type, const std::string& name) {
        op(137).word(static_cast<uint32_t>(id)).word(static_cast<uint32_t>(type)).word(static_cast<uint32_t>(name.size()));
        bytes.insert(bytes.end(), name.begin(), name.end());
        return *this;
    }

    Writer& text(int id, const std::string& words) {
        op(102).word(static_cast<uint32_t>(id)).word(static_cast<uint32_t>(words.size()));
        bytes.insert(bytes.end(), words.begin(), words.end());
        return *this;
    }
};

/** A float that carries [id], as the add-on writes a variable, or an operator. */
float reference(int id) {
    uint32_t bits = 0xFF800000u | static_cast<uint32_t>(id);
    float value = 0;
    std::memcpy(&value, &bits, sizeof(value));
    return value;
}

float operation(int number) {
    return reference(0x310000 + number);
}

struct Painted {
    std::vector<uint32_t> pixels;
    PanelFrame frame;

    uint32_t at(const PanelDocument& document, int x, int y) const {
        return pixels[static_cast<size_t>(y) * static_cast<size_t>(document.width) + static_cast<size_t>(x)];
    }
};

Painted paint(PanelDocument* document) {
    Painted painted;
    painted.pixels.assign(static_cast<size_t>(document->width) * static_cast<size_t>(document->height), 0);
    document->layout();
    panelPaint(document, painted.pixels.data(), document->width, document->height, PANEL_FONT_PATH, &painted.frame);
    return painted;
}

/** The pixels that changed outside the area the panel would send to the display. */
int missed(const PanelDocument& document, const Painted& before, const Painted& after) {
    int count = 0;
    const PanelRect& dirty = after.frame.dirty;
    for (int y = 0; y < document.height; y++) {
        for (int x = 0; x < document.width; x++) {
            bool sent = x >= dirty.x && y >= dirty.y && x < dirty.x + dirty.w && y < dirty.y + dirty.h;
            if (!sent && before.at(document, x, y) != after.at(document, x, y)) count++;
        }
    }
    return count;
}

const PanelNode* findOp(const PanelNodes& nodes, int op) {
    for (const PanelNode& node : nodes) {
        if (node.op == op) return &node;
        const PanelNode* nested = findOp(node.children, op);
        if (nested != nullptr) return nested;
    }
    return nullptr;
}

/** The canvas that holds an operation [op]. */
const PanelNode* canvasWith(const PanelNodes& nodes, int op) {
    for (const PanelNode& node : nodes) {
        const PanelNode* nested = canvasWith(node.children, op);
        if (nested != nullptr) return nested;
        if (node.op == 205 && findOp(node.children, op) != nullptr) return &node;
    }
    return nullptr;
}

/** Only the message's own `vars` count, escapes are read, and what goes out is valid JSON. */
bool testMessages() {
    bool passed = true;
    Taken vars = take(
        "{\"type\":\"vars\",\"predictions\":{\"lamp|toggle|\":[{\"name\":\"on\",\"type\":\"i\",\"value\":\"1\"}]},"
        "\"vars\":[{\"name\":\"t\",\"type\":\"s\",\"value\":\"21\\u00b0C\\n\\ud83d\\ude00 \\\"x\\\" vars\"}]}");
    passed &= check(vars.read && vars.vars.size() == 1, "predictions before vars are not state");
    passed &= check(!vars.vars.empty() && std::get<2>(vars.vars[0]) == "21\xC2\xB0""C\n\xF0\x9F\x98\x80 \"x\" vars", "escapes are read");
    Taken document = take(
        "{\"type\":\"document\",\"slot\":\"main\",\"rev\":9,\"data\":\"QUJD\",\"vars\":[{\"name\":\"on\",\"type\":\"i\",\"value\":\"0\"}],"
        "\"predictions\":{\"a|b|\":[{\"name\":\"on\",\"type\":\"i\",\"value\":\"1\"},{\"name\":\"x\",\"type\":\"s\",\"value\":\"y\"}]}}");
    passed &= check(document.vars.size() == 1 && std::get<2>(document.vars[0]) == "0", "predictions after vars are not state");
    passed &= check(document.slot == "main" && document.revision == 9 && document.data == "QUJD", "document fields");
    passed &= check(take("{\"type\":\"vars\",\"predictions\":{\"a\":[{\"name\":\"on\",\"type\":\"i\",\"value\":\"1\"}]}}").vars.empty(), "no vars at all");
    passed &= check(!take("{\"type\":\"vars\",\"vars\":[").read && !take("").read && !take("[1]").read, "broken messages are refused");
    std::string action = panelAction(7, "a|b|\"\\\n\x01", 2);
    passed &= check(action.find("\\\"\\\\\\n\\u0001") != std::string::npos, "control characters are escaped: " + action);
    return passed;
}

/** The page follows the document and local turns, goes out with taps, and hidden pages take no taps. */
bool testPages() {
    bool passed = true;
    passed &= check(panelAction(7, "a|b|", 2) == "{\"type\":\"action\",\"slot\":\"main\",\"rev\":7,\"metadata\":\"a|b|\",\"page\":2}", "action names its page");
    passed &= check(panelPage(3) == "{\"type\":\"page\",\"index\":3}", "page message");
    std::vector<uint8_t> bytes = readFile(PANEL_PAGES_PATH);
    PanelDocument document;
    std::string error;
    if (!check(document.load(bytes.data(), bytes.size(), &error), "pages.rc: " + error)) return false;
    passed &= check(document.page() == 0, "starts on the document's page");
    auto lampTakesTaps = [&document]() {
        for (int row = 0; row < document.height; row += 4) {
            for (int column = 0; column < document.width; column += 4) {
                if (document.hit(static_cast<float>(column), static_cast<float>(row)).rfind("lamp|", 0) == 0) return true;
            }
        }
        return false;
    };
    passed &= check(lampTakesTaps(), "the lamp takes taps on its own page");
    paint(&document);
    passed &= check(document.setVar("page", "int", "1") && document.page() == 1, "a local turn changes the page");
    paint(&document);
    passed &= check(!lampTakesTaps(), "the hidden page's lamp takes no taps");
    return passed;
}

std::vector<uint8_t> nested(int depth) {
    Writer writer;
    writer.header(100, 100);
    for (int level = 0; level < depth; level++) writer.op(200).word(1);
    for (int level = 0; level < depth; level++) writer.op(214);
    return writer.bytes;
}

bool testNesting() {
    bool passed = true;
    PanelDocument document;
    std::string error;
    std::vector<uint8_t> deepest = nested(PANEL_NESTING);
    passed &= check(document.load(deepest.data(), deepest.size(), &error), "the deepest allowed document: " + error);
    std::vector<uint8_t> deeper = nested(PANEL_NESTING + 1);
    passed &= check(!document.load(deeper.data(), deeper.size(), &error) && error.find("nested too deep") == 0, "one level more is refused: " + error);
    std::vector<uint8_t> hostile = nested(200000);
    passed &= check(!document.load(hostile.data(), hostile.size(), &error), "200000 levels are refused");
    std::vector<uint8_t> open = nested(3);
    open.pop_back();
    passed &= check(!document.load(open.data(), open.size(), &error) && error.find("unclosed") == 0, "an open container is refused");
    return passed;
}

/** A red page background with a canvas on it that fills [shape] and writes a word, both in [argb]. */
Painted paintAlpha(uint32_t argb) {
    Writer writer;
    writer.header(100, 100).text(50, "MMMM");
    writer.op(200).word(1);
    writer.op(55).word(0).word(0).word(0).word(0).number(1).number(0).number(0).number(1).word(0);
    writer.op(205).word(2).word(0);
    writer.op(40).word(4).word(1).number(30).word(4).word(argb);
    writer.op(42).number(0).number(0).number(40).number(40);
    writer.op(133).word(50).number(50).number(70).number(0).number(0).word(0);
    writer.op(214).op(214);
    PanelDocument document;
    std::string error;
    if (!document.load(writer.bytes.data(), writer.bytes.size(), &error)) std::cerr << error << "\n";
    return paint(&document);
}

bool testAlpha() {
    bool passed = true;
    auto differing = [](const Painted& painted, bool words) {
        int count = 0;
        for (int y = words ? 41 : 0; y < (words ? 100 : 40); y++) {
            for (int x = 0; x < (words ? 100 : 40); x++) {
                if (painted.pixels[static_cast<size_t>(y * 100 + x)] != 0xFF0000FFu) count++;
            }
        }
        return count;
    };
    auto brightest = [](const Painted& painted) {
        uint32_t most = 0;
        for (int y = 41; y < 100; y++) {
            for (int x = 0; x < 100; x++) most = std::max(most, (painted.pixels[static_cast<size_t>(y * 100 + x)] >> 8) & 0xFFu);
        }
        return static_cast<int>(most);
    };
    Painted clear = paintAlpha(0x00FFFFFFu);
    passed &= check(differing(clear, false) == 0 && differing(clear, true) == 0, "alpha 0 draws nothing");
    Painted half = paintAlpha(0x80FFFFFFu);
    int shape = static_cast<int>((half.pixels[2020] >> 8) & 0xFFu);
    passed &= check(std::abs(shape - 128) < 4, "a half clear shape: " + std::to_string(shape));
    passed &= check(std::abs(brightest(half) - 128) < 8, "half clear text: " + std::to_string(brightest(half)));
    passed &= check(brightest(paintAlpha(0xFFFFFFFFu)) > 240, "solid text");
    return passed;
}

bool evaluates(const std::vector<float>& values, float expected) {
    std::unordered_map<int, float> variables{{60, 0.5f}, {61, 8.f}};
    float result = NAN;
    int unknown = 0;
    return evaluateExpression(values, variables, &result, &unknown) && std::fabs(result - expected) < 0.001f;
}

bool testExpressions() {
    bool passed = true;
    passed &= check(evaluates({reference(60), 100, operation(3), 7, operation(1)}, 57), "multiply, add");
    passed &= check(evaluates({10, 4, operation(2)}, 6) && evaluates({10, 4, operation(4)}, 2.5f), "subtract, divide keep their order");
    passed &= check(evaluates({-7, 4, operation(5)}, -3), "remainder keeps the sign");
    passed &= check(evaluates({3, 4, 5, operation(25)}, 17), "mad is c + b * a");
    passed &= check(evaluates({1, 2, 1, operation(26)}, 2) && evaluates({1, 2, 0, operation(26)}, 1), "if else");
    passed &= check(evaluates({9, 5, 1, operation(27)}, 5) && evaluates({-9, 5, 1, operation(27)}, 1), "clamp takes max, then min");
    passed &= check(evaluates({-2.5f, operation(17)}, -2) && evaluates({5, operation(46), operation(3)}, 25), "round, dup");
    passed &= check(evaluates({2, 6, 0.25f, operation(49)}, 3) && evaluates({7, 5, operation(54)}, 3), "lerp, ping pong");
    passed &= check(evaluates({3, 8, operation(48), operation(2)}, 5) && evaluates({-2.25f, operation(53)}, -0.25f), "swap, fract");
    float result = 42;
    int unknown = 0;
    std::unordered_map<int, float> none;
    auto refused = [&](const std::vector<float>& values) {
        return !evaluateExpression(values, none, &result, &unknown) && result == 42;
    };
    passed &= check(refused({1, operation(200)}) && unknown == 0x310000 + 200, "an unknown operator");
    passed &= check(refused({1, 2, operation(38)}) && refused({reference(0x200000 + 42), operation(33)}), "arrays");
    passed &= check(refused({operation(1)}) && refused({}) && refused({1, 2}), "malformed expressions");
    passed &= check(refused({1, 0, operation(4)}) && refused({reference(1), 6, operation(3)}), "no finite answer, no clock");
    return passed;
}

/** A real 720x720 page from the add-on: a light tile with a level bar, over a temperature tile. */
bool testLevelBar() {
    bool passed = true;
    std::vector<uint8_t> bytes = readFile(PANEL_LEVEL_PATH);
    PanelDocument document;
    std::string error;
    if (!check(document.load(bytes.data(), bytes.size(), &error), "level.rc: " + error)) return false;
    std::string level;
    for (const auto& named : document.names) {
        if (named.first.size() > 6 && named.first.compare(named.first.size() - 6, 6, ".level") == 0) level = named.first;
        // The colours arrive as vars with the document; until then they are clear.
        auto kind = document.nameTypes.find(named.second);
        if (kind != document.nameTypes.end() && kind->second == 2) document.setVar(named.first, "c", "ff14e1ba");
    }
    const PanelNode* canvas = canvasWith(document.roots, 51);
    if (!check(!level.empty() && canvas != nullptr, "level.rc has a level bar")) return false;
    const PanelNode* fill = findOp(canvas->children, 51);
    Painted before = paint(&document);
    float empty = document.resolve(fill->boxRight);
    passed &= check(document.setVar(level, "f", "0.5"), "the level changes");
    const PanelRect dirty = document.dirty;
    passed &= check(dirty.x <= canvas->x && dirty.y <= canvas->y && dirty.x + dirty.w >= canvas->x + canvas->w && dirty.y + dirty.h >= canvas->y + canvas->h, "the bar is marked");
    passed &= check(dirty.w < document.width || dirty.h < document.height, "but not the whole page");
    Painted half = paint(&document);
    float middle = document.resolve(fill->boxRight);
    passed &= check(missed(document, before, half) == 0, "every changed pixel is sent");
    document.setVar(level, "f", "1.0");
    Painted full = paint(&document);
    float end = document.resolve(fill->boxRight);
    passed &= check(missed(document, half, full) == 0, "every changed pixel is sent when full");
    passed &= check(std::fabs(middle - (empty + end) / 2.f) < 0.1f && std::fabs(end - canvas->w) < 0.5f, "the fill follows the level");
    int row = static_cast<int>(canvas->y + canvas->h / 2.f);
    int quarter = static_cast<int>(canvas->x + canvas->w / 4.f);
    int late = static_cast<int>(canvas->x + canvas->w * 3.f / 4.f);
    uint32_t ink = 0xFFBAE114u;
    passed &= check(before.at(document, quarter, row) != ink && half.at(document, quarter, row) == ink, "a quarter along fills at half");
    passed &= check(half.at(document, late, row) != ink && full.at(document, late, row) == ink, "three quarters along fills when full");
    writePpm(PANEL_LEVEL_PPM_PATH, half.pixels, document.width, document.height);
    std::cout << "bar " << empty << " -> " << middle << " -> " << end << " of " << canvas->w << "\n";
    return passed;
}

/** An expression that stops working out keeps the drawing where it was. */
bool testUnknownExpression() {
    bool passed = true;
    Writer writer;
    writer.header(100, 100).op(80).word(60).number(10).named(60, 1, "USER:level");
    writer.op(200).word(1).op(205).word(2).word(0);
    writer.op(81).word(61).word(3).number(100).number(reference(60)).number(operation(4));
    writer.op(81).word(62).word(2).number(1).number(operation(60));
    writer.op(42).number(0).number(0).number(reference(61)).number(reference(62));
    writer.op(214).op(214);
    PanelDocument document;
    std::string error;
    if (!check(document.load(writer.bytes.data(), writer.bytes.size(), &error), error)) return false;
    const PanelNode* rect = findOp(document.roots, 42);
    passed &= check(document.resolve(rect->boxRight) == 10 && document.resolve(rect->boxBottom) == 0, "worked out at load");
    document.setVar("level", "f", "0");
    passed &= check(document.resolve(rect->boxRight) == 10, "dividing by zero keeps the last value");
    document.setVar("level", "f", "5");
    passed &= check(document.resolve(rect->boxRight) == 20, "and it goes on after");
    return passed;
}

/** The tablets' rule: only the add-on that gave the token can take it back. */
bool testPairing() {
    bool passed = true;
    std::string type;
    std::string code;
    std::string slot;
    std::string data;
    std::string token;
    std::string serverId;
    int revision = 0;
    Vars vars;
    bool read = panelTakeMessage(
        "{\"type\":\"welcome\",\"pairingCode\":\"123456\",\"token\":\"t1\",\"serverId\":\"home\"}",
        &type, &code, &slot, &revision, &data, &vars, &token, &serverId);
    passed &= check(read && code == "123456" && token == "t1" && serverId == "home", "a welcome names its add-on");

    PanelPairing pairing;
    passed &= check(!pairing.welcome("", "123456", "home") && pairing.token.empty(), "a code before pairing saves nothing");
    passed &= check(pairing.welcome("t1", "", "home") && pairing.token == "t1" && pairing.serverId == "home", "pairing is saved");
    passed &= check(!pairing.welcome("", "", "home"), "the same add-on again saves nothing");
    passed &= check(!pairing.welcome("", "654321", "other") && pairing.token == "t1", "another server's code keeps the token");
    passed &= check(!pairing.welcome("", "654321", "") && pairing.token == "t1", "a code with no id keeps the token");
    passed &= check(pairing.welcome("", "654321", "home") && pairing.token.empty() && pairing.serverId.empty(), "its own add-on's code drops the token");
    passed &= check(pairing.welcome("t2", "", "home") && pairing.token == "t2", "pairs again");

    PanelPairing older{"t0", ""};
    passed &= check(!older.welcome("", "111111", "home") && older.token == "t0", "a token with no known add-on is kept");
    passed &= check(older.welcome("", "", "home") && older.token == "t0" && older.serverId == "home", "the add-on that takes it is remembered");
    return passed;
}

/** Signs wait out a short drop, and are drawn inside the frame. */
bool testSigns() {
    bool passed = true;
    PanelLink link;
    passed &= check(link.sign(0, true, true, 0) == PanelSign::NONE, "connected shows nothing");
    passed &= check(link.sign(1000, true, false, 0) == PanelSign::NONE, "a drop shows nothing yet");
    passed &= check(link.sign(7000, true, false, 0) == PanelSign::NONE, "one retry later still nothing");
    passed &= check(link.sign(7500, true, true, 0) == PanelSign::NONE, "back in time");
    passed &= check(link.sign(8000, true, false, 0) == PanelSign::NONE && link.sign(15900, true, false, 0) == PanelSign::NONE, "a second drop is timed from its own start");
    passed &= check(link.sign(16000, true, false, 0) == PanelSign::CONNECTING, "a long drop");
    passed &= check(link.sign(17000, false, false, 0) == PanelSign::OFFLINE, "no Wi-Fi");
    passed &= check(link.sign(18000, true, false, 2) == PanelSign::REFUSED && link.sign(19000, false, false, 2) == PanelSign::OFFLINE, "refused, while there is Wi-Fi");
    passed &= check(link.sign(20000, true, true, 0) == PanelSign::NONE, "back again");
    passed &= check(link.sign(21000, true, false, 1) == PanelSign::NONE, "one refusal may be a restart");

    constexpr uint32_t PAGE = 0xFF123456u;
    for (int width : {720, 320}) {
        int height = width == 720 ? 720 : 240;
        for (PanelSign sign : {PanelSign::CONNECTING, PanelSign::OFFLINE, PanelSign::REFUSED}) {
            std::vector<uint32_t> pixels(static_cast<size_t>(width * height), PAGE);
            PanelRect rect = panelDrawSign(pixels.data(), width, height, sign);
            bool inside = rect.w > 0 && rect.x >= 0 && rect.y >= 0 && rect.x + rect.w <= width && rect.y + rect.h <= height;
            passed &= check(inside, "the sign fits " + std::to_string(width));
            int outside = 0;
            for (int index = 0; index < width * height; index++) {
                int x = index % width;
                int y = index / width;
                bool covered = x >= rect.x && x < rect.x + rect.w && y >= rect.y && y < rect.y + rect.h;
                if (!covered && pixels[static_cast<size_t>(index)] != PAGE) outside++;
            }
            passed &= check(outside == 0, "the page around the sign stays");
        }
    }
    std::vector<uint32_t> pixels(100, PAGE);
    passed &= check(panelDrawSign(pixels.data(), 10, 10, PanelSign::OFFLINE).w == 0, "no room, no sign");

    // Taking the sign away paints the page back as it was.
    std::vector<uint8_t> bytes = readFile(PANEL_LEVEL_PATH);
    PanelDocument document;
    std::string error;
    if (!check(document.load(bytes.data(), bytes.size(), &error), "level.rc: " + error)) return false;
    std::vector<uint32_t> frame(static_cast<size_t>(document.width * document.height));
    PanelFrame painted;
    document.layout();
    panelPaint(&document, frame.data(), document.width, document.height, PANEL_FONT_PATH, &painted);
    std::vector<uint32_t> before = frame;
    PanelRect rect = panelDrawSign(frame.data(), document.width, document.height, PanelSign::REFUSED);
    passed &= check(frame != before, "the sign is drawn");
    document.dirty = rect;
    document.layout();
    panelPaint(&document, frame.data(), document.width, document.height, PANEL_FONT_PATH, &painted);
    passed &= check(frame == before, "the page comes back under the sign");
    passed &= check(painted.dirty.w == rect.w && painted.dirty.h == rect.h, "only the sign's place is sent");
    return passed;
}

/** Brightness and standby follow the screen settings, and a pairing code is always bright. */
bool testStandby() {
    bool passed = true;
    PanelSettings settings;
    passed &= check(panelTakeSettings("{\"type\":\"settings\",\"settings\":{}}", &settings), "settings at their defaults");
    passed &= check(settings.brightness == 80 && settings.standbyMinutes == 10 && settings.standbyBrightness == 0 && !settings.standbyScreenOff, "the add-on's defaults");
    passed &= check(panelTakeSettings("{\"type\":\"settings\",\"settings\":{\"brightness\":0,\"standbyMinutes\":999,\"standbyBrightness\":7,\"standbyScreenOff\":true}}", &settings), "settings are read");
    passed &= check(settings.brightness == 1 && settings.standbyMinutes == 240 && settings.standbyBrightness == 7 && settings.standbyScreenOff, "settings stay in range");
    passed &= check(!panelTakeSettings("{\"type\":\"settings\"}", &settings) && settings.standbyBrightness == 7, "no settings change nothing");
    bool awake = true;
    passed &= check(panelTakeWake("{\"type\":\"wake\",\"awake\":false}", &awake) && !awake, "wake false");
    passed &= check(!panelTakeWake("{\"type\":\"wake\"}", &awake), "a wake without a value");
    passed &= check(panelState(false, 2) == "{\"type\":\"state\",\"awake\":false,\"page\":2}", "state message");
    passed &= check(panelState(true, 0, 3) == "{\"type\":\"state\",\"awake\":true,\"page\":0,\"wifi\":3}", "state message with the signal");

    constexpr int64_t MINUTE = 60 * 1000;
    PanelStandby standby;
    standby.tick(1000 * MINUTE, false);
    standby.sleep();
    passed &= check(standby.isAwake && standby.brightness(false) == 100 && standby.remainingMs(0) == -1, "no settings: full and awake");
    passed &= check(!standby.wake(0), "a touch while awake is a tap");

    settings = PanelSettings{60, 5, 10, false};
    standby.apply(settings, 0);
    passed &= check(standby.brightness(false) == 60 && standby.remainingMs(0) == 5 * MINUTE, "day brightness");
    standby.tick(5 * MINUTE - 1, false);
    passed &= check(standby.isAwake, "not yet");
    standby.apply(settings, 4 * MINUTE);
    standby.tick(5 * MINUTE, false);
    passed &= check(!standby.isAwake && standby.brightness(false) == 10, "the same settings again are no touch");
    passed &= check(standby.remainingMs(6 * MINUTE) == -1, "asleep already");
    passed &= check(standby.wake(6 * MINUTE) && standby.brightness(false) == 60, "the touch that wakes is no tap");
    passed &= check(!standby.wake(7 * MINUTE), "the next one is");
    standby.tick(11 * MINUTE, false);
    passed &= check(standby.isAwake, "a touch starts the wait again");
    standby.tick(12 * MINUTE, false);
    passed &= check(!standby.isAwake, "standby after the last touch");

    settings.standbyScreenOff = true;
    standby.apply(settings, 13 * MINUTE);
    passed &= check(!standby.isAwake && standby.brightness(false) == 0, "screen off is dark, and settings do not wake");
    passed &= check(standby.brightness(true) == 100, "a pairing code is bright");
    standby.tick(14 * MINUTE, true);
    passed &= check(standby.isAwake && standby.remainingMs(14 * MINUTE) == 5 * MINUTE, "a pairing code wakes the panel");
    standby.sleep();
    settings.standbyMinutes = 0;
    standby.apply(settings, 15 * MINUTE);
    standby.tick(9999 * MINUTE, false);
    passed &= check(standby.isAwake, "standby turned off wakes it and keeps it awake");
    return passed;
}

constexpr uint32_t WHITE = 0xFFFFFFFFu;
constexpr uint32_t BLACK = 0xFF000000u;

/** The operations that lay out and paint a small page, for a Writer. */
struct Page : Writer {
    Page& open(int code, int alignH = 1, int alignV = 4) {
        op(code).word(1);
        if (code == 205) word(0);
        if (code == 202 || code == 176 || code == 204 || code == 233) word(0).word(static_cast<uint32_t>(alignH)).word(static_cast<uint32_t>(alignV));
        if (code == 204 || code == 233) number(0);
        if (code == 203) word(0).word(1).word(4).number(0);
        return *this;
    }

    Page& size(float width, float height) {
        op(16).word(0).number(width).op(67).word(0).number(height);
        return *this;
    }

    Page& round(float radius) {
        op(54).number(radius).number(radius).number(radius).number(radius);
        return *this;
    }

    /** An outline in the colour [id] names, or in white when it is 0. [shape]: 0 square, 1 round ends, 2 rounded. */
    Page& border(float width, float radius, int shape, int id = 0, bool onEdge = false) {
        op(107).word(id > 0 ? 2 : 0).word(static_cast<uint32_t>(id)).word(onEdge ? 0 : 1).word(0).number(width).number(radius);
        return number(1), number(1), number(1), number(1), word(static_cast<uint32_t>(shape)), *this;
    }

    Page& fill(float level) {
        op(55).word(0).word(0).word(0).word(0).number(level).number(level).number(level).number(1).word(0);
        return *this;
    }

    Page& least(float width) {
        op(243);
        bytes.push_back(2);
        number(width).number(-1);
        return *this;
    }

    Page& path(const std::vector<float>& points) {
        op(123).word(7).word(static_cast<uint32_t>(points.size()));
        for (float point : points) number(point);
        op(124).word(7);
        return *this;
    }

    Page& close(int count = 1) {
        for (int index = 0; index < count; index++) op(214);
        return *this;
    }
};

bool loads(PanelDocument* document, const Page& page, const std::string& what) {
    std::string error;
    return check(document->load(page.bytes.data(), page.bytes.size(), &error), what + ": " + error);
}

/** Circles made of conics or quadratics are round, and take up the whole of their box. */
bool testCurves() {
    bool passed = true;
    const float weight = std::sqrt(0.5f);
    for (bool conic : {true, false}) {
        std::vector<float> points{reference(10), 90, 50};
        const float around[4][4] = {{90, 90, 50, 90}, {10, 90, 10, 50}, {10, 10, 50, 10}, {90, 10, 90, 50}};
        for (const auto& part : around) {
            points.insert(points.end(), {reference(conic ? 13 : 12), 0, 0, part[0], part[1], part[2], part[3]});
            if (conic) points.push_back(weight);
        }
        points.push_back(reference(15));
        Page page;
        page.header(100, 100);
        page.open(200).open(202).size(100, 100).fill(1).open(205).size(100, 100).path(points).close(3);
        PanelDocument document;
        if (!loads(&document, page, "curves")) return false;
        Painted painted = paint(&document);
        int wrong = 0;
        for (int y = 0; y < 100; y++) {
            for (int x = 0; x < 100; x++) {
                float dx = static_cast<float>(x) + 0.5f - 50.f;
                float dy = static_cast<float>(y) + 0.5f - 50.f;
                float edge = 40.f;
                if (!conic) {
                    // Each quarter is the parabola sqrt(40 - |dx|) + sqrt(40 - |dy|) = sqrt(40), seen from its corner.
                    float right = std::max(0.f, 40.f - std::fabs(dx));
                    float down = std::max(0.f, 40.f - std::fabs(dy));
                    edge = std::sqrt(right) + std::sqrt(down) >= std::sqrt(40.f) ? 1000.f : 0.f;
                }
                float away = std::sqrt(dx * dx + dy * dy);
                uint32_t color = painted.at(document, x, y);
                if (conic && away < edge - 1.f && color != BLACK) wrong++;
                if (conic && away > edge + 1.f && color != WHITE) wrong++;
                if (!conic && color != BLACK && color != WHITE) continue;
                if (!conic && (color == BLACK) != (edge > away)) wrong++;
            }
        }
        passed &= check(wrong == 0, std::string(conic ? "conics" : "quadratics") + " follow the curve, wrong pixels: " + std::to_string(wrong));
    }
    return passed;
}

/** What is inside a rounded box is cut to its shape, also through boxes in between, and no further. */
bool testRoundedClips() {
    bool passed = true;
    Page page;
    page.header(120, 120);
    // White page, a round box, a plain box in it, a second round box, and a black square over all of it.
    page.open(200).open(202, 2, 2).size(120, 120).fill(1);
    page.open(202, 1, 4).size(100, 100).round(20);
    page.open(202, 1, 4).size(100, 100);
    page.open(202, 1, 4).size(100, 50).round(10);
    page.open(202, 1, 4).size(100, 100).fill(0).close(5);
    // In the page's own corner, after the clips are over.
    page.open(202, 1, 4).size(8, 8).fill(0).close(2);
    PanelDocument document;
    if (!loads(&document, page, "clips")) return false;
    Painted painted = paint(&document);
    auto at = [&](int x, int y) { return painted.at(document, x, y); };
    passed &= check(at(11, 11) == WHITE && at(108, 11) == WHITE, "the outer box cuts the top corners");
    passed &= check(at(13, 13) == WHITE, "by its own, larger radius");
    passed &= check(at(60, 10) == BLACK && at(10, 40) == BLACK && at(109, 40) == BLACK, "the straight edges stay whole");
    passed &= check(at(10, 59) == WHITE && at(109, 59) == WHITE, "the inner box cuts the bottom corners");
    passed &= check(at(60, 59) == BLACK && at(60, 60) == WHITE && at(60, 100) == WHITE, "and what hangs out below");
    passed &= check(at(1, 1) == BLACK, "what comes after the box is whole");
    passed &= check(at(9, 30) == WHITE && at(119, 119) == WHITE, "nothing is drawn outside");
    return passed;
}

/** An outline follows the box and its corners, leaves the inside alone, takes no room, and changes colour with its variable. */
bool testBorders() {
    bool passed = true;
    constexpr int LINE = 9;
    for (bool onEdge : {false, true}) {
        Page page;
        page.header(120, 120);
        page.op(138).word(LINE).word(0xFF00FF00u).named(LINE, 2, "line");
        // A black page, and in its middle a box with no fill, a rounded one with a fill, and one that is all outline.
        page.open(200).open(202, 2, 2).size(120, 120).fill(0);
        page.open(202, 1, 4).size(100, 100).border(4, 0, 0, LINE, onEdge);
        page.open(202, 2, 2).size(100, 100).open(202, 2, 2).size(60, 60).round(20).fill(1).border(6, 20, 2, LINE, onEdge);
        page.open(202, 1, 4).size(8, 8).border(40, 0, 0).close(6);
        PanelDocument document;
        if (!loads(&document, page, "borders")) return false;
        Painted painted = paint(&document);
        std::string kind = onEdge ? " on the edge" : " inside";
        auto at = [&](int x, int y) { return painted.at(document, x, y); };
        constexpr uint32_t GREEN = 0xFF00FF00u;
        // The square box starts at 10. On its edge the line goes from 8 to 12, inside from 10 to 14, corner included.
        int first = onEdge ? 8 : 10;
        for (int step = 0; step < 4; step++) {
            passed &= check(at(first + step, 60) == GREEN && at(60, first + step) == GREEN, "the line" + kind);
            passed &= check(at(first + step, first + step) == GREEN, "its corner" + kind);
        }
        passed &= check(at(first - 1, 60) == BLACK && at(first + 4, 60) == BLACK, "no wider" + kind);
        passed &= check(at(20, 20) == BLACK, "a clear box stays clear" + kind);
        // The rounded one starts at 30 and is cut to its own shape, so on the edge only the inner half shows.
        passed &= check(at(29, 60) == BLACK && at(31, 60) == GREEN && at(35, 60) == (onEdge ? WHITE : GREEN), "a rounded line" + kind);
        passed &= check(at(37, 60) == WHITE && at(31, 31) == BLACK && at(33, 33) == BLACK, "its fill and corner" + kind);
        passed &= check(at(37, 37) == GREEN || onEdge, "the line goes round the corner" + kind);
        const PanelNode* whole = findOp(document.roots, 202);
        const PanelNode* inside = findOp(whole->children, 202);
        passed &= check(inside->x == 10 && inside->w == 100, "a border takes no room" + kind);
        // A live colour, and one that turns clear, are drawn again where they are and nowhere else.
        for (const char* color : {"FFFF0000", "00000000", "FF0000FF"}) {
            Painted before = paint(&document);
            passed &= check(document.setVar("line", "c", color), "the colour changes" + kind);
            Painted after = paint(&document);
            passed &= check(before.pixels != after.pixels && missed(document, before, after) == 0, std::string("only the outline, in ") + color + kind);
        }
        if (!onEdge) passed &= check(at(60, 60) == WHITE, "a line as wide as its box fills it");
    }
    // Corners larger than a low box end it round: the straight part between them stays.
    Page low;
    low.header(100, 20);
    low.open(200).open(202, 1, 4).size(100, 20).round(40).fill(1).close(2);
    PanelDocument pill;
    if (!loads(&pill, low, "pill")) return false;
    Painted round = paint(&pill);
    passed &= check(round.at(pill, 14, 1) == WHITE && round.at(pill, 1, 1) != WHITE, "a low box is a pill, not an oval");
    // A fill that comes after the outline covers it, as in the Android player.
    Page covered;
    covered.header(40, 40);
    covered.open(200).open(202, 1, 4).size(40, 40).border(4, 0, 0).fill(0).close(2);
    PanelDocument document;
    if (!loads(&document, covered, "covered")) return false;
    passed &= check(paint(&document).at(document, 1, 20) == BLACK, "a later fill covers the outline");
    return passed;
}

/** A drawing painted as an outline leaves its inside alone, and the next canvas fills again. */
bool testOutlines() {
    Page page;
    page.header(120, 60);
    page.open(200).open(203).size(120, 60).fill(0);
    // A paint that draws outlines 4 wide, in white.
    page.open(205).size(60, 60).op(40).word(5).word(4).word(WHITE).word(8 | 1 << 16).word(5).number(4);
    page.op(51).number(10).number(10).number(50).number(50).number(8).number(8);
    page.close();
    page.open(205).size(60, 60).op(40).word(2).word(4).word(WHITE);
    page.op(42).number(10).number(10).number(50).number(50);
    page.close(3);
    PanelDocument document;
    if (!loads(&document, page, "outlines")) return false;
    Painted painted = paint(&document);
    auto at = [&](int x, int y) { return painted.at(document, x, y); };
    bool passed = check(at(8, 30) == WHITE && at(11, 30) == WHITE && at(7, 30) == BLACK && at(12, 30) == BLACK, "an outline is as wide as it says");
    passed &= check(at(30, 30) == BLACK, "and empty inside");
    passed &= check(at(90, 30) == WHITE && at(69, 30) == BLACK, "the next canvas fills");
    return passed;
}

/** A component with no size of its own is as large as what is in it and its padding, so its outline is too. */
bool testWrappedSizes() {
    bool passed = true;
    for (int code : {202, 203, 204}) {
        for (bool fills : {false, true}) {
            Page page;
            page.header(200, 200);
            page.open(200).open(202, 1, 4).size(200, 200).open(code);
            page.op(58).number(5).number(6).number(7).number(8);
            page.border(2, 0, 0);
            page.open(202).size(30, 20).close().open(202).size(40, 10);
            // A child that takes all there is makes its parent do so too.
            if (fills) page.op(16).word(1).number(1);
            page.close(4);
            PanelDocument document;
            if (!loads(&document, page, "wrapped")) return false;
            document.layout();
            const PanelNode* outer = findOp(document.roots, 202);
            const PanelNode* wrapped = findOp(outer->children, code);
            float width = fills ? 200.f : (code == 203 ? 30.f + 40.f : 40.f) + 12.f;
            float height = (code == 204 ? 30.f : 20.f) + 14.f;
            std::string what = std::to_string(code) + " is " + std::to_string(wrapped->w) + " by " + std::to_string(wrapped->h);
            passed &= check(std::fabs(wrapped->w - width) < 0.1f && std::fabs(wrapped->h - height) < 0.1f, what);
            passed &= check(findOp(wrapped->children, 202)->x == 5 && findOp(wrapped->children, 202)->y == 6, what + ", inside its padding");
        }
    }
    // What is larger than its box is made to fit, and stays inside.
    for (int code : {202, 203}) {
        Page tight;
        tight.header(100, 100);
        tight.open(200).open(code, 2, 2).size(100, 20).open(202).size(60, 50).close(3);
        PanelDocument squeezed;
        if (!loads(&squeezed, tight, "tight")) return false;
        squeezed.layout();
        const PanelNode* kid = findOp(findOp(squeezed.roots, code)->children, 202);
        passed &= check(kid->y == 0 && kid->h == 20, "too tall for " + std::to_string(code) + ": " + std::to_string(kid->y) + ", " + std::to_string(kid->h));
    }
    passed &= check(std::fabs(panelTextLine(2048.f) - 2400.f) < 0.5f, "a line is as high as on Android");
    // With nothing to show it has no size, and gets one with its words.
    Page page;
    page.header(200, 100);
    page.text(5, "").named(5, 0, "words");
    page.open(200).open(202, 1, 4).size(200, 100).fill(1).open(202).fill(0).op(239).word(5);
    page.bytes.insert(page.bytes.end(), {0, 0});
    page.close(4);
    PanelDocument document;
    if (!loads(&document, page, "empty words")) return false;
    Painted before = paint(&document);
    passed &= check(before.at(document, 0, 5) == WHITE, "no words, no box");
    document.setVar("words", "s", "Lamp");
    Painted after = paint(&document);
    passed &= check(after.at(document, 0, 5) == BLACK && missed(document, before, after) == 0, "the box comes with its words");
    return passed;
}

/** A fit box shows the first child that fits, at its own size, in the place its alignment names. */
bool testFitBox() {
    bool passed = true;
    auto build = [](float width) {
        Page page;
        page.header(200, 200);
        page.open(200).open(202, 2, 2).size(200, 200).fill(1).open(204, 2, 2).size(width, 200).open(176, 2, 2);
        for (float wide : {180.f, 120.f, 60.f}) page.open(205).size(wide, wide / 3).least(wide).op(42).number(0).number(0).number(wide).number(wide / 3).op(214);
        page.close(4);
        return page;
    };
    const float cases[4][2] = {{190, 180}, {150, 120}, {100, 60}, {40, 40}};
    for (const auto& item : cases) {
        PanelDocument document;
        if (!loads(&document, build(item[0]), "fit box")) return false;
        paint(&document);
        const PanelNode* shown = nullptr;
        for (const PanelNode& child : findOp(document.roots, 176)->children) {
            if (child.op == 205 && child.shown) {
                passed &= check(shown == nullptr, "one child shows");
                shown = &child;
            }
        }
        if (!check(shown != nullptr, "a child shows")) return false;
        std::string what = " in " + std::to_string(item[0]) + ": " + std::to_string(shown->x) + "," + std::to_string(shown->y) + " " + std::to_string(shown->w);
        const PanelNode* box = findOp(document.roots, 176);
        passed &= check(std::fabs(box->w - shown->w) < 0.1f && std::fabs(box->h - shown->h) < 0.1f, "the box is as large as its child" + what);
        passed &= check(std::fabs(shown->w - item[1]) < 0.1f, "the largest that fits" + what);
        passed &= check(std::fabs(shown->x + shown->w / 2.f - 100.f) < 0.1f && std::fabs(shown->y + shown->h / 2.f - 100.f) < 0.1f, "in the middle" + what);
    }
    // A box with a size of its own keeps it, and its child goes where the alignment says.
    Page page;
    page.header(200, 200);
    page.open(200).open(176, 2, 4).size(200, 200).open(205).size(60, 20).close(3);
    PanelDocument document;
    if (!loads(&document, page, "sized fit box")) return false;
    document.layout();
    const PanelNode* child = findOp(document.roots, 205);
    passed &= check(child->x == 70 && child->y == 0, "a sized box aligns its child, at " + std::to_string(child->x) + "," + std::to_string(child->y));
    // A title that needs 150 keeps its first size, though its words are shorter than that.
    Page title;
    title.header(200, 200);
    title.text(5, "Lamp");
    title.open(200);
    title.open(202).size(200, 200).open(176).op(239).word(5);
    title.bytes.insert(title.bytes.end(), {0, 0});
    title.least(150).close().op(239).word(5);
    title.bytes.insert(title.bytes.end(), {0, 0});
    title.close(4);
    PanelDocument words;
    if (!loads(&words, title, "title")) return false;
    words.layout();
    const PanelNode* first = findOp(words.roots, 239);
    passed &= check(first->shown && first->w == 150, "a short title keeps its first size");
    return passed;
}

/** Text drawn at an anchor has its letters around it. */
bool testAnchoredText() {
    Page page;
    page.header(200, 100);
    page.text(5, "7:38 PM");
    page.open(200).open(202).size(200, 100).fill(1).open(205).size(200, 100);
    page.op(133).word(5).number(100).number(50).number(0).number(0).word(0);
    page.close(3);
    PanelDocument document;
    if (!loads(&document, page, "anchored text")) return false;
    Painted painted = paint(&document);
    int left = 200, top = 100, right = 0, bottom = 0;
    for (int y = 0; y < 100; y++) {
        for (int x = 0; x < 200; x++) {
            if (painted.at(document, x, y) == WHITE) continue;
            left = std::min(left, x);
            top = std::min(top, y);
            right = std::max(right, x + 1);
            bottom = std::max(bottom, y + 1);
        }
    }
    std::string where = std::to_string(left) + "," + std::to_string(top) + " to " + std::to_string(right) + "," + std::to_string(bottom);
    return check(right > left && std::abs(left + right - 200) <= 2 && std::abs(top + bottom - 100) <= 2, "letters around the anchor, " + where);
}

/** A text that gets longer moves what is beside it, so that is sent to the display too. */
bool testMovedNeighbour() {
    bool passed = true;
    for (bool boxed : {false, true}) {
        Page page;
        page.header(300, 100);
        page.text(5, "1").named(5, 0, "words");
        page.open(200).open(202).size(300, 100).fill(1);
        page.op(203).word(2).word(0).word(1).word(4).number(0);
        page.size(200, 40);
        if (boxed) page.open(176);
        page.op(239).word(5);
        page.bytes.insert(page.bytes.end(), {0, 0});
        page.close(boxed ? 2 : 1).open(202).size(20, 40).fill(0).close(4);
        PanelDocument document;
        if (!loads(&document, page, "row")) return false;
        Painted before = paint(&document);
        document.setVar("words", "s", "123456");
        Painted after = paint(&document);
        int moved = 0;
        for (size_t index = 0; index < before.pixels.size(); index++) moved += before.pixels[index] != after.pixels[index] ? 1 : 0;
        passed &= check(moved > 500 && missed(document, before, after) == 0, std::string(boxed ? "boxed" : "plain") + " text, moved " + std::to_string(moved) + ", not sent " + std::to_string(missed(document, before, after)));
    }
    return passed;
}


/** The display gets the same picture, only the area that changed, and the checksum follows the colors. */
bool testPixels() {
    std::vector<uint32_t> pixels(8 * 4, 0xFF0000FFu);
    std::vector<uint16_t> display(8 * 4, 0x1234);
    pixels[1 * 8 + 7] = 0xFFFF0000u;
    pixels[2 * 8 + 5] = 0xFF00FF00u;
    uint32_t first = panel_copy_pixels(pixels.data(), display.data(), 8, 5, 1, 3, 2);
    bool passed = check(display[1 * 8 + 5] == 0xF800 && display[1 * 8 + 7] == 0x001F && display[2 * 8 + 5] == 0x07E0, "colors at their own place");
    int touched = 0;
    for (uint16_t color : display) touched += color != 0x1234 ? 1 : 0;
    passed &= check(touched == 6, "nothing outside the area");
    passed &= check(panel_copy_pixels(pixels.data(), display.data(), 8, 5, 1, 3, 2) == first, "same picture, same checksum");
    pixels[2 * 8 + 7] = 0xFF00FFFFu;
    passed &= check(panel_copy_pixels(pixels.data(), display.data(), 8, 5, 1, 3, 2) != first, "another picture, another checksum");
    return passed;
}

/** Drawing and reading messages take the task's own kind of memory, for as long as it asks, and no other task's. */
bool testLargeMemory() {
    bool passed = true;
    std::vector<uint8_t> bytes = readFile(PANEL_LEVEL_PATH);
    PanelDocument document;
    std::string error;
    if (!check(document.load(bytes.data(), bytes.size(), &error), "level.rc: " + error)) return false;
    auto blocks = [](const auto& work) {
        size_t before = panelLargeBlocks();
        work();
        return panelLargeBlocks() - before;
    };
    std::vector<uint32_t> pixels(static_cast<size_t>(document.width) * static_cast<size_t>(document.height));
    auto draw = [&] { panelPaint(&document, pixels.data(), document.width, document.height, PANEL_FONT_PATH, nullptr); };
    auto read = [] { take("{\"type\":\"vars\",\"vars\":[{\"name\":\"on\",\"type\":\"i\",\"value\":\"1\"}]}"); };
    passed &= check(blocks(draw) == 0 && blocks(read) == 0, "ordinary memory unless asked");
    {
        PanelLargeMemory large;
        { PanelLargeMemory nested; }
        size_t drawn = blocks(draw);
        passed &= check(drawn > 100, "drawing takes large memory, blocks: " + std::to_string(drawn));
        passed &= check(blocks(read) >= 10, "so does cJSON");
        passed &= check(blocks([] { std::vector<int> some(100); some[99] = 1; }) > 0, "and `new`");
        size_t elsewhere = 1;
        std::thread([&] { elsewhere = blocks(read); }).join();
        passed &= check(elsewhere == 0, "another task keeps its own");
    }
    passed &= check(blocks(draw) == 0 && blocks(read) == 0, "and it ends");
    return passed;
}

/**
 * scroll.rc is a page of the add-on for a panel of 240 x 320: a column that scrolls, with in it a row that scrolls
 * sideways, a slider and a lower column that scrolls by itself. There is a second page like it.
 */
bool testScrolling() {
    std::vector<uint8_t> bytes = readFile(PANEL_SCROLL_PATH);
    PanelDocument document;
    std::string error;
    if (!check(document.load(bytes.data(), bytes.size(), &error), "scroll.rc: " + error)) return false;
    bool passed = true;
    paint(&document);
    const float x = 60;
    const float y = 130;
    int outer = document.scrollerAt(x, y, false, 1);
    int row = document.scrollerAt(x, 30, true, 1);
    passed &= check(outer != 0 && row != 0 && outer != row, "the column and the row in it scroll");
    if (!passed) return false;
    passed &= check(document.scrollerAt(x, y, false, -1) == 0, "a column at its start does not go back");
    passed &= check(document.scrollerAt(x, y, true, 0) == 0 && document.scrollerAt(x, 300, false, 0) == 0, "nothing else scrolls");

    // To the end and back, noting how far each part of the content was in sight.
    const PanelScroll start = document.scrolls[outer];
    for (int direction : {1, -1}) {
        float reached = direction > 0 ? start.h : start.content - start.h;
        int jumps = 0;
        while (document.scrollerAt(x, start.y + 1, false, direction) == outer && jumps < 20) {
            Painted before = paint(&document);
            document.scroll(outer, direction);
            const PanelScroll& now = document.scrolls[outer];
            float edge = direction > 0 ? now.offset : now.offset + now.h;
            passed &= check(direction > 0 ? edge <= reached : edge >= reached, "a jump leaves nothing out");
            reached = direction > 0 ? now.offset + now.h : now.offset;
            Painted after;
            after.pixels = before.pixels;
            panelPaint(&document, after.pixels.data(), document.width, document.height, PANEL_FONT_PATH, &after.frame);
            passed &= check(after.pixels != before.pixels && missed(document, before, after) == 0, "only the column is painted again");
            passed &= check(after.pixels == paint(&document).pixels, "it looks the same when the whole page is painted");
            jumps++;
        }
        passed &= check(std::fabs(reached - (direction > 0 ? start.content : 0.f)) < 1.f && jumps >= 2 && jumps < 6, "it stops at the end");
    }

    // The lower column goes first, and the page after it.
    document.scroll(outer, 1);
    document.scroll(outer, 1);
    int inner = document.scrollerAt(x, y, false, 1);
    passed &= check(inner != outer && inner != 0, "a column in a column goes first");
    for (int jump = 0; jump < 5; jump++) document.scroll(inner, 1);
    passed &= check(document.scrollerAt(x, y, false, 1) == outer, "at its end the page goes on");

    // Taps go by what is in sight.
    document.resetScrolls();
    passed &= check(document.hit(x, y).rfind("ax0|", 0) == 0, "a tap at the start");
    document.scroll(outer, 1);
    passed &= check(document.hit(x, 20).rfind("ax2|", 0) == 0, "a tap after a jump");
    passed &= check(document.hit(x, 290).rfind("_|page|", 0) == 0, "what is under the bar at the bottom is not hit");
    document.resetScrolls();
    document.scroll(row, 1);
    passed &= check(document.hit(x, 30).rfind("rx0|", 0) != 0 && document.hit(x, 30).rfind("rx", 0) == 0, "a tap in the row");
    passed &= check(document.scrolls[outer].offset == 0.f, "the row moves alone");

    // The same page again keeps its place.
    PanelDocument again;
    if (!check(again.load(bytes.data(), bytes.size(), &error), "scroll.rc again: " + error)) return false;
    paint(&again);
    again.keepScrolls(document);
    passed &= check(paint(&again).pixels == paint(&document).pixels, "a page that is built again stays where it was");
    passed &= check(document.resetScrolls() && !document.resetScrolls(), "back to the start");
    return passed;
}

bool testFixes() {
    bool passed = testMessages();
    passed &= testPages();
    passed &= testNesting();
    passed &= testAlpha();
    passed &= testExpressions();
    passed &= testLevelBar();
    passed &= testUnknownExpression();
    passed &= testPairing();
    passed &= testSigns();
    passed &= testStandby();
    passed &= testCurves();
    passed &= testRoundedClips();
    passed &= testBorders();
    passed &= testOutlines();
    passed &= testWrappedSizes();
    passed &= testFitBox();
    passed &= testPixels();
    passed &= testAnchoredText();
    passed &= testMovedNeighbour();
    passed &= testLargeMemory();
    passed &= testScrolling();
    return passed;
}

}  // namespace

/** Where a text goes on in a next line, for an alert. */
bool testsLines() {
    constexpr float SIZE = 20.f;
    auto width = [](const char* words) { return panelTextWidth(words, SIZE); };
    using Lines = std::vector<std::string>;
    bool passed = true;
    passed &= check(panelTextLines("", SIZE, 100, 3).empty(), "no words are no lines");
    passed &= check(panelTextLines("one two", SIZE, width("one two"), 1) == Lines{"one two"}, "what just fits stays whole");
    passed &= check(panelTextLines("one two three", SIZE, width("one two"), 3) == Lines{"one two", "three"}, "a line ends at a space");
    passed &= check(panelTextLines("one\n\ntwo", SIZE, 500, 5) == Lines{"one", "", "two"}, "a new line is kept");
    passed &= check(panelTextLines("one\ntwo", SIZE, 500, 1) == Lines{"one…"}, "a line that is left out shows");
    Lines cut = panelTextLines("one two three", SIZE, width("one two"), 1);
    bool isCut = cut.size() == 1 && cut[0].rfind("one", 0) == 0 && cut[0].find("…") != std::string::npos;
    passed &= check(isCut && width(cut[0].c_str()) <= width("one two"), "words that are left out show, in the same room");
    for (const char* words : {"Donaudampfschifffahrt", "ÄÖÜäöüßéÄÖÜäöüßé", "日本語日本語日本語", "a Donaudampfschifffahrt b"}) {
        for (float room : {1.f, 30.f, 75.f}) {
            Lines lines = panelTextLines(words, SIZE, room, 100);
            std::string all;
            for (const std::string& line : lines) {
                bool isOneLetter = line.size() <= 3;
                passed &= check(isOneLetter || panelTextWidth(line.c_str(), SIZE) <= room + 1.f, "a long word is cut to the room");
                all += line;
            }
            std::string expected = words;
            expected.erase(std::remove(expected.begin(), expected.end(), ' '), expected.end());
            all.erase(std::remove(all.begin(), all.end(), ' '), all.end());
            passed &= check(all == expected, "no letter is lost, nor cut in two");
        }
    }
    return passed;
}

/** A row [width] wide with a box of [room] in it, and then a text. */
Page rowPage(const std::string& words, float width, float room, int lines, float weight = 0) {
    Page page;
    page.header(300, 200);
    page.text(5, words);
    page.open(200).open(202).size(300, 200).fill(0).open(204).op(16).word(0).number(width);
    page.open(203);
    page.open(202).size(room, 20).close();
    page.op(239).word(5);
    page.bytes.insert(page.bytes.end(), {0, 4});
    page.bytes.push_back(3);
    page.word(0xFFFFFFFFu);
    page.bytes.push_back(5);
    page.number(20);
    page.bytes.push_back(7);
    page.number(weight);
    page.bytes.push_back(11);
    page.word(static_cast<uint32_t>(lines));
    page.close(5);
    return page;
}

/** In a row a long text ends where the row does, or goes on below. */
bool testLongTexts() {
    bool passed = true;
    const std::string words = "Living room ceiling lights above the table";
    for (int lines : {1, 2}) {
        PanelDocument document;
        if (!loads(&document, rowPage(words, 200, 40, lines), "a long text")) return false;
        document.wrapsText = true;
        document.layout();
        const PanelNode* text = findOp(document.roots, 239);
        const PanelNode* row = findOp(document.roots, 203);
        std::string what = std::to_string(lines) + " lines: " + std::to_string(text->w) + "x" + std::to_string(text->h);
        passed &= check(text->x == 40.f && text->w <= 160.5f && text->w > 100.f, "a long text stays in its row in " + what);
        float high = panelTextLine(20.f) * static_cast<float>(lines);
        passed &= check(std::fabs(text->h - high) < 0.1f && std::fabs(row->h - high) < 0.1f, "it is as high as its lines, " + what);
        Painted painted = paint(&document);
        bool isClear = true;
        for (int y = 0; y < 200; y++) {
            for (int x = 201; x < 300; x++) isClear = isClear && painted.at(document, x, y) == BLACK;
        }
        passed &= check(isClear, "nothing is drawn past its room in " + what);
    }
    return passed;
}

/** A column that collapses leaves out what would be cut in two, and shows it again once there is room. */
bool testCollapsing() {
    bool passed = true;
    const float line = panelTextLine(20.f);
    for (float high : {line * 2.f + 1.f, line * 1.5f, line * 0.5f}) {
        Page page;
        page.header(300, 200);
        page.text(5, "Name");
        page.text(6, "State");
        page.open(200).open(202).size(300, 200).fill(0).open(233).size(200, high);
        for (uint32_t id : {5u, 6u}) {
            page.op(239).word(id);
            page.bytes.insert(page.bytes.end(), {0, 2, 3});
            page.word(0xFFFFFFFFu);
            page.bytes.push_back(5);
            page.number(20);
            page.close();
        }
        page.close(3);
        PanelDocument document;
        if (!loads(&document, page, "a collapsing column")) return false;
        document.layout();
        std::vector<uint32_t> pixels = paint(&document).pixels;
        bool hasName = false;
        bool hasState = false;
        for (size_t at = 0; at < pixels.size(); at++) {
            if (pixels[at] == BLACK) continue;
            (static_cast<float>(at / 300) < line ? hasName : hasState) = true;
        }
        std::string what = std::to_string(high) + " high";
        passed &= check(hasName, "the name shows, " + what);
        passed &= check(hasState == (high > line * 2.f), "the state shows whole or not at all, " + what);
    }
    return passed;
}

/** A heavier text is drawn with more ink, and has the room that its own letters need. */
bool testBold() {
    std::vector<uint8_t> bold = readFile(PANEL_BOLD_FONT_PATH);
    if (!check(!bold.empty(), "there is a bold font")) return false;
    constexpr float SIZE = 20.f;
    const std::string words = "Kitchen";
    bool passed = check(panelFaceOf(words, 700) == PanelFace::REGULAR, "without a bold font everything is regular");
    panelSetFont(bold.data(), bold.size(), PanelFace::BOLD);
    passed &= check(panelFaceOf(words, 700) == PanelFace::BOLD && panelFaceOf(words, 600) == PanelFace::BOLD, "bold");
    passed &= check(panelFaceOf(words, 400) == PanelFace::REGULAR && panelFaceOf(words, 0) == PanelFace::REGULAR, "not bold");
    passed &= check(panelFaceOf(words, 500) == PanelFace::REGULAR, "medium has no font here");
    passed &= check(panelFaceOf("Kitchen ↑", 700) == PanelFace::REGULAR, "a letter that bold lacks makes it regular");
    passed &= check(panelFaceOf("Living\nroom", 700) == PanelFace::BOLD, "the end of a line is no letter");
    float wide = panelTextWidth(words.c_str(), SIZE, PanelFace::BOLD);
    passed &= check(std::fabs(wide - panelTextWidth(words.c_str(), SIZE)) > 0.5f, "bold has its own widths");
    std::vector<int> inks;
    for (float weight : {400.f, 700.f}) {
        PanelDocument document;
        if (!loads(&document, rowPage(words, 200, 40, 1, weight), "bold")) return false;
        document.wrapsText = true;
        document.layout();
        const PanelNode* text = findOp(document.roots, 239);
        float expected = weight > 400.f ? wide : panelTextWidth(words.c_str(), SIZE);
        passed &= check(std::fabs(text->w - expected) < 0.1f, "a text is as wide as it is drawn");
        inks.push_back(inkCount(paint(&document).pixels));
        // The same on a canvas, where the paint says how heavy.
        Page canvas;
        canvas.header(200, 100);
        canvas.text(5, words);
        canvas.open(200).open(202).size(200, 100).fill(0).open(205).size(200, 100);
        canvas.op(40).word(4).word(4).word(0xFFFFFFFFu).word(16u | static_cast<uint32_t>(weight) << 16).word(3);
        canvas.op(133).word(5).number(100).number(50).number(0).number(0).word(0);
        canvas.close(3);
        PanelDocument drawing;
        if (!loads(&drawing, canvas, "bold on a canvas")) return false;
        inks.push_back(inkCount(paint(&drawing).pixels));
    }
    passed &= check(inks[2] > inks[0] && inks[3] > inks[1], "bold has more ink");
    return passed;
}

int main() {
    std::string type;
    std::string pairingCode;
    std::string slot;
    int revision = 0;
    std::string encoded;
    std::vector<std::tuple<std::string, std::string, std::string>> vars;
    std::string welcome = "{\"type\":\"welcome\",\"pairingCode\":\"123456\",\"features\":[]}";
    if (!panelTakeMessage(welcome, &type, &pairingCode, &slot, &revision, &encoded, &vars) || pairingCode != "123456") {
        std::cerr << "welcome parse failed\n";
        return 1;
    }
    std::string hello = panelHello("panel-1", "Kitchen panel", 320, 240, 1.f);
    if (hello.find("\"capabilities\":[\"panel\"]") == std::string::npos || hello.find("token") != std::string::npos) {
        std::cerr << "hello is missing the panel capability\n";
        return 1;
    }
    if (panelHello("panel-1", "Kitchen panel", 320, 240, 1.f, "", true, true, true, true).find("[\"panel\",\"panelScroll\",\"notifications\",\"panelCards\",\"panelPictures\"]") == std::string::npos) {
        std::cerr << "hello is missing what the panel can do\n";
        return 1;
    }
    std::string token;
    std::string adopted = "{\"type\":\"welcome\",\"token\":\"abc\",\"features\":[]}";
    if (!panelTakeMessage(adopted, &type, &pairingCode, &slot, &revision, &encoded, &vars, &token) || token != "abc") {
        std::cerr << "welcome token parse failed\n";
        return 1;
    }
    std::string trusted = panelHello("panel-1", "Kitchen panel", 320, 240, 1.f, "abc");
    if (trusted.find("\"token\":\"abc\"") == std::string::npos) {
        std::cerr << "hello omitted the token\n";
        return 1;
    }
    std::vector<uint32_t> badge(80 * 24, 0);
    panelDrawText(badge.data(), 80, 24, 80, "123456", 2, 2, 3, 0xFFFFFFFFu);
    if (inkCount(badge) < 20) {
        std::cerr << "pairing font drew nothing\n";
        return 1;
    }

    std::ifstream input(PANEL_RC_PATH, std::ios::binary);
    std::vector<uint8_t> bytes((std::istreambuf_iterator<char>(input)), std::istreambuf_iterator<char>());
    if (bytes.empty()) {
        std::cerr << "missing " << PANEL_RC_PATH << "\n";
        return 1;
    }
    PanelDocument document;
    std::string error;
    if (!document.load(bytes.data(), bytes.size(), &error)) {
        std::cerr << "decode failed: " << error << "\n";
        return 1;
    }
    std::cout << "document bytes " << document.byteSize
              << " page " << document.width << "x" << document.height
              << " texts " << document.texts.size()
              << " paths " << document.paths.size()
              << " names " << document.names.size() << "\n";
    for (const PanelNode& root : document.roots) dump(root, 0);

    std::string action = hitSomewhere(document);
    if (action.empty()) {
        std::cerr << "no click action\n";
        return 1;
    }
    std::cout << "hit " << action << "\n";
    if (!document.hit(40.f, 40.f).empty()) {
        std::cerr << "clock area returned an action\n";
        return 1;
    }
    if (document.hit(150.f, 180.f).find('|') == std::string::npos) {
        std::cerr << "lamp tile did not return an action\n";
        return 1;
    }
    std::string wire = panelAction(7, action, 0);
    if (wire.find(action) == std::string::npos) {
        std::cerr << "action was not encoded\n";
        return 1;
    }

    std::string renamed;
    for (const auto& named : document.names) {
        auto kind = document.nameTypes.find(named.second);
        if (kind != document.nameTypes.end() && kind->second == 0) {
            const std::string* before = document.text(named.second);
            std::string original = before == nullptr ? "" : *before;
            if (!document.setVar(named.first, "s", "12:34")) {
                std::cerr << "var " << named.first << " did not change\n";
                return 1;
            }
            const std::string* after = document.text(named.second);
            if (after == nullptr || *after != "12:34" || *after == original) {
                std::cerr << "var " << named.first << " was replaced in the document\n";
                return 1;
            }
            renamed = named.first;
            break;
        }
    }
    if (renamed.empty()) {
        std::cerr << "document has no named string\n";
        return 1;
    }
    document.layout();

    std::ifstream fontFile(PANEL_FONT_PATH, std::ios::binary);
    std::vector<uint8_t> fontBytes((std::istreambuf_iterator<char>(fontFile)), std::istreambuf_iterator<char>());
    if (!fontBytes.empty()) panelSetFont(fontBytes.data(), fontBytes.size());
    if (!testsLines()) return 1;

    std::vector<uint32_t> pixels(static_cast<size_t>(document.width * document.height), 0);
    PanelFrame frame;
    if (!panelPaint(&document, pixels.data(), document.width, document.height, PANEL_FONT_PATH, &frame)) {
        std::cerr << "paint failed\n";
        return 1;
    }
    int ink = inkCount(pixels);
    std::cout << "frame us " << frame.microseconds
              << " dirty " << frame.dirty.x << "," << frame.dirty.y
              << " " << frame.dirty.w << "x" << frame.dirty.h
              << " ink " << ink << "\n";
    if (ink < 100) {
        std::cerr << "frame is blank\n";
        return 1;
    }
    if (frame.dirty.w <= 0 || frame.dirty.h <= 0 || frame.dirty.w > document.width || frame.dirty.h > document.height) {
        std::cerr << "dirty rectangle is outside the panel\n";
        return 1;
    }
    if (!writePpm(PANEL_PPM_PATH, pixels, document.width, document.height)) {
        std::cerr << "ppm was not written\n";
        return 1;
    }
    if (!testFixes()) return 1;
    if (!testLongTexts() || !testCollapsing() || !testBold()) return 1;
    std::cout << "fixes ok\n";
    std::cout << "var " << renamed << " updated without a new document\n";
    return 0;
}
