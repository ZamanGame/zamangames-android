// Renders the real UI with a fake bridge for headless-browser screenshots (layout check only, not a device test).
// Usage: node scripts/preview.js OUTDIR   then screenshot OUTDIR/<state>.html with a headless browser.
'use strict';
const fs = require('fs'), path = require('path');
const www = path.join(__dirname, '..', 'app', 'src', 'main', 'assets', 'www');
const out = process.argv[2] || '/tmp/zg-preview'; fs.mkdirSync(out, { recursive: true });
const root = '/storage/emulated/0/Games';
const names = { nes: ['Thwaite.nes', 'Concentration Room.nes'], gb: ['Libbet and the Magic Floor.gb'], gba: ['Minicraft GBA.gba', 'Rhino Express.gba', 'Anguna.gba'], mastersystem: ['Skyhaul.sms'], atari: ['Berta and Butterflies.a26'] };
const files = [].concat(...Object.values(names)).map((n) => ({ name: n.split('/').pop(), path: root + '/' + n }));
const dev = { sdk: 35, ramMb: 3800, cores: 8, maxMhz: 2000, is64: true, model: 'samsung SM-A155F', release: '15' };
const states = {
  ra_missing: { pkgs: [], folder: false },
  pick_folder: { pkgs: ['com.retroarch.aarch64'], folder: false },
  library: { pkgs: ['com.retroarch.aarch64'], folder: true },
  library_psp: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "document.querySelectorAll('.sysChip')[3].click()" },
  library_gba: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "[...document.querySelectorAll('.sysChip')].find(function(c){return /GBA/.test(c.textContent)}).click()" },
  library_psx: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "[...document.querySelectorAll('.sysChip')].find(function(c){return /PS1|بلاي/.test(c.textContent)}).click()" },
  settings: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "document.getElementById('gear').click()" },
  pre_chd: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "[...document.querySelectorAll('.game')].find(function(g){return /Metal Slug/.test(g.textContent)}).click()" },
  lic_root: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "document.getElementById('gear').click();setTimeout(function(){document.getElementById('setRoot').scrollIntoView();document.querySelector('[data-page=pgHelp]').scrollIntoView()},200)" },
  lic_page: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "document.getElementById('gear').click();setTimeout(function(){document.querySelector('[data-page=pgLic]').click()},300)" },
  chd_ambiguous: { pkgs: ['com.retroarch.aarch64'], folder: true, dl: [{ name: 'Spider-Man (USA).chd', path: '/storage/emulated/0/Download/Spider-Man (USA).chd', system: '', sniff: '', size: 400000000 }], click: "window.ZG_libUI.open()" },
  chd_unknown: { pkgs: ['com.retroarch.aarch64'], folder: true, dl: [{ name: 'zzz-unknown-game.chd', path: '/storage/emulated/0/Download/zzz-unknown-game.chd', system: '', sniff: '', size: 400000000 }], click: "window.ZG_libUI.open()" },
  help: { pkgs: ['com.retroarch.aarch64'], folder: true, fail: true, click: "document.querySelector('.game').click()" }
};
for (const [name, s] of Object.entries(states)) {
  let h = fs.readFileSync(path.join(www, 'index.html'), 'utf8').replace(/(src|href)="(?!http)/g, `$1="${www}/`);
  h = h.replace(/<meta http-equiv="Content-Security-Policy"[^>]*>/, '');
  const bridge = `<script>window.ZamanAndroid={hasAutoAccess:()=>true,scanDownloads:()=>${JSON.stringify(JSON.stringify(s.dl||[]))},moveDownloads:()=>'{"ok":true,"moved":1}',getDeviceInfo:()=>${JSON.stringify(JSON.stringify(dev))},getInstalledRetroArch:()=>${JSON.stringify(JSON.stringify(s.pkgs))},pickFolder(){},openStore(){return true},openUrl(){return true},setExtensions(){},builtinSystems(){return '["nes","snes","gba","psx"]'},getShape(){return 'full'},setShape(){},playBuiltin(){return '{"ok":true}'},startRefresh(){return '{"ok":false,"error":"no_folder"}'},copyText(){return true},getLog(){return 'log'},checkUpdate(){},openUpdate(){return true},launch(){return ${s.fail ? `'{"ok":false,"error":"denied"}'` : `'{"ok":true}'`}}};</script>`;
  const after = `<script>${s.folder ? `window.onZamanEvent('folder',${JSON.stringify({ ok: true, rootPath: root, files })});` : ''}${s.click ? `setTimeout(()=>{${s.click}},50);` : ''}</script>`;
  h = h.replace('<head>', '<head><script>try{localStorage.setItem("zg.tutorialSeen.v1","1")}catch(e){}</script>');
  h = h.replace('<script src="' + www + '/core/intent.js">', bridge + '<script src="' + www + '/core/intent.js">').replace('</body>', after + '</body>');
  fs.writeFileSync(path.join(out, name + '.html'), h);
}
console.log('wrote', Object.keys(states).join(' '));
