// واجهة يوميات الذكريات: زرار 📖 جنب الإعدادات يفتح بانل فيه كل لعبة اتلعبت:
// امتى وكم مرة، وسطر واحد تكتبه لنفسك. كل حاجة محلية على الجهاز (localStorage بس).
(function (root) {
  'use strict';

  var app = null, overlay = null, listBox = null, btn = null;

  function el(tag, cls, text) { var e = document.createElement(tag); if (cls) e.className = cls; if (text !== undefined) e.textContent = text; return e; }

  // تاريخ بأرقام لاتينية وبالعربي: 28/11/2026، 9:05 م
  function fmt(iso) {
    var d = new Date(iso);
    if (isNaN(d.getTime())) return '';
    var h = d.getHours(), m = d.getMinutes(), ap = h < 12 ? 'ص' : 'م';
    h = h % 12 || 12;
    return d.getDate() + '/' + (d.getMonth() + 1) + '/' + d.getFullYear() + '، ' + h + ':' + (m < 10 ? '0' : '') + m + ' ' + ap;
  }

  function sysAr(id) {
    try {
      var s = app.S.SYSTEMS.filter(function (x) { return x.id === id; })[0];
      return s ? s.ar : id;
    } catch (e) { return id; }
  }

  var BOOK_SVG = '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 6c-2-1.5-5-2-8-2v14c3 0 6 .5 8 2 2-1.5 5-2 8-2V4c-3 0-6 .5-8 2z"/><line x1="12" y1="6" x2="12" y2="20"/></svg>';

  function build() {
    // زرار في الهيدر جنب الترس
    var gear = document.getElementById('gear');
    if (gear && gear.parentNode && !document.getElementById('zgMemBtn')) {
      btn = el('button', 'icon'); btn.id = 'zgMemBtn';
      btn.innerHTML = BOOK_SVG;
      btn.setAttribute('aria-label', 'ذكرياتي');
      if (!root.ZG_SHOW_MEMORIES) btn.hidden = true;   // m39: الشاشة مخفية من الواجهة بقرار المستخدم. الكود جاهز: ZG_SHOW_MEMORIES = true يرجّعها
      btn.onclick = open;
      gear.parentNode.insertBefore(btn, gear);
    }
    overlay = el('div', 'overlay'); overlay.id = 'zgMem'; overlay.hidden = true;
    var panel = el('div', 'panel sheetP');
    var head = el('div', 'panelHead sticky');
    head.appendChild(el('h2', null, 'ذكرياتي'));
    var close = el('button', 'icon', '✕'); close.setAttribute('aria-label', 'قفل');
    close.onclick = function () { overlay.hidden = true; };
    head.appendChild(close);
    panel.appendChild(head);
    panel.appendChild(el('p', 'small', 'كل مرة تلعب بنسجّلها هنا، وتقدر تكتب سطر يفتكرك بكل لعبة. كله متخزن على موبايلك بس.'));
    listBox = el('div'); listBox.id = 'zgMemList';
    panel.appendChild(listBox);
    overlay.appendChild(panel);
    (document.body || document.documentElement).appendChild(overlay);
  }

  function rowFor(entry) {
    var row = el('div', 'zgMemRow');
    var top = el('div', 'zgMemTop');
    top.appendChild(el('div', 'gname', entry.name));
    top.appendChild(el('div', 'gsub', sysAr(entry.system)));
    row.appendChild(top);
    var times = el('div', 'small');
    var n = entry.plays.length;
    times.textContent = 'لعبتها ' + n + (n === 1 ? ' مرة' : n === 2 ? ' مرتين' : ' مرات') + (entry.lastPlayed ? ' — آخر مرة ' + fmt(entry.lastPlayed) : '');
    row.appendChild(times);
    var ta = el('textarea'); ta.className = 'zgMemNote';
    ta.placeholder = 'اكتب سطر يفتكرك باللعبة دي...';
    ta.value = entry.note || '';
    ta.maxLength = 500; ta.rows = 2;
    row.appendChild(ta);
    var save = el('button', 'zgMemSave', 'احفظ السطر');
    save.type = 'button';
    save.onclick = function () {
      var game = { name: entry.name, system: entry.system, path: entry.key.split('|').slice(1).join('|') };
      var ok = root.ZG_memories ? api_setNote(game, ta.value) : false;
      app.say(ok ? 'اتحفظ السطر.' : 'معرفتش أحفظ. جرّب تاني.');
    };
    row.appendChild(save);
    return row;
  }

  function api_setNote(game, text) {
    return root.ZG_memories.setNote(game, text);
  }

  function open() {
    if (!overlay) build();
    draw();
    overlay.hidden = false;
  }

  function draw() {
    listBox.textContent = '';
    var entries = root.ZG_memories ? root.ZG_memories.list() : [];
    if (!entries.length) {
      listBox.appendChild(el('p', 'zgMemEmpty', 'لسه ما لعبتش حاجة. أول ما تلعب أي لعبة هتلاقيها هنا.'));
      return;
    }
    entries.forEach(function (e) { listBox.appendChild(rowFor(e)); });
  }

  var api = {
    open: open,
    close: function () { if (overlay) overlay.hidden = true; },
    isOpen: function () { return !!(overlay && !overlay.hidden); },
    init: function (a) { app = a; if (typeof document !== 'undefined' && document.getElementById) build(); }
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.ZG_memoriesUI = api;
})(typeof window !== 'undefined' ? window : this);
