// واجهة البحث: خانة مكتوبة دايماً + زرار مايك بيشتغل لو أندرويد فيه بحث صوتي.
// بيتربط بـ app.js عن طريق window.ZG_app (state/render/say) ومفيش أي تعديل في index.html.
(function (root) {
  'use strict';

  var app = null, row = null, input = null, mic = null, empty = null, visible = false, count = 0;

  function el(tag, cls, text) { var e = document.createElement(tag); if (cls) e.className = cls; if (text !== undefined) e.textContent = text; return e; }

  var MIC_SVG = '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><rect x="9" y="2.5" width="6" height="11" rx="3"/><path d="M5.5 11a6.5 6.5 0 0 0 13 0"/><line x1="12" y1="17.5" x2="12" y2="21"/></svg>';

  function build() {
    row = el('div', 'zgSearch'); row.id = 'zgSearchRow'; row.hidden = true;
    input = el('input'); input.id = 'zgSearchInput';
    input.type = 'search';
    input.placeholder = 'دوّر على لعبة...';
    input.setAttribute('aria-label', 'دوّر على لعبة');
    input.oninput = function () { app.state.query = input.value; app.render(); };
    mic = el('button', 'zgMic'); mic.id = 'zgVoiceBtn'; mic.type = 'button';
    mic.innerHTML = MIC_SVG;
    mic.setAttribute('aria-label', 'دوّر بالصوت');
    mic.onclick = function () {
      try {
        if (app.A && app.A.startVoiceSearch && app.A.startVoiceSearch()) app.say('اتكلم دلوقتي...');
        else app.say('البحث بالصوت مش موجود على الموبايل ده. اكتب اسم اللعبة.');
      } catch (e) { app.say('البحث بالصوت مش موجود على الموبايل ده. اكتب اسم اللعبة.'); }
    };
    empty = el('p', 'small zgEmpty', 'مفيش لعبة بالاسم ده. جرّب اسم تاني.'); empty.id = 'zgSearchEmpty'; empty.hidden = true;
    row.appendChild(input); row.appendChild(mic);
    var chips = document.getElementById('chips');
    if (chips && chips.parentNode) {
      chips.parentNode.insertBefore(row, chips);
      chips.parentNode.insertBefore(empty, chips);
    } else {
      var main = document.getElementsByTagName('main')[0] || document.body;
      main.appendChild(row); main.appendChild(empty);
    }
    // زرار المايك بيظهر بس لو فيه recognizer على الجهاز.
    var can = false;
    try { can = !!(app.A && app.A.voiceSearchAvailable && app.A.voiceSearchAvailable()); } catch (e) { can = false; }
    mic.hidden = !can;
  }

  // نتيجة البحث الصوتي بتوصل من Bridge عن طريق onZamanEvent('voice', data).
  function onVoice(d) {
    if (!d || !d.ok) {
      var err = d && d.error;
      if (err === 'cancelled') return;                       // المستخدم رجع بنفسه، مفيش رسالة
      if (err === 'no_recognizer') { if (mic) mic.hidden = true; app.say('البحث بالصوت مش موجود على الموبايل ده. اكتب اسم اللعبة.'); }
      else app.say('مسمعتش الاسم كويس. جرّب تاني أو اكتبه.');
      return;
    }
    var text = String(d.text || '').trim();
    if (!text) { app.say('مسمعتش الاسم كويس. جرّب تاني أو اكتبه.'); return; }
    input.value = text;
    app.state.query = text;
    app.say('سمعتك: ' + text);
    app.render();
  }

  // app.js بينده onRender في آخر render: visible=false يخفي الخانة في شاشات البداية.
  function onRender(v, shownCount) {
    visible = v; count = shownCount || 0;
    if (!row) return;
    row.hidden = !v;
    var q = app && app.state.query;
    empty.hidden = !(v && q && count === 0);
  }

  var api = {
    onVoice: onVoice,
    onRender: onRender,
    init: function (a) { app = a; if (typeof document !== 'undefined' && document.getElementById) build(); }
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.ZG_searchUI = api;
})(typeof window !== 'undefined' ? window : this);
