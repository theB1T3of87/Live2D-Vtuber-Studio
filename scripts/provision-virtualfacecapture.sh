#!/usr/bin/env bash
set -euo pipefail
REV="066919cb53bcb055a2fd0225fd8442da29487b37"
RAW="https://raw.githubusercontent.com/Voine/VirtualFaceCapture-MNN/$REV"
fetch_blob() {
  local source_path="$1" target_path="$2" expected_blob_sha="$3"
  mkdir -p "$(dirname "$target_path")"
  if [[ -s "$target_path" ]]; then
    local existing_size actual_existing
    existing_size="$(wc -c < "$target_path" | tr -d ' ')"
    actual_existing="$( (printf 'blob %s\0' "$existing_size"; cat "$target_path") | sha1sum | awk '{print $1}')"
    if [[ "$actual_existing" == "$expected_blob_sha" ]]; then return; fi
  fi
  local tmp="$target_path.tmp"
  curl --fail --location --retry 3 --silent --show-error "$RAW/$source_path" --output "$tmp"
  local size actual
  size="$(wc -c < "$tmp" | tr -d ' ')"
  actual="$( (printf 'blob %s\0' "$size"; cat "$tmp") | sha1sum | awk '{print $1}')"
  if [[ "$actual" != "$expected_blob_sha" ]]; then
    echo "Pinned VirtualFaceCapture asset hash mismatch for $source_path: expected $expected_blob_sha, got $actual" >&2
    rm -f "$tmp"
    exit 1
  fi
  mv "$tmp" "$target_path"
}
MNN_REV="8d9f6131ac3ea61cde7e1d0edab52f56c7420926"
MNN_ARCHIVE="/tmp/MNN-$MNN_REV.tar.gz"
mkdir -p ThirdParty/MNN
curl --fail --location --retry 3 --silent --show-error "https://codeload.github.com/alibaba/MNN/tar.gz/$MNN_REV" --output "$MNN_ARCHIVE"
tar -xzf "$MNN_ARCHIVE" --strip-components=1 -C ThirdParty/MNN "MNN-$MNN_REV/include"
test -d ThirdParty/MNN/include/MNN

ASSETS="MediapipeFaceLandmark/src/main/assets"
LIBS="MediapipeFaceLandmark/src/main/jniLibs/arm64-v8a"
fetch_blob "MediapipeFaceLandmark/src/main/assets/face_blendshape_mp.mnn" "$ASSETS/face_blendshape_mp.mnn" "2da60056a852f28137c6f7a85d049ecafa7e7f8e"
fetch_blob "MediapipeFaceLandmark/src/main/assets/face_detector_mp.mnn" "$ASSETS/face_detector_mp.mnn" "4ae4fec727c2eade42ffee3057f518c4bb8bf1d4"
fetch_blob "MediapipeFaceLandmark/src/main/assets/face_detector_mp_int8.mnn" "$ASSETS/face_detector_mp_int8.mnn" "7341ac6f3aee444aae88f0099e26a074ec97b0b7"
fetch_blob "MediapipeFaceLandmark/src/main/assets/face_landmark_detector_mp.mnn" "$ASSETS/face_landmark_detector_mp.mnn" "92e42e5a0b5ecad75c97eb30f11d70935cd5334d"
fetch_blob "MediapipeFaceLandmark/src/main/assets/face_landmarks_detector_mp_int8.mnn" "$ASSETS/face_landmarks_detector_mp_int8.mnn" "f250fee60d717f100d0cbbb49d6d88ec55033394"
fetch_blob "MediapipeFaceLandmark/src/main/jniLibs/arm64-v8a/libMNN.so" "$LIBS/libMNN.so" "6160f566c65c9e52af6ecf5215eebbdd1527b41b"
fetch_blob "MediapipeFaceLandmark/src/main/jniLibs/arm64-v8a/libMNN_Express.so" "$LIBS/libMNN_Express.so" "b4de50740ca6eeb198ce3fbc5f3c6d9d6cd29f09"
fetch_blob "MediapipeFaceLandmark/src/main/jniLibs/arm64-v8a/libMNN_Vulkan.so" "$LIBS/libMNN_Vulkan.so" "d92b7852302d629c5aed67f78bf0bd45631ecf80"
