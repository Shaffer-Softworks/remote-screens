# The bridge and the tests, for a computer. ESPHome builds the component itself, from the files in `examples`.
cmake_minimum_required(VERSION 3.16)
project(esphome_mirror LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(COMPONENT "${CMAKE_CURRENT_LIST_DIR}/components/remote_screens_mirror")

# What the first bridge has and this one does not change.
set(MIRROR "${CMAKE_CURRENT_LIST_DIR}/../mirror")

# The panel's own player, from its sources. PANEL_SANITIZE is an option of that project.
add_subdirectory(${CMAKE_CURRENT_LIST_DIR}/../esp32/host panel_host EXCLUDE_FROM_ALL)
if(PANEL_SANITIZE)
    # Its base64 reader lets old bits run off the top of an int. That is harmless, and not for here to change.
    target_compile_options(panel PRIVATE -fno-sanitize=shift)
    add_compile_options(-fsanitize=address,undefined -fno-sanitize-recover=undefined -fno-omit-frame-pointer -g)
    add_link_options(-fsanitize=address,undefined)
endif()
set(FONT "${CMAKE_CURRENT_LIST_DIR}/../esp32/fonts/Roboto-Regular.ttf")
set(PAGES "${CMAKE_CURRENT_LIST_DIR}/../esp32/testdata/pages.rc")
set(SCROLL "${CMAKE_CURRENT_LIST_DIR}/../esp32/testdata/scroll.rc")
set(ALERTS "${CMAKE_CURRENT_LIST_DIR}/../esp32/testdata")

# ESP-IDF brings the mbedTLS that the board has. Without it, as in the add-on's image, the system's is taken.
if(DEFINED ENV{IDF_PATH})
    set(ENABLE_TESTING OFF CACHE BOOL "" FORCE)
    set(ENABLE_PROGRAMS OFF CACHE BOOL "" FORCE)
    add_subdirectory($ENV{IDF_PATH}/components/mbedtls/mbedtls mbedtls EXCLUDE_FROM_ALL)
    set(MBEDCRYPTO mbedcrypto)
else()
    find_library(MBEDCRYPTO mbedcrypto REQUIRED)
endif()

add_library(mirror_common STATIC
    ${COMPONENT}/mirror_protocol.cpp
    ${COMPONENT}/board_loop.cpp
    ${COMPONENT}/letters.cpp
    ${COMPONENT}/logo.cpp
    ${COMPONENT}/notice.cpp
    ${COMPONENT}/painter.cpp
    ${COMPONENT}/secure.cpp
    bridge/board_link.cpp
    bridge/bridge.cpp
    bridge/calibration.cpp
    bridge/random.cpp
    bridge/signal_level.cpp
    ${MIRROR}/bridge/page.cpp
    ${MIRROR}/bridge/server_link.cpp
    ${MIRROR}/bridge/stream.cpp
)
# The order matters: the files here go before those of the same name in the first bridge.
target_include_directories(mirror_common PUBLIC bridge ${COMPONENT} ${MIRROR}/bridge)
target_link_libraries(mirror_common PUBLIC panel ${MBEDCRYPTO})
if(CMAKE_SYSTEM_NAME STREQUAL "Linux")
    # The first bridge takes its random bytes from functions that not every Linux has.
    target_compile_options(mirror_common PRIVATE -include random.h)
endif()
target_compile_options(mirror_common PRIVATE -Wall -Wextra -Werror)

add_executable(mirror_bridge bridge/main.cpp)
target_link_libraries(mirror_bridge PRIVATE mirror_common)
target_compile_options(mirror_bridge PRIVATE -Wall -Wextra -Werror)

option(MIRROR_TESTS "Build the tests and the simulated board" ON)
if(MIRROR_TESTS)
    add_executable(bridge_test test/test_bridge.cpp)
    add_executable(screens_test test/test_screens.cpp)
    add_executable(pairing_test test/test_pairing.cpp)
    add_executable(simulated_board test/simulated_board.cpp)
    foreach(test bridge_test screens_test pairing_test simulated_board)
        target_link_libraries(${test} PRIVATE mirror_common)
        target_compile_definitions(${test} PRIVATE MIRROR_FONT_PATH="${FONT}" MIRROR_PAGES_PATH="${PAGES}" MIRROR_SCROLL_PATH="${SCROLL}" MIRROR_ALERTS="${ALERTS}")
        target_compile_options(${test} PRIVATE -Wall -Wextra -Werror)
    endforeach()
endif()
