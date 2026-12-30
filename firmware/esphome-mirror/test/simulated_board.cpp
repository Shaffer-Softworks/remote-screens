#include <poll.h>

#include <chrono>
#include <csignal>
#include <fstream>
#include <iostream>
#include <sstream>

#include "simulated_hardware.h"

constexpr int WAIT_MS = 10;

/**
 * A board without a board: the same loop, with the glass in memory. On standard input it takes `touch X Y`,
 * `move X Y`, `release X Y`, `signal DBM`, `save FILE` for the picture as RGB565 with the high byte first, and `quit`. The key file is what the board
 * remembers over a restart, with the turn of the page behind it; without one it has not been paired. The code that it shows goes to standard output.
 */
int main(int count, char** arguments) {
    if (count != 5) {
        std::cerr << "usage: simulated_board <port> <width> <height> <key file>" << std::endl;
        return 2;
    }
    std::signal(SIGPIPE, SIG_IGN);
    int width = std::atoi(arguments[2]);
    int height = std::atoi(arguments[3]);
    const std::string keyFile = arguments[4];
    std::string text;
    int turn = 0;
    std::ifstream(keyFile) >> text >> turn;
    mirror::Key key{};
    if (!text.empty() && !mirror::readKey(text, &key)) return 2;
    SimulatedHardware hardware(width, height, [] {
        return std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
    });
    hardware.key = key;
    hardware.turn = turn;
    BoardLoop loop(&hardware, key, width, height, mirror::Shape::RECTANGLE, true, turn);
    if (!loop.listenOn(std::atoi(arguments[1]), true)) return 1;
    std::cout << "ready" << std::endl;
    std::string line;
    std::string code;
    pollfd input = {0, POLLIN, 0};
    while (true) {
        loop.step(WAIT_MS);
        for (const std::string& said : hardware.lines) std::cout << said << std::endl;
        hardware.lines.clear();
        if (loop.shownCode() != code) {
            code = loop.shownCode();
            std::cout << "code " << code << std::endl;
        }
        if (hardware.key != key || hardware.turn != turn) {
            key = hardware.key;
            turn = hardware.turn;
            std::ofstream(keyFile, std::ios::trunc) << (mirror::isKey(key) ? mirror::writeKey(key) + " " + std::to_string(turn) : "");
        }
        if (poll(&input, 1, 0) <= 0) continue;
        if (!std::getline(std::cin, line)) return 0;
        std::istringstream words(line);
        std::string command;
        std::string file;
        int x = 0;
        int y = 0;
        words >> command;
        if (command == "quit") return 0;
        if (command == "touch" && words >> x >> y) hardware.touch(true, x, y);
        if (command == "move" && words >> x >> y) hardware.move(x, y);
        if (command == "release" && words >> x >> y) hardware.touch(false, x, y);
        if (command == "signal" && words >> x) hardware.strength = x;
        if (command == "save" && words >> file) {
            std::ofstream out(file, std::ios::binary);
            for (uint16_t pixel : hardware.glass) out.put(static_cast<char>(pixel >> 8)).put(static_cast<char>(pixel));
            out.close();
            std::cout << "saved, light " << hardware.brightness << std::endl;
        }
    }
}
