// UI glue. Decisions come from core/*.js and logic.js; Android calls go through window.ZamanAndroid.
(function () {
  var $ = function (id) { return document.getElementById(id); };
  var A = window.ZamanAndroid, L = window.ZG_logic, C = window.ZG_capability, S = window.ZG_systems;
  var state = { query: '', device: null, tier: 'unsupported', pkgs: [], files: [], rootPath: '', folderChosen: false, scanning: false,
    truncated: false, removable: false, filter: 'all', showInstall: false, lastPlan: '' };
  var TIER_AR = { high: 'قوي', mid: 'متوسط', low: 'ضعيف', unsupported: 'مش مدعوم' };
  var TIER_DOT = { high: 'ok', mid: 'warn', low: 'low', unsupported: 'bad' };
  var SUB_AR = { runs: '', slow: 'ممكن يبقى بطيء', unsupported: 'مش مدعوم على موبايلك' };
  var FOLDER_NAMES = 'PS1، PSP، NES، SNES، GBA، GB، GBC، N64، NDS، Genesis، MasterSystem، Atari، Dreamcast';

  var BUILTIN = {}; try { JSON.parse(A.builtinSystems()).forEach(function (k) { BUILTIN[k] = 1; }); } catch (e) { }
  var LOG = [], msgTimer = null;
  function log(s) { LOG.push(new Date().toISOString().slice(11, 19) + ' ' + s); if (LOG.length > 60) LOG.shift(); $('diagLog').textContent = LOG.join('\n'); }
  var NOTES = []; try { NOTES = JSON.parse(localStorage.getItem('zg_notes') || '[]') || []; } catch (e) { NOTES = []; }
  var NICON = { ok: '\u2714', warn: '\u26A0', err: '\u2716', info: '\u2139' };
  function noteKind(t) { if (/^تم|اتحدّث|اتحفظ|اتثبّت|جاهز/.test(t)) return 'ok'; if (/مقدرتش|فشل|خطأ|مش متاح|ماكملش|النت قطع|مش مطابق|رفض/.test(t)) return 'err'; if (/مفيش|مش |لسه|ناقص/.test(t)) return 'warn'; return 'info'; }
  function addNote(t, kind) {
    try {
      if (NOTES.length && NOTES[0].t === t && Date.now() - NOTES[0].at < 60000) return;
      NOTES.unshift({ t: t, k: kind, at: Date.now() }); if (NOTES.length > 30) NOTES.length = 30;
      localStorage.setItem('zg_notes', JSON.stringify(NOTES));
      var bd = document.getElementById('bellDot'); if (bd) bd.hidden = false;
    } catch (e) { }
  }
  function say(t, ms, kind) {
    $('msg').textContent = t || '';
    if (msgTimer) clearTimeout(msgTimer);
    if (!t) return;
    kind = kind || noteKind(t);
    try {
      if (kind === 'err' || /تحديث|الإصدار|إصدار|اتحمّل|تحميل|نزّل|تثبيت|ثبّت/.test(t)) addNote(t, kind === 'err' ? 'err' : (kind === 'ok' ? 'ok' : 'info'));
      var tb = document.getElementById('toast');
      if (tb) { tb.className = 'toast ' + kind; tb.textContent = ''; var ic = document.createElement('span'); ic.className = 'tIc'; ic.textContent = NICON[kind]; var tx = document.createElement('span'); tx.textContent = t; tb.appendChild(ic); tb.appendChild(tx); tb.hidden = false; tb.onclick = function () { tb.hidden = true; $('msg').textContent = ''; if (msgTimer) clearTimeout(msgTimer); }; }
    } catch (e) { }
    msgTimer = setTimeout(function () { $('msg').textContent = ''; var tb2 = document.getElementById('toast'); if (tb2) tb2.hidden = true; }, (ms >= 15000 ? ms : (kind === 'err' ? 3500 : 2200)));
  }
  function openNotes() {
    var box = document.getElementById('notesList'); if (!box) return;
    box.textContent = '';
    if (!NOTES.length) { var em = document.createElement('p'); em.className = 'small'; em.textContent = 'مفيش إشعارات لسه.'; box.appendChild(em); }
    NOTES.forEach(function (n) { var r = document.createElement('div'); r.className = 'noteRow ' + n.k; var ic = document.createElement('span'); ic.className = 'tIc'; ic.textContent = NICON[n.k] || ''; var tx = document.createElement('span'); tx.className = 'nT'; tx.textContent = n.t; var tm = document.createElement('span'); tm.className = 'nA'; var d = new Date(n.at); tm.textContent = d.getHours() + ':' + ('0' + d.getMinutes()).slice(-2); r.appendChild(ic); r.appendChild(tx); r.appendChild(tm); box.appendChild(r); });
    Array.prototype.forEach.call(box.children, function (row, i) {
      var n = NOTES[i]; if (!n || !/تحديث|الإصدار|إصدار|اتحمّل|تثبيت|ثبّت/.test(n.t)) return;
      row.style.cursor = 'pointer';
      row.onclick = function () {
        document.getElementById('notes').hidden = true;
        var ub = $('updBar');
        if (ub && ub.hidden) { manualUpd = true; try { A.checkUpdate(true); } catch (e) { } }
        if (ub && !ub.hidden) ub.scrollIntoView && 0;
      };
    });
    var bd = document.getElementById('bellDot'); if (bd) bd.hidden = true;
    document.getElementById('notes').hidden = false;
  }
  function call(fn) { try { return JSON.parse(fn()); } catch (e) { return null; } }
  function el(tag, cls, text) { var e = document.createElement(tag); if (cls) e.className = cls; if (text !== undefined) e.textContent = text; return e; }
  function store(k, v) { try { if (v === undefined) return window.localStorage.getItem(k); window.localStorage.setItem(k, v); } catch (e) { return null; } }

  // Missing pieces never give a white screen: show one clear line instead.
  if (!A || !L || !C || !S) {
    $('hero').hidden = false;
    $('heroTitle').textContent = 'التطبيق ده لازم يتفتح من تطبيق ألعاب زمان على أندرويد';
    $('heroSub').textContent = 'لو ظهرت الرسالة دي جوه التطبيق، نزّل النسخة الجديدة.';
    $('heroBtn').hidden = true;
    return;
  }

  function checkDevice() {
    var d = call(function () { return A.getDeviceInfo(); }) || {};
    state.device = d; state.tier = C.deviceTier(d);
    log('device ' + JSON.stringify(d) + ' tier=' + state.tier);
    $('tierLine').textContent = 'موبايلك: ' + TIER_AR[state.tier];
    $('chipDevice').firstChild.className = 'dot ' + TIER_DOT[state.tier];
    $('deviceLine').textContent = (d.model || 'موبايل') + ' - أندرويد ' + (d.release || '?') + ' - رامات ' + (d.ramMb ? Math.round(d.ramMb / 1024 * 10) / 10 + ' جيجا' : '?') + '. التقييم تقدير من المواصفات ولسه ما اتجرّبش على موبايلات كتير.';
    if (state.tier === 'unsupported') say('موبايلك قديم أو مش 64 بت، فالألعاب مش هتشتغل عليه.');
  }

  function readPackages() { return call(function () { return A.getInstalledRetroArch(); }) || []; }

  function checkRetroArch() {
    state.showInstall = false;
    state.pkgs = readPackages();
    log('retroarch packages ' + JSON.stringify(state.pkgs));
    var ok = state.pkgs.length > 0;
    $('raLine').textContent = ok ? 'RetroArch متثبت (لباقي الأنواع)' : 'RetroArch مش متثبت (مش لازم لـ NES وSNES وGBA وPS1)';
    $('chipRA').firstChild.className = 'dot ' + (ok ? 'ok' : 'bad');
    render();
  }

  function onFolder(r) {
    state.scanning = false;
    log('folder ' + (r && r.ok ? 'ok root=' + r.rootPath + ' files=' + r.files.length + (r.cached ? ' (cached)' : '') : 'fail ' + JSON.stringify(r)));
    if (!r || !r.ok) {
      if (r && (r.error === 'folder_denied' || r.error === 'unmappable_folder')) state.folderChosen = false;
      if (!(r && (r.error === 'cancelled' || r.error === 'no_cache'))) say(L.messageFor(r && r.error));
      render();
      return;
    }
    var rf = r && r.cached ? null : state.refreshing; if (!(r && r.cached)) state.refreshing = null;
    if (!rf) say('');
    state.files = notHidden(r.files); state.rootPath = r.rootPath; state.folderChosen = true;
    state.auto = !!r.auto; state.truncated = !!r.truncated; state.removable = !!r.removable;
    if (!r.cached && !state.keepFilter) state.filter = 'all';
    if (!r.cached) { state.keepFilter = false; var rb = $('refreshBtn'); if (rb) rb.className = 'icon'; }
    $('sheet').hidden = true;
    render();
    if (rf && !r.cached) {
      var cl = L.classify(notHidden(r.files), r.rootPath), now = cl.games.length, diff = now - rf.before, ignTxt = '', unk = (cl.unknown || []).filter(function (u) { return skippedUnknown().indexOf(u.path) < 0; });
      if (diff > 0) say(diff === 1 ? 'لقينا لعبة جديدة' : 'لقينا ' + diff + ' ألعاب جديدة');
      else if (rf.manual) say('مفيش جديد');
      else say('');
      if (unk.length && (rf.manual || diff > 0) && !document.getElementById('delAsk')) askUnknown(unk[0]);
    }
  }

  // ملف لعبة (iso/chd/pbp) مش في فولدر جهاز واضح: سؤال واحد بأزرار، من غير كلام عن مسارات
  // m44: "احذف" بيشيل اللعبة من التطبيق بس (بيتخبّي). الملف على الجهاز والحفظ والغلاف ما بيتلمسوش.
  function isPlayBuild() { try { return !!(A && A.isPlay && A.isPlay()); } catch (e) { return false; } }
  function favList() { try { return JSON.parse(localStorage.getItem('zg_fav') || '[]') || []; } catch (e) { return []; } }
  function toggleFav(p) { var f = favList(), i = f.indexOf(p); if (i >= 0) f.splice(i, 1); else f.push(p); try { localStorage.setItem('zg_fav', JSON.stringify(f)); } catch (e) {} }
  function hiddenList() { try { return JSON.parse(localStorage.getItem('zg_hidden') || '[]'); } catch (e) { return []; } }
  function notHidden(files) { var h = hiddenList(); return h.length ? (files || []).filter(function (f) { return h.indexOf(f.path) < 0; }) : files; }
  function hideGame(g) {
    var h = hiddenList(); if (h.indexOf(g.path) < 0) h.push(g.path);
    try { localStorage.setItem('zg_hidden', JSON.stringify(h)); } catch (e) {}
    state.files = state.files.filter(function (x) { return x.path !== g.path; });
    say('اتخبّت: ' + g.name + '. تلاقيها في الإعدادات > الألعاب المخفية.'); render();
  }
  function baseNm(p) { var n = String(p).split('/').pop(); return n.replace(/\.[^.]+$/, ''); }
  function openHidden() {
    var old = document.getElementById('hidAsk'); if (old) old.remove();
    var w = el('div', 'delAsk'); w.id = 'hidAsk'; var b = el('div', 'delBox');
    var h = hiddenList();
    b.appendChild(el('div', 'delQ', 'الألعاب المخفية (' + h.length + ')'));
    if (!h.length) b.appendChild(el('div', 'delN', 'مفيش ألعاب مخفية.'));
    var lst = el('div', 'hidList');
    h.forEach(function (p) {
      var raw = baseNm(p), tags = (raw.match(/[\(\[][^\)\]]*[\)\]]/g) || []).join(' ').replace(/[\(\)\[\]]/g, '').trim();
      var nm = raw.replace(/[\(\[][^\)\]]*[\)\]]/g, '').replace(/\.[a-z0-9]{2,4}$/i, '').replace(/\s+/g, ' ').trim() || raw;
      try { if (window.ZG_names) { var q = window.ZG_names.resolve(nm, ''); if (q && q.known) nm = q.title; } } catch (e) { }
      var r = el('div', 'hidRowI'); var tile = el('div', 'hidTile', (nm.charAt(0) || '?').toUpperCase()); var tx = el('div', 'hidTx'); tx.appendChild(el('div', 'hidNm', nm)); if (tags) tx.appendChild(el('div', 'hidTg', tags));
      var bt = el('button', 'hidShow', 'إظهار'); bt.type = 'button';
      bt.onclick = function () { var l = hiddenList().filter(function (x) { return x !== p; }); try { localStorage.setItem('zg_hidden', JSON.stringify(l)); } catch (e) {} w.remove(); refreshLibrary(true); if (l.length) openHidden(); };
      r.appendChild(tile); r.appendChild(tx); r.appendChild(bt); lst.appendChild(r);
    });
    b.appendChild(lst);
    var acts = el('div', 'delActs');
    if (h.length) { var all = el('button', 'hidAll', 'إظهار الكل'); all.onclick = function () { try { localStorage.removeItem('zg_hidden'); } catch (e) {} w.remove(); refreshLibrary(true); }; acts.appendChild(all); }
    var cl = el('button', 'hidClose', 'إغلاق'); cl.onclick = function () { w.remove(); }; acts.appendChild(cl);
    b.appendChild(acts); w.appendChild(b); w.onclick = function (e) { if (e.target === w) w.remove(); };
    document.body.appendChild(w);
  }
  function skippedUnknown() { try { return JSON.parse(localStorage.getItem('zg_skip2') || '[]'); } catch (e) { return []; } }
  function askUnknown(u) {
    var w = el('div', 'delAsk'); w.id = 'delAsk'; var b = el('div', 'delBox');
    b.appendChild(el('div', 'delQ', 'لقينا ملف مش عارفين جهازه'));
    b.appendChild(el('div', 'delN', '"' + u.name + '" ده لأنهي جهاز؟'));
    var list = el('div', 'mvList');
    ['psx', 'psp'].concat(S.SYSTEMS.map(function (s) { return s.id; }).filter(function (x) { return x !== 'psx' && x !== 'psp'; })).forEach(function (id) {
      var s = L.systemById(id); if (!s) return;
      var bt = el('button', null, s.ar);
      bt.onclick = function () {
        w.remove(); var r = call(function () { return A.moveGame(u.path, id); });
        if (r && r.ok) say('اتنقل "' + u.name + '" لـ ' + s.ar + '. بنحدّث المكتبة...', 6000); else say(r && r.error === 'no_access' ? 'النقل محتاج إذن "كل الملفات".' : 'معرفتش أنقل الملف.');
      };
      list.appendChild(bt);
    });
    b.appendChild(list);
    var no = el('button', 'delNo', 'سيبه'); no.onclick = function () { w.remove(); var s = skippedUnknown(); s.push(u.path); try { localStorage.setItem('zg_skip2', JSON.stringify(s.slice(-50))); } catch (e) { } };
    var acts = el('div', 'delActs'); acts.appendChild(no); b.appendChild(acts); w.appendChild(b); document.body.appendChild(w);
  }

  // شاشة فولدرات الأجهزة (m39): المسار وفولدر كل جهاز + زر "جهّز المجلدات"
  var DEV_FOLDERS = [['psx', 'PS1'], ['ps2', 'PS2'], ['psp', 'PSP'], ['nes', 'NES'], ['snes', 'SNES'], ['gba', 'GBA'], ['gb', 'GB'], ['gbc', 'GBC'], ['n64', 'N64'], ['nds', 'NDS'], ['genesis', 'Genesis'], ['mastersystem', 'MasterSystem'], ['atari', 'Atari'], ['dc', 'Dreamcast']];
  function showFolders() {
    var old = document.getElementById('fldAsk'); if (old) old.remove();
    var w = el('div', 'delAsk'); w.id = 'fldAsk'; var b = el('div', 'delBox fldBox');
    b.appendChild(el('div', 'delQ', 'فولدرات الأجهزة'));
    var root = '/storage/emulated/0/ZamanGames'; try { var j = JSON.parse(A.ensureFolders()); if (j && j.root) root = j.root; } catch (e) { }
    b.appendChild(el('div', 'delN', 'كل الألعاب في فولدر ZamanGames جوه ذاكرة الجهاز (من تطبيق الملفات):')); var pth = el('div', 'fldPath', root); pth.dir = 'ltr'; b.appendChild(pth);
    var list = el('div', 'fldList');
    DEV_FOLDERS.forEach(function (d) { var s = L.systemById(d[0]); var r = el('div', 'fldRow'); r.appendChild(el('span', 'fldAr', d[0] === 'ps2' ? 'بلايستيشن 2 (للحفظ بس)' : (s ? (s.full || s.ar) : d[0]))); r.appendChild(el('span', 'fldDir', d[1])); list.appendChild(r); });
    b.appendChild(list);
    var ok = true; try { ok = A.hasAutoAccess(); } catch (e) { }
    var note = el('div', 'small', ok ? 'المجلدات اتعملت. لو مش ظاهرة في تطبيق الملفات اقفله وافتحه، أو دوس "جهّز المجلدات".' : 'محتاج إذن "كل الملفات" عشان نعمل المجلدات. دوس "جهّز المجلدات" واسمح.');
    b.appendChild(note);
    var go = el('button', 'delGo', 'جهّز المجلدات');
    go.onclick = function () { var has = false; try { has = A.hasAutoAccess(); } catch (e) { } if (!has) { try { A.requestAutoAccess(); } catch (e) { } note.textContent = 'اسمح بالإذن وارجع، وبعدين دوس "جهّز المجلدات" تاني.'; return; } try { A.ensureFolders(); } catch (e) { } note.textContent = 'تمام، المجلدات جاهزة (' + DEV_FOLDERS.length + ' جهاز). افتح تطبيق الملفات وحدّث الشاشة.'; };
    var no = el('button', 'delNo', 'قفل'); no.onclick = function () { w.remove(); };
    var acts = el('div', 'delActs'); var pk = el('button', 'delNo', 'غيّر فولدر الألعاب'); pk.onclick = function () { w.remove(); try { A.pickFolder(); } catch (e) { } }; acts.appendChild(go); acts.appendChild(pk); acts.appendChild(no); b.appendChild(acts); w.appendChild(b); w.onclick = function (e) { if (e.target === w) w.remove(); };
    document.body.appendChild(w);
  }

  function hero(title, sub, btn, onBtn, alt, onAlt) {
    $('hero').hidden = false; $('heroTitle').textContent = title; $('heroSub').textContent = sub;
    $('heroBtn').hidden = !btn; if (btn) { $('heroBtn').textContent = btn; $('heroBtn').onclick = onBtn; }
    $('heroAlt').hidden = !alt; if (alt) { $('heroAlt').textContent = alt; $('heroAlt').onclick = onAlt; }
  }

  function showNote() {
    var n = $('listNote'), t = [];
    if (state.truncated) t.push('الفولدر كبير، عرضنا أول 3000 لعبة بس. اختار فولدر أصغر لو لعبتك مش ظاهرة.');
    if (state.removable) t.push('الألعاب على كارت الذاكرة. لو اللعبة ماشتغلتش، انقلها للذاكرة الداخلية.');
    n.hidden = !t.length; n.textContent = t.join(' ');
  }

  var nameCache = {};
  function render() {
    var res = L.classify(state.files, state.rootPath), games = $('games'), chips = $('chips');
    if (window.ZG_names) res.games.forEach(function (g) { if (g.rawName === undefined) { g.rawName = g.name; var ck = g.system + '|' + g.name, q = nameCache[ck] || (nameCache[ck] = window.ZG_names.resolve(g.name, g.system)); g.name = q.title; g.year = q.year; } });
    var allGames = res.games;   // المكتبة كاملة للتابات; البحث بيفلتر الكروت بس (features/search.js)
    if (state.query && window.ZG_search) res = { games: window.ZG_search.filter(allGames, state.query), ignored: res.ignored };
    if (window.ZG_searchUI) window.ZG_searchUI.onRender(false);
    games.textContent = ''; chips.textContent = ''; chips.hidden = true; $('hero').hidden = true; $('install').hidden = true;
    $('coreStep').hidden = true; $('listNote').hidden = true;
    if (window.ZG_extrasUI) window.ZG_extrasUI.reset(); // m20 extras hook
    if (state.folderChosen) log('classified games=' + res.games.length + ' ignored=' + res.ignored);
    if (state.tier === 'unsupported') { hero('موبايلك مش هيقدر يشغّل الألعاب', 'محتاج أندرويد 10 أو أحدث، ومعالج 64 بت.', 'افحص تاني', checkDevice); return; }
    if (state.showInstall) { $('install').hidden = false; return; }
    if (state.scanning && !state.files.length) { hero('بدور على الألعاب...', 'ثواني وهتظهر.', '', null); return; }
    if (!state.folderChosen && isPlayBuild()) { hero('اختار فولدر الألعاب', 'اختار الفولدر اللي فيه ألعابك (أو اعمل فولدر جديد اسمه ZamanGames). التطبيق بيقرا الفولدر ده بس.', 'اختار الفولدر', function () { A.pickFolder(); }); return; }
    if (!state.folderChosen) { hero('محتاجين إذن واحد بس', 'عشان نعمل فولدر ZamanGames بنفسنا ونقرا الألعاب اللي بتنسخها فيه، الأندرويد هيفتحلك صفحة إعدادات: شغّل مفتاح "السماح بإدارة كل الملفات" ثم ارجع للتطبيق. بنستخدمه للألعاب بس.', 'اسمح بالإذن', function () { A.requestAutoAccess(); }, 'أو اختار فولدر بنفسي', function () { A.pickFolder(); }); return; }
    if (!allGames.length) {
      hero('الفولدرات جاهزة، حط ألعابك', (state.auto ? 'الفولدر: ' + state.rootPath + '. ' : '') + 'انسخ كل نوع في فولدره: ' + FOLDER_NAMES + '. الألعاب المضغوطة (zip) مش مدعومة، فُك الضغط الأول.', 'حدّث القائمة', function () { try { A.startRefresh(); } catch (e) { } }, 'اختار فولدر تاني', function () { A.pickFolder(); });
      return;
    }
    showNote();

    var present = S.SYSTEMS.filter(function (s) { return allGames.some(function (g) { return g.system === s.id; }); });
    if (state.filter !== 'all' && !present.some(function (s) { return s.id === state.filter; })) state.filter = 'all';
    chips.hidden = true;
    var mk = function (id, label) {
      var b = el('button', 'sysChip' + (state.filter === id ? ' on' : ''), label);
      b.onclick = function () { state.filter = id; render(); }; chips.appendChild(b);
    };
    mk('all', 'All (' + allGames.length + ')');
    present.forEach(function (s) { mk(s.id, s.ar); });
    var home = state.filter === 'all' && !state.query && !state.listAll && !!$('devGrid') && !!window.ZG_home;
    renderContinue(res.games);
    drawDevices(home, present, allGames);
    ['home', 'lib'].forEach(function (k) { var nb = $('nav_' + k); if (nb) nb.className = 'navBtn' + ((k === 'lib') === !!state.listAll ? ' on' : ''); });
    coverNodes = {}; nameNodes = {};
    res.games.filter(function (g) { return !home && (state.filter === 'all' || g.system === state.filter); }).sort(function (x, y) { var fx = favList().indexOf(x.path) >= 0 ? 0 : 1, fy = favList().indexOf(y.path) >= 0 ? 0 : 1; if (fx !== fy) return fx - fy; return String(titleOf(x.path) || x.name).localeCompare(String(titleOf(y.path) || y.name)); }).forEach(function (g) {
      var isFav = favList().indexOf(g.path) >= 0, s = L.systemById(g.system), st = L.statusFor(g.system, state.tier);
      var card = el('button', 'game'); card.disabled = st === 'unsupported';
      var tile = el('div', 'tile', s.tile); tile.style.background = s.color;
      coverNodes[g.path] = tile; applyCover(tile, g.path);
      var tx = el('div', 'gtext'); var gn = el('div', 'gname', titleOf(g.path) || g.name); nameNodes[g.path] = [gn, g.name]; tx.appendChild(gn); tx.appendChild(el('div', 'gsub ' + st, s.ar + (SUB_AR[st] ? ' - ' + SUB_AR[st] : '')));
      card.appendChild(tile); card.appendChild(tx); card.appendChild(el('div', 'play', '\u25B6'));
      card.onclick = function () { if (!card.disabled) preLaunch(g); };
      var row = el('div', 'gameRow'); row.appendChild(card);
      var del = el('button', 'delBtn', 'حذف'); del.type = 'button';
      del.onclick = function (ev) { ev.stopPropagation(); askDelete(g); };
      var hid = el('button', 'delBtn hideBtn', 'إخفاء'); hid.type = 'button';
      hid.onclick = function (ev) { ev.stopPropagation(); hideGame(g); };
      var fav = el('button', 'delBtn favBtn' + (isFav ? ' on' : ''), isFav ? '\u2605' : '\u2606'); fav.type = 'button'; if (fav.setAttribute) { fav.setAttribute('aria-label', isFav ? 'شيل من المفضلة' : 'ضيف للمفضلة'); fav.setAttribute('aria-pressed', isFav ? 'true' : 'false'); }
      fav.onclick = function (ev) { ev.stopPropagation(); toggleFav(g.path); render(); };
      var acts = el('div', 'rowActs'); acts.appendChild(fav); acts.appendChild(hid); acts.appendChild(del);
      row.appendChild(acts);
      games.appendChild(row);
    });
    if (window.ZG_extrasUI) window.ZG_extrasUI.onGames(res.games, state.filter); // m20 extras hook
    if ($('devGrid') && window.ZG_home && !home) $('funRow').hidden = true;
    // feature hooks: search box shows only here; first time the library shows, the controls tour opens
    if (window.ZG_searchUI) window.ZG_searchUI.onRender(true, res.games.length);
    if (window.ZG_tutorial && !window.ZG_tutorial.seen()) window.ZG_tutorial.show();
  }


  // ---- delete a game (m28): small confirm, then the file, its saved moments and its cover go ----
  function drawDevices(home, present, allGames) {
    var grid = $('devGrid'), ban = $('devBanner'), H = window.ZG_home;
    grid.textContent = ''; grid.hidden = true; ban.textContent = ''; ban.hidden = true;
    if (!H) return;
    if (home) {
      var t = el('div', 'devTitle'); t.appendChild(el('b', '', 'اختار جهازك')); var al = el('span', '', 'كل الألعاب (' + allGames.length + ') \u2039'); al.onclick = function () { state.listAll = true; render(); }; t.appendChild(al);
      grid.appendChild(t);
      var g2 = el('div', 'devCards');
      present.forEach(function (s) {
        var n = allGames.filter(function (g) { return g.system === s.id; }).length;
        var c = el('button', 'devCard'); c.type = 'button'; c.style.background = H.grad(s.id); c.style.boxShadow = '0 8px 20px ' + H.shadow(s.id);
        var ic = el('span', 'devIc'); ic.innerHTML = H.svg(s.id, 34);
        var tx = el('span', 'devTx'); tx.appendChild(el('b', '', s.ar)); tx.appendChild(el('small', '', H.countAr(n)));
        c.appendChild(ic); c.appendChild(tx);
        c.onclick = function () { state.filter = s.id; state.listAll = false; render(); try { window.scrollTo(0, 0); } catch (e) { } };
        g2.appendChild(c);
      });
      grid.appendChild(g2); grid.hidden = false;
      var hn = hiddenList().length;
      if (hn) { var hb = el('button', 'hidRow', 'ألعاب مخفية (' + hn + ') \u2039'); hb.type = 'button'; hb.onclick = openHidden; grid.appendChild(hb); }
    } else if (state.filter === 'all' && state.listAll && !state.query) {
      ban.appendChild(el('div', 'devTitle', 'كل الألعاب (' + allGames.length + ')')); ban.hidden = false;
    } else if (state.filter !== 'all') {
      var s = L.systemById(state.filter), n = allGames.filter(function (g) { return g.system === s.id; }).length;
      var back = el('button', 'devBack', '\u2039 رجوع'); back.type = 'button'; back.onclick = function () { state.filter = 'all'; state.listAll = false; render(); };
      var bn = el('div', 'devBig'); bn.style.background = H.grad(s.id); bn.style.boxShadow = '0 10px 24px ' + H.shadow(s.id);
      var tx = el('div', 'devBigTx'); tx.appendChild(el('b', '', s.ar)); tx.appendChild(el('span', '', H.countAr(n) + ' جاهزة تلعبها'));
      var ic = el('div', 'devBigIc'); ic.innerHTML = H.svg(s.id, 52);
      bn.appendChild(tx); bn.appendChild(ic);
      ban.appendChild(back); ban.appendChild(bn); ban.appendChild(el('div', 'devTitle', 'ألعابك')); ban.hidden = false;
    }
  }
  function askDelete(g) {
    var old = document.getElementById('delAsk'); if (old) old.remove();
    var w = el('div', 'delAsk'); w.id = 'delAsk';
    var b = el('div', 'delBox');
    b.appendChild(el('div', 'delQ', 'متأكد؟'));
    b.appendChild(el('div', 'delN', 'هتتمسح "' + g.name + '" من الموبايل ومعاها الحفظ والغلاف.'));
    var go = el('button', 'delGo', 'احذف'), no = el('button', 'delNo', 'إلغاء');
    go.onclick = function () {
      w.remove();
      var r = call(function () { return A.deleteGame(g.path); });
      if (r && r.ok) { state.files = state.files.filter(function (x) { return x.path !== g.path; }); say('اتمسحت: ' + g.name); render(); }
      else say('معرفتش أمسح اللعبة. جرّب تمسحها من فولدر الألعاب.');
    };
    no.onclick = function () { w.remove(); };
    var acts = el('div', 'delActs'); acts.appendChild(go); acts.appendChild(no);
    b.appendChild(acts); w.appendChild(b); w.onclick = function (e) { if (e.target === w) w.remove(); };
    document.body.appendChild(w);
  }

  // ---- covers and the "continue playing" row (m20) ----
  var coverNodes = {}, nameNodes = {};
  function titleOf(path) { var t = ''; try { t = A.getTitle(path) || ''; } catch (e) { } return t; }
  function coverOf(path) { var c = ''; try { c = A.getCover(path) || ''; } catch (e) { } return c; }
  function applyCover(tile, path) {
    var c = coverOf(path); if (!c) return;
    tile.textContent = ''; tile.style.background = 'none'; tile.className = 'tile hasCover';
    var im = document.createElement('img'); im.src = c; im.alt = ''; im.loading = 'lazy'; im.decoding = 'async'; tile.appendChild(im);
  }
  var coverAsked = '';
  // تحديث المكتبة: فحص جديد للفولدرات + طلب الأغلفة من الأول (بيتنادى بعد أي إضافة لعبة وبالزرار وعند الرجوع للتطبيق)
  function refreshLibrary(manual) {
    coverAsked = ''; state.keepFilter = true;
    var rb = $('refreshBtn'); if (rb) rb.className = 'icon spin';
    var before = 0; try { before = L.classify(state.files, state.rootPath).games.length; } catch (e) { }
    state.refreshing = { manual: !!manual, before: before };
    var r = call(function () { return A.startRefresh(); });
    if (manual) { try { A.clearCoverMisses(); } catch (e) { } say('بدوّر على ألعاب جديدة...', 20000); }
    if (r && !r.ok && r.error !== 'no_cache') { state.keepFilter = false; state.refreshing = null; if (rb) rb.className = 'icon'; if (manual) say('مقدرتش أحدّث المكتبة. اتأكد من إذن الملفات.', 7000); }
    setTimeout(function () { if (rb) rb.className = 'icon'; }, 6000);
  }
  function askCovers(games) {
    var key = games.map(function (g) { return g.path; }).join('|');
    if (key === coverAsked) return; coverAsked = key;
    try { A.fetchCovers(JSON.stringify(games.map(function (g) { return { path: g.path, system: g.system }; }))); } catch (e) { }
  }
  function renderContinue(games) {
    var box = $('cont'); box.textContent = ''; box.hidden = true;
    askCovers(games);
    if (state.filter !== 'all' || state.query) return;
    var rec = []; try { rec = JSON.parse(A.getRecent() || '[]'); } catch (e) { }
    var g = null;
    for (var i = 0; i < rec.length && !g; i++) for (var k = 0; k < games.length; k++) if (games[k].path === rec[i].path) { g = games[k]; break; }
    if (!g) return;
    var s = L.systemById(g.system), has = false; try { has = A.hasState(g.path); } catch (e) { }
    var b = el('button', 'contCard');
    var tile = el('div', 'tile big', s.tile); tile.style.background = s.color; applyCover(tile, g.path); coverNodes['cont:' + g.path] = tile;
    var tx = el('div', 'gtext'); tx.appendChild(el('div', 'contK', 'كمّل لعب')); tx.appendChild(el('div', 'gname', g.name));
    tx.appendChild(el('div', 'gsub ok', has ? 'هتكمّل من نفس اللحظة اللي وقفت عندها' : s.ar));
    b.appendChild(tile); b.appendChild(tx); b.appendChild(el('div', 'play', '\u25B6'));
    b.onclick = function () { preLaunch(g); };
    box.appendChild(b); box.hidden = false;
  }
  function refreshCovers() { Object.keys(nameNodes).forEach(function (k) { var t = titleOf(k); if (t) nameNodes[k][0].textContent = t; }); Object.keys(coverNodes).forEach(function (k) { applyCover(coverNodes[k], k.replace(/^cont:/, '')); }); }

  // Errors where the "game did not start" help sheet would only confuse: our own wiring, not RetroArch.
  var NO_HELP = { unknown_package: 1, bad_component: 1 };

  // ---- before launch: say which core RetroArch needs, and let the user pick the system when the extension is shared ----
  function extOfPath(p) { var i = p.lastIndexOf('.'); return i < 0 ? '' : p.slice(i + 1).toLowerCase(); }
  function coreName(sys) { return sys.core.replace(/_libretro\.(dll|so)$/i, ''); }
  function preLaunch(game) {
    var ext = extOfPath(game.path);
    var cands = S.SYSTEMS.filter(function (s) { return s.exts.indexOf(ext) >= 0 && L.statusFor(s.id, state.tier) !== 'unsupported'; });
    // The folder (or a unique extension) already decided the system when the game was listed. Never ask the user to choose it again.
    var ambiguous = false;
    var chosen = game.system;
    if (!ambiguous && (BUILTIN[chosen] || store('coreOk:' + chosen))) { play(game); return; }
    function draw() {
      var sys = L.systemById(chosen);
      $('preRA').hidden = !!BUILTIN[chosen];
      $('preCore').textContent = BUILTIN[chosen] ? 'اللعبة دي هتشتغل جوه ألعاب زمان (' + sys.ar + ').' : 'اللعبة دي هتفتح بالـ Core: ' + coreName(sys) + ' (' + sys.ar + '). لازم يكون منزّل جوه RetroArch، ولو مش منزّل هتشوف شاشة سودا.';
      $('preWarn').hidden = !ambiguous;
      $('preWarn').textContent = ambiguous ? 'الامتداد .' + ext + ' بيتشارك بين أكتر من نوع. اختار النوع الصح للعبتك:' : '';
      var box = $('preSys'); box.textContent = '';
      if (ambiguous) cands.forEach(function (s) {
        var b = el('button', 'row', (s.id === chosen ? '\u2713 ' : '') + s.ar + ' (' + coreName(s) + ')');
        b.onclick = function () { chosen = s.id; store('sys:' + game.path, s.id); draw(); };
        box.appendChild(b);
      });
    }
    draw();
    $('preGo').onclick = function () {
      $('pre').hidden = true; store('coreOk:' + chosen, '1');
      play({ name: game.name, system: chosen, path: game.path });
    };
    $('preRA').onclick = function () { var ok = call(function () { return A.openApp(state.pkgs[0]); }); if (!ok) say('مقدرتش أفتح RetroArch. افتحه بإيدك.'); };
    $('preClose').onclick = function () { $('pre').hidden = true; };
    $('pre').hidden = false;
  }

  var PLAY_ERR = { no_folder: 'اختار فولدر الألعاب الأول.', unmappable_path: 'مسار اللعبة مش مدعوم. حطها جوه فولدر الألعاب المختار.', no_builtin_core: 'المحاكي بتاع النوع ده مش موجود في النسخة دي.' };
  function play(game) {
    say('');
    if (BUILTIN[game.system]) {
      var pr = call(function () { return A.playBuiltin(game.path, game.system, game.name); });
      log('player ' + JSON.stringify(pr));
      if (!pr || !pr.ok) say(PLAY_ERR[pr && pr.error] || 'اللعبة ماشتغلتش. اختار فولدر الألعاب تاني وجرّب.');
      else if (window.ZG_memories) window.ZG_memories.recordPlay(game);
      return;
    }
    var plan = L.planLaunch({ tier: state.tier, game: game, pkg: state.pkgs[0] });
    if (!plan.ok) { say(L.messageFor(plan.error)); return; }
    state.lastPlan = plan.am;
    log('launch ' + plan.am);
    var r = call(function () { return A.launch(JSON.stringify(plan.intent)); });
    log('launch result ' + JSON.stringify(r));
    if (!r || !r.ok) {
      if (!(r && NO_HELP[r.error])) $('help').hidden = false;
      say(L.messageFor(r && r.error));
    } else { $('help').hidden = true; if (window.ZG_memories) window.ZG_memories.recordPlay(game); }
  }

  // Back button: close the top panel first. true = handled, false = let Android leave the app.
  window.ZG_preLaunch = preLaunch; // m20 extras: story card plays through the same launch flow
  window.zgBack = function () {
    if (window.ZG_memoriesUI && window.ZG_memoriesUI.isOpen()) { window.ZG_memoriesUI.close(); return true; }
    if (window.ZG_libUI && window.ZG_libUI.isOpen()) { window.ZG_libUI.close(); return true; }
    if (window.ZG_tutorial && window.ZG_tutorial.isOpen()) { window.ZG_tutorial.close(); return true; }
    if (!$('pre').hidden) { $('pre').hidden = true; return true; }
    if (!$('help').hidden) { $('help').hidden = true; return true; }
    if (!$('sheet').hidden) { if (window.ZG_settingsBack && window.ZG_settingsBack()) return true; $('sheet').hidden = true; return true; }
    if ((state.filter !== 'all' || state.listAll) && !state.query) { state.filter = 'all'; state.listAll = false; render(); return true; }
    if (state.showInstall && state.pkgs.length) { state.showInstall = false; render(); return true; }
    return false;
  };

  var manualUpd = false;
  var firstChk = true;
  function curVer() { try { return A.getVersion() || ''; } catch (e) { return ''; } }
  function whatsNew(s) {
    var parts = String(s || '').replace(/\s+/g, ' ').split(/[\n.،؛:!؟]|\s-\s/).map(function (x) { return x.trim(); }).filter(Boolean), out = '';
    for (var i = 0; i < parts.length && i < 2; i++) { var nx = out ? out + '، ' + parts[i] : parts[i]; if (nx.length > 80) break; out = nx; }
    if (!out && parts.length) { var w = parts[0].split(' '); while (w.length > 1 && w.join(' ').length > 80) w.pop(); out = w.join(' '); }
    return out;
  }
  function onUpdate(r) {
    if (r && r.newer) { var nt = whatsNew(r.notes); $('updText').textContent = 'نسختك الحالية: \u2066' + curVer() + '\u2069\nالجديدة: \u2066' + (r.name || '') + '\u2069' + (nt ? '\n' + nt : ''); $('updProg').hidden = true; $('updInfo').textContent = ''; addNote('في تحديث جديد: الإصدار ' + (r.name || ''), 'info'); $('updBar').hidden = false; }
    // no "latest version" banner (removed m46)
    else if (manualUpd) say(r && r.checked ? 'إنت على آخر إصدار.' : 'مقدرتش أفحص التحديثات. جرّب بعدين.');
    manualUpd = false; firstChk = false;
  }
  window.onZamanEvent = function (name, data) {
    if (name === 'covers') { refreshCovers(); return; }
    if ((name === 'dl' || name === 'catalog') && window.ZG_libUI) { window.ZG_libUI.onEvent(name, data); return; }
    if (name === 'gsync') { onGoogle(data); return; }
    if (name === 'upd') onUpd(data);
    else if (name === 'update') onUpdate(data);
    else if (name === 'folder') onFolder(data);
    else if (name === 'voice' && window.ZG_searchUI) window.ZG_searchUI.onVoice(data);
    else if (name === 'scanning') { state.scanning = true; render(); }
  };
  // ---- حساب Google (اختياري): مزامنة روابط الألعاب واللحظات المحفوظة ----
  var GERR = { cancelled: 'تسجيل الدخول ماكملش: الشاشة اتقفلت قبل ما جوجل يوافق. جرّب تاني، ولو ظهرتلك رسالة من جوجل ابعتلنا صورتها.', bad_redirect: 'تسجيل الدخول ماكملش. جرّب تاني.', network: 'النت واقف أو جوجل مردش. جرّب تاني.', relogin: 'جلسة جوجل خلصت، فالمزامنة وقفت. سجّل دخول تاني وهترجع.', no_token: 'جوجل ماداناش تصريح الحفظ. جرّب تاني.', gms_missing: 'خدمات Google Play مش موجودة على الموبايل ده.', gms_ui: 'معرفتش أفتح شاشة جوجل. جرّب تاني.', gms_10: 'جوجل ماقدرش يكمّل من جوا التطبيق. جرّب تاني، وهتفتحلك صفحة تسجيل الدخول بتاعة جوجل في المتصفح.', gms_12500: 'جوجل رفض الطلب. جرّب حساب تاني.', gms_12501: 'قفلت شاشة جوجل قبل ما تكمل. جرّب تاني.', gms_7: 'النت واقف. جرّب تاني.', gms_8: 'جوجل ماقدرش يكمّل من جوا التطبيق. جرّب تاني، وهتفتحلك صفحة تسجيل الدخول بتاعة جوجل في المتصفح.' };
  function fmtLast(t) { try { return new Date(t).toLocaleString('ar-EG-u-nu-latn'); } catch (e) { return ''; } }
  function gShow(st) {
    var on = !!(st && st.signedIn);
    $('gIn').hidden = on; $('gSync').hidden = !on; $('gOut').hidden = !on; $('gCard').hidden = !on;
    if (on) {
      $('gName').textContent = st.name || 'حساب جوجل'; $('gMail').textContent = st.email || '';
      var av = $('gAv'); if (st.pic) { av.src = st.pic; av.hidden = false; } else { av.hidden = true; av.removeAttribute('src'); }
    }
    if (!$('gStatus')._busy) $('gStatus').textContent = on ? (st.last ? 'تمت المزامنة. آخر مزامنة: ' + fmtLast(st.last) : 'سجّلت دخول. لسه ماتزامنش.') : 'مش مسجّل. سجّل دخول عشان روابط ألعابك واللحظات المحفوظة تتحفظ على حسابك وترجع لو غيّرت الموبايل.';
  }
  function gRefresh() { var st = null; try { st = JSON.parse(A.googleStatus()); } catch (e) { } gShow(st); }
  function onGoogle(d) {
    d = d || {}; var t = $('gStatus'); t._busy = false;
    if (d.state === 'syncing') { t._busy = true; t.textContent = 'بنزامن...'; }
    else if (d.state === 'error') { var gm = (GERR[d.msg] || 'المزامنة فشلت.') + ' (كود: ' + (d.msg || '?') + ')'; t.textContent = gm; say(gm, 12000); gRefresh(); t.textContent = gm; return; }
    else if (d.state === 'done') { var p = String(d.msg || '0,0').split(','); gRefresh(); t.textContent += ' (اترفع ' + p[0] + ' واتحمّل ' + p[1] + ')'; if (+p[1] > 0) { try { A.startRefresh(); } catch (e) { } } return; }
    else if (d.state === 'signed_in') say('تم تسجيل الدخول بـ ' + (d.email || 'حسابك') + '.');
    gRefresh();
  }
  $('gIn').onclick = function () { var ok = false; try { ok = A.googleSignIn(); } catch (e) { } if (!ok) say('معرفتش أفتح تسجيل الدخول.'); };
  $('gSync').onclick = function () { try { A.googleSync(); } catch (e) { } };
  $('gOut').onclick = function () { try { A.googleSignOut(); } catch (e) { } gRefresh(); };
  gRefresh(); try { A.googleSync(); } catch (e) { }

  var URLS = { site: 'https://www.retroarch.com/?page=platforms', fdroid: 'https://f-droid.org/packages/com.retroarch/', docs: 'https://docs.libretro.com/guides/install-android/' };
  $('optSite').onclick = function () { A.openUrl(URLS.site); };
  $('optFdroid').onclick = function () { A.openUrl(URLS.fdroid); };
  $('optPlay').onclick = function () { A.openStore('com.retroarch.aarch64'); };
  $('optDocs').onclick = function () { A.openUrl(URLS.docs); };
  $('optRecheck').onclick = checkRetroArch;
  function drawShape() { var v = A.getShape(); ['full', 'orig', '43'].forEach(function (k) { $('shape_' + k).className = (v === k ? 'on' : ''); }); }
  ['full', 'orig', '43'].forEach(function (k) { $('shape_' + k).onclick = function () { A.setShape(k); drawShape(); }; });
  drawShape();
  function drawMore() {
    var f = 'auto', o = 'auto', b = false, r = true;
    try { f = A.getFilter(); o = A.getOrient(); b = A.getBattDefault(); r = A.getAutoResume(); } catch (e) { }
    ['auto', 'off', 'sharp'].forEach(function (k) { $('flt_' + k).className = (f === k ? 'on' : ''); });
    ['auto', 'land', 'port'].forEach(function (k) { $('or_' + k).className = (o === k ? 'on' : ''); });
    $('battSw').className = 'sw' + (b ? ' on' : ''); $('resumeSw').className = 'sw' + (r ? ' on' : '');
  }
  ['auto', 'off', 'sharp'].forEach(function (k) { $('flt_' + k).onclick = function () { try { A.setFilter(k); } catch (e) { } drawMore(); }; });
  ['auto', 'land', 'port'].forEach(function (k) { $('or_' + k).onclick = function () { try { A.setOrient(k); } catch (e) { } drawMore(); }; });
  $('battSw').onclick = function () { try { A.setBattDefault(!A.getBattDefault()); } catch (e) { } drawMore(); };
  $('resumeSw').onclick = function () { try { A.setAutoResume(!A.getAutoResume()); } catch (e) { } drawMore(); };
  drawMore();
  function drawFps() { var v = 'off'; try { v = A.getFps(); } catch (e) { } $('fpsSw').className = 'sw' + (v !== 'off' ? ' on' : ''); $('fpsPos').hidden = (v === 'off'); ['tr', 'tl', 'br', 'bl'].forEach(function (k) { $('fps_' + k).className = (v === k ? 'on' : ''); }); }
  $('fpsSw').onclick = function () { var v = 'off'; try { v = A.getFps(); } catch (e) { } try { A.setFps(v === 'off' ? 'tr' : 'off'); } catch (e) { } drawFps(); };
  ['tr', 'tl', 'br', 'bl'].forEach(function (k) { $('fps_' + k).onclick = function () { try { A.setFps(k); } catch (e) { } drawFps(); }; });
  drawFps();
  function drawQ() { var v = 'balanced'; try { v = A.getQuality(); } catch (e) { } ['low', 'balanced', 'high'].forEach(function (k) { $('q_' + k).className = (v === k ? 'on' : ''); }); }
  ['low', 'balanced', 'high'].forEach(function (k) { $('q_' + k).onclick = function () { try { A.setQuality(k); } catch (e) { } drawQ(); }; });
  drawQ();
  function drawSkin() { var v = 'modern'; try { v = A.getSkin(); } catch (e) { } ['modern', 'classic', 'minimal'].forEach(function (k) { $('skin_' + k).className = (v === k ? 'on' : ''); }); var h = true; try { h = A.getHaptics(); } catch (e) { } $('haptics').className = 'sw' + (h ? ' on' : ''); }
  ['modern', 'classic', 'minimal'].forEach(function (k) { $('skin_' + k).onclick = function () { try { A.setSkin(k); } catch (e) { } drawSkin(); }; });
  $('haptics').onclick = function () { try { A.setHaptics(!A.getHaptics()); } catch (e) { } drawSkin(); };
  drawSkin();
  $('shareLog').onclick = function () { var ok = false; try { ok = A.shareText('Zaman Games problem details\n' + A.getLog()); } catch (e) { } if (!ok) say('مقدرتش أفتح المشاركة. جرّب انسخ السجل.'); };
  $('copyLog').onclick = function () { var ok = false; try { ok = A.copyText(A.getLog()); } catch (e) { } say(ok ? 'اتنسخ سجل الأخطاء. ابعته لنا.' : 'مقدرتش أنسخ السجل.'); };
  // تحديث التطبيق جوه التطبيق (m39): تحميل بشريط + sha256 + فتح مثبّت أندرويد، من غير متصفح
  var updReady = false, updBusy = false;
  function fmtMB(b) { return (b / 1048576).toFixed(1) + ' MB'; }
  var UPD_ERR = { network: 'النت قطع. جرّب تاني.', http: 'ملف التحديث مش متاح دلوقتي.', sha: 'الملف اتحمّل بس مش مطابق (sha256). مسحناه، جرّب تاني.', bad_signature: 'الملف ده متوقّع بمفتاح مختلف عن التطبيق. مش هنثبّته.', bad_package: 'الملف ده مش نسخة أحدث من ألعاب زمان.', no_url: 'مفيش رابط تحديث.', no_sha: 'التحديث ده من غير بصمة أمان (sha256)، فمش هنثبّته.', install: 'معرفتش أفتح المثبّت.', missing: 'ملف التحديث مش موجود، جرّب تاني.' };
  function onUpd(d) {
    if (!d) return;
    var bar = $('updBar'), prog = $('updProg'), info = $('updInfo'), go = $('updGo'), fill = $('updFill');
    bar.hidden = false;
    if (d.state === 'start') { updBusy = true; updReady = false; prog.hidden = false; fill.style.width = '0'; info.textContent = 'بنبدأ التحميل...'; go.disabled = true; go.textContent = 'بيحمّل...'; }
    else if (d.state === 'progress') { prog.hidden = false; var p = d.total > 0 ? Math.min(100, Math.round(d.done * 100 / d.total)) : 0; fill.style.width = (d.total > 0 ? p : 50) + '%'; info.textContent = (d.total > 0 ? p + '% - ' + fmtMB(d.done) + ' من ' + fmtMB(d.total) : fmtMB(d.done)); }
    else if (d.state === 'verifying') { fill.style.width = '100%'; info.textContent = 'بنتأكد من الملف (sha256)...'; }
    else if (d.state === 'ready') { addNote('اتحمّل التحديث واتأكدنا منه. جاهز للتثبيت.', 'ok'); updReady = true; info.textContent = 'اتحمّل واتأكدنا منه.'; }
    else if (d.state === 'installing') { updBusy = false; go.disabled = false; go.textContent = 'ثبّت دلوقتي'; info.textContent = 'ادوس "تثبيت" في شاشة أندرويد.'; }
    else if (d.state === 'need_perm') { updBusy = false; go.disabled = false; go.textContent = 'ثبّت دلوقتي'; info.textContent = 'أندرويد محتاج إذنك مرة واحدة: فعّل "السماح من هذا المصدر" في الشاشة اللي فتحت، وارجع هنا وادوس "ثبّت دلوقتي".'; }
    else if (d.state === 'error') { addNote('التحديث فشل: ' + (UPD_ERR[d.code] || 'ماكملش') , 'err'); updBusy = false; go.disabled = false; go.textContent = updReady ? 'ثبّت دلوقتي' : 'جرّب تاني'; prog.hidden = true; info.textContent = UPD_ERR[d.code] || 'التحديث ماكملش.'; }
  }
  $('updGo').onclick = function () { if (updBusy) return; if (updReady) A.installUpdate(); else A.startUpdate(); };
  function notifOff() { try { return A.notifState() === 'off'; } catch (e) { return false; } }
  function askNotifDialog(force) {
    if (!notifOff()) return;
    try { if (!force && localStorage.getItem('zg_notifAsked')) return; localStorage.setItem('zg_notifAsked', '1'); } catch (e) { }
    var old = document.getElementById('notifAsk'); if (old) old.remove();
    var w = el('div', 'delAsk'); w.id = 'notifAsk'; var b = el('div', 'delBox');
    b.appendChild(el('div', 'delQ', 'عايز أبلغك بالتحديثات؟'));
    b.appendChild(el('div', 'delN', 'اسمح بالإشعارات وهنبعتلك إشعار على الموبايل أول ما ينزل إصدار جديد، حتى لو التطبيق مقفول.'));
    var acts = el('div', 'delActs'); var ok = el('button', 'hidAll', 'اسمح'); ok.onclick = function () { w.remove(); try { A.askNotif(); } catch (e) { } };
    var no = el('button', 'hidClose', 'بعدين'); no.onclick = function () { w.remove(); };
    acts.appendChild(ok); acts.appendChild(no); b.appendChild(acts); w.appendChild(b); w.onclick = function (e) { if (e.target === w) w.remove(); }; document.body.appendChild(w);
  }
  setTimeout(function () { askNotifDialog(false); }, 6000);
  if ($('ctlBtn')) $('ctlBtn').onclick = function () { $('sheet').hidden = true; var ok = false; try { ok = A.openControls(); } catch (e) { } if (!ok) say('مقدرتش أفتح شاشة التحكم.'); };
  if ($('notifBtn')) $('notifBtn').onclick = function () { $('sheet').hidden = true; if (notifOff()) askNotifDialog(true); else say('إشعارات التحديث شغّالة.', 2500, 'ok'); };
  $('restoreHidden').onclick = function () { $('sheet').hidden = true; openHidden(); };
  $('aboutBtn').onclick = function () { $('sheet').hidden = true; $('about').hidden = false; try { $('verLine').textContent = 'الإصدار ' + A.getVersion(); } catch (e) { } };
  $('aboutClose').onclick = function () { $('about').hidden = true; };
  if (isPlayBuild() && $('checkUpd')) $('checkUpd').hidden = true;
  $('checkUpd').onclick = function () { manualUpd = true; $('sheet').hidden = true; try { A.checkUpdate(true); } catch (e) { } };
  var navBusy = 0;
  function navMark(k) { ['home', 'lib', 'dl', 'set'].forEach(function (x) { var nb = $('nav_' + x); if (nb) nb.className = 'navBtn' + (x === k ? ' on' : ''); }); }
  function navTo(k, fn) { navMark(k); fn(); }
  function closeOverlays() { ['sheet', 'about', 'pre', 'help', 'story', 'tm', 'notes'].forEach(function (i) { if ($(i)) $(i).hidden = true; }); try { if (window.ZG_libUI && window.ZG_libUI.isOpen()) window.ZG_libUI.close(); } catch (e) { } }
  if ($('bellBtn')) $('bellBtn').onclick = openNotes;
  if ($('notesClose')) $('notesClose').onclick = function () { $('notes').hidden = true; };
  if ($('notesClear')) $('notesClear').onclick = function () { NOTES = []; try { localStorage.removeItem('zg_notes'); } catch (e) { } openNotes(); };
  $('nav_home').onclick = function () { navTo('home', function () { closeOverlays(); state.filter = 'all'; state.listAll = false; state.query = ''; var si = document.getElementById('zgSearchInput'); if (si) si.value = ''; render(); try { window.scrollTo(0, 0); } catch (e) { } }); };
  $('nav_lib').onclick = function () { navTo('lib', function () { closeOverlays(); state.filter = 'all'; state.query = ''; state.listAll = true; render(); try { window.scrollTo(0, 0); } catch (e) { } }); };
  $('nav_dl').onclick = function () { navTo('dl', function () { closeOverlays(); if (window.ZG_libUI) window.ZG_libUI.open(); else say('التحميل مش متاح دلوقتي.'); }); };
  $('nav_set').onclick = function () { navTo('set', function () { closeOverlays(); $('sheet').hidden = false; }); };
  $('updLater').onclick = function () { if (!updBusy) $('updBar').hidden = true; };
  try { A.checkUpdate(true); } catch (e) { }
  if ($('verSet')) $('verSet').textContent = 'نسختك الحالية: ' + curVer();
  window.zgResume = function () { if (!updBusy) { try { A.checkUpdate(false); } catch (e) { } } };
  ['nav_set', 'nav_dl', 'nav_home'].forEach(function (id) { var b = $(id); if (b && b.addEventListener) b.addEventListener('click', function () { if (!updBusy) { try { A.checkUpdate(false); } catch (e) { } } }); });
  if (typeof setInterval === 'function') setInterval(function () { if (!document.hidden && !updBusy) { try { A.checkUpdate(false); } catch (e) { } } }, 2 * 60 * 1000);
  document.addEventListener('visibilitychange', function () { if (!document.hidden && !updBusy) { try { A.checkUpdate(false); } catch (e) { } } });
  if (window.addEventListener) window.addEventListener('online', function () { if (!updBusy) { try { A.checkUpdate(false); } catch (e) { } } });
  $('refreshBtn').onclick = function () { refreshLibrary(true); };
  var fb = $('foldersBtn'); if (fb) fb.onclick = function () { $('sheet').hidden = true; showFolders(); };
  $('gear').onclick = function () { $('sheet').hidden = false; };
  $('sheetClose').onclick = function () { $('sheet').hidden = true; };
  $('helpClose').onclick = function () { $('help').hidden = true; };
  $('helpCopy').onclick = function () { A.copyText('Zaman Games problem details\n' + (function () { try { return A.getLog(); } catch (e) { return ''; } })() + '\n' + state.lastPlan + '\n' + LOG.join('\n')); say('اتنسخت. ابعتها لنا.'); };
  $('coreOk').onclick = function () { store('coreStepSeen', '1'); $('coreStep').hidden = true; };
  if ($('pick')) $('pick').onclick = function () { A.pickFolder(); };
  $('raInstallOpts').onclick = function () { state.showInstall = true; $('sheet').hidden = true; render(); };
  $('raRecheck').onclick = function () { checkRetroArch(); $('sheet').hidden = true; };
  // Coming back from RetroArch: only redraw if the install state changed, so scroll and filter stay.
  window.zgAutoCheck = function () { var ok = false; try { ok = A.autoStart(); } catch (e) { } log('autoStart ' + ok); if (!ok) render(); };
  document.addEventListener('visibilitychange', function () {
    if (document.hidden) return;
    if (state.folderChosen) setTimeout(function () { refreshLibrary(false); }, 600);
    if (!state.auto && !state.folderChosen) { try { if (A.hasAutoAccess()) window.zgAutoCheck(); } catch (e) { } }
    if (JSON.stringify(readPackages()) !== JSON.stringify(state.pkgs)) checkRetroArch();
  });

  // hooks للميزات المنفصلة تحت features/ (بحث، ذكريات، شرح أزرار). كل ميزة بتشتغل لوحدها وبتتخطى بهدوء لو ناقصة.
  window.ZG_app = { refresh: refreshLibrary, onFolder: onFolder, state: state, render: render, say: say, store: store, log: log, A: A, L: L, S: S };
  if (window.ZG_searchUI) window.ZG_searchUI.init(window.ZG_app);
  if (window.ZG_memoriesUI) window.ZG_memoriesUI.init(window.ZG_app);
  if (window.ZG_tutorial) window.ZG_tutorial.init(window.ZG_app);
  if (window.ZG_libUI) window.ZG_libUI.init(window.ZG_app);
  checkDevice();
  try { A.setExtensions(L.knownExtensions().join(',')); } catch (e) { log('setExtensions failed'); }
  state.pkgs = readPackages();
  checkRetroArch();
  var first = call(function () { return A.startRefresh(); });
  if (first && first.ok) onFolder(first);
  else if (first && first.error === 'folder_denied') say(L.messageFor('folder_denied'));
})();

(function () { var s = document.getElementById('splash'); if (s && typeof setTimeout === 'function') { setTimeout(function () { s.className = 'gone'; setTimeout(function () { s.hidden = true; s.style.display = 'none'; }, 450); }, 1400); } })();
