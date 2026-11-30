// UI smoke test: loads the real index.html + JS in headless Chrome with a recording fake bridge, then presses every button/screen.
// It tests the web UI logic only. It does NOT test the native side (emulator cores, GamePadView, PlayerActivity, downloads, permissions).
'use strict';
const fs = require('fs'), path = require('path');
const www = path.join(__dirname, '..', 'app', 'src', 'main', 'assets', 'www');
const out = process.argv[2] || '/tmp/ui-smoke'; fs.mkdirSync(out, { recursive: true });
const root = '/storage/emulated/0/ZamanGames';
const files = [['NES/Block Hero.nes'], ['SNES/Space Racer.sfc'], ['GBA/Pixel Quest.gba'], ['PS1/Cave Rescue.cue'], ['PSP/Night Drive.iso']].map(([n]) => ({ name: n.split('/').pop(), path: root + '/' + n }));
let h = fs.readFileSync(path.join(www, 'index.html'), 'utf8').replace(/(src|href)="(?!http)/g, `$1="${www}/`).replace(/<meta http-equiv="Content-Security-Policy"[^>]*>/, '');
const dev = { sdk: 35, ramMb: 3800, cores: 8, maxMhz: 2000, is64: true, model: 'test', release: '15' };
const bridge = `<script>
window.__calls = [];
window.ZamanAndroid = new Proxy({
  getDeviceInfo: () => ${JSON.stringify(JSON.stringify(dev))}, getInstalledRetroArch: () => '["com.retroarch.aarch64"]', builtinSystems: () => '["nes","snes","gba","psx"]',
  getShape: () => 'full', getVersion: () => '0.45.0-alpha', getRecent: () => '[]', hasState: () => false, getCover: () => '', voiceSearchAvailable: () => true,
  startRefresh: () => window.__rf ? '{"ok":true,"cached":true,"files":[]}' : '{"ok":false,"error":"no_folder"}', hasAutoAccess: () => true, getQuality: () => 'balanced', getSkin: () => 'modern', getHaptics: () => true, getFps: () => 'off',
  launch: () => '{"ok":true}', playBuiltin: () => '{"ok":true}', getLog: () => 'log', copyText: () => true, openUrl: () => true, openStore: () => true, startVoiceSearch: () => true,
  deleteGame: () => '{"ok":true}', googleStatus: () => (window.__g ? '{"signedIn":true,"email":"zamangames.eg@gmail.com","name":"Zaman Games","pic":"","last":1764374400000}' : '{"signedIn":false}'), googleSignIn: () => true, googleSync: () => true, googleSignOut: () => { window.__g = false; }, loadLinks: () => window.__links || '{}', saveLinks: (j) => { window.__links = j; return true; },
  startDownload: (u, s, n) => '{"ok":true,"id":"d' + (window.__calls.filter(c => c[0] === 'startDownload').length) + '"}',
  scanDownloads: () => JSON.stringify([{ name: 'Mario Hack.sfc', path: '/storage/emulated/0/Download/Mario Hack.sfc', system: 'snes' }]),
  moveDownloads: () => '{"ok":true,"moved":1}', readLocalCatalog: () => '', getCatalogCache: () => '', writeCatalogTemplate: () => '/storage/emulated/0/ZamanGames/catalog.json', fetchCatalog() {}
}, { get: (t, k) => (k in t ? (...a) => { window.__calls.push([k, a]); return t[k](...a); } : (...a) => { window.__calls.push([String(k), a]); return ''; }) });
window.__res = [];
</script>`;
const tests = fs.readFileSync(path.join(__dirname, 'ui-smoke-tests.js'), 'utf8');
h = h.replace('<script src="' + www + '/core/intent.js">', bridge + '<script src="' + www + '/core/intent.js">')
  .replace('</body>', `<pre id="__out"></pre><script>try{localStorage.setItem('zg.tutorialSeen.v1','1')}catch(e){}window.onZamanEvent('folder',${JSON.stringify({ ok: true, rootPath: root, files })});</script><script>${tests}</script></body>`);
fs.writeFileSync(path.join(out, 'smoke.html'), h);
console.log(path.join(out, 'smoke.html'));
