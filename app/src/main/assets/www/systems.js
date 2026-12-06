// Systems the Android edition can start through RetroArch. Ids follow src/android/capability.js
// (psx, nds); winId is the id used by the Windows app (src/systems.js: ps1, ds).
// Cores: names checked on the libretro buildbot, nightly/android/latest/arm64-v8a (Nov 28 2026).
// Xbox 360, Switch, 3DS are not realistic on phones and are not listed.
(function (root) {
  var SYSTEMS = [
    { id: 'nes', color: '#dc2626', tile: 'NES',          ar: 'NES', full: 'نينتندو (NES)',        core: 'fceumm_libretro.dll',               exts: ['nes'] },
    { id: 'snes', color: '#a3a3a3', tile: 'SNES',         ar: 'SNES', full: 'سوبر نينتندو',         core: 'snes9x_libretro.dll',               exts: ['sfc', 'smc'] },
    { id: 'gb', color: '#84cc16', tile: 'GB',           ar: 'GB', full: 'جيم بوي',              core: 'gambatte_libretro.dll',             exts: ['gb'] },
    { id: 'gbc', color: '#c084fc', tile: 'GBC',          ar: 'GBC', full: 'جيم بوي كولور',        core: 'gambatte_libretro.dll',             exts: ['gbc'] },
    { id: 'gba', color: '#f59e0b', tile: 'GBA',          ar: 'GBA', full: 'جيم بوي أدفانس',       core: 'mgba_libretro.dll',                 exts: ['gba'] },
    { id: 'genesis', color: '#3b82f6', tile: 'MD',      ar: 'Genesis', full: 'سيجا ميجا درايف',      core: 'genesis_plus_gx_libretro.dll',      exts: ['md', 'gen', 'smd', 'bin'], folderOnly: ['bin'] },
    { id: 'mastersystem', color: '#ef4444', tile: 'SMS', ar: 'SMS', full: 'سيجا ماستر سيستم',     core: 'genesis_plus_gx_libretro.dll',      exts: ['sms'] },
    { id: 'atari', color: '#e8833a', tile: 'A26',        ar: 'Atari', full: 'أتاري',                core: 'stella_libretro.dll',               exts: ['a26', 'bin'], folderOnly: ['bin'] },
    { id: 'psx', color: '#a78bfa', tile: 'PS1',          ar: 'PS1', full: 'بلايستيشن 1',          core: 'pcsx_rearmed_libretro.dll',         exts: ['cue', 'pbp', 'm3u', 'chd', 'iso'], folderOnly: ['chd', 'iso'], winId: 'ps1' },
    { id: 'psp', color: '#22c55e', tile: 'PSP',          ar: 'PSP', full: 'بلايستيشن بورتابل',    core: 'ppsspp_libretro.dll',               exts: ['cso', 'pbp', 'iso', 'chd'], folderOnly: ['pbp', 'iso', 'chd'] },
    { id: 'ps3', color: '#6366f1', tile: 'PS3',          ar: 'PS3', full: 'بلايستيشن 3 (تجريبي، للموبايلات القوية)', core: 'rpcs3_libretro.dll', exts: ['iso', 'pkg'], folderOnly: ['iso', 'pkg'] },
    { id: 'ps2', color: '#3b82f6', tile: 'PS2',          ar: 'PS2', full: 'بلايستيشن 2 (تجريبي)', core: 'play_libretro.dll', exts: ['iso', 'chd', 'cso', 'zso', 'bin', 'cue'], folderOnly: ['iso', 'chd', 'cso', 'zso', 'bin', 'cue'] },
    { id: 'gc', color: '#8b5cf6', tile: 'GC',           ar: 'GameCube', full: 'جيم كيوب (تجريبي)', core: 'dolphin_libretro.dll', exts: ['iso', 'gcm', 'gcz', 'rvz', 'ciso', 'chd'], folderOnly: ['iso', 'chd', 'rvz', 'ciso'] },
    { id: 'wii', color: '#38bdf8', tile: 'Wii',         ar: 'Wii', full: 'وي (تجريبي)', core: 'dolphin_libretro.dll', exts: ['iso', 'wbfs', 'rvz', 'wia', 'ciso', 'chd'], folderOnly: ['iso', 'chd', 'rvz', 'ciso'] },
    { id: 'saturn', color: '#64748b', tile: 'SAT',      ar: 'Saturn', full: 'سيجا ساتورن (تجريبي)', core: 'yabause_libretro.dll', exts: ['chd', 'cue', 'iso'], folderOnly: ['chd', 'cue', 'iso'] },
    { id: 'n64', color: '#38bdf8', tile: 'N64',          ar: 'N64', full: 'نينتندو 64',           core: 'mupen64plus_next_gles3_libretro.dll', exts: ['n64', 'z64', 'v64'] },
    { id: 'nds', color: '#14b8a6', tile: 'DS',          ar: 'NDS', full: 'نينتندو دي إس',        core: 'melonds_libretro.dll',              exts: ['nds'], winId: 'ds' },
    { id: 'dc', color: '#fb923c', tile: 'DC',           ar: 'DC', full: 'دريم كاست',            core: 'flycast_libretro.dll',              exts: ['gdi', 'cdi', 'chd', 'cue'], folderOnly: ['chd', 'cue'] }
  ];
  // Words in a parent folder name that tell us the system when the extension is shared.
  var ALIASES = {
    nes: ['nes', 'famicom', 'نيس'], snes: ['snes', 'sfc', 'supernintendo', 'سوبرنينتندو', 'سنس'], gb: ['gb', 'gameboy', 'جيمبوي'], gbc: ['gbc', 'gameboycolor', 'جيمبويكولور'],
    gba: ['gba', 'gameboyadvance', 'جيمبويادفانس'], genesis: ['genesis', 'megadrive', 'md', 'sega', 'سيجا', 'ميجادرايف'], mastersystem: ['mastersystem', 'sms', 'ماسترسيستم'],
    atari: ['atari', 'atari2600', 'a26', 'اتاري'], psx: ['psx', 'ps1', 'playstation', 'psone', 'بلايستيشن', 'بلايستيشن1'], psp: ['psp', 'بورتابل', 'بلايستيشنبورتابل'],
    n64: ['n64', 'nintendo64', 'نينتندو64'], nds: ['nds', 'ds', 'دياس', 'نينتندودياس'], dc: ['dc', 'dreamcast', 'دريمكاست'],
    ps2: ['ps2', 'playstation2', 'بلايستيشن2'], ps3: ['ps3', 'playstation3', 'بلايستيشن3'], gc: ['gc', 'gamecube', 'ngc', 'جيمكيوب'], wii: ['wii', 'وي'], saturn: ['saturn', 'segasaturn', 'ساتورن']
  };
  var api = { SYSTEMS: SYSTEMS, ALIASES: ALIASES };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.ZG_systems = api;
})(typeof window !== 'undefined' ? window : this);
