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
  function call(fn) { try { return JSON.parse(fn()); } catch (e) { log('call failed: ' + (e && e.message ? e.message : e)); return null; } }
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
  function movedMsg(u, id) {
    var s = L.systemById(id), r = call(function () { return A.moveGame(u.path, id); });
    if (r && r.ok) say('اتنقل "' + u.name + '" لـ ' + (s ? s.ar : id) + '. بنحدّث المكتبة...', 6000); else say(r && r.error === 'no_access' ? 'النقل محتاج إذن "كل الملفات".' : 'معرفتش أنقل الملف.');
  }
  function askUnknown(u) {
    // 1) الجهاز بيتحدد من جوه الملف نفسه: من غير أسئلة
    var info = {}; try { info = JSON.parse(A.sniffGame(u.path)) || {}; } catch (e) { }
    if (info.sniff && L.systemById(info.sniff)) { movedMsg(u, info.sniff); return; }
    // 2) مش قادرين نحدد: أقرب 3 احتمالات بس، والباقي مطوي
    var w = el('div', 'delAsk'); w.id = 'delAsk'; var b = el('div', 'delBox');
    b.appendChild(el('div', 'delQ', 'مقدرناش نعرف جهاز الملف'));
    b.appendChild(el('div', 'delN', '"' + u.name + '" ده لأنهي جهاز؟'));
    var list = el('div', 'mvList');
    function add(id, strong, into) {
      var s = L.systemById(id); if (!s) return;
      var bt = el('button', strong ? 'mvLikely' : null, s.ar);
      bt.onclick = function () { w.remove(); movedMsg(u, id); };
      (into || list).appendChild(bt);
    }
    var lk = L.candidates(info.kind, info.lsize).slice(0, 3);
    lk.forEach(function (id) { add(id, true); });
    var more = el('button', 'mvMore', lk.length ? 'جهاز تاني' : 'اختار الجهاز');
    more.onclick = function () { more.remove(); S.SYSTEMS.map(function (s) { return s.id; }).filter(function (x) { return lk.indexOf(x) < 0; }).forEach(function (id) { add(id, false); }); };
    list.appendChild(more);
    b.appendChild(list);
    var no = el('button', 'delNo', 'سيبه'); no.onclick = function () { w.remove(); var s = skippedUnknown(); s.push(u.path); try { localStorage.setItem('zg_skip2', JSON.stringify(s.slice(-50))); } catch (e) { } };
    var acts = el('div', 'delActs'); acts.appendChild(no); b.appendChild(acts); w.appendChild(b); document.body.appendChild(w);
  }

  // شاشة فولدرات الأجهزة (m39): المسار وفولدر كل جهاز + زر "جهّز المجلدات"
  var DEV_FOLDERS = [['psx', 'PS1'], ['ps2', 'PS2'], ['ps3', 'PS3'], ['psp', 'PSP'], ['nes', 'NES'], ['snes', 'SNES'], ['gba', 'GBA'], ['gb', 'GB'], ['gbc', 'GBC'], ['n64', 'N64'], ['nds', 'NDS'], ['genesis', 'Genesis'], ['mastersystem', 'MasterSystem'], ['atari', 'Atari'], ['dc', 'Dreamcast']];
  function showFolders() {
    var old = document.getElementById('fldAsk'); if (old) old.remove();
    var w = el('div', 'delAsk'); w.id = 'fldAsk'; var b = el('div', 'delBox fldBox');
    b.appendChild(el('div', 'delQ', 'فولدرات الأجهزة'));
    var root = '/storage/emulated/0/ZamanGames'; try { var j = JSON.parse(A.ensureFolders()); if (j && j.root) root = j.root; } catch (e) { }
    b.appendChild(el('div', 'delN', 'كل الألعاب في فولدر ZamanGames جوه ذاكرة الجهاز (من تطبيق الملفات):')); var pth = el('div', 'fldPath', root); pth.dir = 'ltr'; b.appendChild(pth);
    var list = el('div', 'fldList');
    DEV_FOLDERS.forEach(function (d) { var s = L.systemById(d[0]); var r = el('div', 'fldRow'); r.appendChild(el('span', 'fldAr', (s ? (s.full || s.ar) : d[0]))); r.appendChild(el('span', 'fldDir', d[1])); list.appendChild(r); });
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

  function scanText() { return state.scanDirs ? 'فحصنا ' + state.scanDirs + ' فولدر ولقينا ' + (state.scanGames || 0) + ' لعبة لحد دلوقتي. أول مرة بس بتاخد وقت.' : 'بنبدأ نفحص الفولدرات. ثواني.'; }
  function hero(title, sub, btn, onBtn, alt, onAlt) {
    if ($('heroBar')) $('heroBar').hidden = true;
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
    if (state.scanning && !state.files.length) { hero('بدور على الألعاب...', scanText(), '', null); $('heroBar').hidden = false; return; }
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
    coverNodes = {}; nameNodes = {}; var recentMap = recentByPath();
    res.games.filter(function (g) { return !home && (state.filter === 'all' || g.system === state.filter); }).sort(function (x, y) { var fx = favList().indexOf(x.path) >= 0 ? 0 : 1, fy = favList().indexOf(y.path) >= 0 ? 0 : 1; if (fx !== fy) return fx - fy; return String(titleOf(x.path) || x.name).localeCompare(String(titleOf(y.path) || y.name)); }).forEach(function (g) {
      var isFav = favList().indexOf(g.path) >= 0, s = L.systemById(g.system), st = L.statusFor(g.system, state.tier);
      var nm = titleOf(g.path) || g.name;
      var card = el('button', 'game'); card.disabled = st === 'unsupported';
      var art = el('div', 'gart'); art.style.background = coverGrad(nm);
      art.appendChild(el('span', 'mono', monoOf(nm)));
      art.appendChild(el('span', 'pbadge', s.tile));
      coverNodes[g.path] = art; applyCover(art, g.path);
      var info = el('div', 'gbody'), tx = el('div', 'gtxt');
      var gn = el('div', 'gname', nm); nameNodes[g.path] = [gn, g.name]; gn.title = nm; if (gn.setAttribute) gn.setAttribute('aria-label', nm);
      var meta = el('div', 'gmeta ' + st), bits = [];
      var lastTs = recentMap[g.path];
      if (lastTs) bits.push(el('span', 'glast', '\u0622\u062E\u0631 \u0644\u0639\u0628: ' + whenAr(lastTs)));
      bits.push(el('span', null, s.ar));
      if (g.year) bits.push(el('span', null, String(g.year)));
      var szTxt = fmtSize(g.size); if (szTxt) bits.push(el('span', null, szTxt));
      var dc = discOf(String(g.path || '').split('/').pop()); if (dc) bits.push(el('span', 'disc', '\u0642\u0631\u0635 ' + dc));
      for (var bi = 0; bi < bits.length; bi++) { if (bi) meta.appendChild(el('span', 'gsep', '\u00B7')); meta.appendChild(bits[bi]); }
      tx.appendChild(gn); tx.appendChild(meta); info.appendChild(tx);
      info.appendChild(el('div', 'play', '\u25B6'));
      card.appendChild(art); card.appendChild(info);
      card.onclick = function () { if (!card.disabled) preLaunch(g); };
      var row = el('div', 'gameRow'); row.appendChild(card);
      var more = el('button', 'delBtn moreBtn', '\u22EE'); more.type = 'button'; if (more.setAttribute) more.setAttribute('aria-label', 'خيارات ' + (titleOf(g.path) || g.name));
      more.onclick = function (ev) { ev.stopPropagation(); gameMenu(g); };
      var fav = el('button', 'delBtn favBtn' + (isFav ? ' on' : ''), isFav ? '\u2605' : '\u2606'); fav.type = 'button'; if (fav.setAttribute) { fav.setAttribute('aria-label', isFav ? 'شيل من المفضلة' : 'ضيف للمفضلة'); fav.setAttribute('aria-pressed', isFav ? 'true' : 'false'); }
      fav.onclick = function (ev) { ev.stopPropagation(); toggleFav(g.path); render(); };
      var acts = el('div', 'cardActs'); acts.appendChild(more); acts.appendChild(fav);
      info.appendChild(acts);
      games.appendChild(row);
    });
    nextFrame(fitNames);
    if (window.ZG_extrasUI) window.ZG_extrasUI.onGames(res.games, state.filter); // m20 extras hook
    nextFrame(placeCardActs);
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
  function gameMenu(g) {
    var old = document.getElementById('gmenu'); if (old) old.remove();
    var w = el('div', 'delAsk'); w.id = 'gmenu'; var b = el('div', 'delBox');
    b.appendChild(el('div', 'delQ', titleOf(g.path) || g.name));
    var acts = el('div', 'delActs');
    var hd = el('button', 'hidAll', 'إخفاء من القائمة (الملف يفضل زي ما هو)'); hd.onclick = function () { w.remove(); hideGame(g); };
    var dl = el('button', 'delGo', 'حذف اللعبة من الموبايل'); dl.onclick = function () { w.remove(); askDelete(g); };
    var no = el('button', 'delNo', 'إلغاء'); no.onclick = function () { w.remove(); };
    acts.appendChild(hd); acts.appendChild(dl); acts.appendChild(no); b.appendChild(acts); w.appendChild(b);
    w.onclick = function (e) { if (e.target === w) w.remove(); }; document.body.appendChild(w);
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
  // m46: كارت اللعبة الكبير — غلاف + اسم + سطر بيانات + زرار تشغيل، والأزرار جوه الكارت
  function coverGrad(name) {
    var h = 0, s = String(name || '');
    for (var i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) % 360;
    return 'linear-gradient(155deg,hsl(' + h + ',46%,30%) 0%,hsl(' + h + ',52%,16%) 62%,hsl(' + h + ',48%,11%) 100%)';
  }
  function monoOf(t) {
    var words = String(t || '').split(/\s+/).filter(function (w) { return /[A-Za-z]/.test(w); });
    var first = words[0] || '';
    if (first.length >= 2 && first.length <= 4 && first === first.toUpperCase()) return first;
    var m = '';
    for (var i = 0; i < words.length && m.length < 3; i++) m += words[i].charAt(0);
    if (m.length >= 2) return m.toUpperCase();
    return (first.replace(/[^A-Za-z0-9]/g, '').slice(0, 3) || String(t || '?').slice(0, 3)).toUpperCase();
  }
  function fmtSize(b) {
    b = Number(b) || 0; if (b <= 0) return '';
    if (b >= 1073741824) return (Math.round(b / 1073741824 * 10) / 10) + ' \u062C\u064A\u062C\u0627';
    if (b >= 1048576) return Math.round(b / 1048576) + ' \u0645\u064A\u062C\u0627';
    return Math.max(1, Math.round(b / 1024)) + ' \u0643\u064A\u0644\u0648';
  }
  function discOf(n) { var m = String(n || '').match(/(?:disc|disk|cd)[ _.-]*([0-9]+)/i); return m ? Number(m[1]) : 0; }
  function recentByPath() {
    var map = {};
    try { (JSON.parse(A.getRecent() || '[]') || []).forEach(function (r) { if (r && r.path) map[r.path] = r.ts || 0; }); } catch (e) { }
    return map;
  }
  // m46: الاسم الطويل مبيقطعش كلمة لوحدها في سطر تاني (زي «2» لوحدها): بنوازن السطرين وبعدين نصغّر لحد 14px
  // m47: زرار الكارت (؟ / ☆ / ⋮) في عمود واحد على يمين الشريط، والحقّه بتاعة الغلاف تفضل نضيفة
  function placeCardActs() {
    var rows = document.querySelectorAll('#games .gameRow'), i, card, acts, gi;
    for (i = 0; i < rows.length; i++) {
      card = rows[i].querySelector('.game'); if (!card) continue;
      acts = card.querySelector('.cardActs'); if (!acts) continue;
      gi = card.querySelector('.ginfo');
      if (gi && gi.parentNode !== acts) { gi.className = 'ginfo ctrl'; acts.appendChild(gi); }
    }
  }

  function fitNames() {
    var nodes = document.querySelectorAll('#games .gameRow .gname'), i, n, fs, guard;
    var bal = false; try { bal = !!(window.CSS && CSS.supports && CSS.supports('text-wrap', 'balance')); } catch (e) { }
    for (i = 0; i < nodes.length; i++) {
      n = nodes[i]; n.style.fontSize = ''; fs = 18; guard = 0;
      if (bal) { while (n.scrollHeight > n.clientHeight + 1 && fs > 14 && guard++ < 8) { fs -= 1; n.style.fontSize = fs + 'px'; } }
      else {
        // WebView قديم مش بيعرف يوازن السطرين: نخلي الاسم في سطر واحد بدل ما كلمة أو رقم يقع لوحده تحت
        n.style.whiteSpace = 'nowrap';
        while (n.scrollWidth > n.clientWidth + 1 && fs > 14 && guard++ < 8) { fs -= 1; n.style.fontSize = fs + 'px'; }
        n.style.whiteSpace = '';
      }
    }
  }
  function whenAr(ts) {
    if (!ts) return '';
    var d = Math.floor((Date.now() - ts) / 86400000);
    if (d <= 0) return '\u0627\u0644\u0646\u0647\u0627\u0631\u062F\u0629';
    if (d === 1) return '\u0627\u0645\u0628\u0627\u0631\u062D';
    if (d < 7) return '\u0645\u0646 ' + d + ' \u0623\u064A\u0627\u0645';
    if (d < 30) return '\u0645\u0646 ' + Math.floor(d / 7) + ' \u0623\u0633\u0627\u0628\u064A\u0639';
    return '\u0645\u0646 ' + Math.floor(d / 30) + ' \u0634\u0647\u0648\u0631';
  }
  // Covers come back from Java as base64 on the UI thread. Apply a few per frame so a long list never freezes.
  var coverQ = [], coverBusy = false;
  function nextFrame(f) { if (typeof requestAnimationFrame === 'function') requestAnimationFrame(f); else setTimeout(f, 16); }
  // ---- غلاف اللعبة: أغلفة PS1 في libretro فيها شريط «PlayStation» أسود على الشمال.
  // بنقيسه مرة واحدة لكل غلاف، ولو موجود بنكبّر ونزحزح الصورة بحيث الشريط يقع بره الإطار
  // من غير تشويه، والباقي بيتقص من فوق وتحت بالتساوي زي object-fit:cover بالظبط.
  var spineCache = {};
  function spineRatio(im) {
    try {
      var W = im.naturalWidth || im.width, H = im.naturalHeight || im.height;
      if (!W || !H) return 0;
      var cv = document.createElement('canvas'); cv.width = W; cv.height = H;
      var cx = cv.getContext('2d'); if (!cx) return 0;
      cx.drawImage(im, 0, 0);
      var lim = Math.round(W * 0.26);
      var data = cx.getImageData(0, 0, lim, H).data;
      var step = Math.max(1, Math.round(H / 160));
      var d = new Array(lim), x, y, i, dark, ys;
      for (x = 0; x < lim; x++) {
        dark = 0; ys = 0;
        for (y = 0; y < H; y += step) {
          i = (y * lim + x) * 4;
          if (0.299 * data[i] + 0.587 * data[i + 1] + 0.114 * data[i + 2] < 50) dark++;
          ys++;
        }
        d[x] = ys ? dark / ys : 0;
      }
      if (!(d[0] >= 0.92)) return 0;
      var minW = Math.max(3, Math.round(W * 0.035)), maxW = Math.round(W * 0.22), sum;
      for (x = minW; x <= maxW && x + 3 < lim; x++) {
        if (d[x] < 0.85) continue;
        if ((d[x + 1] + d[x + 2] + d[x + 3]) / 3 >= 0.45) continue;
        sum = 0; for (i = 0; i <= x; i++) sum += d[i];
        if (sum / (x + 1) < 0.45) continue;
        return (x + 1) / W;
      }
      return 0;
    } catch (e) { return 0; }
  }
  function fitCover(art, im, s) {
    if (!(s > 0)) return;
    var box = art.getBoundingClientRect(); if (!box.width || !box.height) return;
    var W = im.naturalWidth, H = im.naturalHeight; if (!W || !H) return;
    var sw = W * s, aw = W - sw; if (aw <= 0) return;
    var k = Math.max(box.width / aw, box.height / H);
    im.style.width = (W * k) + 'px'; im.style.height = (H * k) + 'px';
    im.style.left = (box.width / 2 - (sw + aw / 2) * k) + 'px';
    im.style.top = (box.height / 2 - H * k / 2) + 'px';
    im.style.right = 'auto'; im.style.bottom = 'auto'; im.style.objectFit = 'fill';
  }
  function coverSpine(tile, path, im) {
    var s = spineCache[path];
    if (s === undefined) { s = spineRatio(im); spineCache[path] = s; }
    if (s > 0) { im.__spine = s; fitCover(tile, im, s); }
  }
  function refitCovers() {
    var ims = document.querySelectorAll('#games .gart img.cover, .contRow .tile img');
    for (var i = 0; i < ims.length; i++) { if (ims[i].__spine > 0 && ims[i].parentNode) fitCover(ims[i].parentNode, ims[i], ims[i].__spine); }
  }
  if (window.addEventListener) window.addEventListener('resize', function () { setTimeout(refitCovers, 60); });

  function drainCovers() {
    var n = 0;
    while (coverQ.length && n < 3) {
      var it = coverQ.shift(); n++;
      if (it.tile.isConnected === false) continue;
      var c = coverOf(it.path); if (!c) continue;
      if (it.tile.className && it.tile.className.indexOf('gart') >= 0) {
        if (it.tile.querySelector('img.cover')) continue;
        it.tile.className = it.tile.className + ' hasCover';
        var im0 = document.createElement('img'); im0.src = c; im0.alt = ''; im0.decoding = 'async'; im0.className = 'cover';
        (function (tile, path, im) {
          function go() { coverSpine(tile, path, im); }
          im.onload = go;
          if (im.complete && im.naturalWidth) go();
        })(it.tile, it.path, im0);
        it.tile.insertBefore(im0, it.tile.firstChild);
        continue;
      }
      it.tile.textContent = ''; it.tile.style.background = 'none'; it.tile.className = 'tile hasCover';
      var im = document.createElement('img'); im.src = c; im.alt = ''; im.decoding = 'async'; it.tile.appendChild(im);
    }
    if (coverQ.length) nextFrame(drainCovers); else coverBusy = false;
  }
  function applyCover(tile, path) {
    coverQ.push({ tile: tile, path: path });
    if (!coverBusy) { coverBusy = true; nextFrame(drainCovers); }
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
    // The folder (or a unique extension) already decided the system when the game was listed. Never ask the user to choose it again.
    var chosen = game.system;
    if ((BUILTIN[chosen] || store('coreOk:' + chosen))) { play(game); return; }
    function draw() {
      var sys = L.systemById(chosen);
      $('preRA').hidden = !!BUILTIN[chosen];
      $('preCore').textContent = BUILTIN[chosen] ? 'اللعبة دي هتشتغل جوه ألعاب زمان (' + sys.ar + ').' + (chosen === 'ps3' ? ' تجريبي: للموبايلات القوية بس.' : '') : 'اللعبة دي هتفتح بالـ Core: ' + coreName(sys) + ' (' + sys.ar + '). لازم يكون منزّل جوه RetroArch، ولو مش منزّل هتشوف شاشة سودا.';
      $('preWarn').hidden = true;
      var box = $('preSys'); box.textContent = '';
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

  var PLAY_ERR = { no_folder: 'اختار فولدر الألعاب الأول.', unmappable_path: 'مسار اللعبة مش مدعوم. حطها جوه فولدر الألعاب المختار.', ps3_preparing: 'بنجهّز PS3 (النواة ثم الفيرموير من Sony). متابعة التحميل في قايمة التنزيلات، ولما يخلص دوس تشغيل تاني.', sys_preparing: 'بنحمّل ملفات النظام للـGameCube والـWii لأول مرة. متابعة التحميل فوق، ولما يخلص دوس تشغيل تاني.', core_preparing: 'بنحمّل محاكي الجهاز ده لأول مرة. متابعة التحميل في قايمة التنزيلات، ولما يخلص دوس تشغيل تاني.', core_play: 'نسخة Google Play مبتحمّلش محاكيات إضافية. استخدم النسخة العادية للجهاز ده.', no_builtin_core: 'المحاكي بتاع النوع ده مش موجود في النسخة دي.' };
  function play(game) {
    say('');
    if (BUILTIN[game.system]) {
      var pr = call(function () { return A.playBuiltin(game.path, game.system, game.name); });
      log('player ' + JSON.stringify(pr));
      if (!pr || !pr.ok) say(PLAY_ERR[pr && pr.error] || 'اللعبة ماشتغلتش. اختار فولدر الألعاب تاني وجرّب.');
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
    } else { $('help').hidden = true; }
  }

  // Back button: close the top panel first. true = handled, false = let Android leave the app.
  window.ZG_preLaunch = preLaunch; // m20 extras: story card plays through the same launch flow
  window.zgBack = function () {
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
  // ===== توست علوي + كارت التحديث =====
  var updToastTimer = 0, updCardOpen = false, updMeta = { name: '', size: 0, notes: '' };
  function toastHideLater(ms) { clearTimeout(updToastTimer); updToastTimer = setTimeout(function () { if (!updBusy && !updCardOpen) $('updBar').hidden = true; }, ms || 9000); }
  function mbTxt(b) { var v = Math.round(b / 104857.6) / 10; return String(v).replace(/\.0$/, '') + ' ميجا'; }
  var MARK_OK = '<svg class="rg" viewBox="0 0 24 24" aria-hidden="true"><path d="M4 13l5 5L20 6"/></svg>';
  var MARK_X = '<svg class="rg" viewBox="0 0 24 24" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18"/></svg>';
  var MARK_DL = '<svg class="rg" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 4v11M7 10l5 5 5-5M5 20h14"/></svg>';
  function ringSet(mode, pct) {
    var r = $('updRing'); if (!r) return;
    var p = Math.max(0, Math.min(100, pct || 0)), deg = (mode === 'done' || mode === 'err') ? 360 : p * 3.6;
    var col = mode === 'err' ? '#ef4444' : (mode === 'done' ? '#34d399' : '#0465a6');
    r.style.background = 'conic-gradient(' + col + ' 0 ' + deg + 'deg, #0c2a55 ' + deg + 'deg 360deg)';
    $('updRingBig').innerHTML = mode === 'done' ? MARK_OK : (mode === 'err' ? MARK_X : (mode === 'wait' ? MARK_DL : Math.round(p) + '%'));
    $('updRingSm').textContent = mode === 'done' ? 'اتحمّل واتأكدنا منه' : (mode === 'err' ? 'التحميل وقف' : (mode === 'wait' ? 'جاهز للتنزيل' : 'بيتحمّل'));
  }
  function openUpdCard() {
    updCardOpen = true; clearTimeout(updToastTimer);
    $('updCard').hidden = false;
    $('updVer').textContent = updMeta.name + (updMeta.size > 0 ? ' · ' + mbTxt(updMeta.size) : '');
    var ul = $('updList'); ul.innerHTML = '';
    var parts = String(updMeta.notes || '').replace(/\s+/g, ' ').split(/\+|،|\n/).map(function (x) { return x.trim(); }).filter(Boolean).slice(0, 3);
    if (!parts.length) parts = ['نسخة جديدة من ألعاب زمان'];
    parts.forEach(function (t) { var li = document.createElement('li'); li.textContent = t; ul.appendChild(li); });
    if (!updReady && !updBusy) ringSet('wait');
    $('updCardGo').textContent = updReady ? 'ثبّت دلّوقتي' : 'نزّل التحديث';
    $('updCardGo').disabled = false;
  }
  function closeUpdCard() { updCardOpen = false; $('updCard').hidden = true; if (!updBusy) toastHideLater(2500); }
  function onUpdate(r) {
    if (r && r.newer) {
      var localN = false; try { localN = A.notifyUpdate(r.code, r.name || ''); } catch (e) { }
      if (!localN) { try { A.updateAnnounced(r.code); } catch (e) { } }
      updMeta.name = r.name || ''; updMeta.size = r.size || 0; updMeta.notes = r.notes || '';
      var nm = String(r.name || '').replace(/[<>&]/g, '');
      $('updText').innerHTML = 'تحديث <b>\u2066' + nm + '\u2069</b> ' + (updMeta.size > 0 ? '· ' + mbTxt(updMeta.size) : 'جاهز للتنزيل');
      $('updProg').hidden = true; $('updInfo').textContent = ''; ringSet('wait');
      $('updCardGo').textContent = 'نزّل التحديث'; $('updCardGo').disabled = false;
      addNote('في تحديث جديد: الإصدار ' + '\u2068' + (r.name || '') + '\u2069', 'info');
      $('updBar').hidden = false; toastHideLater(9000);
    }
    // no "latest version" banner (removed m46)
    else if (manualUpd) say(r && r.checked ? 'إنت على آخر إصدار.' : 'مقدرتش أفحص التحديثات. جرّب بعدين.');
    manualUpd = false; firstChk = false;
  }
  // شريط ثابت فوق: إيه اللي بيتحمّل ونسبته (كور المحاكي أو فيرموير PS3)، من غير ما المستخدم يدوّر عليه في قايمة التنزيلات.
  var cbTimer = 0;
  function coreBanner(d) {
    var b = $('dlBanner'); if (!b || !d || !d.name) return;
    var what = d.name === 'dolphinsys' ? 'ملفات النظام للـGameCube والـWii' : d.name === 'ps3fw' ? 'فيرموير PS3 من Sony' : (d.name === 'rpcs3' ? 'محاكي PS3' : 'محاكي ' + d.name);
    var mb = function (n) { return Math.round(n / 1048576); };
    clearTimeout(cbTimer);
    if (d.state === 'error') { b.textContent = 'التحميل فشل: ' + what + '. ' + (window.ZG_library && window.ZG_library.errorText ? window.ZG_library.errorText(d.code) : ''); b.className = 'dlBanner err'; b.hidden = false; cbTimer = setTimeout(function () { b.hidden = true; }, 12000); return; }
    if (d.state === 'done') { b.textContent = 'اتحمّل ' + what + '. دوس تشغيل على اللعبة تاني.'; b.className = 'dlBanner ok'; b.hidden = false; cbTimer = setTimeout(function () { b.hidden = true; }, 8000); return; }
    var pct = d.total > 0 ? Math.min(100, Math.floor(d.done * 100 / d.total)) : -1;
    b.className = 'dlBanner';
    var h = '<div class="dbT">بنحمّل ' + what + '</div><div class="dbBar"><i' + (pct < 0 ? ' class="ind"' : '') + '></i></div>';
    if (pct >= 0) h += '<div class="dbS"><span>' + pct + '%</span><span>اتحمّل ' + mb(d.done) + ' ميجا</span><span>فاضل ' + mb(Math.max(0, d.total - d.done)) + ' ميجا</span><span>الحجم ' + mb(d.total) + ' ميجا</span></div>';
    else h += '<div class="dbS"><span>لسه بنحسب الحجم...</span></div>';
    b.innerHTML = h;
    var fi = b.querySelector('.dbBar i'); if (fi) fi.style.width = (pct < 0 ? 100 : pct) + '%'; // CSP يمنع style داخل HTML، فبنحطها من JS
    b.hidden = false;
  }
  window.onZamanEvent = function (name, data) {
    if (name === 'covers') { refreshCovers(); return; }
    if (name === 'core') coreBanner(data);
    if ((name === 'dl' || name === 'catalog' || name === 'core') && window.ZG_libUI) { window.ZG_libUI.onEvent(name, data); return; }
    if (name === 'gsync') { onGoogle(data); return; }
    if (name === 'upd') onUpd(data);
    else if (name === 'update') onUpdate(data);
    else if (name === 'folder') onFolder(data);
    else if (name === 'voice' && window.ZG_searchUI) window.ZG_searchUI.onVoice(data);
    else if (name === 'scanning') { state.scanning = true; state.scanDirs = 0; state.scanGames = 0; render(); }
    else if (name === 'scanprog') { state.scanDirs = data.dirs || 0; state.scanGames = data.games || 0; if (state.scanning && $('heroSub') && !$('hero').hidden) $('heroSub').textContent = scanText(); }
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
  function diagDraw() { var st = ['', 'on', 'test']; try { st = A.diagState().split('|'); } catch (e) { } $('diagSw').className = 'sw' + (st[1] === 'on' ? ' on' : ''); return st; }
  $('diagSw').onclick = function () { var st = diagDraw(); try { A.setDiag(st[1] !== 'on'); } catch (e) { } diagDraw(); };
  $('diagYes').onclick = function () { try { A.setDiag(true); } catch (e) { } $('diagAsk').hidden = true; diagDraw(); };
  $('diagNo').onclick = function () { try { A.setDiag(false); } catch (e) { } $('diagAsk').hidden = true; diagDraw(); };
  (function () { var st = diagDraw(); if (st[0] === '' && st[2] === 'public') $('diagAsk').hidden = false; })();
  $('shareLog').onclick = function () { var ok = false; try { ok = A.shareLogFile(); } catch (e) { } if (!ok) say('مقدرتش أفتح المشاركة.'); };
  // تحديث التطبيق جوه التطبيق (m39): تحميل بشريط + sha256 + فتح مثبّت أندرويد، من غير متصفح
  var updReady = false, updBusy = false;
  function fmtMB(b) { return '\u2066' + (b / 1048576).toFixed(1) + ' MB\u2069'; }
  function updLaterShow(on) { var l = $('updLater'); if (l) l.hidden = !on; }
  var UPD_ERR = { network: 'النت قطع. جرّب تاني.', http: 'ملف التحديث مش متاح دلوقتي.', sha: 'الملف اتحمّل بس مش مطابق (sha256). مسحناه، جرّب تاني.', bad_signature: 'الملف ده متوقّع بمفتاح مختلف عن التطبيق. مش هنثبّته.', bad_package: 'الملف ده مش نسخة أحدث من ألعاب زمان.', no_url: 'مفيش رابط تحديث.', no_sha: 'التحديث ده من غير بصمة أمان (sha256)، فمش هنثبّته.', install: 'معرفتش أفتح المثبّت.', missing: 'ملف التحديث مش موجود، جرّب تاني.' };
  var updLast = { t: 0, d: 0 };
  function onUpd(d) {
    if (!d) return;
    var bar = $('updBar'), prog = $('updProg'), info = $('updInfo'), go = $('updGo'), fill = $('updFill');
    bar.hidden = false;
    if (d.state === 'start') { updBusy = true; updReady = false; prog.hidden = false; fill.style.width = '0'; updLaterShow(false); info.textContent = 'بنبدأ التحميل...'; go.disabled = true; go.textContent = 'بيحمّل...'; }
    else if (d.state === 'progress') { prog.hidden = false; var p = d.total > 0 ? Math.min(100, Math.round(d.done * 100 / d.total)) : 0; fill.style.width = (d.total > 0 ? p : 50) + '%'; updLaterShow(false);
      var nowMs = Date.now(), rate = 0;
      if (updLast.t && nowMs > updLast.t && d.done > updLast.d) rate = (d.done - updLast.d) / ((nowMs - updLast.t) / 1000);
      updLast = { t: nowMs, d: d.done };
      info.textContent = d.total > 0 ? '\u2066' + p + '%\u2069' : ''; 
      if (d.total > 0) { updMeta.size = d.total; var vs = $('updVer'); if (vs) vs.textContent = updMeta.name + ' · ' + fmtMB(d.done) + ' من ' + fmtMB(d.total); } }
    else if (d.state === 'verifying') { fill.style.width = '100%'; info.textContent = 'بنتأكد من الملف (sha256)...'; }
    else if (d.state === 'ready') { updLaterShow(true); addNote('اتحمّل التحديث واتأكدنا منه. جاهز للتثبيت.', 'ok'); updReady = true; info.textContent = 'اتحمّل واتأكدنا منه.'; }
    else if (d.state === 'installing') { updLaterShow(true); updBusy = false; go.disabled = false; go.textContent = 'ثبّت دلوقتي'; info.textContent = 'ادوس "تثبيت" في شاشة أندرويد.'; }
    else if (d.state === 'need_perm') { updBusy = false; go.disabled = false; go.textContent = 'ثبّت دلوقتي'; info.textContent = 'أندرويد محتاج إذنك مرة واحدة: فعّل "السماح من هذا المصدر" في الشاشة اللي فتحت، وارجع هنا وادوس "ثبّت دلوقتي".'; }
    else if (d.state === 'error') { updLaterShow(true); addNote('التحديث فشل: ' + (UPD_ERR[d.code] || 'ماكملش') , 'err'); updBusy = false; go.disabled = false; go.textContent = updReady ? 'ثبّت دلّوقتي' : 'جرّب تاني'; prog.hidden = true; info.textContent = UPD_ERR[d.code] || 'التحديث ماكملش.'; }
    // الكارت بيعكس نفس الحالة: دايرة النسبة، وزرار واحد
    var cgo = $('updCardGo');
    if (d.state === 'start') { ringSet('dl', 0); if (cgo) { cgo.textContent = 'بيحمّل...'; cgo.disabled = true; } }
    else if (d.state === 'progress') { var cp = d.total > 0 ? Math.min(100, Math.round(d.done * 100 / d.total)) : 0; ringSet('dl', cp); if (updMeta.size <= 0 && d.total > 0) updMeta.size = d.total; }
    else if (d.state === 'verifying') { ringSet('dl', 100); }
    else if (d.state === 'ready' || d.state === 'installing') { ringSet('done'); if (cgo) { cgo.textContent = 'ثبّت دلّوقتي'; cgo.disabled = false; } }
    else if (d.state === 'need_perm') { if (cgo) { cgo.textContent = 'ثبّت دلّوقتي'; cgo.disabled = false; } }
    else if (d.state === 'error') { ringSet('err'); if (cgo) { cgo.textContent = 'جرّب تاني'; cgo.disabled = false; } }
  }
  $('updGo').onclick = function () { openUpdCard(); };
  $('updClose').onclick = function () { $('updBar').hidden = true; };
  $('updCardGo').onclick = function () { if (updBusy) return; if (updReady) A.installUpdate(); else A.startUpdate(); };
  $('updCardLater').onclick = closeUpdCard;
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
  // a version the background check could not announce because notifications are off: ask with a clear button
  setTimeout(function () {
    try { var s0 = JSON.parse(A.updateStatus() || '{}'); if (s0.notif === 'off' && s0.wanted > 0) askNotifDialog(true); } catch (e) { }
  }, 8000);
  if ($('ctlBtn')) $('ctlBtn').onclick = function () { $('sheet').hidden = true; var ok = false; try { ok = A.openControls(); } catch (e) { } if (!ok) say('مقدرتش أفتح شاشة التحكم.'); };
  if ($('notifBtn')) $('notifBtn').onclick = function () { $('sheet').hidden = true; if (notifOff()) askNotifDialog(true); else say('إشعارات التحديث شغّالة.', 2500, 'ok'); };
  function drawUpd() {
    var on = true; try { on = A.getUpdateNotify(); } catch (e) { }
    if ($('bgUpdSw')) $('bgUpdSw').className = 'sw' + (on ? ' on' : '');
    var st = {}; try { st = JSON.parse(A.updateStatus() || '{}'); } catch (e) { }
    var t = on ? 'هنبلغك أول ما تنزل نسخة جديدة.' : 'التبليغ بالتحديثات متوقف.';
    if (st.notif === 'off') t += ' الإشعارات ممنوعة من النظام، اسمحها من زرار إشعارات التحديث.';
    if (st.wanted > 0 && st.notif === 'off') t += ' فيه نسخة جديدة ومنعناش نبلغك لأن الإشعارات مقفولة.';
    var ps = ''; try { ps = A.pushState(); } catch (e) { }
    if (ps === 'unconfigured') t += ' الإشعار الفوري من السيرفر لسه مش متظبط في النسخة دي، والفحص الدوري شغال.';
    if ($('bgUpdHint')) $('bgUpdHint').textContent = t;
    drawPushDiag();
  }
  if ($('bgUpdSw')) $('bgUpdSw').onclick = function () { try { A.setUpdateNotify(!A.getUpdateNotify()); } catch (e) { } drawUpd(); };
  function agoAr(ms) {
    if (!ms) return 'مفيش';
    var d = Math.round((Date.now() - ms) / 1000);
    if (d < 90) return 'من ' + d + ' ثانية';
    if (d < 5400) return 'من ' + Math.round(d / 60) + ' دقيقة';
    if (d < 172800) return 'من ' + Math.round(d / 3600) + ' ساعة';
    return 'من ' + Math.round(d / 86400) + ' يوم';
  }
  // حالة الإشعارات: الإذن والتوكن من النظام، والاشتراك من آخر محاولة سجّلها التطبيق
  function drawPushDiag() {
    var d = null; try { d = JSON.parse(A.pushDiag() || 'null'); } catch (e) { }
    if (!d) return;
    if ($('pdPerm')) $('pdPerm').textContent = d.perm === 'ok' ? 'مسموح' : (d.perm === 'ask' ? 'مرفوض — لازم تسمح من النظام' : 'مقفول من إعدادات الموبايل');
    if ($('pdGms')) {
      var g = d.gms || '';
      $('pdGms').textContent = g.indexOf('ok:') === 0 ? 'موجودة (' + g.slice(3) + ')'
        : (g.indexOf('off:') === 0 ? 'متوقفة (' + g.slice(4) + ')' : (g ? 'مش موجودة — FCM مش هيشتغل على الموبايل ده' : '…'));
    }
    var sub = 'مش معروف';
    if (!d.cfg) sub = 'Firebase مش متظبط في النسخة دي';
    else if (d.sub === 'ok') sub = 'مشترك — آخر محاولة نجحت ' + agoAr(d.subAt);
    else if (d.sub) sub = 'فشل: \u2066' + d.sub + '\u2069 ' + agoAr(d.subAt);
    if ($('pdSub')) $('pdSub').textContent = sub;
    if ($('pdTok')) $('pdTok').textContent = d.tok === 'ok' ? 'موجود' : (d.tok === 'no-firebase' ? 'مفيش Firebase' : (d.tok ? 'فشل: \u2066' + d.tok + '\u2069' : 'بيتقرا…'));
    // «وصل» = الرسالة وصلت التطبيق. «الشريط» = النظام نفسه أكد إن الإشعار موجود في الشريط، مش إحنا اللي بنقول.
    var last = d.pushAt ? ('وصل ' + agoAr(d.pushAt) + ' (كود ' + d.pushCode + ')') : 'مفيش';
    if ($('pdLast')) $('pdLast').textContent = last;
    if ($('pdTray')) {
      var tr = 'لسه محصلش';
      if (d.trayAt) tr = (d.trayOk ? 'كان موجود في الشريط ' : 'اتحاول ومالقيناهوش في الشريط ') + agoAr(d.trayAt) + ' (كود ' + d.trayCode + ')';
      $('pdTray').textContent = tr;
    }
    if ($('pdChan')) {
      var im = d.chanImp;
      var cn = im === 4 ? 'عالية — بتطلع heads-up'
        : im === 3 ? 'افتراضية'
        : im === 2 ? 'منخفضة — من غير heads-up'
        : im === 1 ? 'صامتة'
        : im === 0 ? 'مقفولة من إعدادات الموبايل'
        : 'لسه ما اتعملتش';
      $('pdChan').textContent = cn;
    }
  }
  if ($('testNotifBtn')) $('testNotifBtn').onclick = function () {
    var ok = false; try { ok = A.testNotif(); } catch (e) { }
    say(ok ? 'بعتناه — بص على شريط الإشعارات.' : 'مقدرتش أطلع إشعار: إذن الإشعارات مقفول.', 3000, ok ? 'ok' : 'err');
    setTimeout(drawPushDiag, 900);
  };
  if ($('resubBtn')) $('resubBtn').onclick = function () {
    try { A.resubscribe(); } catch (e) { }
    say('بنجدد الاشتراك…', 1500, 'ok');
    setTimeout(drawPushDiag, 1800);
    setTimeout(drawPushDiag, 3600);
  };
  drawUpd();
  // opened from the update notification: go straight to the update box
  try { if (A.consumeOpenUpdate && A.consumeOpenUpdate()) { manualUpd = true; A.checkUpdate(true); } } catch (e) { }
  $('restoreHidden').onclick = function () { $('sheet').hidden = true; openHidden(); };
  $('aboutBtn').onclick = function () { $('sheet').hidden = true; $('about').hidden = false; try { $('verLine').textContent = 'الإصدار ' + '\u2068' + A.getVersion() + '\u2069'; } catch (e) { } };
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
  if ($('verSet')) $('verSet').textContent = 'نسختك الحالية: ' + '\u2068' + curVer() + '\u2069';
  window.zgResume = function () { if (!updBusy) { try { A.checkUpdate(false); } catch (e) { } } };
  window.zgOpenUpdate = function () { manualUpd = true; try { A.checkUpdate(true); } catch (e) { } };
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

  // hooks للميزات المنفصلة تحت features/ (بحث، شرح أزرار). كل ميزة بتشتغل لوحدها وبتتخطى بهدوء لو ناقصة.
  window.ZG_app = { refresh: refreshLibrary, onFolder: onFolder, state: state, render: render, say: say, store: store, log: log, A: A, L: L, S: S };
  if (window.ZG_searchUI) window.ZG_searchUI.init(window.ZG_app);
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
