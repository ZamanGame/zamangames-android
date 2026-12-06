#!/usr/bin/env bash
# Rebuilds the whole Android build environment from nothing (Linux x64).
# Every version is pinned here; if a build fails after a tool update, compare with this file first.
#   JDK 17 (latest GA of major 17, Adoptium)  Gradle 8.7
#   Android SDK: platform-tools, platforms;android-35, build-tools;35.0.0, cmdline-tools 11076708
#   NDK 26.1.10909125 (libretrodroid/build.gradle)  CMake 3.22.1 (same file)
# Downloads only from adoptium.net, services.gradle.org and dl.google.com.
# Writes $ZG_ANDROID_ENV/env.sh. Never downloads or stores a signing key: see BUILD.md.
set -euo pipefail
ENV_DIR="${ZG_ANDROID_ENV:-$HOME/android-env}"; mkdir -p "$ENV_DIR"; cd "$ENV_DIR"
GRADLE_VER=8.7
CMDLINE_TOOLS=11076708
PLATFORM=android-35
BUILD_TOOLS=35.0.0
NDK=26.1.10909125
CMAKE=3.22.1

if [ ! -x jdk17/bin/java ]; then
  rm -rf jdk17 jdk17.tgz
  curl -fsSL -o jdk17.tgz "https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse"
  mkdir -p jdk17; tar xzf jdk17.tgz -C jdk17 --strip-components=1; rm -f jdk17.tgz
fi
if [ ! -x "gradle-$GRADLE_VER/bin/gradle" ]; then
  rm -rf "gradle-$GRADLE_VER" gradle.zip
  curl -fsSL -o gradle.zip "https://services.gradle.org/distributions/gradle-$GRADLE_VER-bin.zip"
  unzip -q gradle.zip; rm -f gradle.zip
fi
if [ ! -d sdk/cmdline-tools/latest ]; then
  rm -rf sdk/cmdline-tools cmd.zip; mkdir -p sdk/cmdline-tools
  curl -fsSL -o cmd.zip "https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS}_latest.zip"
  unzip -q cmd.zip -d sdk/cmdline-tools
  mv sdk/cmdline-tools/cmdline-tools sdk/cmdline-tools/latest; rm -f cmd.zip
fi
cat > env.sh <<EOT
export JAVA_HOME="$ENV_DIR/jdk17" ANDROID_HOME="$ENV_DIR/sdk" ANDROID_SDK_ROOT="$ENV_DIR/sdk"
export PATH="\$JAVA_HOME/bin:\$ANDROID_HOME/cmdline-tools/latest/bin:\$ANDROID_HOME/platform-tools:$ENV_DIR/gradle-$GRADLE_VER/bin:\$PATH"
EOT
. ./env.sh
yes | sdkmanager --licenses >/dev/null 2>&1 || true
sdkmanager "platform-tools" "platforms;$PLATFORM" "build-tools;$BUILD_TOOLS" "ndk;$NDK" "cmake;$CMAKE" >/dev/null

echo "--- toolchain ready: . $ENV_DIR/env.sh"
echo "java   : $(java -version 2>&1 | head -1)"
echo "gradle : $("$ENV_DIR/gradle-$GRADLE_VER/bin/gradle" --version 2>/dev/null | awk '/^Gradle/{print $2}')"
echo "sdk    : platform $PLATFORM, build-tools $BUILD_TOOLS"
echo "ndk    : $(ls "$ANDROID_HOME/ndk" 2>/dev/null | tr '\n' ' ')"
echo "cmake  : $(ls "$ANDROID_HOME/cmake" 2>/dev/null | tr '\n' ' ')"
