# What the bridge is built with

The bridge program in the add-on contains these, each under its own licence.

| What | Version | Licence |
| ---- | ------- | ------- |
| [ThorVG](https://github.com/thorvg/thorvg) | 1.1.4 | MIT, see `thorvg-LICENSE` next to the program. Its JPEG reader is in the public domain |
| [cJSON](https://github.com/DaveGamble/cJSON) | 1.7.19 | MIT, see `cJSON-LICENSE` next to the program |
| [Mbed TLS](https://github.com/Mbed-TLS/mbedtls) | the one of Alpine Linux | Apache 2.0 |
| [Roboto](https://github.com/googlefonts/roboto-2) | Regular 2.001047, Medium and Bold 2.138 | Apache 2.0 |

The firmware for the panels has pictures of some Roboto letters in it, in `components/remote_screens_mirror/letters.cpp`.
They come from the same font under the same licence, and `tools/make_letters.py` makes them.
