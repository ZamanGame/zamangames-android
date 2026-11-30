// Renders the m20 extras (game of the day, time machine, story card) with a fake bridge for
// headless-browser screenshots. Layout check only, not a device test.
// Usage: node scripts/preview-extras.js OUTDIR   then screenshot OUTDIR/<state>.html.
'use strict';
const fs = require('fs'), path = require('path');
const www = path.join(__dirname, '..', 'app', 'src', 'main', 'assets', 'www');
const out = process.argv[2] || '/tmp/zg-extras-preview'; fs.mkdirSync(out, { recursive: true });
const root = '/storage/emulated/0/Games';
const names = ['Sonic 2.md', 'Streets of Rage 2.md', 'Super Mario World.sfc', 'Super Metroid.sfc',
  'Battle City.nes', 'Contra.nes', 'PS1/Crash Bandicoot.cue', 'PS1/Tekken 3.pbp', 'Mario Kart 64.z64', 'Pokemon Emerald.gba'];
const files = names.map((n) => ({ name: n.split('/').pop(), path: root + '/' + n }));
const dev = { sdk: 35, ramMb: 8000, cores: 8, maxMhz: 3000, is64: true, model: 'samsung SM-A155F', release: '15' };
const folder = `window.onZamanEvent('folder',${JSON.stringify({ ok: true, rootPath: root, files })});`;
const states = {
  library: '',
  story: "setTimeout(()=>{var c=document.querySelectorAll('#games .game');for(var i=0;i<c.length;i++){if(/Crash/.test(c[i].textContent)){c[i].querySelector('.ginfo').click();break;}}},100);",
  gotd: "setTimeout(()=>{document.getElementById('gotdBtn').click()},100);",
  timemachine: "setTimeout(()=>{document.getElementById('tmBtn').click()},100);",
  about: "setTimeout(()=>{document.getElementById('gear').click();document.getElementById('aboutBtn').click()},100);"
};
const bridge = `<script>window.ZamanAndroid={getDeviceInfo:()=>${JSON.stringify(JSON.stringify(dev))},getInstalledRetroArch:()=>'["com.retroarch.aarch64"]',pickFolder(){},requestAutoAccess(){},hasAutoAccess:()=>false,openStore(){return true},openUrl(){return true},setExtensions(){},startRefresh(){return '{"ok":false,"error":"no_folder"}'},copyText(){return true},getLog(){return 'log'},checkUpdate(){},openUpdate(){return true},launch(){return '{"ok":true}'},builtinSystems(){return '["nes","snes","gb","gbc","gba","genesis","mastersystem","atari","psx","psp","n64","nds","dc"]'},getShape(){return 'full'},setShape(){},getFps(){return 'off'},setFps(){},getQuality(){return 'balanced'},setQuality(){},getSkin(){return 'modern'},setSkin(){},getHaptics(){return true},setHaptics(){},getVersion(){return '0.20.0-alpha'},getCover(){return ''},fetchCovers(){},getRecent(){return '[]'},hasState(){return false},playBuiltin(){return '{"ok":true}'}};</script>`;
for (const [name, extra] of Object.entries(states)) {
  let h = fs.readFileSync(path.join(www, 'index.html'), 'utf8').replace(/(src|href)="(?!http|#)/g, `$1="${www}/`);
  h = h.replace(/<meta http-equiv="Content-Security-Policy"[^>]*>/, '');
  h = h.replace('<script src="' + www + '/core/intent.js">', bridge + '<script src="' + www + '/core/intent.js">')
    .replace('</body>', `<script>${folder}${extra}</script></body>`);
  fs.writeFileSync(path.join(out, name + '.html'), h);
}
console.log('wrote', Object.keys(states).join(' '), 'to', out);
