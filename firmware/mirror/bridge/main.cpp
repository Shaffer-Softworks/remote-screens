#include <sys/stat.h>
#include <unistd.h>

#include <chrono>
#include <csignal>
#include <cstdlib>
#include <ctime>
#include <fstream>
#include <iostream>
#include <iterator>
#include <map>

#include "bridge.h"

namespace {

constexpr int WAIT_MS = 10;
constexpr int DEVICE_ID_DIGITS = 16;

using Values = std::map<std::string, std::string>;

volatile std::sig_atomic_t isStopped = 0;

/** Reads lines of `name=value`. Lines that start with # are remarks. */
Values readValues(const std::string& path) {
    Values values;
    std::ifstream file(path);
    std::string line;
    while (std::getline(file, line)) {
        size_t equals = line.find('=');
        if (line.empty() || line[0] == '#' || equals == std::string::npos) continue;
        values[line.substr(0, equals)] = line.substr(equals + 1);
    }
    return values;
}

/** Replaces the file in one go, readable only by its owner. */
void writeValues(const std::string& path, const Values& values) {
    std::string next = path + ".next";
    {
        std::ofstream file(next, std::ios::trunc);
        for (const auto& value : values) file << value.first << '=' << value.second << '\n';
    }
    if (std::rename(next.c_str(), path.c_str()) != 0) std::cerr << "cannot save " << path << std::endl;
}

void say(const std::string& line) {
    auto now = std::chrono::system_clock::now();
    std::time_t seconds = std::chrono::system_clock::to_time_t(now);
    auto part = std::chrono::duration_cast<std::chrono::milliseconds>(now.time_since_epoch()).count() % 1000;
    char text[32];
    std::strftime(text, sizeof(text), "%H:%M:%S", std::localtime(&seconds));
    char whole[40];
    std::snprintf(whole, sizeof(whole), "%s.%03d ", text, static_cast<int>(part));
    std::cout << whole << line << std::endl;
}

}  // namespace

int main(int count, char** arguments) {
    if (count != 2) {
        std::cerr << "usage: mirror_bridge <settings file>" << std::endl;
        return 2;
    }
    umask(077);
    std::signal(SIGPIPE, SIG_IGN);
    std::signal(SIGINT, [](int) { isStopped = 1; });
    std::signal(SIGTERM, [](int) { isStopped = 1; });

    const std::string settingsPath = arguments[1];
    const std::string folder = settingsPath.substr(0, settingsPath.rfind('/') + 1);
    const std::string statePath = folder + "state";
    Values chosen = readValues(settingsPath);
    BridgeSettings settings;
    settings.server = chosen["server"];
    if (!chosen["name"].empty()) settings.name = chosen["name"];
    if (settings.server.empty() || !mirror::readKey(chosen["key"], &settings.key)) {
        std::cerr << "the settings need server=<address:port> and key=<64 hexadecimal digits>" << std::endl;
        return 2;
    }

    std::ifstream fontFile(MIRROR_FONT_PATH, std::ios::binary);
    std::vector<uint8_t> font((std::istreambuf_iterator<char>(fontFile)), std::istreambuf_iterator<char>());
    if (font.empty()) {
        std::cerr << "no font at " << MIRROR_FONT_PATH << std::endl;
        return 2;
    }
    panelSetFont(font.data(), font.size());

    Values state = readValues(statePath);
    if (state["device_id"].empty()) {
        for (int index = 0; index < DEVICE_ID_DIGITS; index++) state["device_id"] += "0123456789abcdef"[arc4random_uniform(16)];
        writeValues(statePath, state);
    }
    settings.deviceId = state["device_id"];

    Bridge bridge(settings, PanelPairing{state["token"], state["server_id"]});
    bridge.nowMs = [] {
        return std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
    };
    bridge.log = say;
    bridge.boardAddress = [&settingsPath] { return readValues(settingsPath)["board"]; };
    bridge.savePairing = [&](const PanelPairing& pairing) {
        state["token"] = pairing.token;
        state["server_id"] = pairing.serverId;
        writeValues(statePath, state);
    };
    bridge.begin();
    say("bridge started");
    while (!isStopped) bridge.step(WAIT_MS);
    say("bridge stopped");
    return 0;
}
