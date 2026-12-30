#pragma once

#include <cstdint>
#include <functional>
#include <memory>
#include <string>
#include <vector>

#include "mirror_protocol.h"
#include "page.h"
#include "secure.h"
#include "stream.h"

/** The parts of a [width] by [height] picture that differ, each small enough for one strip. */
std::vector<mirror::StripHead> changedStrips(const Picture& before, const Picture& after, int width, int height);

/** What there is to know about the board from outside. The add-on shows it in the editor. */
enum class BoardStatus {
    /** Nothing answers at its address. */
    OFFLINE,

    /** Something answers that is not a panel, or one with a screen that no page can be drawn for. */
    NOT_A_PANEL,

    /** Its firmware speaks another version. */
    NEEDS_UPDATE,

    /** Its firmware is newer than this bridge. */
    TOO_NEW,

    /** It has no key. */
    UNPAIRED,

    /** It has a key, and it is not ours. Only somebody at the panel can make it forget that. */
    PAIRED_ELSEWHERE,

    /** It has no touch, so nobody could confirm the pairing. */
    NO_TOUCH,

    /** It shows a code, and waits for [BoardLink::typeCode]. */
    WAITING_FOR_CODE,
    WRONG_CODE,

    /** The code was right. Somebody has to tap the panel. */
    WAITING_FOR_TAP,

    /** It takes no attempt until [BoardLink::waitSeconds] have passed. */
    HAS_TO_WAIT,
    PAIRING_FAILED,
    CONNECTED,
};

/** How often the board is asked how strong its Wi-Fi signal is. */
constexpr int SIGNAL_EVERY_MS = 15 * 1000;

/** The connection to the board. It sends one frame at a time, and connects again by itself. */
class BoardLink {
public:
    /** Called when the status changes. */
    std::function<void(BoardStatus)> onStatus;

    /** Called with the key to keep. It comes before the tap, so that it is not lost when the last message is. */
    std::function<void(const mirror::Key&)> onKey;

    std::function<void(const mirror::Touch&)> onTouch;

    /** Called with what the board says of its screen, before it gets a picture. */
    std::function<void(const mirror::Hello&)> onScreen;

    /** Called when a frame is on the glass, with the milliseconds since it was sent. */
    std::function<void(const mirror::Shown&, int64_t milliseconds)> onShown;

    /** Called with the board's Wi-Fi signal in dBm, every [SIGNAL_EVERY_MS]. Older boards never tell it. */
    std::function<void(int strength)> onSignal = [](int) {};
    std::function<void(const std::string&)> log;

    /** [key] is all zeros for a board that has not been paired. */
    explicit BoardLink(const mirror::Key& key);
    ~BoardLink();

    /** Makes the board show a code, as soon as it can be reached. One attempt. */
    void pair();

    /** What somebody read on the panel. A wrong code ends the attempt. */
    void typeCode(const std::string& code, int64_t nowMs);
    BoardStatus status() const { return lastStatus; }
    int waitSeconds() const { return secondsToWait; }

    void step(const std::string& address, int64_t nowMs);

    bool isReady() const { return state == State::READY; }

    /** Whether the board can take another frame now. */
    bool isFree() const { return isReady() && !isSending; }

    /** Whether the board has no frame of this connection yet. */
    bool needsPicture() const { return shownPicture.empty(); }

    /** Sends what changed. Returns the frame's number, or 0 when nothing did. */
    uint32_t show(const Picture& picture, int64_t nowMs);
    void light(int percent);

    /** How far the page is turned, in quarters to the right, for what the board draws itself. Older boards do not hear it. */
    void turn(int quarters);
    Stream stream;

private:
    enum class State {
        CLOSED,
        WAITING_FOR_HELLO,
        WAITING_FOR_WELCOME,
        WAITING_FOR_COMMIT,
        WAITING_FOR_REVEAL,
        WAITING_FOR_CODE,
        WAITING_FOR_TAP,
        READY
    };

    bool handle(int64_t nowMs);
    bool meet(int64_t nowMs);
    bool welcome(int64_t nowMs);
    bool startPairing(int64_t nowMs);
    bool takeCommit(int64_t nowMs);
    bool takeReveal(int64_t nowMs);
    bool isPairing() const { return exchange != nullptr; }
    void setStatus(BoardStatus next);
    void refuse(BoardStatus why, const std::string& reason, int64_t nowMs);
    void send(mirror::Kind kind, const uint8_t* bytes, size_t size);
    void drop(const std::string& reason, int64_t nowMs);

    mirror::Key key;
    State state = State::CLOSED;
    mirror::Hello hello;
    mirror::Nonce nonce{};
    std::vector<uint8_t> payload;
    mirror::MessageReader reader;
    mirror::Cipher incomingCipher;
    mirror::Cipher outgoingCipher;
    std::unique_ptr<mirror::KeyExchange> exchange;
    mirror::Mac commitment{};
    bool wantsPairing = false;
    uint8_t turnedBy = 0;
    int secondsToWait = 0;
    BoardStatus lastStatus = BoardStatus::OFFLINE;
    bool hasSaidStatus = false;
    Picture shownPicture;
    uint32_t lastFrame = 0;
    bool isSending = false;
    int64_t sentAt = 0;
    int64_t heardAt = 0;
    int64_t pingAt = 0;
    int64_t signalAt = 0;
    int64_t retryAt = 0;
    std::string lastProblem;
};
