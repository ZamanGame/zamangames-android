'use strict';
const test = require('node:test'), assert = require('node:assert');
const L = require('../app/src/main/assets/www/logic.js');
const S = require('../app/src/main/assets/www/systems.js');
const C = require('../shared/capability.js');
const root = '/storage/emulated/0/Games';
const f = (p) => ({ name: p.split('/').pop(), path: root + '/' + p });

test('unique extensions classify without folder hints', () => {
  const r = L.classify([f('a.nes'), f('b.sfc'), f('c.gba'), f('d.z64'), f('e.nds'), f('f.cso'), f('g.sms')], root);
  assert.deepStrictEqual(r.games.map((g) => g.system).sort(), ['gba', 'mastersystem', 'n64', 'nds', 'nes', 'psp', 'snes']);
});
test('shared extensions need a folder name', () => {
  assert.strictEqual(L.classify([f('x/y.iso')], root).games.length, 0);
  assert.strictEqual(L.classify([f('PSP/y.iso')], root).games[0].system, 'psp');
  assert.strictEqual(L.classify([f('PS1/y.cue')], root).games[0].system, 'psx');
  assert.strictEqual(L.classify([f('Dreamcast/y.chd')], root).games[0].system, 'dc');
  assert.strictEqual(L.classify([f('Sega Genesis/y.bin')], root).games[0].system, 'genesis');
});
test('BIOS files are never listed; ps1 bin tracks are hidden', () => {
  const r = L.classify([f('PS1/scph5501.bin'), f('PS1/game (Track 1).bin'), f('gba_bios.bin')], root);
  assert.strictEqual(r.games.length, 0);
});
test('n64 zip is not accepted (unreliable core loading)', () => {
  assert.strictEqual(L.classify([f('N64/a.zip')], root).games.length, 0);
});
test('every system core maps to a libretro android core name', () => {
  for (const s of S.SYSTEMS) assert.match(require('../shared/intent.js').androidCoreFile(s.core), /_libretro_android\.so$/);
});
test('every system has exactly one rule source (shared table by id or Windows id, else EXTRA_RULES)', () => {
  for (const s of S.SYSTEMS) {
    const shared = L.sharedKey(s.id), extra = !!L.EXTRA_RULES[s.id];
    assert.ok(shared || extra, s.id + ' has no rule');
    assert.ok(!(shared && extra), s.id + ' is in both tables, remove it from EXTRA_RULES');
    assert.notStrictEqual(L.statusFor(s.id, 'high'), 'unsupported', s.id);
  }
});
test('dreamcast follows its own rule, not another system', () => {
  assert.strictEqual(L.statusFor('dc', 'high'), 'runs'); assert.strictEqual(L.statusFor('dc', 'mid'), 'slow'); assert.strictEqual(L.statusFor('dc', 'low'), 'unsupported');
});
test('root folder name counts as a hint, with a slash boundary', () => {
  assert.strictEqual(L.classify([{ name: 'a.iso', path: '/s/PSP/a.iso' }], '/s/PSP').games[0].system, 'psp');
  assert.strictEqual(L.folderHint('/s/PSPX/a.iso', '/s/PSP'), null);
});
test('Arabic folder names work as hints', () => {
  assert.strictEqual(L.classify([{ name: 'a.cue', path: '/r/بلايستيشن/a.cue' }], '/r').games[0].system, 'psx');
  assert.strictEqual(L.classify([{ name: 'a.bin', path: '/r/سيجا/a.bin' }], '/r').games[0].system, 'genesis');
});
test('game titles are cleaned', () => { assert.strictEqual(L.cleanTitle('Super Mario (USA) [!]_v1'), 'Super Mario v1'); assert.strictEqual(L.cleanTitle('(x)'), '(x)'); });
test('known extensions cover every system', () => { assert.ok(L.knownExtensions().includes('sfc')); assert.ok(L.knownExtensions().includes('cue')); });
test('no_retroarch message does not push Google Play', () => { assert.doesNotMatch(L.messageFor('no_retroarch'), /بلاي/); });
test('planLaunch builds the expected intent', () => {
  const p = L.planLaunch({ tier: 'high', game: { system: 'snes', path: '/storage/emulated/0/Games/a.sfc' }, pkg: 'com.retroarch.aarch64' });
  assert.ok(p.ok);
  assert.strictEqual(p.intent.component, 'com.retroarch.aarch64/com.retroarch.browser.retroactivity.RetroActivityFuture');
  assert.strictEqual(p.intent.extras.LIBRETRO, '/data/data/com.retroarch.aarch64/cores/snes9x_libretro_android.so');
  assert.strictEqual(p.intent.extras.CONFIGFILE, undefined);
  assert.strictEqual(p.intent.extras.QUITFOCUS, '1'); // libretro issue 13551: second launch does nothing without it
});
test('planLaunch refusals', () => {
  const g = { system: 'n64', path: '/x.z64' };
  assert.strictEqual(L.planLaunch({ tier: 'low', game: g, pkg: 'com.retroarch' }).error, 'unsupported_device');
  assert.strictEqual(L.planLaunch({ tier: 'high', game: g, pkg: null }).error, 'no_retroarch');
  assert.strictEqual(L.planLaunch({ tier: 'unsupported', game: { system: 'nes', path: '/x.nes' }, pkg: 'com.retroarch' }).error, 'unsupported_device');
  assert.strictEqual(L.planLaunch({ tier: 'high', game: { system: 'xbox', path: '/x.iso' }, pkg: 'com.retroarch' }).error, 'unsupported_system');
});
test('Arabic messages exist for every error code', () => {
  for (const c of ['no_retroarch', 'unsupported_device', 'not_found', 'denied', 'launch_failed', 'no_folder', 'list_failed', 'cancelled', 'unmappable_folder', 'folder_denied', 'bad_component']) assert.match(L.messageFor(c), /[\u0600-\u06FF]/);
});

test('PSP folder: iso, cso, pbp and chd files are all listed as PSP games; a chd outside any console folder is asked about, not guessed', () => {
  const root = '/storage/emulated/0/ZamanGames';
  const r = L.classify([
    { name: 'fifastreet2.chd', path: root + '/PSP/fifastreet2.chd' },
    { name: 'a.iso', path: root + '/PSP/a.iso' }, { name: 'b.cso', path: root + '/PSP/b.cso' }, { name: 'c.pbp', path: root + '/PSP/c.pbp' },
    { name: 'loose.chd', path: root + '/loose.chd' }
  ], root);
  assert.deepStrictEqual(r.games.map((g) => g.system).sort(), ['psp', 'psp', 'psp', 'psp']);
  assert.strictEqual(r.unknown.length, 1);
  assert.strictEqual(r.unknown[0].name, 'loose.chd');
});

test('PS2, GameCube, Wii and Saturn files in their own folders are listed (they were silently dropped before)', () => {
  const root = '/storage/emulated/0/ZamanGames';
  const r = L.classify([
    { name: 'Game A.iso', path: root + '/PS2/Game A.iso' },
    { name: 'Game B.chd', path: root + '/PS2/Game B.chd' },
    { name: 'Game C.rvz', path: root + '/GameCube/Game C.rvz' },
    { name: 'Game D.wbfs', path: root + '/Wii/Game D.wbfs' },
    { name: 'Game E.chd', path: root + '/Saturn/Game E.chd' }
  ], root);
  assert.deepStrictEqual(r.games.map(g => g.system).sort(), ['gc', 'ps2', 'ps2', 'saturn', 'wii']);
  assert.strictEqual(r.unknown.length, 0);
});
test('an iso outside any console folder is asked about (then sniffed), never guessed', () => {
  const r = L.classify([{ name: 'x.iso', path: '/storage/emulated/0/Download/x.iso' }], '/storage/emulated/0/Download');
  assert.strictEqual(r.games.length, 0); assert.strictEqual(r.unknown.length, 1);
});
test('fallback candidates are at most 3 and come from the file kind and size', () => {
  const LB = require('../app/src/main/assets/www/features/library.js');
  assert.deepStrictEqual(LB.candidates('dvd', 8e9), ['wii', 'ps3', 'ps2']);
  assert.deepStrictEqual(LB.candidates('dvd', 3e9), ['ps2', 'wii', 'ps3']);
  assert.deepStrictEqual(LB.candidates('dvd', 1.4e9), ['gc', 'psp', 'ps2']);
  assert.deepStrictEqual(LB.candidates('dvd', 5e8), ['psp', 'ps2', 'gc']);
  assert.deepStrictEqual(LB.candidates('cd', 6e8), ['psx', 'ps2', 'saturn']);
  assert.ok(LB.candidates('cd', 9e8).indexOf('psx') < 0);
  assert.deepStrictEqual(LB.candidates('', 0), []);
});

test('a PS3 iso or pkg in the PS3 folder is listed as PS3 (the folder name was not a known alias)', () => {
  const root2 = '/storage/emulated/0/ZamanGames';
  const r = L.classify([{ name: 'G.iso', path: root2 + '/PS3/G.iso' }, { name: 'H.pkg', path: root2 + '/PS3/H.pkg' }], root2);
  assert.deepStrictEqual(r.games.map(g => g.system), ['ps3', 'ps3']);
});
