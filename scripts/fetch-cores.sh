#!/usr/bin/env bash
# Android only extracts native files named lib*.so, so each core is renamed with the lib prefix (the player looks for lib<core>_libretro_android.so).
# Downloads the libretro arm64 cores (nightly buildbot) into app/src/main/jniLibs/arm64-v8a/. The binaries are not kept in the zip.
set -euo pipefail
cd "$(dirname "$0")/../app/src/main/jniLibs" && mkdir -p arm64-v8a && cd arm64-v8a
for c in ppsspp fceumm snes9x mgba pcsx_rearmed gambatte genesis_plus_gx stella mupen64plus_next_gles3 melonds flycast; do
  curl -sfL -o /tmp/$c.zip "https://buildbot.libretro.com/nightly/android/latest/arm64-v8a/${c}_libretro_android.so.zip" && unzip -oq /tmp/$c.zip && mv -f ${c}_libretro_android.so lib${c}_libretro_android.so && sha256sum lib${c}_libretro_android.so
done
