#!/usr/bin/env bash
# Build Android APK locally with Godot 4.8 headless.
# Requirements: Godot 4.8 + export templates, JDK 17, Android SDK.
set -euo pipefail

GODOT_BIN="${GODOT_PATH:-godot}"
PRESET="Android"
OUTPUT="build/GamePort.apk"

echo "== Game Port — Android APK build (Godot 4.8) =="
echo "Godot: $GODOT_BIN"
"$GODOT_BIN" --version || { echo "Godot not found. Install Godot 4.8 first."; exit 1; }

java -version 2>&1 | head -1 || { echo "JDK 17 not found. Install Temurin JDK 17."; exit 1; }

mkdir -p build
echo "Exporting $OUTPUT ..."
"$GODOT_BIN" --headless --path . --export-release "$PRESET" "$OUTPUT"
echo "Done: $OUTPUT"
ls -lh "$OUTPUT"
echo ""
echo "Install on phone: adb install $OUTPUT"
echo "Or copy the APK to your phone and tap it (allow 'Install unknown apps')."
