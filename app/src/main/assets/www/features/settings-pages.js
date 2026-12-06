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
  page(''); refresh();
})();
