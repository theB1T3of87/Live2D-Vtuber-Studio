#!/usr/bin/env bash
set -euo pipefail

# Fetch one pinned, licensed SDK archive and extract only the folder required
# by the build. This deliberately downloads an archive; it never clones repo-base.
BASE_REV="0de3ee011d14865fab02e93a6a2c8fdb31cee353"
RAW_BASE="https://raw.githubusercontent.com/theB1T3of87/repo-base/${BASE_REV}"
SDK_DIR="CubismSdkForNative-5-r.5"
SDK_ARCHIVE="$RAW_BASE/FoxGirlSupremacy-Native.zip"
MODEL_DIR="app/src/main/assets/live2d/hiyori/Hiyori.2048"

if [ ! -d "$SDK_DIR" ]; then
  archive="${TMPDIR:-/tmp}/cubism-native-${BASE_REV}.zip"
  unpack="${TMPDIR:-/tmp}/cubism-native-${BASE_REV}"
  curl --fail --location --retry 3 --silent --show-error "$SDK_ARCHIVE" --output "$archive"
  mkdir -p "$unpack"
  unzip -q -o "$archive" -d "$unpack"
  sdk_dir="$(find "$unpack" -type d -name "$SDK_DIR" -print -quit)"
  if [ -z "$sdk_dir" ]; then
    echo "$SDK_DIR was not found in the SDK archive." >&2
    exit 1
  fi
  cp -a "$sdk_dir" "./$SDK_DIR"
fi

# The two large PNGs are already present in the SDK sample-data archive.
SAMPLE_TEXTURE_DIR="$SDK_DIR/Samples/Resources/Hiyori/Hiyori.2048"
mkdir -p "$MODEL_DIR"
for name in texture_00.png texture_01.png; do
  source="$SAMPLE_TEXTURE_DIR/$name"
  target="$MODEL_DIR/$name"
  if [ ! -s "$source" ]; then
    echo "Missing Cubism sample texture: $source" >&2
    exit 1
  fi
  cp -f "$source" "$target"
  size="$(stat -c%s "$target")"
  signature="$(od -An -tx1 -N8 "$target" | tr -d ' \n')"
  if [ "$size" -le 1024 ] || [ "$signature" != "89504e470d0a1a0a" ]; then
    echo "Invalid sample texture: $target ($size bytes)" >&2
    exit 1
  fi
done
