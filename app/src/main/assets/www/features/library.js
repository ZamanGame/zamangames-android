// المكتبة (m24): منطق بحت بدون DOM عشان يتجرّب بـ node. الكتالوج: اسم، معلومة، غلاف، رابط اختياري.
// التطبيق مبيجيبش أي روابط ألعاب بنفسه: كل الروابط من المستخدم (يلصقها أو يكتبها في الكتالوج).
(function (root) {
  'use strict';

  var SYSTEM_IDS = ['nes', 'snes', 'gb', 'gbc', 'gba', 'genesis', 'mastersystem', 'atari', 'psx', 'psp', 'n64', 'nds', 'dc'];

  // جهاز للعرض بس (التطبيق مايشغّلوش على أندرويد): "حمّل" بيفتح بحث في المتصفح، والتحميل بإيد المستخدم.
  var WEB_ONLY = ['ps2'];
  var GENRES = { act: 'أكشن', fight: 'قتال', race: 'سباقات', sport: 'رياضة', rpg: 'RPG', plat: 'منصات', puzzle: 'ألغاز', shoot: 'تصويب', adv: 'مغامرات', strat: 'استراتيجية', arcade: 'أركيد', other: 'متنوع' };
  // أقسام chdstation.com اللي ليها جهاز عندنا (اتفحصت يوم 29/11/2026): PS1 وPS2 وPSP. الموقع مفيهوش بحث بالرابط، فبنفتح بحث جوجل محدد بالقسم واسم اللعبة.
  var CHD = { psx: 'ps1-chd', ps2: 'ps2-chd', psp: 'psp-chd' };
  var GSEARCH = 'https://www.google.com/search?q=';

  function validUrl(u) { return typeof u === 'string' && /^https?:\/\/[^\s/$.?#][^\s]*$/i.test(u.trim()); }

  // الصفحة الوحيدة المسموحة للـ"حمّل": موقع المستخدم نفسه.
  var SITE = 'https://zamangame.github.io/';
  var SITE_LIBRARY = SITE + 'library.html';
  function validSitePage(u) { return typeof u === 'string' && u.trim().indexOf(SITE) === 0 && /^https:\/\/zamangame\.github\.io\/[^\s@\\]{0,200}$/.test(u.trim()); }
  // صفحة اللعبة على موقع المستخدم: بنبعت الاسم والجهاز في العنوان (?game=..&system=..) والموقع هو اللي يدوّر ويعرض. التطبيق نفسه مايدوّرش ومايحطش روابط خارجية.
  // مطابقة اسم اللعبة بأسماء صفحات chdstation (الفهرس في chd-slugs.js من sitemap الموقع). الأرقام الرومانية بتتحول لأرقام عشان "God of War II" = "God of War 2".
  var ROMAN = { i: '1', ii: '2', iii: '3', iv: '4', v: '5', vi: '6', vii: '7', viii: '8', ix: '9', x: '10' };
  function toks(str) {
    var t = String(str).toLowerCase().replace(/&/g, ' and ').replace(/['\u2019]/g, '').replace(/[^a-z0-9]+/g, ' ').trim().split(' ').filter(Boolean);
    t = t.reduce(function (a, w) { if (w === 's' && a.length) a[a.length - 1] += 's'; else a.push(w); return a; }, []);   // hawk-s = hawks
    return t.map(function (w) { return ROMAN[w] || w; }).filter(function (w, i) { return !(i === 0 && w === 'the'); });
  }
  var SLUGS = root.ZG_chdSlugs || (typeof require !== 'undefined' ? (function () { try { return require('./chd-slugs.js'); } catch (e) { return null; } })() : null);
  function chdMatch(system, name, slugs) {
    var list = (slugs || SLUGS || {})[system]; if (!list || !name) return { slug: '', score: 0 };
    var q = toks(name); if (!q.length) return { slug: '', score: 0 };
    var qs = q.join('-'), best = '', bs = 0;
    for (var i = 0; i < list.length; i++) {
      var st = toks(list[i].replace(/-/g, ' ')), k = st.join('-');
      if (k === qs || k.replace(/-/g, '') === qs.replace(/-/g, '')) return { slug: list[i], score: 1 };
      var inter = 0; st.forEach(function (w) { if (q.indexOf(w) >= 0) inter++; });
      var sc = inter / (st.length + q.length - inter);
      if (sc > bs || (sc === bs && best && list[i].length < best.length)) { bs = sc; best = list[i]; }
    }
    return bs >= 0.75 ? { slug: best, score: bs } : { slug: '', score: bs };
  }
  function chdSlug(system, name, slugs) { return chdMatch(system, name, slugs).slug; }
  // Which console a disc file name belongs to, from the chdstation name index (PS1, PS2, PSP). exact = the name equals a known page name.
  // -> { system, exact } when one console matches clearly, { system: '', list: [ids by score] } when several match, null when none.
  function chdGuess(name, slugs) {
    name = String(name || '').replace(/\.[a-z0-9]{2,4}$/i, '').replace(/[\(\[][^\)\]]*[\)\]]/g, ' ').replace(/\b(disc|cd)\s*\d+\b/ig, ' ').trim();
    var r = ['psx', 'ps2', 'psp'].map(function (id) { var m = chdMatch(id, name, slugs); return { id: id, score: m.slug ? m.score : 0 }; }).filter(function (x) { return x.score >= 0.75; });
    if (!r.length) return null;
    r.sort(function (a, b) { return b.score - a.score; });
    if (r.length === 1 || r[0].score - r[1].score >= 0.15) return { system: r[0].id, exact: r[0].score === 1, list: r.map(function (x) { return x.id; }) };
    return { system: '', exact: false, list: r.map(function (x) { return x.id; }) };
  }
  // Order for the "which console" list: family by family. Xbox has no core here, so it is not listed.
  var PICK_ORDER = ['psx', 'ps2', 'ps3', 'psp', 'nes', 'snes', 'n64', 'gc', 'wii', 'gb', 'gbc', 'gba', 'nds', 'mastersystem', 'genesis', 'saturn', 'dc', 'atari'];
  // Likely consoles from what the file itself says (kind: cd | dvd, lsize: disc bytes). Max 3, best first. A guess, used only to order buttons; it never moves a file.
  function candidates(kind, lsize) {
    var GB = 1073741824, n = Number(lsize) || 0;
    if (kind === 'cd') return n > 800000000 ? ['ps2', 'saturn', 'dc'] : ['psx', 'ps2', 'saturn'];
    if (kind === 'dvd') {
      if (n > 4.8 * GB) return ['wii', 'ps3', 'ps2'];
      if (n > 1.9 * GB) return ['ps2', 'wii', 'ps3'];
      if (n > 1.2 * GB && n < 1.6 * GB) return ['gc', 'psp', 'ps2'];
      return ['psp', 'ps2', 'gc'];
    }
    return [];
  }
  function pickList(likely) {
    var l = (likely || []).filter(function (x) { return PICK_ORDER.indexOf(x) >= 0; });
    return { likely: l, rest: PICK_ORDER.filter(function (x) { return l.indexOf(x) < 0; }) };
  }
  // مصادر ألعاب مجانية ومرخّصة (homebrew) للأنظمة اللي مالهاش صفحات ألعاب تجارية. صفحة واحدة لكل جهاز، اتفحصت يوم 30/11/2026.
  // ده مش بديل ألعاب الشركات: فيها ألعاب عملها هواة وأصحابها سمحوا بنشرها (الصفحة نفسها بتقول كده، ومش أنا اللي متأكد من كل لعبة).
  var HOMEBREW = {
    nes: { url: 'https://github.com/retrobrews/nes-games', ar: 'ألعاب NES المجانية (RetroBrews)' },
    snes: { url: 'https://github.com/retrobrews/snes-games', ar: 'ألعاب SNES المجانية (RetroBrews)' },
    genesis: { url: 'https://github.com/retrobrews/md-games', ar: 'ألعاب Genesis المجانية (RetroBrews)' },
    gba: { url: 'https://github.com/retrobrews/gba-games', ar: 'ألعاب GBA المجانية (RetroBrews)' },
    gbc: { url: 'https://github.com/retrobrews/gbc-games', ar: 'ألعاب GBC المجانية (RetroBrews)' },
    gb: { url: 'https://hh.gbdev.io', ar: 'Homebrew Hub لألعاب Game Boy' },
    mastersystem: { url: 'https://github.com/retrobrews/sms-games', ar: 'ألعاب Master System المجانية (RetroBrews)' },
    atari: { url: 'https://github.com/retrobrews/atari2600-games', ar: 'ألعاب Atari 2600 المجانية (RetroBrews)' },
    n64: { url: 'https://n64brew.dev/wiki/Homebrew_Projects', ar: 'ألعاب N64 من الهواة (N64brew)' },
    nds: { url: 'https://www.gamebrew.org/wiki/List_of_DS_homebrew_games', ar: 'ألعاب DS من الهواة (GameBrew)' },
    dc: { url: 'https://dreamcast.wiki/Freeware_homebrew_games', ar: 'ألعاب Dreamcast المجانية (dreamcast.wiki)' }
  };
  // الصفحة اللي "حمّل" يفتحها: PS1/PS2/PSP صفحة اللعبة نفسها، والباقي صفحة المصدر المجاني للجهاز.
  function sourceFor(g) {
    if (g && CHD[g.system]) return { url: sitePageFor(g), kind: 'game' };
    var h = g && HOMEBREW[g.system];
    if (h) return { url: h.url, kind: 'homebrew', ar: h.ar };
    return { url: sitePageFor(g), kind: 'site' };
  }

  function sitePageFor(g) {
    if (g && CHD[g.system] && g.name) {
      var slug = chdSlug(g.system, g.name);
      if (slug) return 'https://chdstation.com/' + CHD[g.system] + '/' + slug;
      return GSEARCH + encodeURIComponent('site:chdstation.com/' + CHD[g.system] + ' ' + String(g.name).slice(0, 80)) + '&btnI=1';   // مفيش تطابق مضمون: أول نتيجة جوجل
    }
    var base = g && validSitePage(g.page) ? g.page.trim() : SITE_LIBRARY;
    if (!g || !g.name || base.indexOf('?') >= 0) return base;
    var q = '?game=' + encodeURIComponent(String(g.name).slice(0, 80)) + (g.system ? '&system=' + encodeURIComponent(g.system) : '');
    var url = base.replace(/#.*$/, '') + q;
    return url.length < 280 ? url : base;
  }

  function slug(s) { return String(s || '').toLowerCase().replace(/[^a-z0-9\u0600-\u06ff]+/g, '-').replace(/^-+|-+$/g, ''); }

  // يقبل { games: [...] } أو array مباشرة. بيشيل أي عنصر ناقص أو بجهاز مش معروف. الرابط الغلط بيتفضّى.
  function normalize(input) {
    var arr = Array.isArray(input) ? input : (input && Array.isArray(input.games) ? input.games : []);
    var out = [], seen = {};
    arr.forEach(function (g) {
      if (!g || typeof g.name !== 'string' || !g.name.trim()) return;
      var sys = String(g.system || '').toLowerCase();
      if (sys === 'ps1') sys = 'psx'; if (sys === 'ds') sys = 'nds';
      if (SYSTEM_IDS.indexOf(sys) < 0 && WEB_ONLY.indexOf(sys) < 0) return;
      var id = String(g.id || (sys + '-' + slug(g.name)));
      if (seen[id]) return; seen[id] = 1;
      out.push({ id: id, name: g.name.trim().slice(0, 120), system: sys, info: typeof g.info === 'string' ? g.info.slice(0, 300) : '', cover: typeof g.cover === 'string' ? g.cover : '', lic: typeof g.lic === 'string' ? g.lic.slice(0, 60) : '', src: typeof g.src === 'string' ? g.src.slice(0, 200) : '', genre: GENRES[g.genre] ? g.genre : '', url: validUrl(g.url) ? g.url.trim() : '', page: validSitePage(g.page) ? g.page.trim() : '' });
    });
    return out;
  }

  // دمج مصادر: اللي بعد بيغلب اللي قبل بالـ id. الباقي بيفضل.
  function merge() {
    var map = {}, order = [];
    for (var i = 0; i < arguments.length; i++) normalize(arguments[i]).forEach(function (g) {
      if (!map[g.id]) order.push(g.id);
      else { if (!g.url && map[g.id].url) g.url = map[g.id].url; if (!g.genre && map[g.id].genre) g.genre = map[g.id].genre; }
      map[g.id] = g;
    });
    return order.map(function (id) { return map[id]; });
  }

  function bySystem(games, system) { return system ? games.filter(function (g) { return g.system === system; }) : games.slice(); }

  function counts(games) { var c = {}; games.forEach(function (g) { c[g.system] = (c[g.system] || 0) + 1; }); return c; }

  function fmtBytes(n) {
    if (!(n >= 0)) return '';
    if (n < 1024) return n + ' B';
    if (n < 1048576) return (n / 1024).toFixed(0) + ' KB';
    return (n / 1048576).toFixed(1) + ' MB';
  }

  function percent(done, total) { return total > 0 ? Math.max(0, Math.min(100, Math.floor(done * 100 / total))) : -1; }

  var ERRORS = {
    sys_size: 'ملفات نظام GameCube/Wii حجمها مش مظبوط. جرّب تاني بعد شوية.',
    sys_bad: 'ملفات نظام GameCube/Wii اتحملت بس مش سليمة. جرّب تاني.',
    bad_link: 'الرابط مش صالح. لازم يبدأ بـ http أو https.',
    no_access: 'محتاج صلاحية الملفات الأول. فعّلها من الإعدادات.',
    network: 'النت قطع. اضغط "كمّل" يكمّل من نفس المكان.',
    failed: 'التحميل فشل. جرّب تاني.',
    bad_json: 'الكتالوج مش ملف JSON سليم.',
    too_big: 'الكتالوج كبير أوي.',
    core_play: 'النسخة دي مش بتنزّل نواة. استخدم النسخة المباشرة.',
    core_bad: 'الملف اللي اتنزّل مش سليم، فاتلغى. جرّب تاني بعدين.',
    core_space: 'مفيش مساحة كفاية أو التطبيق مش قادر يكتب ملف النواة. فضّي شوية مساحة من التخزين وجرّب تاني.',
    fw_list: 'مقدرتش أوصل لسيرفر Sony عشان أعرف آخر فيرموير. تأكد من النت وجرّب تاني.',
    fw_size: 'حجم فيرموير Sony مش زي المتوقع، فاتلغى. جرّب تاني بعدين.',
    fw_magic: 'ملف الفيرموير مش سليم، فاتلغى. جرّب تاني.',
    fw_md5: 'الفيرموير اتنزّل بس بصمته (MD5) مختلفة، فاتلغى. جرّب تاني.',
    not_published: 'النواة دي لسه مش متاحة للتنزيل.',
    move_failed: 'معرفتش أنقل الملفات.'
  };
  function errorText(code) {
    if (ERRORS[code]) return ERRORS[code];
    var m = /^http_(\d+)$/.exec(code || '');
    if (m) return m[1] === '404' ? 'الرابط مش شغال (404).' : (m[1] === '403' ? 'الموقع رافض التحميل (403).' : 'الموقع رد بخطأ ' + m[1] + '.');
    return ERRORS.failed;
  }

  // الجهاز من الامتداد: بس الامتدادات اللي بتخص جهاز واحد (نفس خريطة Java).
  var UNIQUE = { nes: 'nes', sfc: 'snes', smc: 'snes', gb: 'gb', gbc: 'gbc', gba: 'gba', md: 'genesis', gen: 'genesis', smd: 'genesis', sms: 'mastersystem', a26: 'atari', n64: 'n64', z64: 'n64', v64: 'n64', nds: 'nds', gdi: 'dc', cdi: 'dc', cso: 'psp' };
  function systemForName(name) {
    var m = /\.([a-z0-9]+)$/i.exec(String(name || '').split(/[?#]/)[0]);
    return m ? (UNIQUE[m[1].toLowerCase()] || '') : '';
  }
  function nameFromUrl(u) { try { var p = String(u).split(/[?#]/)[0]; return decodeURIComponent(p.slice(p.lastIndexOf('/') + 1)); } catch (e) { return ''; } }

  // مطابقة اسم ملف نازل باسم لعبة ضغط عليها المستخدم "حمّل" (الاسم الملزوق "fifastreet2" = "FIFA Street 2"). null لو مفيش تطابق واضح: ومنخمّنش.
  function squash(s) { return toks(s).join(''); }
  function matchPending(file, list) {
    var base = String(file || '').replace(/\.[a-z0-9]+$/i, '').replace(/\(.*?\)|\[.*?\]/g, ' ');
    var fs = squash(base), ft = toks(base), best = null, bs = 0;
    (list || []).forEach(function (p) {
      var ps = squash(p.name || ''), pt = toks(p.name || ''); if (!ps || !fs) return;
      var sc;
      if (ps === fs) sc = 2;
      else {
        var inter = 0; pt.forEach(function (w) { if (ft.indexOf(w) >= 0) inter++; });
        sc = inter / (pt.length + ft.length - inter);
        if (sc < 0.6 && Math.min(fs.length, ps.length) >= 6 && (fs.indexOf(ps) >= 0 || ps.indexOf(fs) >= 0)) sc = 0.7;
      }
      if (sc > bs) { bs = sc; best = p; }
    });
    return bs >= 0.6 ? best : null;
  }

  var api = { candidates: candidates, sourceFor: sourceFor, HOMEBREW: HOMEBREW, matchPending: matchPending, GENRES: GENRES, chdSlug: chdSlug, chdMatch: chdMatch, chdGuess: chdGuess, pickList: pickList, PICK_ORDER: PICK_ORDER, CHD: CHD, WEB_ONLY: WEB_ONLY, SITE_LIBRARY: SITE_LIBRARY, validSitePage: validSitePage, sitePageFor: sitePageFor, SYSTEM_IDS: SYSTEM_IDS, validUrl: validUrl, normalize: normalize, merge: merge, bySystem: bySystem, counts: counts, fmtBytes: fmtBytes, percent: percent, errorText: errorText, systemForName: systemForName, nameFromUrl: nameFromUrl };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.ZG_library = api;
})(typeof window !== 'undefined' ? window : this);
