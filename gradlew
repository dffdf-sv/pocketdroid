#!/usr/bin/env sh
set -eu
ROOT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
VERSION=9.2.1
GRADLE_HOME_BASE="${GRADLE_USER_HOME:-$HOME/.gradle}/pocketdroid"
INSTALL_DIR="$GRADLE_HOME_BASE/gradle-$VERSION"
GRADLE_BIN="$INSTALL_DIR/bin/gradle"
if [ ! -x "$GRADLE_BIN" ]; then
  mkdir -p "$GRADLE_HOME_BASE"
  ZIP="$GRADLE_HOME_BASE/gradle-$VERSION-bin.zip"
  URL="https://services.gradle.org/distributions/gradle-$VERSION-bin.zip"
  echo "Downloading Gradle $VERSION..."
  if command -v curl >/dev/null 2>&1; then
    curl -fL --retry 3 "$URL" -o "$ZIP"
  elif command -v wget >/dev/null 2>&1; then
    wget -O "$ZIP" "$URL"
  else
    echo "curl or wget is required to download Gradle." >&2
    exit 1
  fi
  if command -v sha256sum >/dev/null 2>&1; then
    echo "72f44c9f8ebcb1af43838f45ee5c4aa9c5444898b3468ab3f4af7b6076c5bc3f  $ZIP" | sha256sum -c -
  fi
  if command -v unzip >/dev/null 2>&1; then
    unzip -oq "$ZIP" -d "$GRADLE_HOME_BASE"
  else
    echo "unzip is required to extract Gradle." >&2
    exit 1
  fi
fi
exec "$GRADLE_BIN" -p "$ROOT_DIR" "$@"
