#!/usr/bin/env bash
set -euo pipefail

# Fetch only the licensed SDK/sample assets required for the build.
# This deliberately downloads individual archives/files; it never clones repo-base.
BASE_REV="0de3ee011d14865fab02e93a6a2c8fdb31cee353"
RAW_BASE="https://raw.githubusercontent.com/theB1T3of87/repo-base/${BASE_REV}"
SDK_ARCHIVE="$RAW_BASE/FoxGirlSupremacy-Native.zip"
MODEL_DIR="app/src/main/assets/live2d/hiyori/Hiyori.2048"

mkdir -p "$MODEL_DIR"

download() {
  local source="$1"
  local target="$2"
  curl --fail --location --retry 3 --silent --show-error "$source" --output "$target"
  local size
  size="$(stat -c%s "$target")"
  if [ "$size" -le 1024 ]; then
    echo "Downloaded asset is unexpectedly small: $target ($size bytes)" >&2
    exit 1
  fi
}

download "$RAW_BASE/app/src/main/assets/live2d/hiyori/Hiyori.2048/texture_00.png" "$MODEL_DIR/texture_00.png"
download "$RAW_BASE/app/src/main/assets/live2d/hiyori/Hiyori.2048/texture_01.png" "$MODEL_DIR/texture_01.png"

for texture in "$MODEL_DIR"/texture_*.png; do
  signature="$(od -An -tx1 -N8 "$texture" | tr -d ' \n')"
  if [ "$signature" != "89504e470d0a1a0a" ]; then
    echo "Invalid PNG signature: $texture" >&2
    exit 1
  fi
done

if [ ! -d "CubismSdkForNative-5-r.5" ]; then
  archive="${TMPDIR:-/tmp}/cubism-native-${BASE_REV}.zip"
  unpack="${TMPDIR:-/tmp}/cubism-native-${BASE_REV}"
  curl --fail --location --retry 3 --silent --show-error "$SDK_ARCHIVE" --output "$archive"
  mkdir -p "$unpack"
  unzip -q -o "$archive" -d "$unpack"
  sdk_dir="$(find "$unpack" -type d -name "CubismSdkForNative-5-r.5" -print -quit)"
  if [ -z "$sdk_dir" ]; then
    echo "CubismSdkForNative-5-r.5 was not found in the SDK archive." >&2
    exit 1
  fi
  cp -a "$sdk_dir" ./CubismSdkForNative-5-r.5
fi
