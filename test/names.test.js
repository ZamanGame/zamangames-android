const test = require('node:test'), assert = require('node:assert'), fs = require('fs'), path = require('path');
const D = path.join(__dirname, '..', 'app/src/main/assets/www/features/');
const w = {};
for (const f of ['library-popular.js', 'chd-slugs.js', 'names.js']) {
  const c = fs.readFileSync(D + f, 'utf8');
  new Function('window', 'module', 'require', c.replace(/\}\)\(typeof window[^\n]*\n?\s*$/, '})(window);'))(w, undefined, undefined);
}
const N = w.ZG_names;
test('raw file names become clean titles with years', () => {
  assert.deepStrictEqual(N.resolve('fifastreet2', 'psp'), { title: 'FIFA Street 2', year: 2006, known: true });
  assert.strictEqual(N.resolve('Metal Slug X', 'psx').year, 1999);
  assert.strictEqual(N.resolve('crashbash', 'psx').title, 'Crash Bash');
  assert.strictEqual(N.resolve('CTR - Crash Team Racing (USA)', 'psx').title, 'Crash Team Racing');
  assert.strictEqual(N.resolve('super_mario_bros_3.nes', 'nes').year, 1988);
  assert.strictEqual(N.resolve('finalfantasy7', 'psx').title, 'Final Fantasy VII');
});
test('digits must match: no wrong sequel match; unknown stays unknown with a clean name', () => {
  assert.notStrictEqual(N.resolve('tekken9', 'psx').title, 'Tekken 3');
  const u = N.resolve('Rhino Express', 'gba');
  assert.strictEqual(u.year, 0); assert.strictEqual(u.known, false); assert.strictEqual(u.title, 'Rhino Express');
});
