#include "panel_player.h"

#include "expression.h"

#include <cmath>
#include <cstring>
#include <fstream>
#include <iostream>
#include <string>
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
    return passed;
}

}  // namespace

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
    std::cout << "fixes ok\n";
    std::cout << "var " << renamed << " updated without a new document\n";
    return 0;
}
