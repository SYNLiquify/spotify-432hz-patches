#!/usr/bin/env bash
# Injects libaaudio432.so into the already-patched APK, aligns it and signs it.
#
# Inputs:  .work/out/patched-hook-raw.apk   (output of the Morphe-style patcher)
#          .work/hook/libaaudio432.so       (built by native/build.sh)
#          signing/spotify432.jks           (not in the repo)
# Usage:   native/package-apk.sh [output.apk]
set -euo pipefail
cd "$(dirname "$0")/.."

OUT="${1:-Spotify-432Hz-patched-$(grep -oE '^version = .*' gradle.properties | cut -d' ' -f3).apk}"
RAW=".work/out/patched-hook-raw.apk"

test -f "$RAW" || { echo "missing $RAW (run the patcher first)"; exit 1; }

# The patch bundle adds lib/arm64-v8a/libaaudio432.so itself; only old patched APKs need the
# library glued on here.
if unzip -l "$RAW" | grep -q "lib/arm64-v8a/libaaudio432.so"; then
  echo "libaaudio432.so already in the patched APK (added by the patch bundle)"
else
  test -f .work/hook/libaaudio432.so || { echo "missing .work/hook/libaaudio432.so (run native/build.sh)"; exit 1; }
  mkdir -p .work/pack/lib/arm64-v8a
  cp .work/hook/libaaudio432.so .work/pack/lib/arm64-v8a/
  (cd .work/pack && jar uf ../out/patched-hook-raw.apk lib/arm64-v8a/libaaudio432.so)
fi

MSYS2_ARG_CONV_EXCL='*' ./.tools/bt/android-14/zipalign.exe -f -p 4 "$RAW" .work/out/patched-hook-aligned.apk

MSYS2_ARG_CONV_EXCL='*' ./.tools/bt/android-14/apksigner.bat sign \
  --ks signing/spotify432.jks --ks-pass pass:android --key-pass pass:android \
  --ks-key-alias spotify432 --out "$OUT" .work/out/patched-hook-aligned.apk

sha256sum "$OUT"
