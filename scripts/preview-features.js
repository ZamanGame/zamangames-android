// Renders the real UI with a fake bridge for headless-browser screenshots (layout check only, not a device test).
// Usage: node scripts/preview.js OUTDIR   then screenshot OUTDIR/<state>.html with a headless browser.
'use strict';
const fs = require('fs'), path = require('path');
const www = path.join(__dirname, '..', 'app', 'src', 'main', 'assets', 'www');
const out = process.argv[2] || '/tmp/zg-preview'; fs.mkdirSync(out, { recursive: true });
const root = '/storage/emulated/0/Games';
const names = { snes: ['Space Racer.sfc', 'Jungle Run.sfc', 'Time Knight.sfc'], gba: ['Pixel Quest.gba', 'Robot City.gba'], psp: ['PSP/Night Drive.iso'], psx: ['PS1/Cave Rescue.cue', 'PS1/Metal Slug.chd'], n64: ['Kart Arena.z64'], nes: ['Block Hero.nes'] };
const files = [].concat(...Object.values(names)).map((n) => ({ name: n.split('/').pop(), path: root + '/' + n }));
const dev = { sdk: 35, ramMb: 3800, cores: 8, maxMhz: 2000, is64: true, model: 'samsung SM-A155F', release: '15' };
const states = {
  ra_missing: { pkgs: [], folder: false },
  pick_folder: { pkgs: ['com.retroarch.aarch64'], folder: false },
  library: { pkgs: ['com.retroarch.aarch64'], folder: true },
  library_psp: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "document.querySelectorAll('.sysChip')[3].click()" },
  settings: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "document.getElementById('gear').click()" },
  search: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "var i=document.getElementById('zgSearchInput'); i.value='night'; i.oninput();" },
  tutorial: { pkgs: ['com.retroarch.aarch64'], folder: true, fresh: true },
  tutorial2: { pkgs: ['com.retroarch.aarch64'], folder: true, fresh: true, click: "document.getElementById('zgTutNext').click()" },
  memories: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "[...document.querySelectorAll('.game')].find(function(g){return /Block Hero/.test(g.textContent)}).click(); ZG_memories.setNote({name:'Block Hero',system:'nes',path:'/storage/emulated/0/Games/Block Hero.nes'},'وصلت للمرحلة 4 من غير ما أموت'); ZG_tutorial.close(); ZG_memoriesUI.open();" },
  settings_tut: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "ZG_tutorial.close(); document.getElementById('gear').click(); [...document.querySelectorAll('#sheet summary')].find(function(s){return /التحكم/.test(s.textContent)}).click();" },
  about: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "ZG_tutorial.close(); document.getElementById('aboutBtn').click(); try{document.getElementById('verLine').textContent='الإصدار 0.20.0-alpha'}catch(e){}" },
  lib_tab: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "document.getElementById('zgLibBtn').click()" },
  lib_dl: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "document.getElementById('zgLibBtn').click(); var b=document.querySelectorAll('#zgLib .zgLibRow .zgGo'); b[0].click(); b[2].click(); b[3].click(); onZamanEvent('dl',{id:'d1',state:'progress',name:'thwaite.nes',system:'nes',done:9830,total:24592}); onZamanEvent('dl',{id:'d2',state:'done',name:'libbet.gb',system:'gb',size:32768}); onZamanEvent('dl',{id:'d3',state:'error',code:'network',done:100,total:900});" },
  lib_adv: { pkgs: ['com.retroarch.aarch64'], folder: true, watch: true, click: "document.getElementById('zgLibBtn').click(); document.querySelector('.zgAdv').open=true; document.querySelector('#zgLib .panel').scrollTop=2000;" },
  pre_chd: { pkgs: ['com.retroarch.aarch64'], folder: true, click: "[...document.querySelectorAll('.game')].find(function(g){return /Metal Slug/.test(g.textContent)}).click()" },
  help: { pkgs: ['com.retroarch.aarch64'], folder: true, fail: true, click: "document.querySelector('.game').click()" }
};
for (const [name, s] of Object.entries(states)) {
  let h = fs.readFileSync(path.join(www, 'index.html'), 'utf8').replace(/(src|href)="(?!http)/g, `$1="${www}/`);
  h = h.replace(/<meta http-equiv="Content-Security-Policy"[^>]*>/, '');
  const bridge = `<script>window.ZamanAndroid={getDeviceInfo:()=>${JSON.stringify(JSON.stringify(dev))},getInstalledRetroArch:()=>${JSON.stringify(JSON.stringify(s.pkgs))},pickFolder(){},openStore(){return true},openUrl(){return true},setExtensions(){},builtinSystems(){return '["nes","snes","gba","psx"]'},getShape(){return 'full'},setShape(){},playBuiltin(){return '{"ok":true}'},startRefresh(){return '{"ok":false,"error":"no_folder"}'},copyText(){return true},getLog(){return 'log'},checkUpdate(){},openUpdate(){return true},voiceSearchAvailable(){return true},startVoiceSearch(){return true},getRecent(){return '[]'},hasState(){return false},getCover(){return ''},fetchCovers(){},launch(){return ${s.fail ? `'{"ok":false,"error":"denied"}'` : `'{"ok":true}'`}}};</script>`;
  const extra = `var __n=0;ZamanAndroid.startDownload=function(){return JSON.stringify({ok:true,id:'d'+(++__n)})};ZamanAndroid.scanDownloads=function(){return JSON.stringify(${s.watch ? "[{name:'Mario Hack.sfc',path:'/storage/emulated/0/Download/Mario Hack.sfc',system:'snes'},{name:'Zelda.gba',path:'/storage/emulated/0/Download/Zelda.gba',system:'gba'}]" : '[]'})};ZamanAndroid.hasAutoAccess=function(){return true};${s.watch ? "localStorage.setItem('zg_watch','1');" : ''}`;
  const seed = s.fresh ? '' : `try{localStorage.setItem('zg.tutorialSeen.v1','1')}catch(e){};`;
  const after = `<script>${extra}${seed}${s.folder ? `window.onZamanEvent('folder',${JSON.stringify({ ok: true, rootPath: root, files })});` : ''}${s.click ? `setTimeout(()=>{${s.click}},50);` : ''}</script>`;
  h = h.replace('<script src="' + www + '/core/intent.js">', bridge + '<script src="' + www + '/core/intent.js">').replace('</body>', after + '</body>');
  fs.writeFileSync(path.join(out, name + '.html'), h);
}
console.log('wrote', Object.keys(states).join(' '));
