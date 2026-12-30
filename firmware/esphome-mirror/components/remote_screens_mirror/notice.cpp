#include "notice.h"

#include <algorithm>

namespace {

constexpr uint32_t PAGE = 0x0F1316;
constexpr uint32_t CARD = 0x181C1F;
constexpr uint32_t DIGIT = 0x252B30;
constexpr uint32_t LINE = 0x2C3338;
constexpr uint32_t INK = 0xF2F5F6;
constexpr uint32_t QUIET = 0xA9B4BA;
constexpr uint32_t ACCENT = 0x14C4A8;
constexpr uint32_t BUTTON = 0x07826F;

constexpr int STEP_COUNT = 3;
constexpr int DIGIT_COUNT = 6;
constexpr int SECONDS_PER_MINUTE = 60;

/** The sizes of everything, for a glass of about the same size. */
struct Look {
    /** The shorter side of the smallest glass that this is meant for. */
    int from;

    const Font* small;
    const Font* title;
    const Font* button;
    const Font* value;
    int padding;
    int gap;
    int radius;
    int bar;
    int digitWidth;

    /** Cards, bars and buttons get no wider, so that they stay together on a wide glass. */
    int widest;

    /** In the middle: when the panel starts, when it is paired, and without a connection. */
    const Logo* startLogo;
    const Logo* pairedLogo;
    const Logo* lostLogo;

    /** With a title, in the corner of a page, and in the mark on somebody's page. */
    const Logo* titleLogo;
    const Logo* cornerLogo;
    const Logo* markLogo;
};

constexpr Look LOOKS[] = {
    {700, &FONT_20, &FONT_40, &FONT_30, &FONT_56, 40, 20, 16, 8, 84, 640, &LOGO_260, &LOGO_200, &LOGO_200, &LOGO_96, &LOGO_52, &LOGO_52},
    {460, &FONT_18, &FONT_30, &FONT_24, &FONT_40, 28, 16, 12, 6, 60, 480, &LOGO_200, &LOGO_160, &LOGO_132, &LOGO_72, &LOGO_40, &LOGO_40},
    {300, &FONT_14, &FONT_24, &FONT_20, &FONT_30, 22, 12, 10, 4, 42, 436, &LOGO_132, &LOGO_112, &LOGO_96, &LOGO_52, &LOGO_30, &LOGO_28},
    {0, &FONT_12, &FONT_20, &FONT_18, &FONT_24, 14, 8, 8, 3, 34, 240, &LOGO_96, &LOGO_72, &LOGO_72, &LOGO_36, &LOGO_24, &LOGO_20},
};

/** From large to small, for words that have to fit on one line. */
constexpr const Font* FONTS[] = {&FONT_56, &FONT_40, &FONT_30, &FONT_24, &FONT_20, &FONT_18, &FONT_14, &FONT_12};

struct Field {
    std::string label;
    std::string value;
};

/** What a notice says, before it has a place. */
struct Content {
    /** 1 to 3 while the board is being paired, or 0. */
    int step = 0;
    std::string title;
    std::string line;
    std::vector<Field> fields;
    std::string code;
    std::string button;

    /** Of the look, in the middle above the title. Then the words are in the middle too. */
    const Logo* Look::*largeLogo = nullptr;

    /** With the logo next to it, for a low glass. Without one the logo is in the corner. */
    std::string shortTitle;
    std::string hint;
};

Content contentOf(const Notice& notice) {
    Content content;
    switch (notice.kind) {
        case Notice::Kind::ADDRESS:
            content.step = 1;
            content.title = "Add this panel in the editor";
            content.fields = {{"Panel address", notice.value}};
            content.hint = "Open ESP32 panels in the editor and type this address.";
            break;
        case Notice::Kind::CODE:
            content.step = 2;
            content.title = "Type this code";
            content.code = notice.value;
            content.hint = "Type it in the editor, where you added the panel.";
            break;
        case Notice::Kind::CONFIRM:
            content.step = 3;
            content.title = "Did you just type the code?";
            content.button = "Tap to pair";
            content.hint = "If it wasn't you, leave it. This closes by itself.";
            break;
        case Notice::Kind::PAIRED:
            content.largeLogo = &Look::pairedLogo;
            content.title = "Paired";
            content.line = "Your page is on its way.";
            break;
        case Notice::Kind::HOTSPOT:
            content.title = "Connect this panel to Wi-Fi";
            content.shortTitle = "Connect to Wi-Fi";
            content.fields = {{"Network", notice.value}, {"Password", notice.detail}};
            content.hint = "Join this network on your phone, then choose your own.";
            break;
        case Notice::Kind::FORGET:
            content.title = "Unpair this panel?";
            content.button = "Tap to unpair";
            content.hint = "To keep it paired, leave it. This closes by itself.";
            break;
        case Notice::Kind::CONNECTING:
            content.largeLogo = &Look::lostLogo;
            content.title = "No connection";
            content.line = "Trying again by itself. Your page comes back when the add-on answers.";
            content.hint = "Panel address: " + notice.value;
            break;
        case Notice::Kind::OFFLINE:
            content.largeLogo = &Look::lostLogo;
            content.title = "No connection";
            content.line = "This panel is not on your network. It keeps trying by itself.";
            break;
        case Notice::Kind::RECONNECTING: content.title = "Reconnecting"; break;
        case Notice::Kind::START:
            content.largeLogo = &Look::startLogo;
            content.title = "Remote Screens";
            content.line = "One moment.";
            break;
        case Notice::Kind::LOADING:
            content.largeLogo = &Look::startLogo;
            content.title = "Loading your page";
            content.line = "Waiting for Remote Screens.";
            break;
        case Notice::Kind::CHOOSE_SCREEN:
            content.title = "Choose a screen for this panel";
            content.fields = {{"Code", notice.value}};
            content.hint = "Find this code in the list of tablets in the editor, and press Pair there.";
            break;
        case Notice::Kind::NONE: break;
    }
    return content;
}

std::vector<std::string> wrap(const Font& font, const std::string& words, int width) {
    std::vector<std::string> lines;
    for (size_t at = 0; at < words.size();) {
        size_t end = std::min(words.find(' ', at), words.size());
        std::string word = words.substr(at, end - at);
        if (!lines.empty() && widthOf(font, lines.back() + " " + word) <= width) {
            lines.back() += " " + word;
        } else {
            lines.push_back(word);
        }
        at = end + 1;
    }
    return lines;
}

/** The largest font up to [first] in which [words] have all their letters and fit on one line. */
const Font& fontFor(const Font& first, const std::string& words, int width) {
    for (const Font* font : FONTS) {
        if (font->size > first.size || widthOf(*font, words) > width) continue;
        if (std::all_of(words.begin(), words.end(), [font](char letter) { return findLetter(*font, letter) != nullptr; })) return *font;
    }
    return FONT_12;
}

/** Places the parts of one notice from the top down. */
class Placer {
public:
    Placer(const Look& look, int left, int width) : look(look), left(left), width(width), blockWidth(std::min(width, look.widest)) {}

    void box(const Area& area, uint32_t color, int radius) {
        layout.parts.push_back({Part::Kind::BOX, area, color, std::min({radius, area.width / 2, area.height / 2}), nullptr, ""});
    }

    void words(const Font& font, const std::string& said, int x, int y, uint32_t color) {
        layout.parts.push_back({Part::Kind::TEXT, {x, y, widthOf(font, said), font.lineHeight}, color, 0, &font, said});
    }

    void lines(const Font& font, const std::string& said, uint32_t color) {
        for (const std::string& line : wrap(font, said, width)) {
            words(font, line, isCentred ? left + (width - widthOf(font, line)) / 2 : left, y, color);
            y += font.lineHeight;
        }
    }

    void steps(int current) {
        int barWidth = (width - (STEP_COUNT - 1) * look.gap / 2) / STEP_COUNT;
        for (int step = 0; step < STEP_COUNT; step++) {
            box({left + step * (barWidth + look.gap / 2), y, barWidth, look.bar}, step < current ? ACCENT : LINE, look.bar / 2);
        }
        y += look.bar + look.gap / 2;
        lines(*look.small, "Step " + std::to_string(current) + " of " + std::to_string(STEP_COUNT), QUIET);
    }

    void card(const std::vector<Field>& fields) {
        size_t card = layout.parts.size();
        int inside = look.gap;
        int top = y;
        box({}, CARD, look.radius);
        // Names and passwords are longer than an address, and look better in one size.
        const Font* font = fields.size() > 1 ? look.title : look.value;
        for (const Field& field : fields) font = &fontFor(*font, field.value, blockWidth - 2 * inside);
        for (const Field& field : fields) {
            y += inside;
            words(*look.small, field.label, left + inside, y, QUIET);
            y += look.small->lineHeight;
            words(*font, field.value, left + inside, y, ACCENT);
            y += font->lineHeight;
        }
        y += inside;
        layout.parts[card].area = {left, top, blockWidth, y - top};
        layout.parts[card].radius = look.radius;
    }

    void code(const std::string& digits) {
        int between = look.gap / 2;
        int groups = 2 * look.gap;
        int boxWidth = std::min(look.digitWidth, (blockWidth - (DIGIT_COUNT - 2) * between - groups) / DIGIT_COUNT);
        int boxHeight = boxWidth * 4 / 3;
        int x = left;
        for (size_t at = 0; at < digits.size(); at++) {
            std::string digit = digits.substr(at, 1);
            const Font& font = fontFor(*look.value, digit, boxWidth);
            box({x, y, boxWidth, boxHeight}, DIGIT, look.radius);
            words(font, digit, x + (boxWidth - widthOf(font, digit)) / 2, y + (boxHeight - font.lineHeight) / 2, INK);
            x += boxWidth + (at == DIGIT_COUNT / 2 - 1 ? groups : between);
        }
        codeWidth = x - between - left;
        y += boxHeight;
    }

    void clock(int secondsLeft, int secondsInAll) {
        int top = y;
        int filled = codeWidth * std::clamp(secondsLeft, 0, secondsInAll) / std::max(1, secondsInAll);
        box({left, y, codeWidth, look.bar}, LINE, look.bar / 2);
        if (filled >= look.bar) box({left, y, filled, look.bar}, ACCENT, look.bar / 2);
        y += look.bar + look.gap / 2;
        std::string seconds = std::to_string(secondsLeft % SECONDS_PER_MINUTE);
        if (seconds.size() < 2) seconds.insert(0, "0");
        lines(*look.small, "Ends in " + std::to_string(secondsLeft / SECONDS_PER_MINUTE) + ":" + seconds, QUIET);
        layout.clock = {left, top, codeWidth, y - top};
    }

    void button(const std::string& said) {
        int height = look.button->lineHeight + 2 * look.gap;
        box({left, y, blockWidth, height}, BUTTON, height / 2);
        words(*look.button, said, left + (blockWidth - widthOf(*look.button, said)) / 2, y + look.gap, INK);
        y += height;
    }

    void logo(const Logo& mark, int x, int top) {
        Part part;
        part.kind = Part::Kind::LOGO;
        part.area = {x, top, mark.size, mark.size};
        part.logo = &mark;
        layout.parts.push_back(part);
    }

    /** Puts [mark] at the right end, from [top] down, unless something is there. The first part is the page itself. */
    void cornerLogo(const Logo& mark, int top) {
        int x = left + width - mark.size;
        int room = look.gap / 2;
        bool isTaken = std::any_of(layout.parts.begin() + 1, layout.parts.end(), [&](const Part& part) {
            return part.area.x + part.area.width > x - room && part.area.y + part.area.height > top && part.area.y < top + mark.size + room;
        });
        if (!isTaken) logo(mark, x, top);
    }

    /** Moves everything from part [first] on by [by] pixels. */
    void moveDown(size_t first, int by) {
        for (size_t at = first; at < layout.parts.size(); at++) layout.parts[at].area.y += by;
        layout.clock.y += by;
        y += by;
    }

    const Look& look;
    const int left;
    const int width;
    const int blockWidth;
    bool isCentred = false;
    int codeWidth = 0;
    int y = 0;
    NoticeLayout layout;
};

NoticeLayout layOutPage(const Content& content, const Notice& notice, const Look& look, int width, int height, bool isLow, bool hasHint) {
    Placer placer(look, look.padding, width - 2 * look.padding);
    placer.isCentred = content.largeLogo != nullptr;
    placer.box({0, 0, width, height}, PAGE, 0);
    placer.y = look.padding;
    int corner = placer.y;
    if (content.step > 0) {
        // Next to the number of the step, below the bars.
        corner += look.bar + look.gap / 2;
        placer.steps(content.step);
        placer.y += look.gap;
    }
    int top = placer.y;

    size_t hint = placer.layout.parts.size();
    int bottom = height - look.padding;
    if (hasHint && !content.hint.empty()) {
        placer.lines(*look.small, content.hint, QUIET);
        int hintHeight = placer.y - top;
        placer.moveDown(hint, bottom - hintHeight - top);
        bottom -= hintHeight + look.gap;
    }

    size_t middle = placer.layout.parts.size();
    placer.y = top;
    if (content.largeLogo != nullptr) {
        const Logo& logo = *(look.*content.largeLogo);
        placer.logo(logo, (width - logo.size) / 2, placer.y);
        placer.y += logo.size + look.gap;
    }
    if (!content.shortTitle.empty()) placer.logo(*look.titleLogo, placer.left, placer.y);
    if (!content.shortTitle.empty() && isLow) {
        int size = look.titleLogo->size;
        const Font& font = fontFor(*look.title, content.shortTitle, placer.width - size - look.gap);
        placer.words(font, content.shortTitle, placer.left + size + look.gap, placer.y + (size - font.lineHeight) / 2, INK);
        placer.y += size;
    } else {
        if (!content.shortTitle.empty()) placer.y += look.titleLogo->size + look.gap;
        placer.lines(*look.title, content.title, INK);
    }
    if (!content.line.empty()) {
        placer.y += look.gap / 2;
        placer.lines(*look.small, content.line, QUIET);
    }
    placer.y += look.gap;
    if (!content.fields.empty()) placer.card(content.fields);
    if (!content.button.empty()) placer.button(content.button);
    if (!content.code.empty()) {
        placer.code(content.code);
        placer.y += look.gap;
        placer.clock(notice.secondsLeft, notice.secondsInAll);
    }
    int room = bottom - placer.y;
    placer.moveDown(middle, std::max(0, room / 2));
    if (content.largeLogo == nullptr && content.shortTitle.empty()) placer.cornerLogo(*look.cornerLogo, corner);
    placer.layout.fits = room >= 0;
    return placer.layout;
}

/** A mark in the corner of the page that is there. */
NoticeLayout layOutMark(const Content& content, const Look& look) {
    const Logo& logo = *look.markLogo;
    int indent = look.gap + logo.size + look.gap / 2;
    int height = std::max(look.small->lineHeight, logo.size) + look.gap;
    Area mark{look.gap, look.gap, indent + widthOf(*look.small, content.title) + look.gap, height};
    Placer placer(look, mark.x + indent, mark.width - indent - look.gap);
    // Its corners are square, as the page shows through round ones.
    placer.box(mark, CARD, 0);
    placer.logo(logo, mark.x + look.gap, mark.y + (height - logo.size) / 2);
    placer.y = mark.y + (height - look.small->lineHeight) / 2;
    placer.lines(*look.small, content.title, INK);
    placer.layout.box = mark;
    return placer.layout;
}

}  // namespace

bool isMark(const Notice& notice) {
    return notice.kind == Notice::Kind::RECONNECTING;
}

NoticeLayout layOut(const Notice& notice, int width, int height) {
    Content content = contentOf(notice);
    for (const Look& look : LOOKS) {
        if (look.from > std::min(width, height)) continue;
        if (isMark(notice)) return layOutMark(content, look);
        for (bool isLow : {false, true}) {
            NoticeLayout layout = layOutPage(content, notice, look, width, height, isLow, true);
            if (layout.fits) return layout;
        }
    }
    // The advice at the bottom is what a very small glass can do without.
    return layOutPage(content, notice, *std::prev(std::end(LOOKS)), width, height, true, false);
}

void drawNotice(Glass* glass, int width, int height, const Notice& notice, int quarters) {
    bool isSideways = quarters % 2 != 0;
    Area page{0, 0, isSideways ? height : width, isSideways ? width : height};
    NoticeLayout layout = layOut(notice, page.width, page.height);
    paint(glass, layout.parts, isMark(notice) ? layout.box : page, {quarters, width, height});
}

void drawClock(Glass* glass, int width, int height, const Notice& notice, int quarters) {
    bool isSideways = quarters % 2 != 0;
    NoticeLayout layout = layOut(notice, isSideways ? height : width, isSideways ? width : height);
    paint(glass, layout.parts, layout.clock, {quarters, width, height});
}
