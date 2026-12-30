#pragma once

#include <cstdint>
#include <functional>
#include <map>
#include <string>
#include <tuple>
#include <vector>

#include "panel_player.h"

/** One frame as the board shows it: RGB565 in this computer's own byte order, row by row. */
using Picture = std::vector<uint16_t>;

/** Name, type and value of each variable that a message sets. */
using PanelVars = std::vector<std::tuple<std::string, std::string, std::string>>;

/** What the panel shows and does, as `main.cpp` of the panel firmware does it, but without the hardware. */
class Page {
public:
    /** [send] takes a message for the add-on. */
    Page(int width, int height, std::function<void(const std::string&)> send);

    /** Takes a message from the add-on. A welcome is not for here, but for [welcome]. */
    void message(const std::string& type, const std::string& json, int64_t nowMs);
    void welcome(const std::string& pairingCode);
    void setSign(PanelSign next);

    /**
     * A finger landed. Shows the tile as pressed and runs its action. In a row or column that scrolls the action waits
     * for [release], as the finger may be about to swipe. Without [canTap] it presses nothing, but may still swipe.
     */
    void press(int x, int y, int64_t nowMs, bool canTap = true);

    /** The finger is now here. A swipe moves what is under it by about its own length, once. */
    void move(int x, int y, int64_t nowMs);
    void release(int x, int y, int64_t nowMs);

    /** Let go, from a board that does not say where. */
    void release(int64_t nowMs);

    /** Wakes from standby, without pressing anything. True when it was in standby. */
    bool wake(int64_t nowMs);
    void tick(int64_t nowMs);

    /**
     * Whether somebody can see the panel. While its board is away, an alert or a banner waits with closing by itself.
     * Say it before each [tick].
     */
    void setSeen(bool next) { isSeen = next; }

    /** The board's Wi-Fi signal from 0 to 4, or -1 when it is not known. The add-on hears of a new one at the next [tick]. */
    void setSignal(int level) { signal = level; }

    /** Draws everything into [picture]. */
    void draw(Picture* picture);

    /** False until the add-on sent a page. */
    bool hasDocument() const { return isReady; }

    /** False when [draw] has only the [code] to show: no page, and no alert or banner either. A card needs a page. */
    bool hasPicture() const { return isReady || alert.isOpen || banner.isOpen; }

    /** An alert takes the whole page, and may be urgent. */
    bool hasAlert() const { return alert.isOpen; }

    /** With this the add-on asks somebody to give the panel a screen. Empty when it does not. */
    const std::string& code() const { return pairingCode; }

    /** True when [draw] would give something new since the last time. */
    bool isChanged = true;

    /** Goes up when other tiles take the place of the ones on show. */
    int layout = 0;
    int brightness = 100;

private:
    /** Something over the page: a card or an alert, which take all of it, or a banner. Only a card changes while open. */
    struct Overlay {
        bool isOpen = false;
        PanelDocument document;
        int revision = 0;
        std::vector<uint32_t> pixels;
        bool isDrawn = false;

        /** When it closes by itself, or 0 for never. */
        int64_t endsAt = 0;

        bool load(const std::string& encoded);
        void startTimer(int seconds, int64_t nowMs) { endsAt = seconds > 0 ? nowMs + int64_t{seconds} * 1000 : 0; }
    };

    void takeDocument(const std::string& json, int64_t nowMs);
    void takeAlert(const std::string& json, const std::string& encoded, int nextRevision, int64_t nowMs);
    void takeCard(const std::string& encoded, int nextRevision, const PanelVars& vars);
    void takeBanner(const std::string& json, int64_t nowMs);
    void takePicture(const std::string& json);

    /** Shows [next] in place of what [overlay] had. */
    void open(Overlay* overlay, Overlay next);
    void close(Overlay* overlay);

    /** Closes the card and tells the add-on, which would go on sending it what changes. */
    void leaveCard();

    /** Closes the banner and tells the add-on why. See [panelNotificationAction]. */
    void answerBanner(int button);

    /** The alert or banner that a finger at a point is on, or nullptr when it is on the card or the page. */
    const Overlay* overlayAt(int x, int y) const;
    void drawOverlay(Overlay* overlay);

    /** What is under any alert or banner: the card, or else the page. */
    PanelDocument& surface() { return card.isOpen ? card.document : document; }
    bool applyVars(const PanelVars& vars);
    void turnTo(int next);

    /** Keeps "name|number", such as the tab that somebody chose. The add-on does not know of it. */
    void setChoice(const std::string& choice);
    void clearPress();
    void act(const std::string& action);

    /** The tile of [shown] at a point and the part of the page that shows it. */
    const PanelNode* tileAt(const PanelDocument& shown, int x, int y, PanelRect* sight) const;

    const int width;
    const int height;
    const std::function<void(const std::string&)> send;

    PanelDocument document;
    std::vector<uint32_t> pixels;
    std::vector<uint32_t> composed;
    int revision = 0;
    bool isReady = false;
    int page = 0;
    int reportedPage;
    bool reportedAwake = true;
    int signal = -1;
    int reportedSignal = -1;
    std::string pairingCode;
    PanelSign sign = PanelSign::NONE;
    PanelStandby standby;

    Overlay card;

    /**
     * The pictures of the open card, by name. The add-on sends one once, also when it builds the card again, and
     * even when the card was without it for a while.
     */
    std::map<std::string, std::shared_ptr<const PanelPicture>> cardPictures;
    Overlay alert;
    Overlay banner;
    std::string bannerId;
    bool isSeen = true;
    int64_t tickedAt = 0;

    /** What [setChoice] kept, for when the page is built again. */
    std::map<std::string, std::string> choices;

    /** From when a finger lands until it has swiped or let go. */
    bool isFollowing = false;
    int downX = 0;
    int downY = 0;

    /** What letting go will do. Empty for nothing. */
    std::string waitingAction;

    bool isPressed = false;
    PanelRect pressedSight;
    float left = 0;
    float top = 0;
    float right = 0;
    float bottom = 0;
    float radius = 0;
    int64_t pressedAt = 0;
    int64_t clearAt = 0;
};
