#!/usr/bin/env bash
# Reproducible local build (never CI). Usage: android/build.sh [debug|release|signed|aab|test|all]
# Release signing only if ZG_KEYSTORE, ZG_KEYSTORE_PASSWORD, ZG_KEY_ALIAS, ZG_KEY_PASSWORD are set. No key is in the repo.
set -euo pipefail
cd "$(dirname "$0")"
ENV_DIR="${ZG_ANDROID_ENV:-$HOME/android-env}"
[ -f "$ENV_DIR/env.sh" ] || scripts/setup-toolchain.sh
. "$ENV_DIR/env.sh"
echo "sdk.dir=$ANDROID_HOME" > local.properties
node scripts/sync-core.js
# every core the player can start must exist as lib<core>_libretro_android.so (Android only extracts lib*.so)
for c in $(grep -o 'BUILTIN.put("[a-z0-9]*", "[a-z0-9_]*")' app/src/main/java/com/sanasoftware/zamangames/Bridge.java | sed 's/.*, "\(.*\)")/\1/' | sort -u); do
  [ -f "app/src/main/jniLibs/arm64-v8a/lib${c}_libretro_android.so" ] || { echo "missing core file lib${c}_libretro_android.so (run scripts/fetch-cores.sh)"; exit 1; }
done
node --test test/logic.test.js test/app-smoke.test.js test/features.test.js
G="gradle"; [ -x ./gradlew ] && G="./gradlew"
case "${1:-all}" in
  test)    ;;
  debug)   $G --no-daemon assembleFullDebug ;;
  release) $G --no-daemon assembleFullRelease ;;
  signed)  [ -f "$ENV_DIR/keys/env.sh" ] && . "$ENV_DIR/keys/env.sh"; [ -n "${ZG_KEYSTORE:-}" ] || { echo "no release key: see README"; exit 1; }; $G --no-daemon assembleFullRelease; mkdir -p dist; cp app/build/outputs/apk/full/release/app-full-release.apk dist/zamangames-release.apk ;;
  play)    [ -f "$ENV_DIR/keys/env.sh" ] && . "$ENV_DIR/keys/env.sh"; $G --no-daemon bundlePlayRelease; mkdir -p dist; cp app/build/outputs/bundle/playRelease/app-play-release.aab dist/zamangames-play.aab ;;
  aab)     $G --no-daemon bundleFullRelease ;;
  all)     $G --no-daemon testFullDebugUnitTest lintFullDebug assembleFullDebug bundlePlayRelease ;;
esac
