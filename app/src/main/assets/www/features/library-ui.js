// واجهة المكتبة (m24): تبويب بيفتح من الهيدر. تنزيل مباشر جوه التطبيق من روابط المستخدم بس، من غير متصفح.
(function (root) {
  'use strict';
  var genreFilter = '', genreSel, hintBox, app = null, L = null, overlay, btn, listBox, advList, dlBox, watchBox, msgLine, urlIn, sysSel, filterSel, catIn, games = [], filter = '', jobs = {}, found = [], lastFound = -1;
  var ls = null;
  function el(tag, cls, text) { var e = document.createElement(tag); if (cls) e.className = cls; if (text !== undefined) e.textContent = text; return e; }
  function get(k, d) { try { var v = root.localStorage.getItem(k); return v === null ? d : v; } catch (e) { return d; } }
  function put(k, v) { try { root.localStorage.setItem(k, v); } catch (e) { } }
  function parse(t) { try { return t ? JSON.parse(t) : null; } catch (e) { return null; } }
  var EXTRA_AR = { ps2: 'PS2', ps3: 'PS3', saturn: 'Saturn', gc: 'GameCube', wii: 'Wii' };
  function sysAr(id) { if (EXTRA_AR[id]) return EXTRA_AR[id]; try { var s = app.S.SYSTEMS.filter(function (x) { return x.id === id; })[0]; return s ? s.ar : id; } catch (e) { return id; } }
  function A() { return app.A; }
  function call(fn, d) { try { return fn(); } catch (e) { return d; } }

  var ICON = '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 4v16M9 4v16"/><path d="M14 5.5l5 1.3-3.6 13.4-5-1.3z"/></svg>';

  // روابط المستخدم بتتحفظ في 3 أماكن: تخزين الويب، وملف جوه التطبيق، ونسخة في فولدر ZamanGames بتعدّي على إلغاء التثبيت.
  function urlOverrides() {
    var a = parse(get('zg_lib_urls', '{}')) || {};
    var b = parse(call(function () { return A().loadLinks(); }, '{}')) || {};
    var out = {}; Object.keys(a).forEach(function (k) { out[k] = a[k]; }); Object.keys(b).forEach(function (k) { out[k] = b[k]; });
    return out;
  }
  function saveOverrides(ov) { var t = JSON.stringify(ov); put('zg_lib_urls', t); call(function () { return A().saveLinks(t); }); }

  function loadGames() {
    var local = call(function () { return A().readLocalCatalog(); }, '');
    var cache = call(function () { return A().getCatalogCache(); }, '');
    games = L.merge(root.ZG_libraryData || [], root.ZG_libraryPopular || [], parse(cache), parse(local));
    games.forEach(function (g) { if (!g.genre) g.genre = 'other'; });
    var ov = urlOverrides();
    games.forEach(function (g) { if (!g.url && L.validUrl(ov[g.id])) g.url = ov[g.id]; });
  }

  var msgT = null;
  function say(t) { if (msgLine) { msgLine.textContent = t; msgLine.hidden = !t; if (msgT) clearTimeout(msgT); if (t) msgT = setTimeout(function () { msgLine.hidden = true; }, 4500); } }

  // فشل تنزيل النواة: سطر واضح للمستخدم بدل رسالة عامة، ومعاه إن التحميل هيكمّل من اللي اتنزّل.
  var CORE_ERR = {
    network: 'مش قادر أنزّل الكور، هجرب تاني. النت قطع، والتحميل هيكمّل من اللي اتنزّل.',
    core_bad: 'مش قادر أنزّل الكور، هجرب تاني. الملف اللي نزل مش سليم فاتلغى.',
    core_space: 'مش قادر أنزّل الكور: مفيش مساحة كفاية. فضّي شوية من التخزين وجرّب تاني.',
    not_published: 'الكور دي لسه مش متاحة للتنزيل. هجرب تاني بعدين.',
    core_play: 'النسخة دي مش بتنزّل كور. استخدم النسخة المباشرة.'
  };
  function coreErrorText(code) { return CORE_ERR[code] || 'مش قادر أنزّل الكور، هجرب تاني.'; }

  function startDl(url, system, name, id) {
    var r = parse(call(function () { return A().startDownload(url, system || '', name || ''); }, ''));
    if (!r || !r.ok) { say(L.errorText(r && r.error)); return; }
    jobs[r.id] = { id: r.id, url: url, system: system || '', name: name || L.nameFromUrl(url) || 'ملف', state: 'start', done: 0, total: -1, gameId: id || '' };
    say(''); drawJobs();
  }

  function drawJobs() {
    dlBox.textContent = '';
    var ids = Object.keys(jobs);
    dlBox.hidden = !ids.length;
    if (!ids.length) return;
    dlBox.appendChild(el('h3', 'sec', 'التحميلات'));
    ids.forEach(function (id) {
      var j = jobs[id], row = el('div', 'zgJob');
      row.appendChild(el('div', 'gname', j.name));
      var p = L.percent(j.done, j.total);
      if (j.state === 'start' || j.state === 'progress') {
        var bar = el('div', 'zgBar'), fill = el('i'); fill.style.width = (p < 0 ? 8 : p) + '%'; if (p < 0) bar.className += ' ind';
        bar.appendChild(fill); row.appendChild(bar);
        var pl = el('div', 'small zgNum', (p >= 0 ? p + '%  -  ' : '') + L.fmtBytes(j.done) + (j.total > 0 ? ' / ' + L.fmtBytes(j.total) : '')); row.appendChild(pl);
        var c = el('button', 'zgMini', 'إلغاء'); c.onclick = function () { call(function () { A().cancelDownload(id); }); }; row.appendChild(c);
      } else if (j.state === 'done') {
        row.appendChild(el('div', 'small ok', j.core ? 'النواة اتنزّلت واتحققنا من الملف. لسه مجرّبناهاش على جهازك.' : 'اتحمّلت وبقت في فولدر ' + sysAr(j.system) + '.'));
        var x = el('button', 'zgMini', 'تمام'); x.onclick = function () { delete jobs[id]; drawJobs(); }; row.appendChild(x);
      } else if (j.state === 'need_system') {
        row.appendChild(el('div', 'small warn', 'مش عارف دي لعبة أنهي جهاز. اختار:'));
        var sel = sysPicker(); row.appendChild(sel);
        var go = el('button', 'zgMini', 'حمّل'); go.onclick = function () { if (!sel.value) return; delete jobs[id]; startDl(j.url, sel.value, j.name, j.gameId); }; row.appendChild(go);
      } else {
        row.appendChild(el('div', 'small warn', j.core ? coreErrorText(j.error) : L.errorText(j.error)));
        var rs = el('button', 'zgMini', j.core ? 'جرّب تاني' : 'كمّل'); rs.onclick = function () { delete jobs[id]; if (j.core) { call(function () { A().installCore(j.core); }); } else startDl(j.url, j.system, j.name, j.gameId); }; row.appendChild(rs);
        var d = el('button', 'zgMini', 'شيل'); d.onclick = function () { delete jobs[id]; drawJobs(); }; row.appendChild(d);
      }
      dlBox.appendChild(row);
    });
  }

  function sysPicker(first) {
    var s = el('select', 'zgSel');
    var o = el('option', null, first || 'اختار الجهاز'); o.value = ''; s.appendChild(o);
    L.SYSTEM_IDS.forEach(function (id) { var x = el('option', null, sysAr(id)); x.value = id; s.appendChild(x); });
    return s;
  }

  function onEvent(name, d) {
    if (name === 'catalog') {
      if (d && d.ok) { loadGames(); drawList(); say('الكتالوج اتحدّث (' + games.length + ' لعبة).'); }
      else say('مقدرتش أحدّث الكتالوج: ' + L.errorText(d && d.error) + ' بنعرض اللي متخزن.');
      return;
    }
    if (name === 'core' && d && d.name) {
      var cid = 'core:' + d.name, cj = jobs[cid] || (jobs[cid] = { name: d.name === 'dolphinsys' ? 'ملفات النظام للـGameCube والـWii' : d.name === 'ps3fw' ? 'فيرموير PS3 من Sony' : 'تنزيل نواة ' + d.name, core: d.name, done: 0, total: 0, system: '' });
      cj.state = d.state; cj.done = d.done || 0; cj.total = d.total || 0; cj.error = d.code;
      drawJobs(); return;
    }
    if (name !== 'dl' || !d) return;
    var j = jobs[d.id]; if (!j) return;
    if (d.name) j.name = d.name;
    if (d.system) j.system = d.system;
    if (typeof d.done === 'number') { j.done = d.done; j.total = d.total; }
    if (d.state === 'error') { j.state = d.code === 'need_system' ? 'need_system' : 'error'; j.error = d.code; }
    else if (d.state === 'cancelled') { j.state = 'error'; j.error = 'network'; }
    else j.state = d.state;
    if (d.state === 'done') { j.done = d.size || j.done; j.total = j.done; if (j.gameId) { var dd = doneSet(); dd[j.gameId] = 1; put('zg_lib_done', JSON.stringify(dd)); drawList(); } afterDownload(j); }
    drawJobs();
  }

  // اللعبة اتضافت لوحدها: بنعمل فحص تاني للفولدرات والأغلفة بتتجاب مع الفحص.
  function afterDownload(j) {
    app.say('اتحمّلت: ' + j.name);
    if (app.refresh) { app.refresh(false); setTimeout(function () { app.refresh(false); }, 3000); }   // مرتين: الملف ممكن يخلص نسخ بعد أول فحص
  }

  function doneSet() { return parse(get('zg_lib_done', '{}')) || {}; }
  function drawList() {
    listBox.textContent = ''; advList.textContent = '';
    var shown = L.bySystem(games, filter).filter(function (g) { return !genreFilter || g.genre === genreFilter; }), done = doneSet();
    if (!shown.length) listBox.appendChild(el('p', 'small', 'مفيش ألعاب للجهاز ده لسه.'));
    shown.forEach(function (g) {
      var row = el('div', 'zgLibRow'), top = el('div', 'zgLibTop');
      var t = el('div', 'zgLibTxt'); t.appendChild(el('div', 'gname', g.name));
      t.appendChild(el('div', 'small', sysAr(g.system) + ' • ' + (L.GENRES[g.genre] || '') + (g.info ? ' — ' + g.info : '')));
      if (g.lic) t.appendChild(el('div', 'small zgLic', 'الرخصة: ' + g.lic));
      top.appendChild(t);
      var b = el('button', 'zgGo', done[g.id] ? 'حمّل تاني' : 'حمّل');
      if (g.url) b.onclick = function () { startDl(g.url, g.system, g.name, g.id); };
      else b.onclick = function () { openSite(g); };
      top.appendChild(b);
      row.appendChild(top);
      if (done[g.id]) row.appendChild(el('div', 'small ok', 'اتحمّلت قبل كده وهي في مكتبتك.'));
      listBox.appendChild(row);
    });
  }

  // لعبة من غير رابط مباشر: "حمّل" بيفتح صفحتها (أو مكتبة الموقع) على موقع المستخدم نفسه، وبعد ما تنزّل الملف بنلقطه لوحدنا من Downloads.
  function openSite(g) {
    if (L.SYSTEM_IDS.indexOf(g.system) >= 0) { var pl = pendList().filter(function (p) { return p.name !== g.name || p.system !== g.system; }); pl.push({ system: g.system, name: g.name, ts: Date.now() }); put('zg_pending', JSON.stringify(pl.slice(-12))); }   // ملفات chd/iso اللي هتنزل بعدها تروح لفولدر الجهاز ده
    var src = L.sourceFor(g);
    var ok = call(function () { return A().openUrl(src.url); }, false);
    if (ok && src.kind === 'homebrew') { say('فتحنا ' + src.ar + '. ده مصدر ألعاب هواة مجانية، مش ألعاب الشركات. نزّل اللي يعجبك ولما ترجع هننقله لفولدره.'); return; }
    say(ok ? 'فتحنا صفحة اللعبة. نزّل اللعبة، ولما ترجع هنلقاها وننقلها لفولدرها لوحدنا.' : 'معرفتش أفتح المتصفح.');
  }

  function addUrlBox(row, g) {
    if (row.querySelector('.zgAdd')) return;
    var box = el('div', 'zgAdd');
    var i = el('input'); i.type = 'url'; i.dir = 'ltr'; i.placeholder = 'https://...'; i.setAttribute('aria-label', 'رابط ' + g.name);
    var ok = el('button', 'zgMini', 'احفظ');
    ok.onclick = function () {
      if (!L.validUrl(i.value)) { say(L.errorText('bad_link')); return; }
      var ov = urlOverrides(); ov[g.id] = i.value.trim(); saveOverrides(ov);
      g.url = i.value.trim(); drawList();
    };
    box.appendChild(i); box.appendChild(ok); row.appendChild(box);
  }

  function pasteGo() {
    var u = urlIn.value.trim();
    if (!L.validUrl(u)) { say(L.errorText('bad_link')); return; }
    var sys = sysSel.value || L.systemForName(L.nameFromUrl(u));
    startDl(u, sys, L.nameFromUrl(u), '');
    urlIn.value = '';
  }

  // ---- التقاط تلقائي من Downloads: أي ملف لعبة بجهاز واضح بيتنقل لفولدر جهازه لوحده ----
  function pendList() {
    var p = parse(get('zg_pending', '')); if (p && !Array.isArray(p)) p = p.system && p.name ? [p] : [];
    return (p || []).filter(function (x) { return x && x.system && x.name && Date.now() - x.ts < 7200000; });
  }
  // ملف لعبة مش عارفين جهازه: بنسألك بدل ما نخمّن ونحطه في PS1
  function askSystem(f) {
    var w = el('div', 'delAsk'); w.id = 'delAsk'; var b = el('div', 'delBox');
    b.appendChild(el('div', 'delQ', 'ملف جديد في Downloads'));
    b.appendChild(el('div', 'delN', '"' + f.name + '" مش عارفين ده لأنهي جهاز. تنقله فين؟'));
    var list = el('div', 'mvList');
    function pick(sys) {
      w.remove();
      var r = parse(call(function () { return A().moveDownloads(JSON.stringify([{ path: f.path, system: sys, title: '' }])); }, ''));
      if (r && r.ok && r.moved > 0) { say('اتنقلت "' + f.name + '" لـ ' + sysAr(sys)); afterDownload({ name: f.name }); } else say(L.errorText(r && r.error));
    }
    var lk = (f.likely && f.likely.length ? f.likely : L.candidates(f.kind, f.lsize)).slice(0, 3), pl = L.pickList(lk);
    function addBtn(id, strong, into) { var bt = el('button', strong ? 'mvLikely' : null, sysAr(id)); bt.onclick = function () { remember(f, id); pick(id); }; (into || list).appendChild(bt); }
    pl.likely.forEach(function (id) { addBtn(id, true); });
    var more = el('button', 'mvMore', pl.likely.length ? 'جهاز تاني' : 'اختار الجهاز');
    more.onclick = function () { more.remove(); pl.rest.forEach(function (id) { addBtn(id, false); }); };
    list.appendChild(more);
    b.appendChild(list);
    var no = el('button', 'delNo', 'سيبه مكانه'); no.onclick = function () { w.remove(); skipped(f); };
    var acts = el('div', 'delActs'); acts.appendChild(no); b.appendChild(acts); w.appendChild(b); document.body.appendChild(w);
  }
  // اختيارك بيتحفظ باسم اللعبة (من غير Disc 1/2)، فالقرص التاني من نفس اللعبة بيتنقل لوحده.
  function titleKey(n) { return String(n).toLowerCase().replace(/\.[a-z0-9]+$/, '').replace(/[\(\[][^\)\]]*[\)\]]/g, ' ').replace(/disc\s*\d+|cd\s*\d+/g, ' ').replace(/[^a-z0-9]+/g, ' ').trim(); }
  function remember(f, sys) { var m = parse(get('zg_chdchoice', '{}')) || {}; var k = titleKey(f.name); if (k) { m[k] = sys; var ks = Object.keys(m); if (ks.length > 200) delete m[ks[0]]; put('zg_chdchoice', JSON.stringify(m)); } }
  function remembered(f) { var m = parse(get('zg_chdchoice', '{}')) || {}; return m[titleKey(f.name)] || ''; }
  function skipped(f) { var s = parse(get('zg_skip', '[]')) || []; s.push(f.path + '|' + f.size); put('zg_skip', JSON.stringify(s.slice(-50))); }
  function watchOn() { return get('zg_watch', '1') === '1'; }
  var moving = false;
  function hasAccess() { return call(function () { return A().hasAutoAccess(); }, false); }
  function scan() {
    if (!watchOn()) { found = []; drawWatch(); return; }
    found = hasAccess() ? (parse(call(function () { return A().scanDownloads(); }, '[]')) || []) : [];
    // ملف بامتداد مشترك (chd/iso/cue/pbp): الجهاز بيتحدد من (1) علامة جوه الملف (PSP/PS1) أو (2) اسم لعبة ضغطت عليها "حمّل" (خلال ساعتين). غير كده بنسألك: مفيش تخمين.
    var pends = pendList(), skipped = parse(get('zg_skip', '[]')) || [], ask = [], used = [];
    found = found.filter(function (f) {
      if (f.system) return true;
      var m = L.matchPending(f.name, pends);
      if (f.sniff && L.PICK_ORDER.indexOf(f.sniff) >= 0) { f.system = f.sniff; if (m && m.system === f.sniff) { f.title = m.name; used.push(m); } return true; }   // الجهاز من جوه الملف نفسه
      if (m) { f.system = m.system; f.title = m.name; used.push(m); return true; }
      var rem = remembered(f); if (rem) { f.system = rem; return true; }                           // اخترت قبل كده لنفس اللعبة
      var gs = L.chdGuess(f.name);
      if (gs && gs.exact && gs.system) { f.system = gs.system; return true; }                       // الاسم مطابق تمامًا لصفحة معروفة على جهاز واحد
      if (gs) f.likely = gs.list;
      if (pends.length === 1 && Date.now() - pends[0].ts < 900000) { f.system = pends[0].system; f.title = pends[0].name; used.push(pends[0]); return true; }   // لعبة واحدة بس ضغطت عليها من أقل من 15 دقيقة
      if (skipped.indexOf(f.path + '|' + f.size) < 0) ask.push(f);
      return false;
    });
    if (found.length && !moving) {
      moving = true;
      var r = parse(call(function () { return A().moveDownloads(JSON.stringify(found.map(function (f) { return { path: f.path, system: f.system, title: f.title || '' }; }))); }, ''));
      moving = false;
      if (r && r.ok && r.moved > 0) {
        var left = pendList().filter(function (p) { return !used.some(function (u) { return u.name === p.name && u.system === p.system; }); }); put('zg_pending', JSON.stringify(left));
        var names = found.map(function (f) { return (f.title || f.name) + ' ← ' + sysAr(f.system); }).slice(0, 2).join('، '); found = []; say('اتنقلت ' + r.moved + ' لعبة: ' + names); afterDownload({ name: r.moved + ' لعبة' });
      }
      else if (r && !r.ok) say(L.errorText(r.error));
      found = [];
    }
    if (ask.length && !document.getElementById('delAsk')) askSystem(ask[0]);
    drawWatch();
  }
  function drawWatch() {
    watchBox.textContent = '';
    var head = el('div', 'zgSwRow'); head.appendChild(el('span', null, 'التقاط الألعاب من Downloads تلقائي'));
    var sw = el('button', 'sw' + (watchOn() ? ' on' : '')); sw.setAttribute('role', 'switch'); sw.setAttribute('aria-label', 'التقاط تلقائي من Downloads');
    sw.onclick = function () { put('zg_watch', watchOn() ? '0' : '1'); scan(); }; head.appendChild(sw); watchBox.appendChild(head);
    watchBox.appendChild(el('p', 'small', 'أي لعبة تنزّلها من المتصفح (ROM أو zip لجهاز واضح) بننقلها لفولدر جهازها وتظهر في مكتبتك.'));
    if (hintBox) {
      hintBox.textContent = ''; hintBox.hidden = !watchOn();
      if (watchOn()) {
        hintBox.appendChild(el('div', 'small', 'نزّلت لعبة من المتصفح؟ ارجع هنا وهنلاقيها وننقلها لفولدرها لوحدنا.'));
        if (!hasAccess() && !(A() && A().isPlay && A().isPlay())) { var p = el('button', 'zgGo', 'اسمح بالإذن (مرة واحدة)'); p.onclick = function () { call(function () { A().requestAutoAccess(); }); }; hintBox.appendChild(p); }
      }
    }
  }

  function build() {
    var gear = document.getElementById('gear');
    if (gear && gear.parentNode && !document.getElementById('zgLibBtn')) {
      btn = el('button', 'icon'); btn.id = 'zgLibBtn'; btn.innerHTML = ICON; btn.setAttribute('aria-label', 'المكتبة');
      btn.onclick = open; gear.parentNode.insertBefore(btn, gear);
    }
    overlay = el('div', 'overlay'); overlay.id = 'zgLib'; overlay.hidden = true;
    var panel = el('div', 'panel sheetP');
    var head = el('div', 'panelHead sticky'); head.appendChild(el('h2', null, 'المكتبة'));
    var close = el('button', 'icon', '✕'); close.setAttribute('aria-label', 'قفل'); close.onclick = function () { overlay.hidden = true; };
    head.appendChild(close); panel.appendChild(head);
    msgLine = el('p', 'small warn'); msgLine.hidden = true; panel.appendChild(msgLine);

    panel.appendChild(el('p', 'small', 'دوس "حمّل": الألعاب الحرة بتتحمّل جوه التطبيق، والباقي بيفتح صفحة التحميل على موقعك.'));
    hintBox = el('div', 'zgHint'); hintBox.hidden = true; panel.appendChild(hintBox);
    dlBox = el('div', 'zgJobs'); dlBox.hidden = true; panel.appendChild(dlBox);
    filterSel = el('select', 'zgSel'); var all = el('option', null, 'كل الأجهزة'); all.value = ''; filterSel.appendChild(all);
    L.SYSTEM_IDS.concat(L.WEB_ONLY).forEach(function (id) { var o = el('option', null, sysAr(id)); o.value = id; filterSel.appendChild(o); });
    filterSel.onchange = function () { filter = filterSel.value; drawList(); };
    panel.appendChild(filterSel);
    genreSel = el('select', 'zgSel'); var allg = el('option', null, 'كل الأنواع'); allg.value = ''; genreSel.appendChild(allg);
    Object.keys(L.GENRES).forEach(function (id) { if (id === 'other') return; var o = el('option', null, L.GENRES[id]); o.value = id; genreSel.appendChild(o); });
    genreSel.onchange = function () { genreFilter = genreSel.value; drawList(); };
    panel.appendChild(genreSel);
    listBox = el('div', 'zgLibList'); panel.appendChild(listBox);

    // ---- متقدم: كل حاجة تانية بره الشاشة الأساسية ----
    var adv = el('details', 'zgAdv'); adv.appendChild(el('summary', null, 'متقدم'));
    adv.appendChild(el('h3', 'sec', 'حمّل من رابط'));
    adv.appendChild(el('p', 'small', 'الصق رابط مباشر للعبة بتاعتك. التطبيق بيحدد الجهاز من امتداد الملف، ولو مش واضح بتختار انت. التطبيق مبيفحصش الملف، فحمّل من مصدر انت واثق فيه.'));
    urlIn = el('input'); urlIn.type = 'url'; urlIn.dir = 'ltr'; urlIn.placeholder = 'https://...'; urlIn.id = 'zgLibUrl'; urlIn.setAttribute('aria-label', 'رابط اللعبة');
    adv.appendChild(urlIn);
    var line = el('div', 'zgLine'); sysSel = sysPicker('الجهاز: تلقائي'); line.appendChild(sysSel);
    var go = el('button', 'zgGo', 'حمّل'); go.id = 'zgLibGo'; go.onclick = pasteGo; line.appendChild(go); adv.appendChild(line);
    watchBox = el('div', 'zgWatch'); adv.appendChild(watchBox);
    adv.appendChild(el('h3', 'sec', 'كتالوجك'));
    adv.appendChild(el('p', 'small', 'لو عندك كتالوج JSON بروابط بتاعتك: اكتب رابطه هنا، أو عدّل ملف catalog.json في فولدر ZamanGames. التطبيق نفسه مفيهوش أي روابط غير الألعاب الحرة اللي فوق.'));
    catIn = el('input'); catIn.type = 'url'; catIn.dir = 'ltr'; catIn.placeholder = 'https://...'; catIn.id = 'zgCatUrl'; catIn.value = get('zg_cat_url', ''); catIn.setAttribute('aria-label', 'رابط الكتالوج');
    adv.appendChild(catIn);
    var row = el('div', 'zgLine');
    var up = el('button', 'zgMini', 'حدّث الكتالوج');
    up.onclick = function () { var u = catIn.value.trim(); put('zg_cat_url', u); if (!u) { say('اكتب رابط الكتالوج الأول.'); return; } if (!L.validUrl(u)) { say(L.errorText('bad_link')); return; } say('بنحدّث...'); call(function () { A().fetchCatalog(u); }); };
    var tp = el('button', 'zgMini', 'اعمل ملف كتالوج أملاه');
    tp.onclick = function () {
      var p = call(function () { return A().writeCatalogTemplate(JSON.stringify({ version: 1, games: games.map(function (g) { return { id: g.id, name: g.name, system: g.system, info: g.info, cover: g.cover, url: g.url }; }) })); }, '');
      say(p ? 'اتعمل الملف: ' + p + ' . املا خانة url وافتح المكتبة تاني.' : 'محتاج صلاحية الملفات الأول.');
    };
    row.appendChild(up); row.appendChild(tp); adv.appendChild(row);
    advList = el('div', 'zgLibList'); adv.appendChild(advList);
    panel.appendChild(adv);

    overlay.appendChild(panel);
    (document.body || document.documentElement).appendChild(overlay);
  }

  function open() { loadGames(); drawList(); drawJobs(); scan(); overlay.hidden = false; var u = get('zg_cat_url', ''); if (u && L.validUrl(u)) call(function () { A().fetchCatalog(u); }); }
  function isOpen() { return !!overlay && !overlay.hidden; }
  function close() { if (overlay) overlay.hidden = true; }

  function init(a) {
    app = a; L = root.ZG_library;
    if (!L) return;
    build(); loadGames(); drawList(); drawWatch();
    document.addEventListener('visibilitychange', function () { if (!document.hidden) scan(); });
    scan();
  }

  root.ZG_libUI = { init: init, onEvent: onEvent, isOpen: isOpen, close: close, open: open };
})(typeof window !== 'undefined' ? window : this);
