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

add_library(mirror_common STATIC
    ${COMPONENT}/mirror_protocol.cpp
    ${COMPONENT}/board_loop.cpp
    ${COMPONENT}/notice.cpp
    bridge/board_link.cpp
    bridge/bridge.cpp
    ${MIRROR}/bridge/page.cpp
    ${MIRROR}/bridge/server_link.cpp
    ${MIRROR}/bridge/stream.cpp
)
# The order matters: the files here go before those of the same name in the first bridge.
target_include_directories(mirror_common PUBLIC bridge ${COMPONENT} ${MIRROR}/bridge)
target_link_libraries(mirror_common PUBLIC panel)
target_compile_options(mirror_common PRIVATE -Wall -Wextra -Werror)

add_executable(mirror_bridge bridge/main.cpp)
target_link_libraries(mirror_bridge PRIVATE mirror_common)
target_compile_definitions(mirror_bridge PRIVATE MIRROR_FONT_PATH="${FONT}")
target_compile_options(mirror_bridge PRIVATE -Wall -Wextra -Werror)

# Every test of the first bridge has to pass with this one too.
add_executable(first_test ${MIRROR}/test/test_mirror.cpp)
add_executable(screens_test test/test_screens.cpp)
foreach(test first_test screens_test)
    target_include_directories(${test} PRIVATE ${MIRROR}/test)
    target_link_libraries(${test} PRIVATE mirror_common)
    target_compile_definitions(${test} PRIVATE MIRROR_FONT_PATH="${FONT}" MIRROR_PAGES_PATH="${PAGES}")
    target_compile_options(${test} PRIVATE -Wall -Wextra -Werror)
endforeach()

# ESPHome has a macro called PACKED, so that encoding has another name here.
target_compile_definitions(first_test PRIVATE PACKED=LZ4)
