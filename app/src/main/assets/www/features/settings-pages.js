(function () {
  function $(i) { return document.getElementById(i); }
  var sheet = $('sheet'); if (!sheet) return;
  function page(id) {
    var ps = sheet.querySelectorAll('.setPage'), i;
    for (i = 0; i < ps.length; i++) ps[i].hidden = (ps[i].id !== id);
    $('setRoot').hidden = !!id;
    var p = sheet.querySelector('.panel'); if (p) p.scrollTop = 0;
    var h = sheet.querySelector('.panelHead h2'); if (h) h.textContent = 'الإعدادات';
    sheet.querySelector('.panelHead').style.display = id ? 'none' : '';
  }
  function on(prefix, keys, names) {
    for (var i = 0; i < keys.length; i++) { var b = $(prefix + keys[i]); if (b && b.className.indexOf('on') >= 0) return names[i]; }
    return '';
  }
  function sw(id) { var b = $(id); return !!b && b.className.indexOf('on') >= 0; }
  function set(id, t) { var e = $(id); if (e) e.textContent = t; }
  function refresh() {
    var q = on('q_', ['low', 'balanced', 'high'], ['وضوح خفيف', 'وضوح متوسط', 'وضوح عالي']);
    var s = on('shape_', ['full', 'orig', '43'], ['ملء الشاشة', 'الشكل الأصلي', '4:3']);
    set('sub_screen', [q, s].filter(Boolean).join(' · '));
    var k = on('skin_', ['modern', 'classic', 'minimal'], ['شكل PS4', 'كلاسيك', 'بسيط']);
    set('sub_pad', [k, sw('haptics') ? 'الاهتزاز شغّال' : 'الاهتزاز مقفول'].filter(Boolean).join(' · '));
    set('sub_games', (sw('resumeSw') ? 'كمّل تلقائي شغّال' : 'كمّل تلقائي مقفول') + ' · فولدر ZamanGames');
    var v = $('verSet'); var m = v ? v.textContent.match(/\d+\.\d+\.\d+/) : null; set('sub_upd', m ? 'نسختك ' + m[0] : 'افحص آخر نسخة');
  }
  sheet.addEventListener('click', function (e) {
    var t = e.target, r = t.closest ? t.closest('.srow') : null;
    if (r && r.id === 'aboutRow') { $('aboutBtn').click(); return; }
    if (r) { page(r.getAttribute('data-page')); return; }
    if (t.closest && t.closest('.pgBack')) { page(''); refresh(); return; }
    setTimeout(refresh, 60);
  });
  new MutationObserver(function () { if (!sheet.hidden) { page(''); refresh(); setTimeout(refresh, 300); } }).observe(sheet, { attributes: true, attributeFilter: ['hidden'] });
  window.ZG_settingsBack = function () { if ($('setRoot') && $('setRoot').hidden) { page(''); refresh(); return true; } return false; };
  // aria-checked على المفاتيح يتحدّث مع حالتها
  (function () {
    var sws = document.querySelectorAll('.sw[role="switch"]');
    function sync(b) { b.setAttribute('aria-checked', b.className.indexOf('on') >= 0 ? 'true' : 'false'); }
    var mo = new MutationObserver(function (ms) { ms.forEach(function (m) { sync(m.target); }); });
    for (var i = 0; i < sws.length; i++) { sync(sws[i]); mo.observe(sws[i], { attributes: true, attributeFilter: ['class'] }); }
  })();

  // ---- بحث في أسماء الإعدادات: يلاقي الإعداد ويفتح صفحته ----
  (function () {
    var si = $('setSearch'), sx = $('setSearchX'), hits = $('setHits'), root = $('setRoot');
    if (!si || !sx || !hits || !root) return;
    function norm(t) {
      return String(t || '').replace(/[\u064B-\u0652\u0670\u0640]/g, '')
        .replace(/[\u0623\u0625\u0622\u0671]/g, '\u0627').replace(/\u0629/g, '\u0647').replace(/\u0649/g, '\u064A')
        .replace(/[^\u0621-\u064A0-9a-zA-Z ]+/g, ' ').replace(/\s+/g, ' ').trim().toLowerCase();
    }
    var INDEX = [];
    (function build() {
      var rows = root.querySelectorAll('.srow[data-page]'), i;
      for (i = 0; i < rows.length; i++) INDEX.push({ page: rows[i].getAttribute('data-page'), label: (rows[i].querySelector('b') || {}).textContent || '', where: 'قسم', el: null });
      var pages = sheet.querySelectorAll('.setPage'), p;
      for (p = 0; p < pages.length; p++) {
        var title = (pages[p].querySelector('h2') || {}).textContent || '';
        var items = pages[p].querySelectorAll('.set'), k;
        for (k = 0; k < items.length; k++) {
          var l = items[k].querySelector('.lbl');
          if (l) INDEX.push({ page: pages[p].id, label: l.textContent, where: title, el: items[k] });
        }
      }
      for (i = 0; i < INDEX.length; i++) INDEX[i].q = norm(INDEX[i].label);
    })();
    function render() {
      var q = norm(si.value), list = [], i;
      if (q.length < 2) { hits.hidden = true; hits.innerHTML = ''; root.classList.remove('searching'); sx.hidden = true; return; }
      sx.hidden = false;
      for (i = 0; i < INDEX.length; i++) if (INDEX[i].q.indexOf(q) >= 0) list.push(i);
      root.classList.add('searching');
      hits.hidden = false;
      if (!list.length) { hits.innerHTML = '<div class="setHitEmpty">مفيش إعداد بالاسم ده.</div>'; return; }
      var html = '';
      for (i = 0; i < list.length && i < 12; i++) {
        var it = INDEX[list[i]];
        html += '<button class="srow" data-goto="' + it.page + '" data-hit="' + list[i] + '"><span class="st"><b>' + it.label + '</b><small>' + it.where + '</small></span><span class="chev">&#8249;</span></button>';
      }
      hits.innerHTML = '<div class="scard">' + html + '</div>';
    }
    si.addEventListener('input', render);
    si.addEventListener('keydown', function (e) { if (e.key === 'Escape') { si.value = ''; render(); } });
    sx.addEventListener('click', function () { si.value = ''; render(); si.focus(); });
    hits.addEventListener('click', function (e) {
      var b = e.target.closest ? e.target.closest('[data-goto]') : null;
      if (!b) return;
      var it = INDEX[parseInt(b.getAttribute('data-hit'), 10)];
      page(b.getAttribute('data-goto'));
      if (it && it.el) setTimeout(function () {
        try { it.el.scrollIntoView({ block: 'center' }); } catch (x) { }
        it.el.classList.add('flash');
        setTimeout(function () { it.el.classList.remove('flash'); }, 1500);
      }, 60);
      si.value = ''; render();
    });
  })();
  page(''); refresh();
})();
