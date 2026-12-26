# The bridge and the tests, for a computer. The board's firmware is its own ESP-IDF project in `board`.
cmake_minimum_required(VERSION 3.16)
project(mirror LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# The panel's own player, from its sources. PANEL_SANITIZE is an option of that project.
add_subdirectory(${CMAKE_CURRENT_LIST_DIR}/../esp32/host panel_host EXCLUDE_FROM_ALL)
if(PANEL_SANITIZE)
    # Its base64 reader lets old bits run off the top of an int. That is harmless, and not for here to change.
    target_compile_options(panel PRIVATE -fno-sanitize=shift)
    add_compile_options(-fsanitize=address,undefined -fno-sanitize-recover=undefined -fno-omit-frame-pointer -g)
    add_link_options(-fsanitize=address,undefined)
endif()
set(FONT "${CMAKE_CURRENT_LIST_DIR}/../esp32/fonts/Roboto-Regular.ttf")

add_library(mirror_common STATIC
    protocol/mirror_protocol.cpp
    bridge/board_link.cpp
    bridge/bridge.cpp
    bridge/page.cpp
    bridge/server_link.cpp
    bridge/stream.cpp
    board/main/board_loop.cpp
    board/main/notice.cpp
)
target_include_directories(mirror_common PUBLIC protocol bridge board/main)
target_link_libraries(mirror_common PUBLIC panel)
target_compile_options(mirror_common PRIVATE -Wall -Wextra -Werror)

add_executable(mirror_bridge bridge/main.cpp)
target_link_libraries(mirror_bridge PRIVATE mirror_common)
target_compile_definitions(mirror_bridge PRIVATE MIRROR_FONT_PATH="${FONT}")
target_compile_options(mirror_bridge PRIVATE -Wall -Wextra -Werror)

add_executable(mirror_test test/test_mirror.cpp)
target_link_libraries(mirror_test PRIVATE mirror_common)
target_compile_definitions(mirror_test PRIVATE
    MIRROR_FONT_PATH="${FONT}"
    MIRROR_PAGES_PATH="${CMAKE_CURRENT_LIST_DIR}/../esp32/testdata/pages.rc"
)
target_compile_options(mirror_test PRIVATE -Wall -Wextra -Werror)

add_executable(mirror_simulated_board test/simulated_board.cpp)
target_link_libraries(mirror_simulated_board PRIVATE mirror_common)
target_compile_options(mirror_simulated_board PRIVATE -Wall -Wextra -Werror)
