'use strict';
// Tests for the m20 extras: gamedata lookup, extras.js pure logic, and extras-ui glue on the fake DOM.
// Run: node --test test/extras.test.js   (build.sh intentionally untouched so merges stay clean)
const test = require('node:test'), assert = require('node:assert'), vm = require('node:vm'), fs = require('node:fs'), path = require('node:path');
const W = path.join(__dirname, '..', 'app', 'src', 'main', 'assets', 'www');
const D = require(path.join(W, 'gamedata.js'));
const X = require(path.join(W, 'extras.js'));

test('gamedata: exact and contained lookups find the right game and year', () => {
  assert.strictEqual(D.lookup('Sonic The Hedgehog 2').year, 1992);
  assert.strictEqual(D.lookup('Super Mario Bros 3').year, 1988);
  assert.strictEqual(D.lookup('Crash Bandicoot 3 Warped').year, 1998);
  assert.strictEqual(D.lookup('Sonic').year, 1991);
  assert.strictEqual(D.lookup('Tekken 3').title, 'تيكن 3');
  assert.strictEqual(D.lookup('Totally Unknown Game Xyz'), null);
});
test('gamedata: every entry has Arabic title, valid year and a story', () => {
  assert.ok(D.GAMES.length >= 60, 'data file is useful: ' + D.GAMES.length + ' games');
  for (const g of D.GAMES) {
    assert.match(g.title, /[ء-ي]/, g.title);
    assert.ok(g.year >= 1977 && g.year <= 2010, g.title + ' year ' + g.year);
    assert.ok(g.story.length >= 30, g.title + ' story too short');
    assert.match(g.story, /[ء-ي]/, g.title + ' story must be Arabic');
  }
});
test('cardFor: known game gets its card, unknown game gets a warm fallback with the system name', () => {
  const known = X.cardFor({ name: 'Sonic The Hedgehog 2', system: 'genesis', path: '/g/s2.md' });
  assert.strictEqual(known.known, true);
  assert.strictEqual(known.year, 1992);
  assert.strictEqual(known.systemAr, 'Genesis');
  const fb = X.cardFor({ name: 'Mystery Game Xyz', system: 'snes', path: '/g/m.sfc' });
  assert.strictEqual(fb.known, false);
  assert.strictEqual(fb.year, null);
  assert.match(fb.story, /SNES/);
  assert.doesNotMatch(fb.story, /ماكتبناش/);
});
test('yearsList: newest first, unknown games stay out of the list (m45)', () => {
  const games = [
    { name: 'Sonic 2', system: 'genesis', path: '/g/s2.md' },
    { name: 'Super Mario World', system: 'snes', path: '/g/smw.sfc' },
    { name: 'Crash Bandicoot', system: 'psx', path: '/g/c.cue' },
    { name: 'Mystery Game Xyz', system: 'snes', path: '/g/m.sfc' }
  ];
  const years = X.yearsList(games);
  assert.deepStrictEqual(years.map((y) => y.year), [1996, 1992, 1990]);
  assert.deepStrictEqual(years.map((y) => y.n), [1, 1, 1]);
});
test('gamesForYear: only that year, sorted; a game identified by name gets its year (m45)', () => {
  const games = [
    { name: 'Sonic 2', system: 'genesis', path: '/g/s2.md' },
    { name: 'Super Mario Kart', system: 'snes', path: '/g/smk.sfc' },
    { name: 'Mystery Game Xyz', system: 'snes', path: '/g/m.sfc' }
  ];
  const y1992 = X.gamesForYear(games, 1992);
  assert.strictEqual(y1992.length, 2);
  assert.deepStrictEqual(y1992.map((r) => r.card.title), ['سونيك 2', 'سوبر ماريو كارت']); // localeCompare: 'Sonic' < 'Super'
  assert.strictEqual(X.gamesForYear(games, X.UNKNOWN).length, 0);
  assert.strictEqual(X.gamesForYear([{ name: 'FIFA Street 2', system: 'psp', year: 2006, path: '/g/f' }], 2006).length, 1);
  assert.strictEqual(X.gamesForYear(games, 1985).length, 0);
});
test('gameOfTheDay: stable for the day, depends on the library, null when empty', () => {
  const games = [
    { name: 'Sonic 2', system: 'genesis', path: '/g/s2.md' },
    { name: 'Super Mario World', system: 'snes', path: '/g/smw.sfc' },
    { name: 'Crash Bandicoot', system: 'psx', path: '/g/c.cue' }
  ];
  const a = X.gameOfTheDay(games, '2026-11-28');
  const b = X.gameOfTheDay(games, '2026-11-28');
  assert.strictEqual(a.game.path, b.game.path, 'same day, same pick');
  assert.ok(games.some((g) => g.path === a.game.path), 'pick comes from the library');
  assert.strictEqual(X.gameOfTheDay([], '2026-11-28'), null);
  assert.strictEqual(X.gameOfTheDay(null, '2026-11-28'), null);
  const picks = new Set(['2026-11-28', '2026-11-29', '2026-11-30', '2026-12-01', '2026-12-02', '2026-12-03']
    .map((d) => X.gameOfTheDay(games, d).game.path));
  assert.ok(picks.size > 1, 'different days give variety');
});

test('final dedication: one centered hearts line on About, separate from copyright, plus approved slogans', () => {
  const html = fs.readFileSync(path.join(W, 'index.html'), 'utf8');
  const about = html.split('id="about"')[1];
  assert.match(about, /<p class="lovel fin">/);
  assert.ok(about.indexOf('&copy; 2026 سنا للبرمجيات') < about.indexOf('class="lovel fin"'), 'dedication stays separate, after the copyright');
  const ded = about.match(/<p class="lovel fin">([\s\S]*?)<\/p>/)[1];
  assert.strictEqual((ded.match(/class="ht"/g) || []).length, 1, 'one heart');
  assert.strictEqual((ded.match(/class="orn"/g) || []).length, 2, 'a crown on each side');
  assert.ok(!/LibretroDroid|licBtn|BIOS|MIT/.test(about.split('id="pre"')[0]), 'license block is off the About screen');
  assert.ok(about.split('id="pre"')[0].lastIndexOf('lovel fin') > about.indexOf('slog2'), 'dedication is the last thing');
  assert.match(ded, /سنا<\/span>[\s\S]*عادل/);
  assert.ok(!/إلى ولادي/.test(ded), 'old wording replaced');
  assert.match(html, /<p class="slog">ألعاب زمان في جيبك<\/p>/);   // splash slogan
  assert.ok(!/زمان اللي جاي أحلى|الطفولة في جيبك/.test(html)); assert.equal((html.match(/ألعاب زمان في جيبك/g) || []).length, 2);
  assert.ok(!/إلى ولادي/.test(html), 'old dedication wording gone everywhere');
});

// ---- extras-ui smoke: real app.js + real extras-ui.js on a tiny fake DOM ----
function el() {
  const e = {
    children: [], style: {}, hidden: false, className: '', disabled: false,
    firstChild: { className: '' }, _on: {},
    appendChild(c) { this.children.push(c); },
    insertBefore(n, ref) { const i = this.children.indexOf(ref); if (i < 0) this.children.push(n); else this.children.splice(i, 0, n); },
    setAttribute() {}, addEventListener(ev, fn) { this._on[ev] = fn; },
    querySelectorAll() { return []; }
  };
  let tc = ''; // real DOM: setting textContent wipes the children
  Object.defineProperty(e, 'textContent', { get: () => tc, set: (v) => { tc = v; if (v === '') e.children = []; } });
  return e;
}
function runUi(files) {
  const els = {}, cards = [];
  const doc = {
    getElementById: (id) => (els[id] = els[id] || el()),
    createElement: () => el(),
    addEventListener() {}, hidden: false,
    querySelectorAll: (sel) => (sel === '#games .game' ? els.games.children.map((r) => r.children[0]) : [])
  };
  const bridge = {
    getDeviceInfo: () => JSON.stringify({ sdk: 34, ramMb: 8000, cores: 8, maxMhz: 3000, is64: true, model: 'Test', release: '14' }),
    getInstalledRetroArch: () => '["com.retroarch.aarch64"]',
    pickFolder() {}, requestAutoAccess() {}, hasAutoAccess: () => false, openStore: () => true, openUrl: () => true,
    setExtensions() {}, startRefresh: () => '{"ok":false,"error":"no_folder"}', copyText: () => true, getLog: () => 'LOG',
    checkUpdate() {}, openUpdate: () => true, launch: () => '{"ok":true}',
    builtinSystems: () => '["nes","snes","gb","gbc","gba","genesis","mastersystem","atari","psx","psp","n64","nds","dc"]',
    getShape: () => 'full', getFps: () => 'off', getQuality: () => 'balanced', getSkin: () => 'modern',
    getVersion: () => '0.19.0-alpha', getHaptics: () => true, setQuality() {}, setFps() {}, setShape() {},
    playBuiltin: (p, sy, n) => { (bridge.played = bridge.played || []).push({ p, sy, n }); return '{"ok":true}'; }
  };
  for (const id of ['help', 'sheet', 'pre', 'story', 'tm', 'funRow']) { els[id] = el(); els[id].hidden = true; }
  const win = { document: doc, ZamanAndroid: bridge, setTimeout: () => 0, clearTimeout() {} };
  win.window = win; vm.createContext(win);
  require('child_process').execFileSync('node', [path.join(__dirname, '..', 'scripts', 'sync-core.js'), path.join(__dirname, '..', 'shared')]);
  for (const f of ['core/intent.js', 'core/capability.js', 'systems.js', 'logic.js', 'gamedata.js', 'extras.js', 'app.js', 'extras-ui.js'])
    vm.runInContext(fs.readFileSync(path.join(W, f), 'utf8'), win);
  win.onZamanEvent('folder', { ok: true, rootPath: '/storage/emulated/0/Games', files });
  return { win, els, bridge };
}
const sampleFiles = [
  { name: 'Sonic 2.md', path: '/storage/emulated/0/Games/Sonic 2.md' },
  { name: 'Super Mario World.sfc', path: '/storage/emulated/0/Games/Super Mario World.sfc' },
  { name: 'Mystery Game Xyz.gen', path: '/storage/emulated/0/Games/Mystery Game Xyz.gen' }
];

test('home row appears with games and hides without them', () => {
  const { win, els } = runUi(sampleFiles);
  assert.strictEqual(els.funRow.hidden, false);
  win.onZamanEvent('folder', { ok: true, rootPath: '/g', files: [] });
  assert.strictEqual(els.funRow.hidden, true);
});
test('game of the day opens its story card with the badge, and play launches through the normal flow', () => {
  const { els, bridge } = runUi(sampleFiles);
  els.gotdBtn.onclick();
  assert.strictEqual(els.story.hidden, false);
  assert.strictEqual(els.storyBadge.hidden, false);
  assert.ok(els.storyTitle.textContent.length > 0);
  assert.ok(els.storyText.textContent.length > 0);
  els.storyPlay.onclick();
  assert.strictEqual(els.story.hidden, true);
  assert.strictEqual(bridge.played.length, 1, 'played via ZG_preLaunch -> playBuiltin');
});
test('time machine lists years with counts and its games open story cards', () => {
  const { els, bridge } = runUi(sampleFiles);
  els.tmBtn.onclick();
  assert.strictEqual(els.tm.hidden, false);
  const labels = els.tmYears.children.map((c) => c.textContent);
  assert.deepStrictEqual(labels, ['1992 (1)', '1990 (1)']);
  assert.strictEqual(els.tmGames.children.length, 1, 'default year 1992 has Sonic 2');
  assert.match(els.tmGames.children[0].children[0].children[0].textContent, /سونيك 2/);
  els.tmGames.children[0].onclick();
  assert.strictEqual(els.story.hidden, false);
  els.storyPlay.onclick();
  assert.strictEqual(els.tm.hidden, true);
  assert.strictEqual(bridge.played[0].sy, 'genesis');
});
test('per-card info buttons open the story card without launching', () => {
  const { els, bridge } = runUi(sampleFiles);
  const card = els.games.children[0].children[0];
  assert.ok(card._zgInfo, 'info button attached after render');
  const info = card.children.filter((c) => c.className === 'ginfo')[0];
  assert.ok(info, 'info span sits inside the card before the play button');
  info._on.click({ stopPropagation() {} });
  assert.strictEqual(els.story.hidden, false);
  assert.strictEqual(bridge.played, undefined, 'no launch from the info button');
});
test('back button closes story and time machine before the app panels', () => {
  const { win, els } = runUi(sampleFiles);
  els.tmBtn.onclick();
  els.tmGames.children[0].onclick();
  assert.strictEqual(win.zgBack(), true); // story closes
  assert.strictEqual(els.story.hidden, true);
  assert.strictEqual(win.zgBack(), true); // time machine closes
  assert.strictEqual(els.tm.hidden, true);
  assert.strictEqual(win.zgBack(), false); // nothing left: Android leaves
});
test('extras absent: app.js still renders fine without the hooks (merge safety)', () => {
  const els = {}, doc = { getElementById: (id) => (els[id] = els[id] || el()), createElement: () => el(), addEventListener() {}, hidden: false };
  const bridge = {
    getDeviceInfo: () => JSON.stringify({ sdk: 34, ramMb: 8000, cores: 8, maxMhz: 3000, is64: true }),
    getInstalledRetroArch: () => '[]', builtinSystems: () => '[]', startRefresh: () => '{"ok":false,"error":"no_folder"}',
    pickFolder() {}, requestAutoAccess() {}, hasAutoAccess: () => false, setExtensions() {}, copyText: () => true, getLog: () => '',
    checkUpdate() {}, openUpdate: () => true, getShape: () => 'full', getFps: () => 'off', getQuality: () => 'balanced', getSkin: () => 'modern', getHaptics: () => true, getVersion: () => 'x', launch: () => '{}'
  };
  const win = { document: doc, ZamanAndroid: bridge, setTimeout: () => 0, clearTimeout() {} };
  win.window = win; vm.createContext(win);
  require('child_process').execFileSync('node', [path.join(__dirname, '..', 'scripts', 'sync-core.js'), path.join(__dirname, '..', 'shared')]);
  for (const f of ['core/intent.js', 'core/capability.js', 'systems.js', 'logic.js', 'app.js'])
    vm.runInContext(fs.readFileSync(path.join(W, f), 'utf8'), win); // no gamedata/extras/extras-ui
  win.onZamanEvent('folder', { ok: true, rootPath: '/g', files: [{ name: 'Sonic 2.md', path: '/g/Sonic 2.md' }] });
  assert.strictEqual(els.games.children.length, 1, 'cards render without the extras');
});

test('wikipedia story: a game without a gamedata entry gets its Egyptian Arabic story and a source link; unknown ones keep the honest line', () => {
  const X = require('../app/src/main/assets/www/extras.js');
  const c = X.cardFor({ system: 'atari', name: 'Pong' });
  assert.ok(c.story.includes('بونج') && c.source === 'https://en.wikipedia.org/wiki/Pong');
  assert.ok(c.story.length < 400);
  const u = X.cardFor({ system: 'atari', name: 'Totally Unknown Game' });
  assert.ok(!u.source);
});
