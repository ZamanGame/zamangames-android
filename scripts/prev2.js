// Renders the real UI with a fake bridge for headless-browser screenshots (layout check only, not a device test).
// Usage: node scripts/preview.js OUTDIR   then screenshot OUTDIR/<state>.html with a headless browser.
'use strict';
const fs = require('fs'), path = require('path');
const www = path.join('/home/'+require('os').userInfo().username+'/zg/android','app', 'src', 'main', 'assets', 'www');
const out = process.argv[2] || '/tmp/zg-preview'; fs.mkdirSync(out, { recursive: true });
const root = '/storage/emulated/0/Games';
const names = { nes: ['Thwaite.nes', 'Concentration Room.nes'], gb: ['Libbet and the Magic Floor.gb'], gba: ['Minicraft GBA.gba', 'Rhino Express.gba', 'Anguna.gba'], psx: ['Crash Bash.cue'], mastersystem: ['Skyhaul.sms'], atari: ['Berta and Butterflies.a26'] };
const files = [].concat(...Object.values(names)).map((n) => ({ name: n.split('/').pop(), path: root + '/' + n }));
const dev = { sdk: 35, ramMb: 3800, cores: 8, maxMhz: 2000, is64: true, model: 'samsung SM-A155F', release: '15' };
const states = {
  toast: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "document.getElementById('toast').className='toast ok'; document.getElementById('toast').innerHTML='<span class=tIc>\\u2714</span><span>لقينا لعبة جديدة</span>'; document.getElementById('toast').hidden=false" },
  fav: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "var c=[...document.querySelectorAll('.sysChip')].find(function(c){return /GBA/.test(c.textContent)}); document.querySelectorAll('.devCard,#devGrid button').forEach(function(x){if(/GBA/.test(x.textContent)&&!window.__d){window.__d=1;x.click();}}); setTimeout(function(){var f=[...document.querySelectorAll('.favBtn')]; if(f[2]) f[2].click();},150)" },
  story: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "var c=[...document.querySelectorAll('.sysChip')].find(function(c){return /PS1|PlayStation|بلاي/.test(c.textContent)}); if(c) c.click(); var g=[...document.querySelectorAll('.game')].find(function(x){return /Crash Bash/.test(x.textContent)}); var h=g&&g.querySelector('.ginfo'); if(h) h.click(); setTimeout(function(){var s=document.getElementById('story'); if(s&&s.hidden){}},100)" },
  lib_nes: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "document.getElementById('zgLibBtn').click()" },
  lib_gba: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "document.getElementById('zgLibBtn').click(); var s=document.querySelector('#zgLib select'); s.value='snes'; s.dispatchEvent(new Event('change'))" },
  lib_dl: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "document.getElementById('zgLibBtn').click(); var s=document.querySelector('#zgLib select'); s.value='snes'; s.dispatchEvent(new Event('change')); var b=[...document.querySelectorAll('#zgLib .zgGo')].find(function(x){return x.textContent=='حمّل'}); b.click()" }
};
for (const [name, s] of Object.entries(states)) {
  let h = fs.readFileSync(path.join(www, 'index.html'), 'utf8').replace(/(src|href)="(?!http)/g, `$1="${www}/`);
  h = h.replace(/<meta http-equiv="Content-Security-Policy"[^>]*>/, '');
  const bridge = `<script>localStorage.setItem('zg.tutorialSeen.v1','1');window.ZamanAndroid={getDeviceInfo:()=>${JSON.stringify(JSON.stringify(dev))},getInstalledRetroArch:()=>${JSON.stringify(JSON.stringify(s.pkgs))},pickFolder(){},openStore(){return true},openUrl(){return true},setExtensions(){},builtinSystems(){return '["nes","snes","gba","psx"]'},getShape(){return 'full'},setShape(){},playBuiltin(){return '{"ok":true}'},startRefresh(){return '{"ok":false,"error":"no_folder"}'},copyText(){return true},getLog(){return 'log'},checkUpdate(){},openUpdate(){return true},launch(){return ${s.fail ? `'{"ok":false,"error":"denied"}'` : `'{"ok":true}'`}}};</script>`;
  const after = `<script>${s.folder ? `window.onZamanEvent('folder',${JSON.stringify({ ok: true, rootPath: root, files })});` : ''}${s.click ? `setTimeout(()=>{${s.click}},50);` : ''}</script>`;
  h = h.replace('<script src="' + www + '/core/intent.js">', bridge + '<script src="' + www + '/core/intent.js">').replace('</body>', after + '</body>');
  fs.writeFileSync(path.join(out, name + '.html'), h);
}
console.log('wrote', Object.keys(states).join(' '));
