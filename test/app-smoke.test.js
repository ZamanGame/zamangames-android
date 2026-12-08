'use strict';
// Runs the real app.js against a tiny fake DOM and a fake Android bridge. Catches runtime errors in the UI glue.
const test = require('node:test'), assert = require('node:assert'), vm = require('node:vm'), fs = require('node:fs'), path = require('node:path');
const W = path.join(__dirname, '..', 'app', 'src', 'main', 'assets', 'www');
function el() { return { children: [], style: {}, hidden: false, textContent: '', className: '', disabled: false, firstChild: { className: '' }, appendChild(c) { this.children.push(c); } }; }
function run(device, launched, pkgs, builtin) {
  const els = {}, doc = { getElementById: (id) => (els[id] = els[id] || el()), createElement: () => el(), addEventListener() {}, hidden: false };
  const bridge = { builtin,
    getDeviceInfo: () => JSON.stringify(device), getInstalledRetroArch: () => JSON.stringify(pkgs || ['com.retroarch.aarch64']),
    pickFolder() { bridge.picked = true; }, requestAutoAccess() { bridge.asked = true; }, hasAutoAccess: () => false, openStore: (p) => { bridge.store = p; return true; }, openUrl: (u) => { (bridge.urls = bridge.urls || []).push(u); return true; }, setExtensions() {}, startRefresh: () => '{"ok":false,"error":"no_folder"}', copyText: (t) => { bridge.copied = t; return true; }, getLog: () => 'LOG', checkUpdate: (f) => { bridge.checked = f; }, openUpdate: () => { bridge.opened = true; return true; }, startUpdate: () => { bridge.opened = true; }, installUpdate() {},
    builtinSystems: () => JSON.stringify(bridge.builtin || ['nes', 'snes', 'gba', 'psx']), getShape: () => bridge.shape || 'full', getFps: () => bridge.fps || 'off', getQuality: () => bridge.q || 'balanced', getSkin: () => 'modern', getVersion: () => '0.23.0-alpha', getHaptics: () => true, setQuality: (k) => { bridge.q = k; }, setFps: (k) => { bridge.fps = k; }, setShape: (k) => { bridge.shape = k; }, playBuiltin: (p, sy, n) => { (bridge.played = bridge.played || []).push({ p, sy, n }); return '{"ok":true}'; },
    launch: (j) => { launched.push(JSON.parse(j)); return '{"ok":true}'; }
  };
  for (const id of ['help', 'sheet', 'pre']) { els[id] = el(); els[id].hidden = true; }
  const win = { document: doc, ZamanAndroid: bridge, setTimeout: () => 0, clearTimeout() {} }; win.window = win; vm.createContext(win);
  require('child_process').execFileSync('node', [path.join(__dirname, '..', 'scripts', 'sync-core.js'), path.join(__dirname, '..', 'shared')]);
  for (const f of ['core/intent.js', 'core/capability.js', 'systems.js', 'logic.js', 'app.js']) vm.runInContext(fs.readFileSync(path.join(W, f), 'utf8'), win);
  return { win, els, bridge };
}
const doc_ = (w) => w.document;
const phone = { sdk: 34, ramMb: 8000, cores: 8, maxMhz: 3000, is64: true, model: 'Test Phone', release: '14' };
const folder = (files) => ({ ok: true, rootPath: '/storage/emulated/0/Games', files });

test('no RetroArch: install choices open only verified pages', () => {
  const { els, bridge } = run(phone, [], []);
  els.raInstallOpts.onclick();
  assert.strictEqual(els.install.hidden, false);
  els.optSite.onclick(); els.optFdroid.onclick(); els.optDocs.onclick(); els.optPlay.onclick();
  assert.deepStrictEqual(bridge.urls, ['https://www.retroarch.com/?page=platforms', 'https://f-droid.org/packages/com.retroarch/', 'https://docs.libretro.com/guides/install-android/']);
  assert.strictEqual(bridge.store, 'com.retroarch.aarch64');
});
test('RetroArch but no folder: hero asks for the one permission; the alt button opens the picker', () => {
  const { els, bridge } = run(phone, []);
  assert.match(els.heroTitle.textContent, /إذن/);
  assert.ok(!bridge.asked, 'no surprise prompt: user taps the button');
  bridge.asked = false; els.heroBtn.onclick(); assert.ok(bridge.asked);
  els.heroAlt.onclick(); assert.ok(bridge.picked);
});
test('folder with a game: card shown, tap launches', () => {
  const launched = [], { win, els } = run(phone, launched);
  assert.match(els.tierLine.textContent, /قوي/);
  win.onZamanEvent('folder', folder([{ name: 'Sonic.md', path: '/storage/emulated/0/Games/Sonic.md' }]));
  assert.strictEqual(els.hero.hidden, true);
  els.games.children[0].children[0].onclick();
  assert.strictEqual(els.pre.hidden, false);
  assert.match(els.preCore.textContent, /genesis_plus_gx/);
  assert.strictEqual(launched.length, 0);
  els.preGo.onclick();
  assert.strictEqual(launched.length, 1);
  assert.strictEqual(launched[0].extras.ROM, '/storage/emulated/0/Games/Sonic.md');
});
test('empty folder shows the no-games hero', () => {
  const { win, els } = run(phone, []);
  win.onZamanEvent('folder', folder([]));
  assert.match(els.heroTitle.textContent, /جاهزة/);
});
test('unsupported phone: message and no launch', () => {
  const launched = [], { win, els } = run({ sdk: 28, ramMb: 2000, cores: 4, maxMhz: 1500, is64: false }, launched);
  assert.match(els.msg.textContent, /مش هتشتغل/);
  assert.match(els.heroTitle.textContent, /مش هيقدر/);
  win.onZamanEvent('folder', folder([{ name: 'a.md', path: '/r/a.md' }]));
  assert.strictEqual(launched.length, 0);
});
test('failed launch shows the help screen with the adb command', () => {
  const launched = [], { win, els } = run(phone, launched);
  win.ZamanAndroid.launch = () => '{"ok":false,"error":"not_found"}';
  win.onZamanEvent('folder', folder([{ name: 'a.md', path: '/storage/emulated/0/Games/a.md' }]));
  els.games.children[0].children[0].onclick(); els.preGo.onclick();
  assert.strictEqual(els.help.hidden, false);
  els.helpCopy.onclick();
  assert.match(win.ZamanAndroid.copied, /am start -n com\.retroarch\.aarch64\//);
});
test('launch failure from our own wiring (unknown package) does not open the help sheet', () => {
  const { win, els } = run(phone, []);
  win.ZamanAndroid.launch = () => '{"ok":false,"error":"unknown_package"}';
  win.onZamanEvent('folder', folder([{ name: 'a.md', path: '/storage/emulated/0/Games/a.md' }]));
  els.games.children[0].children[0].onclick(); els.preGo.onclick();
  assert.strictEqual(els.help.hidden, true);
});
test('back button closes panels first, then lets Android leave', () => {
  const { win, els } = run(phone, []);
  els.sheet.hidden = false;
  assert.strictEqual(win.zgBack(), true); assert.strictEqual(els.sheet.hidden, true);
  assert.strictEqual(win.zgBack(), false);
});
test('scanning shows a searching state, then the cached list replaces it', () => {
  const { win, els } = run(phone, []);
  win.onZamanEvent('scanning', {});
  assert.match(els.heroTitle.textContent, /بدور/);
  win.onZamanEvent('folder', Object.assign(folder([{ name: 'a.md', path: '/storage/emulated/0/Games/a.md' }]), { cached: true }));
  assert.strictEqual(els.games.children.length, 1);
});
test('truncated and removable folders show a note', () => {
  const { win, els } = run(phone, []);
  win.onZamanEvent('folder', Object.assign(folder([{ name: 'a.md', path: '/storage/emulated/0/Games/a.md' }]), { truncated: true, removable: true }));
  assert.strictEqual(els.listNote.hidden, false);
  assert.match(els.listNote.textContent, /3000/); assert.match(els.listNote.textContent, /كارت/);
});
test('empty state lists the accepted folder names and says zip is not supported', () => {
  const { win, els } = run(phone, []);
  win.onZamanEvent('folder', folder([]));
  assert.match(els.heroSub.textContent, /PSP/); assert.match(els.heroSub.textContent, /zip/);
});
test('a missing bridge never gives a blank screen', () => {
  const els = {}, doc = { getElementById: (id) => (els[id] = els[id] || el()), createElement: () => el(), addEventListener() {}, hidden: false };
  const win = { document: doc }; win.window = win; vm.createContext(win);
  vm.runInContext(fs.readFileSync(path.join(W, 'app.js'), 'utf8'), win);
  assert.strictEqual(els.hero.hidden, false); assert.match(els.heroTitle.textContent, /أندرويد/);
});

test('.chd in a PS1 folder: no question, plays as PS1 right away', () => {
  const { win, els, bridge } = run(phone, []);
  win.onZamanEvent('folder', { ok: true, rootPath: '/storage/emulated/0/Games', files: [{ name: 'Metal Slug.chd', path: '/storage/emulated/0/Games/PS1/Metal Slug.chd' }] });
  els.games.children[0].children[0].onclick();
  assert.strictEqual(els.pre.hidden, true);
  assert.deepStrictEqual(bridge.played.map((x) => x.sy), ['psx']);
});
test('.chd in a Dreamcast folder plays as Dreamcast, no question', () => {
  const { win, els, bridge } = run(phone, [], undefined, ['psx', 'dc']);
  win.onZamanEvent('folder', { ok: true, rootPath: '/storage/emulated/0/Games', files: [{ name: 'Sonic.chd', path: '/storage/emulated/0/Games/Dreamcast/Sonic.chd' }] });
  els.games.children[0].children[0].onclick();
  assert.strictEqual(els.pre.hidden, true);
  assert.strictEqual(bridge.played[0].sy, 'dc');
});
test('open RetroArch button uses the installed package', () => {
  const { win, els } = run(phone, []);
  let opened = null; win.ZamanAndroid.openApp = (p) => { opened = p; return true; };
  win.onZamanEvent('folder', folder([{ name: 'a.md', path: '/storage/emulated/0/Games/a.md' }]));
  els.games.children[0].children[0].onclick(); els.preRA.onclick();
  assert.strictEqual(opened, 'com.retroarch.aarch64');
});

test('NES/SNES/GBA/PS1 play in our own player without RetroArch and without a pre-launch sheet', () => {
  const launched = [], { win, els, bridge } = run(phone, launched, []);
  win.onZamanEvent('folder', folder([{ name: 'Mario.sfc', path: '/storage/emulated/0/Games/Mario.sfc' }]));
  assert.strictEqual(els.install.hidden, true);
  els.games.children[0].children[0].onclick();
  assert.strictEqual(els.pre.hidden, true);
  assert.deepStrictEqual(bridge.played, [{ p: '/storage/emulated/0/Games/Mario.sfc', sy: 'snes', n: 'Mario' }]);
  assert.strictEqual(launched.length, 0);
});
test('picture shape: full is the default and the options save', () => {
  const { els, bridge } = run(phone, []);
  assert.match(els.shape_full.className, /on/);
  els.shape_43.onclick(); assert.strictEqual(bridge.shape, '43'); assert.match(els.shape_43.className, /on/);
  els.shape_orig.onclick(); assert.strictEqual(bridge.shape, 'orig');
});

test('all systems bundled: no RetroArch UI is shown and a Genesis game plays in-app', () => {
  const all = ['nes', 'snes', 'gb', 'gbc', 'gba', 'genesis', 'mastersystem', 'atari', 'psx', 'psp', 'n64', 'nds', 'dc'];
  const { win, els, bridge } = run(phone, [], [], all);
  win.onZamanEvent('folder', folder([{ name: 'Sonic.md', path: '/storage/emulated/0/Games/Sonic.md' }]));
  assert.strictEqual(els.install.hidden, true);
  els.games.children[0].children[0].onclick();
  assert.strictEqual(els.pre.hidden, true);
  assert.strictEqual(bridge.played[0].sy, 'genesis');
});
test('send log button shares the full log as a file; there is no copy button', () => {
  const { els, bridge } = run(phone, []);
  assert.strictEqual(els.copyLog, undefined);
  bridge.shareLogFile = () => { bridge.sharedFile = true; return true; };
  els.shareLog.onclick();
  assert.strictEqual(bridge.sharedFile, true);
});
test('update notice: the card is the only surface; it opens once, a manual check reopens it, and the button starts the in-app update', () => {
  const { win, els, bridge } = run(phone, []);
  assert.strictEqual(bridge.checked, true, 'checks for updates as soon as the app opens (m45)');
  bridge.checked = false;
  win.onZamanEvent('update', { newer: false, checked: false });
  win.onZamanEvent('update', { newer: true, name: '0.11.0', url: 'https://github.com/ZamanGame/x', notes: '' });
  assert.strictEqual(els.updCard.hidden, false, 'the update card opens by itself');
  assert.match(els.updVer.textContent, /0\.11\.0/);
  assert.strictEqual(els.updBar, undefined, 'there is no update toast any more');
  els.updCardLater.onclick();
  assert.strictEqual(els.updCard.hidden, true);
  win.onZamanEvent('update', { newer: true, name: '0.11.0', notes: '' });
  assert.strictEqual(els.updCard.hidden, true, 'a background re-check does not pop the card again');
  els.checkUpd.onclick(); assert.strictEqual(bridge.checked, true);
  win.onZamanEvent('update', { newer: true, name: '0.11.0', notes: '' });
  assert.strictEqual(els.updCard.hidden, false, 'a manual check opens it');
  els.updCardGo.onclick(); assert.ok(bridge.opened, 'the card button starts the download');
  els.checkUpd.onclick();
  win.onZamanEvent('update', { newer: false, checked: false });
  assert.match(els.msg.textContent, /مقدرتش/);
});
