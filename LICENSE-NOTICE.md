# Licenses (Zaman Games for Android)

This app is open source under the **GNU General Public License v3.0** (GPL-3.0-or-later) because it includes
LibretroDroid (GPL-3.0). The full source of the Android app, including our LibretroDroid patch, is the root of this repository
https://github.com/ZamanGame/zamangames-android (private for now; the source is provided to anyone who receives the app, as GPL requires). License text: https://www.gnu.org/licenses/gpl-3.0.txt (copy in `libretrodroid/LICENSE`).

## Components
- LibretroDroid 0.14.0, GPL-3.0, by Filippo Scognamiglio. https://github.com/Swordfish90/LibretroDroid . Patched copy in `libretrodroid/` (see `libretrodroid/ZAMAN-PATCH.txt`: adds a full-screen stretch mode).
- Cores (libretro, arm64-v8a, nightly build from https://buildbot.libretro.com/nightly/android/latest/arm64-v8a/ , in `app/src/main/jniLibs/arm64-v8a/`):
  - FCEUmm (NES), GPL-2.0. https://github.com/libretro/libretro-fceumm
  - Snes9x (SNES), non-commercial Snes9x license. https://github.com/libretro/snes9x
  - mGBA (GBA), MPL-2.0. https://github.com/libretro/mgba
  - PCSX ReARMed (PS1), GPL-2.0. https://github.com/libretro/pcsx_rearmed
  - Gambatte (GB/GBC), GPL-2.0. https://github.com/libretro/gambatte-libretro
  - Genesis Plus GX (Mega Drive, Master System), non-commercial license. https://github.com/libretro/Genesis-Plus-GX
  - Stella (Atari 2600), GPL-2.0. https://github.com/stella-emu/stella
  - Mupen64Plus-Next GLES3 (N64), GPL-2.0. https://github.com/libretro/mupen64plus-libretro-nx
  - PPSSPP (PSP), GPL-2.0. https://github.com/hrydgard/ppsspp
  - melonDS (Nintendo DS), GPL-3.0. https://github.com/libretro/melonds
  - Flycast (Dreamcast), GPL-2.0. https://github.com/flyinghead/flycast
  Each core's source is at the URL above. Check each core's own license file for the exact terms.
- Oboe (Apache-2.0) and libretro-common (MIT), inside LibretroDroid.
- AndroidX, Kotlin standard library (Apache-2.0).

No BIOS, ROM or firmware is included or downloaded. Games and any BIOS files belong to the user.
