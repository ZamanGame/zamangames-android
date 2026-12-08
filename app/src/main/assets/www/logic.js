// Pure logic for the Android UI: sort files into systems, plan a launch, Arabic messages.
// No Android APIs and no DOM, so it is unit-tested with node (android/test).
(function (root) {
  var S = (typeof require === 'function') ? require('./systems.js') : root.ZG_systems;
  var I = (typeof require === 'function') ? require('../../../../../shared/intent.js') : root.ZG_intent;
  var C = (typeof require === 'function') ? require('../../../../../shared/capability.js') : root.ZG_capability;

  // Rules for systems capability.js does not rate yet. Estimates, not measured on phones.
  var EXTRA_RULES = { atari: { full: 'low', min: 'low' }, dc: { full: 'high', min: 'mid' }, ps3: { full: 'high', min: 'low' }, ps2: { full: 'high', min: 'mid' }, gc: { full: 'high', min: 'mid' }, wii: { full: 'high', min: 'mid' }, saturn: { full: 'mid', min: 'low' } };

  // One rule table per system: the shared capability.js wins (looked up by our id, then by the Windows id
  // ps1/ds); EXTRA_RULES only fills systems the shared table does not rate.
  function sharedKey(systemId) {
    var sys = systemById(systemId), R = C.SYSTEM_RULES || {};
    if (R[systemId]) return systemId;
    return sys && sys.winId && R[sys.winId] ? sys.winId : null;
  }
  function statusFor(systemId, tier) {
    var key = sharedKey(systemId);
    if (key) return C.systemStatus(key, tier);
    if (EXTRA_RULES[systemId] && tier !== 'unsupported') {
      var T = ['low', 'mid', 'high'], r = EXTRA_RULES[systemId];
      if (T.indexOf(tier) >= T.indexOf(r.full)) return 'runs';
      if (T.indexOf(tier) >= T.indexOf(r.min)) return 'slow';
      return 'unsupported';
    }
    return 'unsupported';
  }

  function extOf(name) { var i = name.lastIndexOf('.'); return i < 0 ? '' : name.slice(i + 1).toLowerCase(); }
  function baseOf(name) { var i = name.lastIndexOf('.'); return i < 0 ? name : name.slice(0, i); }
  function norm(s) {   // Latin lower-case + digits, Arabic letters (no diacritics; alef/ya/ta-marbuta unified)
    return s.toLowerCase().replace(/[\u064B-\u0652\u0640]/g, '').replace(/[أإآ]/g, 'ا').replace(/ى/g, 'ي').replace(/ة/g, 'ه').replace(/[^a-z0-9\u0600-\u06FF]/g, '');
  }

  // Folder hint: nearest parent folder whose name is an alias of a system. The picked root folder's own name
  // counts too (user picks the folder "PSP" itself). Root matching needs a "/" boundary.
  function folderHint(path, rootPath) {
    var root = (rootPath || '').replace(/\/+$/, ''), rel = path, rootName = '';
    if (root && (path === root || path.indexOf(root + '/') === 0)) { rel = path.slice(root.length); rootName = root.split('/').pop(); }
    var parts = rel.split('/').filter(Boolean); parts.pop();
    if (rootName) parts.unshift(rootName);
    for (var i = parts.length - 1; i >= 0; i--) {
      var keys = [norm(parts[i])].concat(parts[i].toLowerCase().split(/[^a-z0-9\u0600-\u06FF]+/).filter(Boolean).map(norm));
      for (var k = 0; k < keys.length; k++)
        for (var id in S.ALIASES) if (S.ALIASES[id].indexOf(keys[k]) >= 0) return id;
    }
    return null;
  }

  // "Super Mario (USA) [!]_v1.sfc" -> "Super Mario v1"
  function cleanTitle(base) {
    var t = base.replace(/\([^)]*\)|\[[^\]]*\]/g, ' ').replace(/[_]+/g, ' ').replace(/\s+/g, ' ').trim();
    return t || base;
  }

  // Every extension any system can use, for the Android side to filter the folder scan.
  function knownExtensions() {
    var m = {}; S.SYSTEMS.forEach(function (s) { s.exts.forEach(function (e) { m[e] = 1; }); }); return Object.keys(m);
  }

  var BIOS_LIKE = /^(scph.*|bios.*|gba_bios|dc_(boot|flash)|firmware|prod|title)\.(bin|keys)$/i;

  // files: [{name, path}] -> { games: [{name, system, path}], ignored: n }
  function classify(files, rootPath) {
    var games = [], ignored = 0, ask = [];
    files.forEach(function (f) {
      var ext = extOf(f.name);
      if (BIOS_LIKE.test(f.name)) { ignored++; return; }          // BIOS files are never listed as games
      var hint = folderHint(f.path, rootPath), sys = null;
      var cands = S.SYSTEMS.filter(function (s) { return s.exts.indexOf(ext) >= 0; });
      var unique = cands.filter(function (s) { return !(s.folderOnly && s.folderOnly.indexOf(ext) >= 0); });
      if (unique.length === 1 && cands.length === 1) sys = unique[0];
      else if (hint) sys = cands.filter(function (s) { return s.id === hint; })[0] || null;
      else if (unique.length === 1 && ext !== 'bin' && ext !== 'iso' && ext !== 'chd' && ext !== 'pbp') sys = unique[0];
      if (sys && sys.id === 'psx' && ext === 'bin') sys = null;     // track file of a .cue
      if (!sys) { ignored++; if (/^(iso|chd|pbp|cso|zso)$/.test(ext) && ask.length < 5) ask.push({ name: f.name, path: f.path }); return; }
      games.push({ name: cleanTitle(baseOf(f.name)), system: sys.id, path: f.path, size: f.size || 0 });
    });
    games.sort(function (a, b) { return a.name.localeCompare(b.name); });
    return { games: games, ignored: ignored, unknown: ask };
  }

  function systemById(id) { return S.SYSTEMS.filter(function (s) { return s.id === id; })[0] || null; }

  // -> { ok:true, intent, am } or { ok:false, error }
  function planLaunch(opts) {
    var sys = systemById(opts.game.system);
    if (!sys) return { ok: false, error: 'unsupported_system' };
    if (statusFor(sys.id, opts.tier) === 'unsupported') return { ok: false, error: 'unsupported_device' };
    if (!opts.pkg) return { ok: false, error: 'no_retroarch' };
    var intent = I.buildIntent({ pkg: opts.pkg, coreName: sys.core, romPath: opts.game.path, configFile: opts.configFile || '', quitFocus: true });
    return { ok: true, intent: intent, am: I.toAmCommand(intent) };
  }

  // Plain Egyptian Arabic, short.
  var MSG = {
    no_retroarch: 'لازم تنزّل برنامج RetroArch الأول. اختار من موقعه الرسمي أو من F-Droid.',
    unsupported_device: 'موبايلك مش هيقدر يشغّل اللعبة دي.',
    unsupported_system: 'النوع ده من الألعاب مش مدعوم على الموبايل.',
    not_found: 'مش لاقي RetroArch. اتأكد إنه متثبت.',
    denied: 'أندرويد منع فتح RetroArch. جرّب تفتحه مرة بإيدك وبعدين ارجع.',
    launch_failed: 'اللعبة ماشتغلتش. جرّب تاني.',
    no_folder: 'اختار فولدر الألعاب الأول.',
    list_failed: 'معرفتش أقرا الفولدر ده. اختار فولدر تاني.',
        cancelled: 'ما اخترتش فولدر.',
    unsupported_package: 'نسخة RetroArch دي مش معروفة.',
    bad_component: 'معرفتش أفتح RetroArch. جرّب تفحصه تاني من الإعدادات.',
    unmappable_folder: 'الفولدر ده مش على ذاكرة الموبايل أو الكارت، فRetroArch مش هيقدر يوصله. اختار فولدر من ذاكرة الموبايل أو من كارت الذاكرة.',
    folder_denied: 'أندرويد منع الوصول للفولدر ده. اختاره تاني.'
  };
  function messageFor(code) { return MSG[code] || MSG.launch_failed; }

  var api = { statusFor: statusFor, classify: classify, planLaunch: planLaunch, messageFor: messageFor, folderHint: folderHint, cleanTitle: cleanTitle, knownExtensions: knownExtensions, systemById: systemById, EXTRA_RULES: EXTRA_RULES, sharedKey: sharedKey };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.ZG_logic = api;
})(typeof window !== 'undefined' ? window : this);
