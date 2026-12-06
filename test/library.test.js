'use strict';
const test = require('node:test');
const assert = require('node:assert');
const fs = require('fs');
const L = require('../app/src/main/assets/www/features/library.js');

const dataSrc = fs.readFileSync(__dirname + '/../app/src/main/assets/www/features/library-data.js', 'utf8');
const root = {}; new Function('window', 'root', dataSrc.replace('typeof window !== \'undefined\' ? window : this', 'root'))(undefined, root);

test('catalog normalize: keeps good rows, drops bad ones, cleans bad urls', () => {
  const g = L.normalize({ games: [
    { name: 'A', system: 'nes', url: 'https://x.test/a.nes' },
    { name: 'B', system: 'ps1', url: 'javascript:alert(1)' },
    { name: '', system: 'nes' }, { name: 'C', system: 'ps5' }, null,
    { name: 'A', system: 'nes' }
  ] });
  assert.equal(g.length, 2);
  assert.equal(g[0].url, 'https://x.test/a.nes');
  assert.equal(g[1].system, 'psx');
  assert.equal(g[1].url, '');
});
test('merge: later source wins, an existing url is not lost', () => {
  const m = L.merge([{ id: 'x', name: 'X', system: 'gb', url: 'https://a.test/x.gb' }], [{ id: 'x', name: 'X2', system: 'gb' }, { id: 'y', name: 'Y', system: 'gba' }]);
  assert.equal(m.length, 2);
  assert.equal(m[0].name, 'X2'); assert.equal(m[0].url, 'https://a.test/x.gb');
});
test('system from extension: only unambiguous ones', () => {
  assert.equal(L.systemForName('a.SFC'), 'snes');
  assert.equal(L.systemForName('https://x.test/g.gba?dl=1'), 'gba');
  assert.equal(L.systemForName('disc.iso'), '');
  assert.equal(L.systemForName('a.zip'), '');
});
test('urls: only http and https', () => {
  assert.ok(L.validUrl('https://a.test/x')); assert.ok(L.validUrl('http://a.test/x'));
  for (const u of ['file:///x', 'javascript:1', 'ftp://a/b', '', 'a.test/x', 'https://a b']) assert.ok(!L.validUrl(u), u);
});
test('percent and size text', () => {
  assert.equal(L.percent(50, 200), 25); assert.equal(L.percent(5, -1), -1); assert.equal(L.percent(300, 200), 100);
  assert.equal(L.fmtBytes(1572864), '1.5 MB'); assert.equal(L.fmtBytes(2048), '2 KB');
});
test('error texts are Arabic and cover http codes', () => {
  assert.match(L.errorText('http_404'), /404/); assert.match(L.errorText('network'), /كمّل/); assert.match(L.errorText('whatever'), /فشل/);
  for (const c of ['fw_list','fw_size','fw_magic','fw_md5']) assert.notEqual(L.errorText(c), L.errorText('whatever'));
});
test('bundled catalog: only free games with a checked github release link, license and source', () => {
  const games = L.normalize(root.ZG_libraryData);
  const linked = games.filter(g => g.url), named = games.filter(g => !g.url);
  assert.ok(linked.length >= 7);
  assert.ok(named.length >= 30, 'popular names list');
  for (const g of named) assert.ok(!g.lic && !g.src && !g.page, g.name + ' is a name only: no link, license or page');
  for (const g of linked) {
    assert.match(g.url, /^https:\/\/github\.com\/[\w.-]+\/[\w.-]+\/releases\/download\/[^\s]+$/, g.name);
    assert.ok(g.lic && g.src, g.name + ' needs license and source');
    assert.ok(/(GPL|MIT|zlib|BSD|CC0|Apache)/i.test(g.lic), g.name);
  }
  const owners = linked.map(g => g.url.split('/')[3]);
  assert.ok(owners.every(o => ['pinobatch', 'Vulcalien', 'haroldo-ok', 'vandalton'].includes(o)));
});
test('"حمّل" without a direct link opens only the user\'s own site', () => {
  assert.strictEqual(L.sitePageFor({}), 'https://zamangame.github.io/library.html');
  assert.strictEqual(L.sitePageFor({ page: 'https://zamangame.github.io/games/x.html' }), 'https://zamangame.github.io/games/x.html');
  assert.strictEqual(L.sitePageFor({ name: 'Mario', system: 'nes' }), 'https://zamangame.github.io/library.html?game=Mario&system=nes');
  assert.strictEqual(L.sitePageFor({ name: 'Zelda: A Link & more #1', system: 'snes' }), 'https://zamangame.github.io/library.html?game=Zelda%3A%20A%20Link%20%26%20more%20%231&system=snes');
  assert.strictEqual(L.sitePageFor({ name: 'X', system: 'nes', page: 'https://evil.example/x' }).indexOf('https://zamangame.github.io/library.html?'), 0);
  assert.strictEqual(L.sitePageFor({ page: 'https://evil.example/x' }), 'https://zamangame.github.io/library.html');
  assert.strictEqual(L.sitePageFor({ page: 'https://zamangame.github.io.evil.example/x' }), 'https://zamangame.github.io/library.html');
  assert.strictEqual(L.normalize([{ name: 'A', system: 'nes', page: 'http://zamangame.github.io/a' }])[0].page, '');
});
test('chdstation: direct game page when the slug index matches, Lucky search otherwise; other systems use the user site', () => {
  assert.strictEqual(L.sitePageFor({ name: 'Tekken 3', system: 'psx' }), 'https://chdstation.com/ps1-chd/tekken-3');
  assert.strictEqual(L.sitePageFor({ name: 'God of War', system: 'ps2' }), 'https://chdstation.com/ps2-chd/god-of-war');
  assert.strictEqual(L.sitePageFor({ name: 'God of War II', system: 'ps2' }), 'https://chdstation.com/ps2-chd/god-of-war-ii');
  assert.strictEqual(L.sitePageFor({ name: 'God of War 2', system: 'ps2' }), 'https://chdstation.com/ps2-chd/god-of-war-ii');
  assert.strictEqual(L.sitePageFor({ name: 'Tekken 6', system: 'psp' }), 'https://chdstation.com/psp-chd/tekken-6');
  assert.strictEqual(L.sitePageFor({ name: 'Zzz Not A Game', system: 'psx' }), 'https://www.google.com/search?q=site%3Achdstation.com%2Fps1-chd%20Zzz%20Not%20A%20Game&btnI=1');
  assert.ok(L.sitePageFor({ name: 'Pac-Man', system: 'atari' }).indexOf('https://zamangame.github.io/library.html?') === 0);
  assert.ok(!L.SYSTEM_IDS.includes('ps2'), 'ps2 is not a folder/download system');
});
test('library code itself has no links besides the placeholder and the data file', () => {
  for (const f of ['library.js', 'library-ui.js']) {
    const t = fs.readFileSync(__dirname + '/../app/src/main/assets/www/features/' + f, 'utf8');
    const urls = (t.match(/https?:\/\/[^\s'"]+/g) || []).filter(u => u !== 'https://...' && u !== 'https://zamangame.github.io/' && u !== 'https://www.google.com/search?q=' && u !== 'https://chdstation.com/' && !Object.values(L.HOMEBREW).some(h => h.url === u.replace(/[,;)]+$/, '')));   // only the user-approved free/homebrew source pages
    assert.deepEqual(urls, [], f);
  }
});

test('matchPending: raw file names match the game the user tapped, never guess', () => {
  const L = require('../app/src/main/assets/www/features/library.js');
  const p = [{ system: 'psx', name: 'Crash Bash' }, { system: 'psp', name: 'FIFA Street 2' }];
  assert.strictEqual(L.matchPending('fifastreet2.iso', p).system, 'psp');
  assert.strictEqual(L.matchPending('Crash Bash (USA).chd', p).system, 'psx');
  assert.strictEqual(L.matchPending('Metal Slug X.chd', p), null);
});

test('sourceFor: chd systems keep their game page, others get a free/homebrew source page', () => {
  assert.strictEqual(L.sourceFor({ name: 'Tekken 3', system: 'psx' }).url, 'https://chdstation.com/ps1-chd/tekken-3');
  ['nes', 'snes', 'gb', 'gbc', 'gba', 'genesis', 'mastersystem', 'atari', 'n64', 'nds', 'dc'].forEach((s) => {
    const r = L.sourceFor({ name: 'X', system: s });
    assert.strictEqual(r.kind, 'homebrew'); assert.ok(/^https:\/\//.test(r.url));
  });
});

test('every download source page is allowed by the Java openUrl list (HOMEBREW and chdstation pages), per system', () => {
  const fs = require('fs'), path = require('path');
  const java = fs.readFileSync(path.join(__dirname, '..', 'app/src/main/java/com/sanasoftware/zamangames/Bridge.java'), 'utf8');
  const L = require('../app/src/main/assets/www/features/library.js');
  const bad = [];
  for (const sys of L.SYSTEM_IDS.concat(L.WEB_ONLY)) {
    const src = L.sourceFor({ system: sys, name: 'Test Game' });
    const u = src.url;
    const exact = java.includes('"' + u + '"');
    const chd = u.startsWith('https://chdstation.com/') || u.startsWith('https://www.google.com/search?q=site%3Achdstation.com%2F');
    const own = u.startsWith('https://zamangame.github.io/');
    if (!(exact || chd || own)) bad.push(sys + ' ' + u);
  }
  assert.deepStrictEqual(bad, []);
});

test('chd guess: exact name on one console is a clear pick, unknown names give none', () => {
  const slugs = { psx: ['disney-s-aladdin-in-nasira-s-revenge', 'tekken-3'], ps2: ['tekken-tag-tournament', 'gran-turismo-4'], psp: ['tekken-dark-resurrection'] };
  const g = L.chdGuess('Disney\'s Aladdin in Nasira\'s Revenge (USA).chd', slugs);
  assert.ok(g && g.system === 'psx', JSON.stringify(g));
  // the real file from the user's phone: no spaces, and the real name index
  const real = L.chdGuess('disneysaladdininnasirasrevenge.chd');
  assert.ok(real && real.system === 'psx' && real.exact, JSON.stringify(real));
  assert.strictEqual(L.chdGuess('Zzz Unknown Thing.chd', slugs), null);
  const both = L.chdGuess('Tekken 3', { psx: ['tekken-3'], ps2: ['tekken-3'], psp: [] });
  assert.strictEqual(both.system, '');
  assert.deepStrictEqual(both.list.sort(), ['ps2', 'psx']);
});
test('console pick list: likely first, then family order Sony, Nintendo, Sega, Atari with PS2, GC, Wii, Saturn', () => {
  const p = L.pickList(['ps2']);
  assert.deepStrictEqual(p.likely, ['ps2']);
  assert.strictEqual(p.rest[0], 'psx');
  ['ps2', 'ps3', 'gc', 'wii', 'saturn'].forEach(x => assert.ok(L.PICK_ORDER.indexOf(x) >= 0));
  assert.ok(L.PICK_ORDER.indexOf('psp') < L.PICK_ORDER.indexOf('nes'));
  assert.ok(L.PICK_ORDER.indexOf('wii') < L.PICK_ORDER.indexOf('mastersystem'));
  assert.ok(L.PICK_ORDER.indexOf('dc') < L.PICK_ORDER.indexOf('atari'));
});
