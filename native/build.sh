#!/usr/bin/env bash
# Builds libaaudio432.so (arm64-v8a) for the 432 Hz Spotify APK.
#
# Requires the Android NDK. Point NDK at it, e.g.:
#   NDK=~/Android/Sdk/ndk/27.2.12479018 native/build.sh
set -euo pipefail
cd "$(dirname "$0")/.."

NDK="${NDK:-.tools/android-ndk-r27d}"
case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) HOST=windows-x86_64 ;;
  Darwin) HOST=darwin-x86_64 ;;
  *) HOST=linux-x86_64 ;;
esac

CC="$NDK/toolchains/llvm/prebuilt/$HOST/bin/aarch64-linux-android26-clang"
OUT=".work/hook/libaaudio432.so"

mkdir -p .work/hook
MSYS2_ARG_CONV_EXCL='*' "$CC" -shared -fPIC -O2 -Wall -o "$OUT" native/aaudio432.c -llog
echo "built $OUT"
