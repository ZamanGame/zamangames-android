(function () {
  'use strict';
  var B = window.ZGMenu, S = {}, tab = 0;
  function $(i) { return document.getElementById(i); }
  function call(f, d) { try { return f(); } catch (e) { return d; } }
  function say(t) { $('msg').textContent = t || ''; }
  function load() { try { S = JSON.parse(B.state()); } catch (e) { S = {}; } }
  function seg(host, label, key, opts) {
    var h = document.createElement('h2'); h.textContent = label; host.appendChild(h);
    var row = document.createElement('div'); row.className = 'seg';
    opts.forEach(function (o) {
      var b = document.createElement('button'); b.textContent = o[1]; b.className = String(S[key]) === o[0] ? 'on' : '';
      b.onclick = function () { call(function () { B.set(key, o[0]); }); load(); if (/^(quality|filter|batt)$/.test(key)) say('هتتطبق لما تفتح اللعبة تاني.'); draw(); };
      row.appendChild(b);
    });
    host.appendChild(row);
  }
  function draw() {
    ['t0', 't1', 't2'].forEach(function (id, i) { $(id).hidden = i !== tab; });
    [].forEach.call($('tabs').children, function (b) { b.className = +b.getAttribute('data-t') === tab ? 'on' : ''; });
    var s1 = $('t1'), s2 = $('t2'); s1.textContent = ''; s2.textContent = '';
    seg(s1, 'شكل الشاشة', 'shape', [['fill', 'ملء الشاشة'], ['orig', 'الأصلي'], ['43', '4:3']]);
    seg(s1, 'اتجاه الشاشة', 'orient', [['auto', 'تلقائي'], ['land', 'عرضي'], ['port', 'طولي']]);
    seg(s1, 'وضوح الصورة', 'quality', [['', 'زي الإعدادات'], ['low', 'خفيف'], ['balanced', 'متوسط'], ['high', 'عالي']]);
    seg(s1, 'فلتر الشكل', 'filter', [['', 'تلقائي'], ['off', 'عادي'], ['sharp', 'حاد']]);
    seg(s1, 'توفير البطارية', 'batt', [['0', 'مقفول'], ['1', 'شغّال']]);
    if (S.modes && S.modes.length > 1) seg(s2, 'نوع التحكم', 'mode', S.modes.map(function (m) { return [m, { dpad: 'أسهم', analog: 'عصا', both: 'أسهم + عصا' }[m] || m]; }));
    if (S.modes && S.modes.length > 1) seg(s2, 'الاختيار ده يتحفظ', 'scope', [['sys', 'لكل النظام'], ['game', 'للعبة دي بس']]);
    seg(s2, 'مكان الأسهم', 'swap', [['l', 'شمال'], ['r', 'يمين']]);
    seg(s2, 'الاهتزاز عند اللمس', 'haptics', [['1', 'شغّال'], ['0', 'مقفول']]);
    var e = document.createElement('button'); e.className = 'big'; e.textContent = 'عدّل الأزرار (حرّك، كبّر، اخفي)'; e.onclick = function () { call(function () { B.action('edit'); }); }; s2.appendChild(e);
    var jb = document.createElement('button'); jb.className = 'big'; jb.textContent = 'ظبّط أزرار الجويستيك الخارجي'; jb.onclick = function () { call(function () { B.action('bind'); }); }; s2.appendChild(jb);
    var slots = (S.slots || []);
    [['save', true], ['load', false]].forEach(function (p) {
      var host = $(p[0]); host.textContent = '';
      for (var i = 1; i <= 4; i++) (function (n) {
        var b = document.createElement('button'), has = slots.indexOf(n) >= 0;
        b.textContent = has ? n + ' \u2713' : String(n); b.disabled = !p[1] && !has;
        b.onclick = function () { var ok = call(function () { return B.slot(n, p[1]); }, false); say(ok ? (p[1] ? 'اتحفظت في خانة ' + n : 'رجعنا لخانة ' + n) : 'معرفتش أكمل العملية.'); load(); draw(); };
        host.appendChild(b);
      })(i);
    });
  }
  function ask(t, yes) { $('askT').textContent = t; $('ask').hidden = false; $('askY').onclick = function () { $('ask').hidden = true; yes(); }; $('askN').onclick = function () { $('ask').hidden = true; }; }
  [].forEach.call($('tabs').children, function (b) { b.onclick = function () { tab = +b.getAttribute('data-t'); draw(); }; });
  $('resume').onclick = function () { call(function () { B.action('resume'); }); };
  $('old').onclick = function () { call(function () { B.action('old'); }); };
  $('exit').onclick = function () { call(function () { B.action('exit'); }); };
  $('shot').onclick = function () { call(function () { B.action('shot'); }); };
  $('qs').onclick = function () { var ok = call(function () { return B.slot(1, true); }, false); say(ok ? 'اتحفظت في خانة 1' : 'معرفتش أحفظ.'); load(); draw(); };
  $('rst').onclick = function () { ask('تبدأ اللعبة من الأول؟ اللي لعبته من غير حفظ هيضيع.', function () { call(function () { B.action('reset'); }); }); };
  load(); draw();
})();
