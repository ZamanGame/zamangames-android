// GENERATED from src/android/intent.js by android/scripts/sync-core.js. Do not edit.
window.ZG_intent = (function () { var module = { exports: {} };
// Android edition: builds the intent RetroArch for Android expects (docs.libretro.com/guides/cli-intro,
// "On Android"). Pure functions, no Android APIs, so the logic is unit-tested on any machine.
// Only ROM and LIBRETRO are required; CONFIGFILE is optional.
'use strict';

const ACTIVITY = 'com.retroarch.browser.retroactivity.RetroActivityFuture';
// The activity name is the same in all three builds; only the package differs.
const PACKAGES = ['com.retroarch.aarch64', 'com.retroarch', 'com.retroarch.ra32'];

// Systems use the Windows core name (xxx_libretro.dll); Android cores are xxx_libretro_android.so.
function androidCoreFile(coreName) {
  if (!coreName) return '';
  return String(coreName).replace(/_libretro\.(dll|so)$/i, '_libretro_android.so');
}

// The core directory is private to the RetroArch package: /data/data/<package>/cores/.
function corePath(pkg, coreName) {
  if (!PACKAGES.includes(pkg)) throw new Error('unknown_package');
  return `/data/data/${pkg}/cores/${androidCoreFile(coreName)}`;
}

function buildIntent({ pkg, coreName, romPath, configFile, quitFocus }) {
  if (!romPath || !coreName) throw new Error('missing_rom_or_core');
  const extras = { ROM: romPath, LIBRETRO: corePath(pkg, coreName) };
  if (configFile) extras.CONFIGFILE = configFile;
  if (quitFocus) extras.QUITFOCUS = '1';
  return { component: `${pkg}/${ACTIVITY}`, extras };
}

// Same intent as an adb command, for debugging on a phone with USB debugging on.
function toAmCommand(intent) {
  const q = (v) => `"${String(v).replace(/(["\\$`])/g, '\\$1')}"`;
  return ['am start -n ' + intent.component].concat(Object.entries(intent.extras).map(([k, v]) => `-e ${k} ${q(v)}`)).join(' ');
}

// Pick the installed RetroArch package: prefer the 64-bit build.
function pickPackage(installed) {
  for (const p of PACKAGES) if (installed && installed.includes(p)) return p;
  return null;
}

module.exports = { ACTIVITY, PACKAGES, androidCoreFile, corePath, buildIntent, toAmCommand, pickPackage };


return module.exports; })();
