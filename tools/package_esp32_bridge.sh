#!/bin/sh
# Packs the sources of the bridge that draws for ESP32 panels, for addon/Dockerfile to build on each kind of processor.
#   tools/package_esp32_bridge.sh path/to/esp32-bridge.tar.gz
# ThorVG and cJSON are not in this repository. A copy that is here already is used when it has the right commit, else they
# are downloaded.
set -eu
root=$(cd "$(dirname "$0")/.." && pwd)
target=$(cd "$(dirname "$1")" && pwd)/$(basename "$1")
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
source="$work/source"

# third_party <name> <url> <tag> <commit> <folder that may have it> <paths to take>...
third_party() {
  name=$1 url=$2 tag=$3 commit=$4 found=$5
  shift 5
  if [ ! -d "$found" ] || [ "$(git -C "$found" rev-parse HEAD 2>/dev/null)" != "$commit" ]; then
    found="$work/$name"
    git -c advice.detachedHead=false clone --quiet --depth 1 --branch "$tag" "$url" "$found"
    # A tag can be moved. The commit cannot.
    [ "$(git -C "$found" rev-parse HEAD)" = "$commit" ] || { echo "$name $tag is not the commit we know" >&2; exit 1; }
  fi
  mkdir -p "$source/firmware/esp32/third_party/$name"
  git -C "$found" archive "$commit" "$@" > "$work/$name.tar"
  tar -xf "$work/$name.tar" -C "$source/firmware/esp32/third_party/$name"
}

# Git lists the files, so that nothing it ignores gets in: settings with passwords, builds.
mkdir -p "$source"
cd "$root"
git ls-files --cached --others --exclude-standard -- \
  firmware/esphome-mirror/CMakeLists.txt firmware/esphome-mirror/THIRD_PARTY.md firmware/esphome-mirror/bridge \
  firmware/esphome-mirror/components firmware/mirror/bridge firmware/esp32/cmake firmware/esp32/components/panel \
  firmware/esp32/fonts firmware/esp32/host firmware/esp32/thorvg > "$work/files"
COPYFILE_DISABLE=1 tar -cf "$work/files.tar" -T "$work/files"
tar -xf "$work/files.tar" -C "$source"

third_party thorvg https://github.com/thorvg/thorvg.git v1.1.4 47658a80842f3b3182aded036190edf459beabe7 \
  "$root/firmware/esp32/third_party/thorvg" inc src LICENSE
third_party cJSON https://github.com/DaveGamble/cJSON.git v1.7.19 c859b25da02955fef659d658b8f324b5cde87be3 \
  "${IDF_PATH:-/nowhere}/components/json/cJSON" cJSON.c cJSON.h LICENSE

COPYFILE_DISABLE=1 tar -czf "$target" -C "$source" firmware
