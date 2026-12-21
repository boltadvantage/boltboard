#!/bin/bash
# The NDK's ndk-build can't handle spaces in paths ("android apps"), so we
# mirror the source to a space-free directory, build there, and copy the APK back.
set -euo pipefail
SRC="$(cd "$(dirname "$0")" && pwd)"
BUILD_DIR="$HOME/Library/Caches/keyboard-build"
TASK="${1:-assembleDebug}"
mkdir -p "$BUILD_DIR" "$SRC/out"
rsync -a --delete --exclude '.git' --exclude 'build' --exclude 'app/build' --exclude '.gradle' --exclude 'out' "$SRC/" "$BUILD_DIR/src/"
cd "$BUILD_DIR/src"
./gradlew "$TASK" --console=plain
find app/build/outputs/apk -name '*.apk' -exec cp {} "$SRC/out/" \;
echo "APKs copied to $SRC/out:"; ls -1 "$SRC/out"
