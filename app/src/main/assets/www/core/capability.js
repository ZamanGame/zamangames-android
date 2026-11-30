// GENERATED from src/android/capability.js by android/scripts/sync-core.js. Do not edit.
window.ZG_capability = (function () { var module = { exports: {} };
// Android device capability check. Rule-based: the thresholds below are conservative estimates
// from emulator requirements, NOT measured on real phones. Input comes from the Android side
// (Build.VERSION.SDK_INT, total RAM in MB, CPU core count, max core clock in MHz, 64-bit flag).
'use strict';

const TIERS = ['low', 'mid', 'high'];

function deviceTier({ sdk, ramMb, cores, maxMhz, is64 } = {}) {
  if (!is64 || !sdk || sdk < 29 || !ramMb) return 'unsupported';
  const mhz = maxMhz || 0;
  if (ramMb >= 6000 && cores >= 8 && mhz >= 2400) return 'high';
  if (ramMb >= 3500 && cores >= 6 && mhz >= 1800) return 'mid';
  return 'low';
}

// Minimum tier per system for full speed, and the lowest tier where it is usable but may be slow.
// Systems not listed are "unsupported" on Android in this edition.
const SYSTEM_RULES = {
  nes: { full: 'low', min: 'low' },
  snes: { full: 'low', min: 'low' },
  gb: { full: 'low', min: 'low' },
  gbc: { full: 'low', min: 'low' },
  gba: { full: 'low', min: 'low' },
  genesis: { full: 'low', min: 'low' },
  mastersystem: { full: 'low', min: 'low' },
  psx: { full: 'mid', min: 'low' },
  n64: { full: 'high', min: 'mid' },
  psp: { full: 'high', min: 'mid' },
  nds: { full: 'mid', min: 'low' },
};

const rank = (t) => TIERS.indexOf(t);

// -> 'runs' | 'slow' | 'unsupported'
function systemStatus(systemId, tier) {
  const r = SYSTEM_RULES[systemId];
  if (!r || tier === 'unsupported') return 'unsupported';
  if (rank(tier) >= rank(r.full)) return 'runs';
  if (rank(tier) >= rank(r.min)) return 'slow';
  return 'unsupported';
}

// Preset RetroArch settings per tier (only keys RetroArch reads from retroarch.cfg).
const PRESETS = {
  low: { video_smooth: 'false', video_scale_integer: 'false', video_frame_delay: '0', audio_latency: '128', video_threaded: 'true', run_ahead_enabled: 'false' },
  mid: { video_smooth: 'false', video_scale_integer: 'false', video_frame_delay: '0', audio_latency: '64', video_threaded: 'false', run_ahead_enabled: 'false' },
  high: { video_smooth: 'true', video_scale_integer: 'false', video_frame_delay: '0', audio_latency: '64', video_threaded: 'false', run_ahead_enabled: 'false' },
};

function presetFor(tier) { return PRESETS[tier] ? { ...PRESETS[tier] } : null; }

function cfgText(preset) {
  return Object.entries(preset).map(([k, v]) => `${k} = "${v}"`).join('\n') + '\n';
}

module.exports = { deviceTier, systemStatus, presetFor, cfgText, SYSTEM_RULES };


return module.exports; })();
