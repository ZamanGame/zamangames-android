'use strict';
// Tests for the feature modules under www/features: Arabic search (typed + voice result), memories diary,
// controls tutorial state, and a UI smoke run of the real app.js with the feature files loaded.
const test = require('node:test'), assert = require('node:assert'), vm = require('node:vm'), fs = require('node:fs'), path = require('node:path');
const W = path.join(__dirname, '..', 'app', 'src', 'main', 'assets', 'www');
const search = require(path.join(W, 'features', 'search.js'));
const memories = require(path.join(W, 'features', 'memories.js'));
const tutorial = require(path.join(W, 'features', 'tutorial.js'));

function memStore() { const m = {}; return { getItem: (k) => (k in m ? m[k] : null), setItem: (k, v) => { m[k] = String(v); }, removeItem: (k) => { delete m[k]; }, _m: m }; }
const g = (name, system) => ({ name, system, path: '/storage/emulated/0/Games/' + name });

// ---- search.js ----
test('search: normalization unifies Arabic letters and strips noise', () => {
  assert.strictEqual(search.norm('Super   Mario!!'), 'super mario');
  assert.strictEqual(search.norm('مُغامرة_الأبطال'), 'مغامره الابطال');
  assert.strictEqual(search.norm('ىؤئ ة'), 'يوي ه');
});
test('search: empty query returns everything, latin query matches latin names', () => {
  const games = [g('Super Mario', 'nes'), g('Night Drive', 'psp'), g('Cave Rescue', 'psx')];
  assert.strictEqual(search.filter(games, '').length, 3);
  assert.deepStrictEqual(search.filter(games, 'night').map((x) => x.name), ['Night Drive']);
  assert.deepStrictEqual(search.filter(games, 'zzz').length, 0);
});
test('search: Arabic query matches Arabic names through normalization', () => {
  const games = [g('مغامرة الفضاء', 'nes'), g('Super Mario', 'nes')];
  assert.deepStrictEqual(search.filter(games, 'مغامره').map((x) => x.name), ['مغامرة الفضاء']);
});
test('search: phonetic fallback finds latin names from Arabic speech, only when exact fails', () => {
  const games = [g('Super Mario', 'nes'), g('Sonic', 'genesis')];
  assert.deepStrictEqual(search.filter(games, 'ماريو').map((x) => x.name), ['Super Mario']);
  // exact Arabic hit wins and never falls into the approximate path
  const mixed = [g('ماريو كارت', 'snes'), g('Super Mario', 'nes')];
  assert.deepStrictEqual(search.filter(mixed, 'ماريو').map((x) => x.name), ['ماريو كارت']);
});

// ---- memories.js ----
test('memories: plays are recorded with time and counted; newest first', () => {
  const M = memories.withStore(memStore());
  M.recordPlay(g('Sonic', 'genesis'), '2026-11-28T10:00:00.000Z');
  M.recordPlay(g('Mario', 'nes'), '2026-11-28T11:00:00.000Z');
  M.recordPlay(g('Sonic', 'genesis'), '2026-11-28T12:00:00.000Z');
  const l = M.list();
  assert.strictEqual(l.length, 2);
  assert.strictEqual(l[0].name, 'Sonic');
  assert.strictEqual(l[0].plays.length, 2);
  assert.strictEqual(l[1].name, 'Mario');
  assert.strictEqual(M.get(g('Sonic', 'genesis')).plays.length, 2);
});
test('memories: one note line per game, trimmed; no note without a play', () => {
  const M = memories.withStore(memStore());
  assert.strictEqual(M.setNote(g('Ghost', 'nes'), 'x'), false);
  M.recordPlay(g('Sonic', 'genesis'), '2026-11-28T10:00:00.000Z');
  assert.strictEqual(M.setNote(g('Sonic', 'genesis'), '  وصلت للمرحلة 4  '), true);
  assert.strictEqual(M.get(g('Sonic', 'genesis')).note, '  وصلت للمرحلة 4  '.slice(0, 500));
  assert.strictEqual(M.setNote(g('Sonic', 'genesis'), 'y'.repeat(600)), true);
  assert.strictEqual(M.get(g('Sonic', 'genesis')).note.length, 500);
});
test('memories: corrupt storage never crashes; caps keep the diary bounded', () => {
  const bad = memStore(); bad.setItem(memories.KEY, '{not json');
  assert.deepStrictEqual(memories.withStore(bad).list(), []);
  const M = memories.withStore(memStore());
  for (let i = 0; i < memories.MAX_GAMES + 10; i++) M.recordPlay(g('Game' + i, 'nes'), '2026-11-01T00:00:' + String(i % 60).padStart(2, '0') + '.000Z');
  assert.ok(M.list().length <= memories.MAX_GAMES);
});

// ---- tutorial.js ----
test('tutorial: three short Arabic steps; seen flag persists per store', () => {
  assert.strictEqual(tutorial.STEPS.length, 3);
  for (const s of tutorial.STEPS) { assert.match(s.title, /[\u0600-\u06FF]/); assert.match(s.body, /[\u0600-\u06FF]/); }
  const T = tutorial.withStore(memStore());
  assert.strictEqual(T.seen(), false);
  T.markSeen();
  assert.strictEqual(T.seen(), true);
});

// ---- UI smoke: real app.js + feature files on a fake DOM and fake bridge ----
function fakeDoc() {
  const byId = {};
  function el() {
    const e = { children: [], style: {}, hidden: false, className: '', disabled: false, value: '', firstChild: { className: '' },
      appendChild(c) { c.parentNode = this; this.children.push(c); return c; },
      insertBefore(c, ref) { c.parentNode = this; const i = this.children.indexOf(ref); if (i < 0) this.children.push(c); else this.children.splice(i, 0, c); return c; },
      setAttribute() { } };
    let _id = '', _text = '';
    Object.defineProperty(e, 'id', { get() { return _id; }, set(v) { _id = v; byId[v] = e; } });
    Object.defineProperty(e, 'textContent', { get() { return _text; }, set(v) { _text = v; if (v === '') e.children.length = 0; } });
    return e;
  }
  const doc = { byId, createElement: el, addEventListener() { }, hidden: false,
    getElementById: (id) => (byId[id] = byId[id] || el()),
    getElementsByTagName: () => [] };
  doc.body = el(); doc.documentElement = el();
  return doc;
}
function runUI(opts) {
  opts = opts || {};
  const doc = fakeDoc(), launched = [];
  const bridge = {
    getDeviceInfo: () => JSON.stringify({ sdk: 34, ramMb: 8000, cores: 8, maxMhz: 3000, is64: true, model: 'Test Phone', release: '14' }),
    getInstalledRetroArch: () => JSON.stringify(['com.retroarch.aarch64']),
    pickFolder() { }, requestAutoAccess() { }, hasAutoAccess: () => false, openStore: () => true, openUrl: () => true, setExtensions() { },
    startRefresh: () => '{"ok":false,"error":"no_folder"}', copyText: () => true, getLog: () => 'LOG', checkUpdate() { }, openUpdate: () => true,
    builtinSystems: () => JSON.stringify(['nes', 'snes', 'gba', 'psx']), getShape: () => 'full', getFps: () => 'off', getQuality: () => 'balanced',
    getSkin: () => 'modern', getVersion: () => '0.20.0-alpha', getHaptics: () => true, setQuality() { }, setFps() { }, setShape() { },
    getRecent: () => '[]', hasState: () => false, getCover: () => '', fetchCovers() { },
    voiceSearchAvailable: () => bridge.voiceOk, startVoiceSearch: () => { bridge.voiceStarted = true; return true; }, voiceOk: opts.voiceOk !== false,
    playBuiltin: (p, sy, n) => { (bridge.played = bridge.played || []).push({ p, sy, n }); return '{"ok":true}'; },
    launch: (j) => { launched.push(JSON.parse(j)); return '{"ok":true}'; }
  };
  for (const id of ['help', 'sheet', 'pre']) { const e = doc.getElementById(id); e.hidden = true; }
  const win = { document: doc, ZamanAndroid: bridge, setTimeout: () => 0, clearTimeout() { }, localStorage: memStore() };
  win.window = win; vm.createContext(win);
  require('child_process').execFileSync('node', [path.join(__dirname, '..', 'scripts', 'sync-core.js'), path.join(__dirname, '..', 'shared')]);
  for (const f of ['core/intent.js', 'core/capability.js', 'systems.js', 'logic.js', 'features/search.js', 'features/memories.js', 'features/tutorial.js', 'features/search-ui.js', 'features/memories-ui.js', 'app.js'])
    vm.runInContext(fs.readFileSync(path.join(W, f), 'utf8'), win);
  return { win, doc, bridge, launched };
}
const folder = (files) => ({ ok: true, rootPath: '/storage/emulated/0/Games', files });

test('UI: library shows the search row, typed text filters the cards', () => {
  const { win, doc } = runUI();
  win.onZamanEvent('folder', folder([{ name: 'Super Mario.nes', path: '/storage/emulated/0/Games/Super Mario.nes' }, { name: 'Night Drive.iso', path: '/storage/emulated/0/Games/PSP/Night Drive.iso' }]));
  const row = doc.byId.zgSearchRow, input = doc.byId.zgSearchInput;
  assert.ok(row && input, 'search row built');
  assert.strictEqual(row.hidden, false);
  assert.strictEqual(doc.byId.zgVoiceBtn.hidden, false);
  input.value = 'night'; input.oninput();
  assert.strictEqual(win.ZG_app.state.query, 'night');
  assert.strictEqual(doc.byId.games.children.length, 1);
  input.value = ''; input.oninput();
  assert.strictEqual(doc.byId.games.children.length, 2);
});
test('UI: voice result fills the search; errors give a clear Arabic line', () => {
  const { win, doc } = runUI();
  win.onZamanEvent('folder', folder([{ name: 'Super Mario.nes', path: '/storage/emulated/0/Games/Super Mario.nes' }]));
  win.onZamanEvent('voice', { ok: true, text: 'ماريو' });
  assert.strictEqual(doc.byId.zgSearchInput.value, 'ماريو');
  assert.strictEqual(win.ZG_app.state.query, 'ماريو');
  assert.strictEqual(doc.byId.games.children.length, 1);   // phonetic fallback: ماريو -> Mario
  win.onZamanEvent('voice', { ok: false, error: 'no_recognizer' });
  assert.strictEqual(doc.byId.zgVoiceBtn.hidden, true);
  assert.match(doc.byId.msg.textContent, /اكتب اسم اللعبة/);
  win.onZamanEvent('voice', { ok: false, error: 'cancelled' });   // silent: the user backed out themselves
});
test('UI: mic hidden when the device has no recognizer', () => {
  const { win, doc } = runUI({ voiceOk: false });
  win.onZamanEvent('folder', folder([{ name: 'a.nes', path: '/r/a.nes' }]));
  assert.ok(doc.byId.zgSearchRow, 'typed search still there');
  assert.strictEqual(doc.byId.zgVoiceBtn.hidden, true);
});
test('UI: tutorial shows on first library view, three steps then marked seen; settings entry exists', () => {
  const { win, doc } = runUI();
  win.onZamanEvent('folder', folder([{ name: 'a.nes', path: '/r/a.nes' }]));
  assert.strictEqual(win.ZG_tutorial.isOpen(), true);
  const next = doc.byId.zgTutNext;
  assert.ok(next);
  assert.match(doc.byId.zgTutTitle.textContent, /أسهم/);
  next.onclick();
  assert.match(doc.byId.zgTutTitle.textContent, /أزرار الأفعال/);
  next.onclick();
  assert.match(doc.byId.zgTutTitle.textContent, /ستارت/);
  assert.match(next.textContent, /يلا/);
  next.onclick();
  assert.strictEqual(win.ZG_tutorial.isOpen(), false);
  assert.strictEqual(win.ZG_tutorial.seen(), true);
  win.onZamanEvent('folder', folder([{ name: 'b.nes', path: '/r/b.nes' }]));
  assert.strictEqual(win.ZG_tutorial.isOpen(), false, 'not shown again once seen');
});
test('UI: playing records a diary entry; the panel lists it and saves the note line', () => {
  const { win, doc } = runUI();
  win.onZamanEvent('folder', folder([{ name: 'Super Mario.nes', path: '/storage/emulated/0/Games/Super Mario.nes' }]));
  win.ZG_tutorial.close();
  doc.byId.games.children[0].children[0].onclick();   // builtin NES plays directly
  assert.strictEqual(win.ZG_memories.list().length, 1);
  assert.strictEqual(win.ZG_memories.list()[0].name, 'Super Mario');
  win.ZG_memoriesUI.open();
  assert.strictEqual(win.ZG_memoriesUI.isOpen(), true);
  const list = doc.byId.zgMemList;
  assert.strictEqual(list.children.length, 1);
  const rowEl = list.children[0];
  const ta = rowEl.children.find((c) => c.className === 'zgMemNote');
  const saveBtn = rowEl.children.find((c) => c.className === 'zgMemSave');
  ta.value = 'وصلت للعالم 8';
  saveBtn.onclick();
  assert.strictEqual(win.ZG_memories.list()[0].note, 'وصلت للعالم 8');
  assert.strictEqual(win.zgBack(), true, 'back closes the diary first');
  assert.strictEqual(win.ZG_memoriesUI.isOpen(), false);
});
test('UI: RetroArch launches also record a diary entry', () => {
  const { win, doc, launched } = runUI();
  win.onZamanEvent('folder', folder([{ name: 'Sonic.md', path: '/storage/emulated/0/Games/Sonic.md' }]));
  win.ZG_tutorial.close();
  doc.byId.games.children[0].children[0].onclick();   // genesis -> pre-launch sheet
  doc.byId.preGo.onclick();
  assert.strictEqual(launched.length, 1);
  assert.strictEqual(win.ZG_memories.list().length, 1);
});
