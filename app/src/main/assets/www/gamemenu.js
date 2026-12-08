(function () {
  'use strict';
  var B = window.ZGMenu, S = {}, tab = 0, slotBusy = false;
  function $(i) { return document.getElementById(i); }
  function call(f, d) { try { return f(); } catch (e) { return d; } }
  function say(t) { $('msg').textContent = t || ''; }
  function load() { try { S = JSON.parse(B.state()); } catch (e) { S = {}; } }
  function seg(host, label, key, opts) {
    var h = document.createElement('h2'); h.textContent = label; host.appendChild(h);
    var row = document.createElement('div'); row.className = 'seg';
    opts.forEach(function (o) {
      var b = document.createElement('button'); b.textContent = o[1]; b.className = String(S[key]) === o[0] ? 'on' : '';
      b.onclick = function () { call(function () { B.set(key, o[0]); }); S[key] = o[0]; if (/^(quality|filter|batt|profile|audioq|waitguard|gsthread|eespeed)$/.test(key)) say('هتتطبق لما تفتح اللعبة تاني.'); draw(); };
      row.appendChild(b);
    });
    host.appendChild(row);
  }
  function draw() {
    ['t0', 't1', 't2'].forEach(function (id, i) { $(id).hidden = i !== tab; });
    [].forEach.call($('tabs').children, function (b) { b.className = +b.getAttribute('data-t') === tab ? 'on' : ''; });
    $('plog').hidden = !S.ps2;
    var s1 = $('t1'), s2 = $('t2'); s1.textContent = ''; s2.textContent = '';
    if(S.ps2) seg(s1, 'حماية انتظار PS2', 'waitguard', [['1', 'شغّالة'], ['0', 'متوافق']]);
    if(S.ps2) seg(s1, 'تجميع الصوت PS2', 'audioq', [['1', 'شغّال'], ['0', 'متوافق']]);
    if(S.ps2) seg(s1, 'تسريع رسم PS2 (threading)', 'gsthread', [['1', 'شغّال'], ['0', 'زي الحالي']]);
    if(S.ps2) { seg(s1, 'سرعة المعالج (تجريبي)', 'eespeed', [['100%', 'عادي'], ['85%', '85%'], ['70%', '70%'], ['55%', '55%']]); var en = document.createElement('p'); en.style.cssText = 'font-size:12px;opacity:.8;margin:4px 2px 10px;line-height:1.5'; en.textContent = 'أسرع على بعض الألعاب، لكن ممكن لعبة تتكسر. للعبة دي بس.'; s1.appendChild(en); }
    if (S.ps2) { var bh = document.createElement('h2'); bh.textContent = 'قياس الأداء'; s1.appendChild(bh);
      var bRow = document.createElement('div'); bRow.className = 'seg';
      var bb = document.createElement('button'); bb.textContent = String(S.bench) === '1' ? 'ابعت القياس' : 'جرّب الأداء';
      bb.className = String(S.bench) === '1' ? 'on' : '';
      bb.onclick = function () {
        var running = String(S.bench) === '1';
        call(function () { B.set('bench', running ? '0' : '1'); });
        if (!running) { load(); draw(); say('القياس بدأ. اقفل القائمة والعب دقيقتين، وبعدين ارجع اضغط «ابعت القياس».'); try { if (B.close) B.close(); } catch (e) { } return; }
        load(); draw();
      };
      bRow.appendChild(bb); s1.appendChild(bRow);
      var bq = document.createElement('p'); bq.style.cssText = 'font-size:12px;opacity:.8;margin:4px 2px 10px;line-height:1.5';
      bq.textContent = 'بيقسّم القياس جزئين: أول 60 ثانية (تسخين) وآخر 60 ثانية (الحالة الثابتة)، وبيعرض متوسط الإطارات وأدنى 1% والفريمات الساقطة والاختناق، وبعدها انت اللي تقرر تبعته ولا لأ.';
      s1.appendChild(bq); }
    seg(s1, 'عداد الأداء', 'perf', [['0', 'مقفول'], ['1', 'شغّال']]);
    seg(s1, 'شكل الشاشة', 'shape', [['fill', 'ملء الشاشة'], ['orig', 'الأصلي'], ['43', '4:3']]);
    seg(s1, 'اتجاه الشاشة', 'orient', [['auto', 'تلقائي'], ['land', 'عرضي'], ['port', 'طولي']]);
    seg(s1, 'وضوح الصورة', 'quality', [['', 'زي الإعدادات'], ['low', 'خفيف'], ['balanced', 'متوسط'], ['high', 'عالي']]);
    if (S.ps2) { var pn = document.createElement('p'); pn.className = 'ps2note'; pn.style.cssText = 'font-size:12px;opacity:.75;margin:4px 2px 10px;line-height:1.5';
      pn.textContent = 'PS2 تجريبي: السرعة بتختلف من لعبة للتانية ومن موبايل للتاني. الوضوح هنا بيبدّل 1x و2x بس، وده مش بيزوّد السرعة لو اللعبة بطيئة من المعالج. على موبايل متوسط زي A15 الألعاب التقيلة (سباقات، كورة) ممكن تفضل تحت 30 إطار.';
      s1.appendChild(pn);
      var gf = String(S.gfile || '').toLowerCase().replace(/[^a-z0-9]/g, ''), ex = '';
      if (gf.indexOf('needforspeedunderground2') >= 0 || gf.indexOf('nfsu2') >= 0) ex = '10 إلى 14 إطار في الثانية';
      else if (gf.indexOf('proevolutionsoccer2014') >= 0 || gf.indexOf('pes2014') >= 0) ex = 'حوالي 23 إطار في الثانية (الوسيط)';
      if (ex) { var pe = document.createElement('p'); pe.className = 'ps2expect'; pe.style.cssText = 'font-size:12px;margin:0 2px 10px;line-height:1.5;opacity:.9';
        pe.textContent = 'الأداء المتوقع: ' + ex + '. ده قياس فعلي على Galaxy A15 وممكن يختلف على موبايلك.'; s1.appendChild(pe); } }
    seg(s1, 'فلتر الشكل', 'filter', [['', 'تلقائي'], ['off', 'عادي'], ['sharp', 'حاد']]);
    seg(s1, 'بروفايل اللعبة التلقائي', 'profile', [['1', 'شغّال'], ['0', 'مقفول']]);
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
        b.textContent = String(n); if (has) b.insertAdjacentHTML('beforeend', ' <svg class="ck" viewBox="0 0 24 24" aria-hidden="true"><path d="M4 13l5 5L20 6"/></svg>'); b.disabled = !p[1] && !has;
        b.onclick = function () { requestSlot(n, p[1]); };
        host.appendChild(b);
      })(i);
    });
  }
  function ask(t, yes) { $('askT').textContent = t; $('ask').hidden = false; $('askY').onclick = function () { $('ask').hidden = true; yes(); }; $('askN').onclick = function () { $('ask').hidden = true; }; }
  [].forEach.call($('tabs').children, function (b) { b.onclick = function () { tab = +b.getAttribute('data-t'); draw(); }; });
  $('resume').onclick = function () { call(function () { B.action('resume'); }); };
  $('exit').onclick = function () { call(function () { B.action('exit'); }); };
  $('plog').onclick = function () { call(function () { B.action('perflog'); }); say('جاري تجهيز السجل...'); };
  $('shot').onclick = function () { call(function () { B.action('shot'); }); };
  $('qs').onclick = function () { requestSlot(1, true); };
  $('rst').onclick = function () { ask('تبدأ اللعبة من الأول؟ اللي لعبته من غير حفظ هيضيع.', function () { call(function () { B.action('reset'); }); }); };
  function requestSlot(n, save) {
    if (slotBusy) return;
    slotBusy = true; say(save ? 'بنحفظ...' : 'بنرجّع الحفظ...');
    try { B.slot(n, save); } catch (e) { slotBusy = false; say('معرفتش أبدأ العملية.'); }
  }
  window.ZGMenuSlotDone = function (n, save, ok) {
    slotBusy = false;
    say(ok ? (save ? 'اتحفظت في خانة ' + n : 'رجعنا لخانة ' + n) : 'معرفتش أكمل العملية.'); load(); draw();
  };
  window.ZGMenuSaved = function (state) { S = state; draw(); };
  load(); draw();
})();
