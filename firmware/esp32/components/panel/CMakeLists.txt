include(${CMAKE_CURRENT_LIST_DIR}/../../cmake/thorvg.cmake)

idf_component_register(
        SRCS
        "src/document.cpp"
        "src/expression.cpp"
        "src/link.cpp"
        "src/memory.cpp"
        "src/paint.cpp"
        "src/pixels.c"
        "src/protocol.cpp"
        "src/standby.cpp"
        ${THORVG_SOURCES}
    INCLUDE_DIRS
        "include"
        ${THORVG_INCLUDES}
    PRIV_REQUIRES json log
    EMBED_FILES
        "${CMAKE_CURRENT_LIST_DIR}/../../fonts/Roboto-Regular.ttf"
)

target_compile_options(${COMPONENT_LIB} PRIVATE -fexceptions -Wno-unused-parameter -Wno-missing-field-initializers)
set_source_files_properties(
        ${THORVG_SOURCES}
        PROPERTIES COMPILE_OPTIONS "${THORVG_MEMORY_OPTIONS};-Wno-error=format;-Wno-format;-Wno-error=unknown-pragmas;-Wno-unknown-pragmas;-Wno-error=type-limits"
)
