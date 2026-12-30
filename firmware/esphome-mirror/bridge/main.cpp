#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>

#include <cerrno>
#include <chrono>
#include <csignal>
#include <cstdlib>
#include <fstream>
#include <iostream>
#include <iterator>
#include <map>

#include "bridge.h"

/**
 * The bridge as a program that the add-on's server starts, one for each panel. They talk over standard input and
 * output, one line at a time, so no key is in a file or on the command line.
 *
 * In, first the settings as `name value`: `server`, `name`, `device`, `board`, `rotation` in degrees, and when the
 * panel is paired `key`, `token` and `server_id`, and `correction` as it was given out before. Then `start`. After that
 * `pair` for a new code on the panel, `code` with what somebody typed, `rotation` to turn the page, `calibrate` to show
 * the crosses, `stop_calibration`, and `correction`, which is empty to take it away.
 *
 * Out: `status` with one of the words below and for `wait` the seconds, `size` with the panel's own width and height, `key`
 * and `token` with what has to be kept, `calibration` with how that goes, `correction` with what has to be kept of it, and
 * `log`. The program ends when its input does, so it never outlives the server.
 */
namespace {

constexpr int WAIT_MS = 10;

/** No line that the server sends is longer. */
constexpr size_t LINE_LIMIT = 4096;

volatile std::sig_atomic_t isStopped = 0;

void say(const std::string& line) {
    std::cout << line << std::endl;
}

const char* wordOf(BoardStatus status) {
    switch (status) {
        case BoardStatus::OFFLINE: return "offline";
        case BoardStatus::NOT_A_PANEL: return "not_a_panel";
        case BoardStatus::NEEDS_UPDATE: return "needs_update";
        case BoardStatus::TOO_NEW: return "too_new";
        case BoardStatus::UNPAIRED: return "unpaired";
        case BoardStatus::PAIRED_ELSEWHERE: return "paired_elsewhere";
        case BoardStatus::NO_TOUCH: return "no_touch";
        case BoardStatus::WAITING_FOR_CODE: return "waiting_for_code";
        case BoardStatus::WRONG_CODE: return "wrong_code";
        case BoardStatus::WAITING_FOR_TAP: return "waiting_for_tap";
        case BoardStatus::HAS_TO_WAIT: return "wait";
        case BoardStatus::PAIRING_FAILED: return "pairing_failed";
        case BoardStatus::CONNECTED: return "connected";
    }
    return "offline";
}

const char* wordOf(Calibration::Outcome outcome) {
    switch (outcome) {
        case Calibration::Outcome::RUNNING: return "running";
        case Calibration::Outcome::DONE: return "done";
        case Calibration::Outcome::FAILED: return "failed";
        case Calibration::Outcome::STOPPED: return "stopped";
    }
    return "stopped";
}

/** Whole lines from standard input, without waiting for them. */
class Input {
public:
    Input() { fcntl(STDIN_FILENO, F_SETFL, fcntl(STDIN_FILENO, F_GETFL) | O_NONBLOCK); }

    /** The next line as its first word and the rest. False when there is none now; [isOver] tells whether one can still come. */
    bool next(std::string* word, std::string* rest) {
        while (waiting.find('\n') == std::string::npos) {
            char bytes[1024];
            ssize_t count = read(STDIN_FILENO, bytes, sizeof(bytes));
            if (count < 0 && errno == EINTR) continue;
            if (count == 0 || (count < 0 && errno != EAGAIN) || waiting.size() > LINE_LIMIT) isOver = true;
            if (count <= 0 || isOver) return false;
            waiting.append(bytes, static_cast<size_t>(count));
        }
        size_t end = waiting.find('\n');
        std::string line = waiting.substr(0, end);
        waiting.erase(0, end + 1);
        size_t space = line.find(' ');
        *word = line.substr(0, space);
        *rest = space == std::string::npos ? "" : line.substr(space + 1);
        return true;
    }

    bool isOver = false;

private:
    std::string waiting;
};

int64_t now() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
}

bool readFont(const std::string& path, PanelFace face) {
    // They have to stay in memory for as long as pages are drawn.
    static std::map<PanelFace, std::vector<uint8_t>> fonts;
    std::vector<uint8_t>& font = fonts[face];
    std::ifstream file(path, std::ios::binary);
    font.assign((std::istreambuf_iterator<char>(file)), std::istreambuf_iterator<char>());
    if (!font.empty()) panelSetFont(font.data(), font.size(), face);
    return !font.empty();
}

/** Reads the font at [path], and the heavier ones next to it. Without those, bold texts look like the others. */
bool readFonts(const std::string& path) {
    size_t slash = path.rfind('/');
    std::string folder = slash == std::string::npos ? "" : path.substr(0, slash + 1);
    readFont(folder + "Roboto-Medium.ttf", PanelFace::MEDIUM);
    readFont(folder + "Roboto-Bold.ttf", PanelFace::BOLD);
    return readFont(path, PanelFace::REGULAR);
}

}  // namespace

int main(int count, char** arguments) {
    if (count != 2) {
        std::cerr << "usage: mirror_bridge <font file>, with the settings on standard input" << std::endl;
        return 2;
    }
    umask(077);
    std::signal(SIGPIPE, SIG_IGN);
    std::signal(SIGINT, [](int) { isStopped = 1; });
    std::signal(SIGTERM, [](int) { isStopped = 1; });
    if (!readFonts(arguments[1])) {
        std::cerr << "no font at " << arguments[1] << std::endl;
        return 2;
    }

    Input input;
    std::map<std::string, std::string> chosen;
    std::string word;
    std::string rest;
    while (word != "start") {
        if (isStopped || input.isOver) return 0;
        if (input.next(&word, &rest)) {
            chosen[word] = rest;
        } else {
            usleep(WAIT_MS * 1000);
        }
    }
    BridgeSettings settings;
    settings.server = chosen["server"];
    settings.deviceId = chosen["device"];
    if (!chosen["name"].empty()) settings.name = chosen["name"];
    settings.rotation = std::atoi(chosen["rotation"].c_str());
    Correction::read(chosen["correction"], &settings.correction);
    std::string board = chosen["board"];
    bool isKeyRight = chosen["key"].empty() || mirror::readKey(chosen["key"], &settings.key);
    if (settings.server.empty() || settings.deviceId.empty() || board.empty() || !isKeyRight) {
        std::cerr << "the settings need server, device and board, and a key is 64 hexadecimal digits" << std::endl;
        return 2;
    }

    Bridge bridge(settings, PanelPairing{chosen["token"], chosen["server_id"]});
    chosen.clear();
    bridge.nowMs = now;
    bridge.log = [](const std::string& line) { say("log " + line); };
    bridge.boardAddress = [&board] { return board; };
    bridge.savePairing = [](const PanelPairing& pairing) { say("token " + pairing.token + " " + pairing.serverId); };
    bridge.onCalibration = [](Calibration::Outcome outcome) { say(std::string("calibration ") + wordOf(outcome)); };
    bridge.saveCorrection = [](const Correction& correction) { say("correction " + correction.text()); };
    bridge.board.onKey = [](const mirror::Key& key) { say("key " + mirror::writeKey(key)); };
    bridge.board.onStatus = [&bridge](BoardStatus status) {
        std::string seconds = status == BoardStatus::HAS_TO_WAIT ? " " + std::to_string(bridge.board.waitSeconds()) : "";
        say(std::string("status ") + wordOf(status) + seconds);
    };
    bridge.begin();
    bridge.board.onScreen = [onScreen = bridge.board.onScreen](const mirror::Hello& hello) {
        say("size " + std::to_string(hello.width) + " " + std::to_string(hello.height));
        onScreen(hello);
    };
    while (!isStopped && !input.isOver) {
        while (input.next(&word, &rest)) {
            if (word == "pair") bridge.board.pair();
            if (word == "code") bridge.board.typeCode(rest, now());
            if (word == "rotation") bridge.rotate(std::atoi(rest.c_str()));
            if (word == "calibrate") bridge.calibrate();
            if (word == "stop_calibration") bridge.stopCalibration();
            if (word == "correction") {
                Correction next;
                Correction::read(rest, &next);
                bridge.correct(next);
            }
        }
        bridge.step(WAIT_MS);
    }
    return 0;
}
