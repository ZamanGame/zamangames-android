#!/usr/bin/env bash
# Builds native/playfix.c into app/src/main/jniLibs/arm64-v8a/libzgplayfix.so with the NDK from ~/android-env.
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -n "${ANDROID_NDK_HOME:-}" ]; then B=$(ls -d "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin | tail -1); else B=$(ls -d "$HOME"/android-env/sdk/ndk/*/toolchains/llvm/prebuilt/*/bin | tail -1); fi
$B/aarch64-linux-android26-clang -shared -fPIC -O2 -Wl,-z,max-page-size=16384 -Wl,--build-id=none -o app/src/main/jniLibs/arm64-v8a/libzgplayfix.so native/playfix.c
$B/llvm-strip --strip-unneeded app/src/main/jniLibs/arm64-v8a/libzgplayfix.so
