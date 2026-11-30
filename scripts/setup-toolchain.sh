#!/usr/bin/env bash
# Installs JDK 17, Gradle 8.7 and the Android SDK under $ZG_ANDROID_ENV (default ~/android-env). Linux x64.
# Downloads only from adoptium.net, services.gradle.org and dl.google.com. Writes $ZG_ANDROID_ENV/env.sh.
set -euo pipefail
ENV_DIR="${ZG_ANDROID_ENV:-$HOME/android-env}"; mkdir -p "$ENV_DIR"; cd "$ENV_DIR"
if [ ! -d jdk17 ]; then curl -fsSL -o jdk17.tgz https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse; mkdir jdk17; tar xzf jdk17.tgz -C jdk17 --strip-components=1; rm jdk17.tgz; fi
if [ ! -d gradle-8.7 ]; then curl -fsSL -o gradle.zip https://services.gradle.org/distributions/gradle-8.7-bin.zip; unzip -q gradle.zip; rm gradle.zip; fi
if [ ! -d sdk/cmdline-tools/latest ]; then
  curl -fsSL -o cmd.zip https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
  mkdir -p sdk/cmdline-tools; unzip -q cmd.zip -d sdk/cmdline-tools; mv sdk/cmdline-tools/cmdline-tools sdk/cmdline-tools/latest; rm cmd.zip
fi
cat > env.sh <<EOT
export JAVA_HOME="$ENV_DIR/jdk17" ANDROID_HOME="$ENV_DIR/sdk" ANDROID_SDK_ROOT="$ENV_DIR/sdk"
export PATH="\$JAVA_HOME/bin:\$ANDROID_HOME/cmdline-tools/latest/bin:\$ANDROID_HOME/platform-tools:$ENV_DIR/gradle-8.7/bin:\$PATH"
EOT
. ./env.sh
yes | sdkmanager --licenses >/dev/null 2>&1 || true
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0" >/dev/null
echo "toolchain ready: . $ENV_DIR/env.sh"
