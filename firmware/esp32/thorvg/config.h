#pragma once

/* Upstream ThorVG v1.1.4, software rasterizer and the TrueType loader, and off the board the JPEG one. */
#define THORVG_VERSION_STRING "1.1.4"
#define THORVG_CPU_ENGINE_SUPPORT 1
#define THORVG_SFNT_LOADER_SUPPORT 1
#define THORVG_TTF_LOADER_SUPPORT 1
#define THORVG_FILE_IO_SUPPORT 1
#ifndef ESP_PLATFORM
#define THORVG_JPG_LOADER_SUPPORT 1
#endif
