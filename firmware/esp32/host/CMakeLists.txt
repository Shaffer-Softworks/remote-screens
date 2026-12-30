cmake_minimum_required(VERSION 3.16)
project(panel_host LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

include(${CMAKE_CURRENT_LIST_DIR}/../cmake/thorvg.cmake)

option(PANEL_SANITIZE "Build with the address and undefined behaviour sanitizers" OFF)
if(PANEL_SANITIZE)
    add_compile_options(-fsanitize=address,undefined -fno-sanitize-recover=undefined -fno-omit-frame-pointer -g)
    add_link_options(-fsanitize=address,undefined)
endif()

# The board uses the cJSON that comes with ESP-IDF, so the host takes the same one when it can.
set(CJSON_DIR "${CMAKE_CURRENT_LIST_DIR}/../third_party/cJSON")
if(NOT EXISTS "${CJSON_DIR}/cJSON.c" AND DEFINED ENV{IDF_PATH})
    set(CJSON_DIR "$ENV{IDF_PATH}/components/json/cJSON")
endif()
if(NOT EXISTS "${CJSON_DIR}/cJSON.c")
    message(FATAL_ERROR
        "cJSON is missing. Load ESP-IDF, or from the repository root run:\n"
        "  git clone --depth 1 --branch v1.7.19 https://github.com/DaveGamble/cJSON.git firmware/esp32/third_party/cJSON")
endif()
add_library(cjson STATIC ${CJSON_DIR}/cJSON.c)
target_include_directories(cjson PUBLIC ${CJSON_DIR})

# The pictures in cards, which only the bridge draws. A board's own program goes without.
list(APPEND THORVG_SOURCES
    ${THORVG_ROOT}/src/modules/jpg/static/tvgJpgLoader.cpp
    ${THORVG_ROOT}/src/modules/jpg/static/tvgJpgd.cpp
)
list(APPEND THORVG_INCLUDES ${THORVG_ROOT}/src/modules/jpg/static)

set(PANEL_DIR ${CMAKE_CURRENT_LIST_DIR}/../components/panel)
set_source_files_properties(${THORVG_SOURCES} PROPERTIES COMPILE_OPTIONS "${THORVG_MEMORY_OPTIONS}")
add_library(thorvg STATIC ${THORVG_SOURCES} ${PANEL_DIR}/src/memory.cpp)
target_include_directories(thorvg PUBLIC ${THORVG_INCLUDES} ${PANEL_DIR}/include)
target_compile_options(thorvg PRIVATE -fexceptions -Wno-unused-parameter -Wno-missing-field-initializers)

add_library(panel STATIC
    ${PANEL_DIR}/src/document.cpp
    ${PANEL_DIR}/src/expression.cpp
    ${PANEL_DIR}/src/link.cpp
    ${PANEL_DIR}/src/paint.cpp
    ${PANEL_DIR}/src/pixels.c
    ${PANEL_DIR}/src/protocol.cpp
    ${PANEL_DIR}/src/standby.cpp
)
target_include_directories(panel PUBLIC ${PANEL_DIR}/include)
target_link_libraries(panel PUBLIC thorvg cjson)
target_compile_options(panel PRIVATE -Wall -Wextra -Werror)

add_executable(panel_host test_main.cpp)
target_link_libraries(panel_host PRIVATE panel)
target_compile_definitions(panel_host PRIVATE
    PANEL_RC_PATH="${CMAKE_CURRENT_LIST_DIR}/../testdata/panel.rc"
    PANEL_LEVEL_PATH="${CMAKE_CURRENT_LIST_DIR}/../testdata/level.rc"
    PANEL_PAGES_PATH="${CMAKE_CURRENT_LIST_DIR}/../testdata/pages.rc"
    PANEL_SCROLL_PATH="${CMAKE_CURRENT_LIST_DIR}/../testdata/scroll.rc"
    PANEL_LEVEL_PPM_PATH="${CMAKE_CURRENT_BINARY_DIR}/level.ppm"
    PANEL_FONT_PATH="${CMAKE_CURRENT_LIST_DIR}/../fonts/Roboto-Regular.ttf"
    PANEL_BOLD_FONT_PATH="${CMAKE_CURRENT_LIST_DIR}/../fonts/Roboto-Bold.ttf"
    PANEL_PPM_PATH="${CMAKE_CURRENT_BINARY_DIR}/panel.ppm"
)
target_include_directories(panel_host PRIVATE ${PANEL_DIR}/src)
target_compile_options(panel_host PRIVATE -Wall -Wextra -Werror)
