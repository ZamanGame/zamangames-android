'use strict';
// Every Bridge method the web UI calls must exist in Bridge.java as a @JavascriptInterface, and every URL passed to openUrl must be on the Java allowlist.
const test = require('node:test'), assert = require('node:assert'), fs = require('fs'), path = require('path');
const root = path.join(__dirname, '..', 'app/src/main/');
const java = fs.readFileSync(root + 'java/com/sanasoftware/zamangames/Bridge.java', 'utf8');
const have = new Set([...java.matchAll(/@JavascriptInterface\s+public\s+[\w<>\[\]]+\s+(\w+)\s*\(/g)].map((x) => x[1]));
test('every JS->Java bridge call exists in Bridge.java', () => {
  const calls = {};
  for (const f of fs.readdirSync(root + 'assets/www', { recursive: true })) {
    if (!f.endsWith('.js')) continue;
    const t = fs.readFileSync(root + 'assets/www/' + f, 'utf8');
    for (const r of t.matchAll(/\b(?:A|A\(\)|app\.A|ZamanAndroid|window\.ZamanAndroid)\.(\w+)\s*\(/g)) (calls[r[1]] = calls[r[1]] || []).push(f);
  }
  const missing = Object.keys(calls).filter((c) => !have.has(c));
  assert.deepStrictEqual(missing, []);
  assert.ok(Object.keys(calls).length > 40);
});
test('fixed openUrl links in app.js are on the Java allowlist', () => {
  const app = fs.readFileSync(root + 'assets/www/app.js', 'utf8');
  const urls = [...app.matchAll(/URLS\s*=\s*\{([^}]*)\}/g)].flatMap((m) => [...m[1].matchAll(/'(https:[^']+)'/g)].map((x) => x[1]));
  assert.ok(urls.length >= 3);
  for (const u of urls) assert.ok(java.includes('"' + u + '"'), 'not allowed: ' + u);
});
test('the in-game menu page exists in assets and its Java bridge methods match the page calls', () => {
  const js = fs.readFileSync(root + 'assets/www/gamemenu.js', 'utf8');
  const kt = fs.readFileSync(root + 'java/com/sanasoftware/zamangames/PlayerActivity.kt', 'utf8');
  const used = new Set([...js.matchAll(/B\.(\w+)\(/g)].map((x) => x[1]));
  for (const m of used) assert.ok(new RegExp('@android\\.webkit\\.JavascriptInterface fun ' + m + '\\(').test(kt), 'PlayerActivity MenuJs missing ' + m);
  assert.ok(fs.existsSync(root + 'assets/www/gamemenu.html') && fs.existsSync(root + 'assets/www/gamemenu.css'));
  assert.ok(/setDataDirectorySuffix/.test(kt));
});
