// شرح أزرار التحكم: جولة قصيرة أول مرة المكتبة تظهر، وبتتعاد من زرار في الإعدادات.
// الحالة (اتشاف ولا لأ) منفصلة وقابلة للاختبار بـ node عن طريق withStore.
(function (root) {
  'use strict';

  var SEEN_KEY = 'zg.tutorialSeen.v1';

  // رسمة يد التحكم (اتجاه لاتيني عمداً: الأسهم شمال والأزرار يمين زي أي يد).
  var ART_HEAD = '<svg viewBox="0 0 260 120" width="100%" height="120" dir="ltr" aria-hidden="true">';
  var ART = [
    ART_HEAD +
      '<rect x="8" y="10" width="244" height="100" rx="24" fill="#0c2a55" stroke="#1d4478"/>' +
      '<g fill="#8fc1ea">' +
      '<rect x="38" y="52" width="54" height="18" rx="6"/><rect x="56" y="34" width="18" height="54" rx="6"/>' +
      '</g>' +
      '<g fill="#e8edf4" font-size="11" font-family="sans-serif">' +
      '<text x="65" y="28" text-anchor="middle">&#9650;</text><text x="65" y="106" text-anchor="middle">&#9660;</text>' +
      '<text x="30" y="65" text-anchor="middle">&#9664;</text><text x="102" y="65" text-anchor="middle">&#9654;</text></g>' +
      '<g stroke="#4a74c2" fill="none" stroke-width="3"><circle cx="190" cy="60" r="26"/>' +
      '<line x1="190" y1="60" x2="205" y2="45"/><circle cx="205" cy="45" r="4" fill="#4a74c2"/></g>' +
      '<text x="190" y="105" text-anchor="middle" fill="#9db6d3" font-size="11" font-family="sans-serif">analog</text>' +
      '</svg>',
    ART_HEAD +
      '<rect x="8" y="10" width="244" height="100" rx="24" fill="#0c2a55" stroke="#1d4478"/>' +
      '<g font-family="sans-serif" font-size="14" font-weight="bold" text-anchor="middle">' +
      '<circle cx="170" cy="38" r="16" fill="#0465a6"/><text x="170" y="43" fill="#fff">X</text>' +
      '<circle cx="146" cy="60" r="16" fill="#0465a6"/><text x="146" y="65" fill="#fff">Y</text>' +
      '<circle cx="194" cy="60" r="16" fill="#0465a6"/><text x="194" y="65" fill="#fff">A</text>' +
      '<circle cx="170" cy="82" r="16" fill="#0465a6"/><text x="170" y="87" fill="#fff">B</text></g>' +
      '<g fill="#0c2a55" stroke="#8fc1ea"><rect x="30" y="30" width="44" height="16" rx="8"/><rect x="30" y="74" width="44" height="16" rx="8"/></g>' +
      '<g fill="#8fc1ea" font-size="11" font-family="sans-serif" text-anchor="middle"><text x="52" y="42">L</text><text x="52" y="86">R</text></g>' +
      '</svg>',
    ART_HEAD +
      '<rect x="8" y="10" width="244" height="100" rx="24" fill="#0c2a55" stroke="#1d4478"/>' +
      '<g fill="#0c2a55" stroke="#8fc1ea"><rect x="85" y="46" width="42" height="14" rx="7"/><rect x="135" y="46" width="42" height="14" rx="7"/></g>' +
      '<g fill="#8fc1ea" font-size="9" font-family="sans-serif" text-anchor="middle"><text x="106" y="56">SELECT</text><text x="156" y="56">START</text></g>' +
      '<g><rect x="96" y="76" width="70" height="24" rx="12" fill="#0465a6"/>' +
      '<text x="131" y="92" text-anchor="middle" fill="#fff" font-size="11" font-family="sans-serif">&#10229; &#1585;&#1580;&#1608;&#1593;</text></g>' +
      '</svg>'
  ];

  var STEPS = [
    { title: 'أسهم الحركة', body: 'الأسهم اللي على الشمال بتحرّك بيها جوه اللعبة. في ألعاب زي بلايستيشن 1 ونينتندو 64 هتلاقي كمان عصا أنالوج تلف بيها بإيدك.', art: 0 },
    { title: 'أزرار الأفعال', body: 'الأزرار الكبيرة على اليمين هي أزرار اللعب: A وB وأحياناً X وY، زي النط والضرب حسب اللعبة. وأزرار L وR بتبقى في الأطراف.', art: 1 },
    { title: 'ستارت وقايمة الإيقاف', body: 'START بيبدأ اللعبة ويوقّفها. ولو دست زرار الرجوع بتاع الموبايل وأنت بتلعب، هتفتحلك قايمة فيها كمّل اللعب وتعديل أماكن الأزرار والخروج.', art: 2 }
  ];

  function seen(store) { try { return store.getItem(SEEN_KEY) === '1'; } catch (e) { return false; } }
  function markSeen(store) { try { store.setItem(SEEN_KEY, '1'); return true; } catch (e) { return false; } }

  function defaultStore() {
    try { if (typeof window !== 'undefined' && window.localStorage) return window.localStorage; } catch (e) { }
    var mem = {};
    return { getItem: function (k) { return k in mem ? mem[k] : null; }, setItem: function (k, v) { mem[k] = String(v); }, removeItem: function (k) { delete mem[k]; } };
  }

  // ---- الواجهة (DOM) ----
  var app = null, overlay = null, stepIdx = 0;

  function el(tag, cls, text) { var e = document.createElement(tag); if (cls) e.className = cls; if (text !== undefined) e.textContent = text; return e; }

  function build() {
    overlay = el('div', 'overlay zgTut'); overlay.hidden = true;
    var panel = el('div', 'panel');
    var head = el('div', 'panelHead');
    head.appendChild(el('h2', null, 'إزاي تلعب'));
    var close = el('button', 'icon', '✕'); close.setAttribute('aria-label', 'قفل');
    close.onclick = function () { finish(); };
    head.appendChild(close);
    panel.appendChild(head);
    var art = el('div', 'zgTutArt'); art.id = 'zgTutArt';
    var title = el('h3', 'zgTutTitle'); title.id = 'zgTutTitle';
    var body = el('p', 'zgTutBody'); body.id = 'zgTutBody';
    var dots = el('div', 'zgTutDots'); dots.id = 'zgTutDots';
    var next = el('button', 'primary', 'التالي'); next.id = 'zgTutNext';
    next.onclick = function () {
      if (stepIdx < STEPS.length - 1) { stepIdx++; draw(); }
      else finish();
    };
    var skip = el('button', 'link', 'تخطّي الشرح');
    skip.onclick = function () { finish(); };
    panel.appendChild(art); panel.appendChild(title); panel.appendChild(body); panel.appendChild(dots); panel.appendChild(next); panel.appendChild(skip);
    overlay.appendChild(panel);
    (document.body || document.documentElement).appendChild(overlay);
  }

  function draw() {
    if (!overlay) return;
    var s = STEPS[stepIdx];
    document.getElementById('zgTutArt').innerHTML = ART[s.art];
    document.getElementById('zgTutTitle').textContent = s.title;
    document.getElementById('zgTutBody').textContent = s.body;
    document.getElementById('zgTutNext').textContent = stepIdx < STEPS.length - 1 ? 'التالي' : 'تمام، يلا نلعب';
    var dots = document.getElementById('zgTutDots'); dots.textContent = '';
    for (var i = 0; i < STEPS.length; i++) dots.appendChild(el('i', i === stepIdx ? 'on' : ''));
  }

  function show() {
    if (!overlay) build();
    stepIdx = 0; draw();
    overlay.hidden = false;
  }

  function finish() { markSeen(defaultStore()); if (overlay) overlay.hidden = true; }
  function isOpen() { return !!(overlay && !overlay.hidden); }

  // زرار "شرح الأزرار" جوه مجموعة التحكم في الإعدادات (من غير تعديل index.html).
  function addSettingsEntry() {
    if (typeof document.querySelectorAll !== 'function') return;
    var pg = document.getElementById('pgPad');
    if (pg && !document.getElementById('zgTutAgain')) {
      var tb = el('button', 'item', 'شرح الأزرار من الأول');
      tb.id = 'zgTutAgain';
      tb.onclick = function () { var sh = document.getElementById('sheet'); if (sh) sh.hidden = true; show(); };
      pg.appendChild(tb);
      return;
    }
    var sums = document.querySelectorAll('#sheet .grp summary');
    for (var i = 0; i < sums.length; i++) {
      if (sums[i].textContent.indexOf('التحكم') >= 0) {
        var grp = sums[i].parentNode;
        if (grp && !document.getElementById('zgTutAgain')) {
          var b = el('button', 'item', 'شرح أزرار التحكم من الأول');
          b.id = 'zgTutAgain';
          b.onclick = function () { var sh = document.getElementById('sheet'); if (sh) sh.hidden = true; show(); };
          grp.appendChild(b);
        }
        return;
      }
    }
  }

  var api = {
    STEPS: STEPS,
    seen: function () { return seen(defaultStore()); },
    markSeen: function () { return markSeen(defaultStore()); },
    withStore: function (store) { return { seen: function () { return seen(store); }, markSeen: function () { return markSeen(store); } }; },
    show: show, close: function () { if (overlay) overlay.hidden = true; }, isOpen: isOpen,
    init: function (a) { app = a; addSettingsEntry(); }
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.ZG_tutorial = api;
})(typeof window !== 'undefined' ? window : this);
