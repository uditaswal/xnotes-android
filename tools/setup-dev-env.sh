#!/usr/bin/env bash
# Installs, under $HOME without root, the toolchain this fork builds with:
# JDK 17, the Android SDK and the NDK and CMake the app pins, the Rust
# Android targets with cargo-ndk, and the Kotlin language server.
# Running it again skips whatever is already installed.
set -euo pipefail

TOOLS="${XNOTES_TOOLS:-$HOME/.local/xnotes-tools}"
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
mkdir -p "$TOOLS" "$SDK"

# JDK 17 (Temurin)
if [ ! -x "$TOOLS/jdk/bin/java" ]; then
  curl -fsSL -o "$TOOLS/jdk.tgz" \
    "https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse"
  mkdir -p "$TOOLS/jdk" && tar -xzf "$TOOLS/jdk.tgz" -C "$TOOLS/jdk" --strip-components=1
  rm "$TOOLS/jdk.tgz"
fi
export JAVA_HOME="$TOOLS/jdk" PATH="$TOOLS/jdk/bin:$PATH"

# Android command-line tools
if [ ! -x "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
  curl -fsSL -o "$TOOLS/clt.zip" \
    "https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip"
  rm -rf "$SDK/cmdline-tools/latest" "$TOOLS/clt"
  mkdir -p "$SDK/cmdline-tools" && unzip -q "$TOOLS/clt.zip" -d "$TOOLS/clt"
  mv "$TOOLS/clt/cmdline-tools" "$SDK/cmdline-tools/latest"
  rm -rf "$TOOLS/clt" "$TOOLS/clt.zip"
fi
SM="$SDK/cmdline-tools/latest/bin/sdkmanager"
yes | "$SM" --sdk_root="$SDK" --licenses >/dev/null || true
"$SM" --sdk_root="$SDK" "platform-tools" "platforms;android-36" \
  "build-tools;36.0.0" "ndk;27.0.12077973" "cmake;3.22.1"

# Rust for Android (the PDF editing bridge)
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
command -v cargo-ndk >/dev/null || cargo install cargo-ndk --locked -j 2

# Kotlin language server (JetBrains), for editors and Claude Code
if [ ! -x "$TOOLS/kotlin-lsp/kotlin-lsp.sh" ]; then
  url=$(curl -fsSL https://api.github.com/repos/Kotlin/kotlin-lsp/releases/latest \
    | grep -o '"browser_download_url": *"[^"]*\.zip"' | head -1 | cut -d'"' -f4)
  if [ -n "$url" ]; then
    curl -fsSL -o "$TOOLS/kotlin-lsp.zip" "$url"
    mkdir -p "$TOOLS/kotlin-lsp" && unzip -qo "$TOOLS/kotlin-lsp.zip" -d "$TOOLS/kotlin-lsp"
    chmod +x "$TOOLS"/kotlin-lsp/*.sh 2>/dev/null || true
    rm "$TOOLS/kotlin-lsp.zip"
  fi
fi

cat > "$TOOLS/env.sh" <<EOF
export JAVA_HOME="$TOOLS/jdk"
export ANDROID_HOME="$SDK"
export ANDROID_NDK_HOME="$SDK/ndk/27.0.12077973"
export PATH="$TOOLS/jdk/bin:$SDK/platform-tools:$TOOLS/kotlin-lsp:\$PATH"
EOF
echo "Done. Run: source $TOOLS/env.sh"
