(function () {
  var R = window.__res, calls = window.__calls;
  function $(i) { return document.getElementById(i); }
  function vis(e) { if (!e) return false; for (var n = e; n && n !== document.body; n = n.parentNode) { if (n.hidden || (n.style && n.style.display === 'none')) return false; } return true; }
  function byText(t, scope) { return [].slice.call((scope || document).querySelectorAll('button,.chip,.game,summary,.opt')).filter(function (b) { return b.textContent.indexOf(t) >= 0; })[0]; }
  function click(e) { if (e) e.click(); return !!e; }
  function last(name) { for (var i = calls.length - 1; i >= 0; i--) if (calls[i][0] === name) return calls[i][1]; return null; }
  function lastId() { return 'd' + calls.filter(function (c) { return c[0] === 'startDownload'; }).length; }
  function count(name) { return calls.filter(function (c) { return c[0] === name; }).length; }
  function ensureGames() { if (!document.querySelector('#games .game')) click(document.querySelector('.devCard')); }
  var steps = [];
  function T(name, fn) { steps.push([name, fn]); }
  function ok(name, pass, note) { R.push({ name: name, pass: !!pass, note: note || '' }); }
  T('شريط التنقل السفلي', function () { var nb = $('botNav'); var r = nb.getBoundingClientRect(); ok('الشريط السفلي ظاهر بـ4 أزرار', vis(nb) && nb.querySelectorAll('.navBtn').length === 4 && getComputedStyle(nb).position === 'fixed', 'أزرار=' + nb.querySelectorAll('.navBtn').length); click($('nav_lib')); ok('المكتبة: بتعرض كل الألعاب', document.querySelectorAll('#games .game').length >= 5); click($('nav_home')); ok('الرئيسية: بترجّع كروت الأجهزة', document.querySelectorAll('.devCard').length >= 3 && !document.querySelector('#games .game')); click($('nav_set')); ok('إعدادات: بتفتح الإعدادات', vis($('sheet'))); $('sheet').hidden = true; });
  T('نافذة التحديث في النص', function () { window.onZamanEvent('update', { newer: true, checked: true, name: '9.9', notes: '' }); var b = $('updBar'); var cs = getComputedStyle(b); ok('نافذة التحديث مودال في نص الشاشة وفوق الشريط', vis(b) && cs.position === 'fixed' && cs.alignItems === 'center' && cs.justifyContent === 'center'); click($('updLater')); ok('بعدين: بتقفل', !vis(b)); });
  function openClose(name, openFn, ovId, closeFn) {
    T(name + ': يفتح', function () { openFn(); ok(name + ': يفتح', vis($(ovId)) || document.querySelector('#' + ovId + ':not([hidden])'), ovId); });
    T(name + ': يقفل', function () { closeFn(); ok(name + ': يقفل', !vis($(ovId)) || $(ovId).hidden, ovId); });
  }
  T('كروت الأجهزة', function () { var c = document.querySelectorAll('.devCard').length, g = document.querySelectorAll('#games .game').length; ok('الرئيسية: كروت أجهزة وفيه صفر قايمة ألعاب', c >= 3 && g === 0, 'أجهزة=' + c + ' ألعاب=' + g); click(document.querySelector('.devCard')); var n = [].slice.call(document.querySelectorAll('.game')).filter(vis).length; ok('الضغط على جهاز بيفتح ألعابه (1 أو أكتر وأقل من 5)', n >= 1 && n < 5 && vis($('devBanner')), 'ظاهر=' + n); click(document.querySelector('.devBack')); ok('رجوع بيرجّع الرئيسية', document.querySelectorAll('.devCard').length >= 3 && !document.querySelector('#games .game'), ''); });
  T('البحث', function () { var i = $('zgSearchInput'); i.value = 'night'; i.oninput && i.oninput(); i.dispatchEvent(new Event('input')); var n = [].slice.call(document.querySelectorAll('.game')).filter(vis).length; ok('البحث "night" بيطلّع نتيجة واحدة', n === 1, 'ظاهر=' + n); i.value = ''; i.dispatchEvent(new Event('input')); });
  T('المايك', function () { var m = document.querySelector('#zgMicBtn,.zgMic,[aria-label*="صوت"]'); click(m); ok('زرار المايك بيبدأ البحث الصوتي (startVoiceSearch)', m && count('startVoiceSearch') >= 1, m ? '' : 'الزرار مش لاقيه'); window.onZamanEvent('voice', { ok: true, text: 'cave' }); var i = $('zgSearchInput'); ok('نتيجة الصوت بتتكتب في خانة البحث', i && /cave/.test(i.value), i && i.value); i.value = ''; i.dispatchEvent(new Event('input')); });
  T('تشغيل لعبة', function () { ensureGames(); var g = document.querySelector('.game'); click(g); var pre = vis($('pre')); var go = $('preGo'); if (pre) click(go); ok('الضغط على لعبة NES (مدمجة) بيشغّلها (launch أو playBuiltin)', (count('launch') + count('playBuiltin')) >= 1, 'pre=' + pre + ' launch=' + count('launch') + ' builtin=' + count('playBuiltin')); $('pre').hidden = true; });
  T('زرار "؟" حكاية اللعبة', function () { var q = document.querySelector('.ginfo'); click(q); var card = document.querySelector('#zgStory:not([hidden]),.storyCard,.overlay:not([hidden]):not(#about):not(#sheet)'); ok('زرار "؟" بيفتح كارت حكاية اللعبة', q && card, q ? '' : 'مش لاقي زرار'); document.querySelectorAll('.overlay').forEach(function (o) { o.hidden = true; }); });
  T('آلة الزمن', function () { var b = byText('آلة الزمن'); click(b); var o = document.querySelector('.overlay:not([hidden])'); ok('آلة الزمن بتفتح', b && o, ''); document.querySelectorAll('.overlay').forEach(function (x) { x.hidden = true; }); });
  T('لعبة النهارده', function () { var b = byText('لعبة النهارده'); click(b); var o = document.querySelector('.overlay:not([hidden])'); ok('لعبة النهارده بتفتح', b && o, ''); document.querySelectorAll('.overlay').forEach(function (x) { x.hidden = true; }); });
  T('ذكرياتي', function () { var b = $('zgMemBtn'); click(b); ok('ذكرياتي بتفتح', vis($('zgMem')), ''); $('zgMem').hidden = true; });
  T('الإعدادات والأقسام', function () { click($('gear')); var s = vis($('sheet')); var det = document.querySelectorAll('#sheet details'); var okAll = true; det.forEach(function (d) { d.open = true; d.open = false; }); ok('الإعدادات بتفتح وفيها أقسام (' + det.length + ')', s && det.length >= 3, ''); });
  T('أزرار الإعدادات بتنادي الـbridge', function () {
    var pairs = [['shape_orig', 'setShape'], ['q_low', 'setQuality'], ['skin_classic', 'setSkin'], ['haptics', 'setHaptics'], ['fpsSw', 'setFps']];
    pairs.forEach(function (p) { var e = $(p[0]); if (e) e.click(); ok('إعدادات: ' + p[0] + ' ← ' + p[1], e && count(p[1]) >= 1, e ? '' : 'مش موجود'); });
  });
  T('فحص التحديث ونسخ السجل', function () { click($('checkUpd')); ok('زرار "افحص التحديثات"', count('checkUpdate') >= 1); click($('sheet') && byText('سجل', $('sheet'))); });
  T('تحديث التطبيق جوه التطبيق', function () {
    window.onZamanEvent('update', { newer: true, checked: true, name: '0.45.0-alpha', notes: '' });
    ok('شريط التحديث ظاهر وزرار "حدّث دلوقتي"', vis($('updBar')) && /حدّث دلوقتي/.test($('updGo').textContent), $('updGo').textContent);
    click($('updGo')); ok('الضغط بيبدأ التحميل (startUpdate) من غير متصفح', count('startUpdate') >= 1 && count('openUpdate') === 0);
    window.onZamanEvent('upd', { state: 'start' }); window.onZamanEvent('upd', { state: 'progress', done: 5242880, total: 20971520 });
    ok('شريط التقدم: نسبة وحجم', /25%/.test($('updInfo').textContent) && /5\.0 MB/.test($('updInfo').textContent) && /20\.0 MB/.test($('updInfo').textContent) && $('updFill').style.width === '25%', $('updInfo').textContent);
    window.onZamanEvent('upd', { state: 'verifying' }); ok('رسالة التأكد من sha256', /sha256/.test($('updInfo').textContent));
    window.onZamanEvent('upd', { state: 'need_perm' }); ok('تلميح إذن "السماح من هذا المصدر" بالمصري', /السماح من هذا المصدر/.test($('updInfo').textContent) && /ثبّت دلوقتي/.test($('updGo').textContent));
    window.onZamanEvent('upd', { state: 'ready' }); click($('updGo')); ok('"ثبّت دلوقتي" بينادي installUpdate', count('installUpdate') >= 1);
    window.onZamanEvent('upd', { state: 'error', code: 'sha' }); ok('خطأ sha256 برسالة واضحة', /sha256/.test($('updInfo').textContent));
    $('updBar').hidden = true;
  });
  T('فولدرات الأجهزة وذكرياتي مخفية', function () {
    var fb = $('foldersBtn'); ok('زرار "فولدرات الأجهزة وجهّز المجلدات" في الإعدادات', !!fb);
    click(fb); var f = $('fldAsk'); ok('شاشة الفولدرات بتفتح بالمسار', !!f && /ZamanGames/.test(f.textContent), f ? '' : 'no');
    ok('فيها PS1 وPS2 وPSP', f && /PS1/.test(f.textContent) && /PS2/.test(f.textContent) && /PSP/.test(f.textContent));
    click(byText('جهّز المجلدات', f)); ok('"جهّز المجلدات" بينادي ensureFolders', count('ensureFolders') >= 1); if (f) f.remove();
    ok('زرار ذكرياتي مخفي من الواجهة', $('zgMemBtn') && $('zgMemBtn').hidden === true);
  });
  T('زرار تشغيل شرح الأزرار في الإعدادات', function () { var b = byText('شرح', $('sheet')); ok('زرار شرح أزرار التحكم موجود في الإعدادات', !!b); });
  T('About', function () { click($('aboutBtn')); var a = $('about'); var txt = a.textContent; ok('About بتفتح', vis(a)); ok('About: رقم الإصدار من الـbridge (versionName)', /0\.4\d\.0-alpha/.test($('verLine').textContent), $('verLine').textContent); ok('About: مفيش قسم رخص ولا MIT ولا BIOS', !/LibretroDroid|MIT|BIOS|الرخص/.test(txt)); ok('About: سطر الإهداء = تاجين + قلب + الاسمين', a.querySelectorAll('.lovel.fin .orn').length === 2 && a.querySelectorAll('.lovel.fin .ht').length === 1 && /سنا/.test(txt) && /عادل/.test(txt)); ok('About: السلوجان "ألعاب زمان في جيبك" مرة واحدة', (txt.match(/ألعاب زمان في جيبك/g) || []).length === 1); click($('aboutClose')); ok('About بتقفل', !vis(a)); });
  T('زرار تحديث المكتبة', function () {
    var b = $('refreshBtn'); ok('زرار التحديث موجود في الهيدر', !!b);
    if (b) { window.__rf = true; b.click(); ok('الضغط على التحديث بيعمل فحص جديد (startRefresh)', !!last('startRefresh'), 'no call'); ok('أثناء الفحص: رسالة بتفضل ظاهرة', /بدوّر/.test($('msg').textContent), $('msg').textContent); var st = window.ZG_app.state; window.onZamanEvent('folder', { ok: true, files: st.files, rootPath: st.rootPath, auto: true }); ok('بعد الفحص: نتيجة واضحة (مفيش جديد)', /مفيش ألعاب جديدة/.test($('msg').textContent), $('msg').textContent); window.__rf = false; }
  });
  T('المكتبة: تفتح', function () { click($('zgLibBtn')); ok('المكتبة بتفتح', vis($('zgLib'))); var gos = document.querySelectorAll('#zgLib .zgLibRow .zgGo'); ok('المكتبة: كل لعبة (709) ليها زرار "حمّل" واحد', gos.length === 709, 'عدد=' + gos.length); ok('"ضيف رابط" جنب كل لعبة من غير رابط (702) في الشاشة الرئيسية', document.querySelectorAll('#zgLib .zgAddBtn').length === 702, 'عدد=' + document.querySelectorAll('#zgLib .zgAddBtn').length); });
  T('المكتبة: حمّل بينادي startDownload بالرابط الصح', function () {
    var gos = document.querySelectorAll('#zgLib .zgLibRow .zgGo'); gos[0].click(); var a = last('startDownload');
    ok('حمّل ← startDownload(url, system, name)', a && /^https:\/\/github\.com\/.+\/releases\/download\//.test(a[0]) && a[1] === 'nes', JSON.stringify(a));
    window.onZamanEvent('dl', { id: lastId(), state: 'progress', name: 'thwaite.nes', system: 'nes', done: 5000, total: 20000 }); ok('شريط التقدم بيظهر 25%', /25%/.test($('zgLib').textContent));
    window.onZamanEvent('dl', { id: lastId(), state: 'done', name: 'thwaite.nes', system: 'nes', size: 20000 }); ok('بعد التحميل: رسالة نجاح + زرار بقى "حمّل تاني"', /اتحمّلت/.test($('zgLib').textContent) && /حمّل تاني/.test($('zgLib').textContent)); ok('بعد التحميل: التطبيق بيعمل فحص تاني للفولدرات (startRefresh)', count('startRefresh') >= 2, 'startRefresh=' + count('startRefresh'));
    gos = document.querySelectorAll('#zgLib .zgLibRow .zgGo'); gos[2].click(); window.onZamanEvent('dl', { id: lastId(), state: 'error', code: 'network', done: 1, total: 9 }); var rs = byText('كمّل', $('zgLib')); ok('لو النت قطع: زرار "كمّل"', !!rs); var before = count('startDownload'); click(rs); ok('"كمّل" بيعيد startDownload لنفس الرابط', count('startDownload') === before + 1);
    gos = document.querySelectorAll('#zgLib .zgLibRow .zgGo'); gos[3].click(); window.onZamanEvent('dl', { id: lastId(), state: 'error', code: 'http_404' }); ok('خطأ 404 رسالته بالعربي', /404/.test($('zgLib').textContent));
  });
  T('المكتبة: لعبة من غير رابط', function () {
    var rows = document.querySelectorAll('#zgLib .zgLibRow'); var row = null; for (var k = 0; k < rows.length; k++) if (rows[k].querySelector('.gname').textContent === 'Super Mario Bros.') row = rows[k];
    ok('لعبة مشهورة ظاهرة بالاسم والجهاز', !!row && /نينتندو|NES/.test(row.textContent));
    var go = row.querySelector('.zgGo'), sd = count('startDownload'); go.click(); var u = last('openUrl'); ok('"حمّل" من غير رابط بيفتح مكتبة موقعك بس (library.html?game=الاسم&system=الجهاز)', u && u[0] === 'https://zamangame.github.io/library.html?game=Super%20Mario%20Bros.&system=nes' && count('startDownload') === sd, JSON.stringify(u));
    click(row.querySelector('.zgAddBtn')); var inp = row.querySelector('.zgAdd input'); ok('"ضيف رابط" بيفتح خانة اللصق', !!inp);
    inp.value = 'https://example.test/smb.nes'; click(byText('احفظ', row)); var sv = last('saveLinks'); ok('الرابط اتحفظ دايم (saveLinks)', sv && /smb\.nes/.test(sv[0]), JSON.stringify(sv));
    rows = document.querySelectorAll('#zgLib .zgLibRow'); row = null; for (k = 0; k < rows.length; k++) if (rows[k].querySelector('.gname').textContent === 'Super Mario Bros.') row = rows[k];
    ok('بعد اللصق: مفيش "ضيف رابط" والزرار بقى "حمّل" مباشر', !row.querySelector('.zgAddBtn')); row.querySelector('.zgGo').click(); var a = last('startDownload'); ok('"حمّل" بقى بينزّل من الرابط اللي لصقته', a && /smb\.nes/.test(a[0]), JSON.stringify(a));
  });
  T('المكتبة: حمّل لألعاب PS1/PS2 بيفتح chdstation', function () {
    var rows = document.querySelectorAll('#zgLib .zgLibRow'), r1 = null, r2 = null; for (var k = 0; k < rows.length; k++) { if (/Tekken 3/.test(rows[k].textContent)) r1 = rows[k]; if (/God of War$|God of War\s*PS2/.test(rows[k].textContent.slice(0, 40)) && /PS2/.test(rows[k].textContent)) r2 = rows[k]; }
    r1.querySelector('.zgGo').click(); var u = last('openUrl'); ok('PS1: "حمّل" بيفتح بحث محدد بقسم ps1-chd في chdstation', u && /^https:\/\/chdstation\.com\/ps1-chd\/tekken-3$/.test(u[0]), JSON.stringify(u));
    ok('PS2: اللعبة ظاهرة وبحثها على قسم ps2-chd', !!r2); if (r2) { r2.querySelector('.zgGo').click(); u = last('openUrl'); ok('PS2: "حمّل" بيفتح بحث ps2-chd', u && /^https:\/\/chdstation\.com\/ps2-chd\/god-of-war$/.test(u[0]), JSON.stringify(u)); }
  });
  T('المكتبة: فلتر النوع', function () {
    var sels = document.querySelectorAll('#zgLib select.zgSel'); var g = sels[1]; ok('فلتر النوع موجود', !!g && g.options.length > 8, g ? g.options.length : 'no select');
    if (g) { g.value = 'fight'; g.onchange(); var rows = document.querySelectorAll('#zgLib .zgLibRow'); ok('فلتر قتال: الألعاب كلها قتال', rows.length > 50 && Array.prototype.every.call(rows, function (r) { return /قتال/.test(r.textContent); }), rows.length); g.value = ''; g.onchange(); }
  });
  T('المكتبة: متقدم', function () {
    var adv = document.querySelector('#zgLib .zgAdv'); adv.open = true; var u = $('zgLibUrl'); u.value = 'ftp://bad'; click($('zgLibGo')); ok('رابط غلط (ftp) بيتقفل برسالة', /مش صالح/.test($('zgLib').textContent));
    var before = count('startDownload'); u.value = 'https://example.test/x/Game%20One.gba'; click($('zgLibGo')); var a = last('startDownload'); ok('حمّل من رابط: الجهاز بيتحدد من الامتداد (gba)', count('startDownload') === before + 1 && a[1] === 'gba', JSON.stringify(a));
    u.value = 'https://example.test/disc.iso'; click($('zgLibGo')); a = last('startDownload'); ok('امتداد مشترك (iso): بيتبعت من غير جهاز عشان الـnative يسأل', a[1] === '', JSON.stringify(a));
    window.onZamanEvent('dl', { id: lastId(), state: 'error', code: 'need_system', name: 'disc.iso' }); ok('need_system: بيظهر اختيار الجهاز', !!document.querySelector('#zgLib .zgJob select'));
    var m = last('moveDownloads'); ok('التقاط تلقائي من Downloads: النقل اتعمل لوحده من غير ضغط', count('moveDownloads') >= 1, 'moveDownloads=' + count('moveDownloads')); ok('نقل الملف بيبعت المسار والجهاز الصح', m && /Mario Hack/.test(m[0]) && /snes/.test(m[0]), JSON.stringify(m));
    var c = $('zgCatUrl'); c.value = 'https://example.test/c.json'; click(byText('حدّث الكتالوج', $('zgLib'))); ok('تحديث الكتالوج بينادي fetchCatalog', count('fetchCatalog') >= 1);
    click(byText('اعمل ملف كتالوج', $('zgLib'))); ok('زرار ملف الكتالوج بينادي writeCatalogTemplate', count('writeCatalogTemplate') >= 1);
    window.onZamanEvent('catalog', { ok: false, error: 'network' }); ok('فشل تحديث الكتالوج بيرجع للمتخزن مع رسالة', /مقدرتش أحدّث/.test($('zgLib').textContent));
  });
  T('حذف لعبة', function () {
    ensureGames(); var rows = document.querySelectorAll('#games .gameRow'), n0 = rows.length; var d = document.querySelector('#games .delBtn:not(.hideBtn)'); ok('زرار "حذف" جنب كل لعبة', n0 > 0 && document.querySelectorAll('#games .delBtn:not(.hideBtn)').length === n0, n0 + ' كروت');
    click(d); var ask = document.getElementById('delAsk'); ok('بيظهر تأكيد "متأكد؟ احذف / إلغاء"', ask && /متأكد/.test(ask.textContent) && byText('احذف', ask) && byText('إلغاء', ask));
    var b0 = count('deleteGame'); click(byText('إلغاء', ask)); ok('إلغاء: مفيش مسح', !document.getElementById('delAsk') && count('deleteGame') === b0);
    click(document.querySelector('#games .delBtn:not(.hideBtn)')); click(byText('احذف', document.getElementById('delAsk'))); ok('احذف: بينادي deleteGame ويشيل اللعبة من القايمة', count('deleteGame') === b0 + 1 && document.querySelectorAll('#games .gameRow').length === n0 - 1, 'بعد=' + document.querySelectorAll('#games .gameRow').length);
    ensureGames(); var n1 = document.querySelectorAll('#games .gameRow').length; click(document.querySelector('#games .hideBtn')); ok('إخفاء: بيشيل اللعبة من القايمة من غير deleteGame', document.querySelectorAll('#games .gameRow').length === n1 - 1 && (localStorage.getItem('zg_hidden') || '').length > 2); click($('restoreHidden')); ok('الألعاب المخفية: بتفتح وفيها زرار اظهر', !!byText('إظهار الكل', document.getElementById('hidAsk')));
  });
  T('حساب Google', function () {
    ok('قسم "حساب Google" في الإعدادات وزرار الدخول ظاهر', !$('gIn').hidden && $('gSync').hidden && $('gOut').hidden);
    click($('gIn')); ok('زرار الدخول بينادي googleSignIn', count('googleSignIn') >= 1);
    window.__g = true; window.onZamanEvent('gsync', { state: 'signed_in', email: 'zamangames.eg@gmail.com' });
    ok('بعد الدخول: بيظهر الإيميل وزرارين "زامن" و"اخرج"', /zamangames/.test($('gMail').textContent) && /Zaman Games/.test($('gName').textContent) && !$('gCard').hidden && /تمت المزامنة/.test($('gStatus').textContent) && !$('gSync').hidden && !$('gOut').hidden, $('gStatus').textContent);
    window.onZamanEvent('gsync', { state: 'syncing' }); ok('أثناء المزامنة: "بنزامن"', /بنزامن/.test($('gStatus').textContent));
    window.onZamanEvent('gsync', { state: 'done', msg: '2,1' }); ok('بعد المزامنة: بيعرض اللي اترفع واتحمّل', /اترفع 2/.test($('gStatus').textContent) && /واتحمّل 1/.test($('gStatus').textContent), $('gStatus').textContent);
    window.onZamanEvent('gsync', { state: 'error', msg: 'network' }); ok('خطأ النت برسالة عربي', /النت/.test($('gStatus').textContent), $('gStatus').textContent);
    click($('gOut')); ok('"اخرج" بينادي googleSignOut ويرجّع زرار الدخول', count('googleSignOut') >= 1 && !$('gIn').hidden);
  });
  T('زرار Back', function () { ok('Back وهي المكتبة مفتوحة بيقفلها', window.zgBack() === true && !vis($('zgLib')), ''); click($('gear')); ok('Back وهي الإعدادات مفتوحة بيقفلها', window.zgBack() === true && !vis($('sheet'))); });
  T('شرح الأزرار', function () { click($('gear')); var b = byText('شرح', $('sheet')); click(b); $('sheet').hidden = true; ok('شرح الأزرار بيفتح', window.ZG_tutorial && window.ZG_tutorial.isOpen(), ''); var nxt = $('zgTutNext'); for (var i = 0; i < 5 && nxt; i++) nxt.click(); if (window.ZG_tutorial.isOpen()) window.zgBack(); ok('شرح الأزرار بيخلص ويتقفل', !window.ZG_tutorial.isOpen()); });
  T('بعد الإصدار الجديد', function () { window.onZamanEvent('update', { checked: true, newer: true, name: 'v9' }); ok('شريط التحديث بيظهر لما فيه إصدار جديد', !$('updBar').hidden); });
  var i = 0;
  (function next() {
    if (i >= steps.length) { var sp = $('splash'); R.unshift({ name: 'السبلاش بيختفي لوحده', pass: !sp || sp.hidden || sp.style.display === 'none' || /gone/.test(sp.className), note: sp && sp.className }); $('__out').textContent = JSON.stringify(R); document.title = 'DONE'; return; }
    var s = steps[i++]; try { s[1](); } catch (e) { R.push({ name: s[0], pass: false, note: 'استثناء: ' + e.message }); }
    setTimeout(next, i === steps.length ? 4000 : 30);
  })();
})();
