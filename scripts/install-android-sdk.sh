#!/usr/bin/env bash
# Installs the Android SDK pieces this project needs into $HOME/android-sdk.
# Idempotent: safe to run repeatedly.
set -euo pipefail

SDK_DIR="${ANDROID_SDK_ROOT:-$HOME/android-sdk}"
CMDLINE_ZIP="commandlinetools-linux-11076708_latest.zip"
CMDLINE_URL="https://dl.google.com/android/repository/${CMDLINE_ZIP}"
SDKMANAGER="$SDK_DIR/cmdline-tools/latest/bin/sdkmanager"
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

mkdir -p "$SDK_DIR"

if [ ! -x "$SDKMANAGER" ]; then
  tmp="$(mktemp -d)"
  trap 'rm -rf "$tmp"' EXIT
  curl -fsSL -o "$tmp/$CMDLINE_ZIP" "$CMDLINE_URL"
  unzip -q "$tmp/$CMDLINE_ZIP" -d "$tmp"
  mkdir -p "$SDK_DIR/cmdline-tools"
  rm -rf "$SDK_DIR/cmdline-tools/latest"
  mv "$tmp/cmdline-tools" "$SDK_DIR/cmdline-tools/latest"
fi

yes | "$SDKMANAGER" --sdk_root="$SDK_DIR" --licenses >/dev/null || true
"$SDKMANAGER" --sdk_root="$SDK_DIR" "platform-tools" "platforms;android-35" "build-tools;35.0.0"

echo "sdk.dir=$SDK_DIR" > "$ROOT_DIR/local.properties"
echo "Android SDK ready at $SDK_DIR"
