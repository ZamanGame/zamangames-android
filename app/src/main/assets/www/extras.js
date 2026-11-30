// Pure logic for the m20 extras: time machine (games by year), story card data per game,
// and the deterministic game of the day. No DOM and no Android APIs, unit-tested with node
// (test/extras.test.js). UI glue lives in extras-ui.js.
(function (root) {
  var D = (typeof require === 'function') ? require('./gamedata.js') : root.ZG_gamedata;
  var S = (typeof require === 'function') ? require('./systems.js') : root.ZG_systems;
  var W = (typeof require === 'function') ? (function () { try { return require('./features/wikistories.js'); } catch (e) { return null; } })() : root.ZG_wikiStories;
  function wikiFor(game) { if (!W) return null; return W[game.system + '|' + game.name] || null; }

  var UNKNOWN = 'unknown'; // bucket key for games with no known year

  // djb2 over the date string, so everyone with the same library gets the same pick that day.
  function hashStr(s) {
    var h = 5381;
    for (var i = 0; i < s.length; i++) h = ((h << 5) + h + s.charCodeAt(i)) >>> 0;
    return h;
  }

  function sysAr(systemId) {
    var sys = S.SYSTEMS.filter(function (s) { return s.id === systemId; })[0];
    return sys ? sys.ar : '';
  }

  // Genre line for games we have no written story for: only what the genre itself means, no made-up facts.
  var GENRE = {
    act: ['أكشن', 'قتال ومغامرة وحركة سريعة.'], adv: ['مغامرة', 'استكشاف وألغاز وقصة بتتكشف وانت بتلعب.'],
    arcade: ['أركيد', 'ألعاب سريعة وقصيرة للتسلية، ومناسبة للعب مع الأصحاب.'], fight: ['قتال', 'مواجهات واحد ضد واحد وكومبوهات.'],
    plat: ['منصّات', 'جري وقفز بين مراحل وعقبات.'], puzzle: ['ألغاز', 'تفكير وتركيز أكتر من سرعة الإيد.'],
    race: ['سباقات', 'سرعة وعربيات وإنك توصل الأول.'], rpg: ['تقمّص أدوار', 'قصة طويلة وشخصيات بتقوّيها مع اللعب.'],
    shoot: ['تصويب', 'أسلحة ومعارك ودقة في التصويب.'], sport: ['رياضة', 'مباريات ومنافسة زي الرياضة الحقيقية.'],
    strat: ['استراتيجية', 'تخطيط وتفكير في كل خطوة.']
  };
  function genreOf(game) {
    var P = (typeof root !== 'undefined' && root.ZG_libraryPopular) || (typeof require === 'function' ? (function () { try { return require('./features/library-popular.js'); } catch (e) { return null; } })() : null);
    var list = P && P.games; if (!list) return '';
    var n = D.norm(game.name);
    for (var i = 0; i < list.length; i++) if (list[i].system === game.system && D.norm(list[i].name) === n) return list[i].genre;
    return '';
  }

  // One card for a game: DB hit, or an honest fallback from what we do know (system, year, genre).
  // -> { title, systemAr, year|null, story, known }
  function cardFor(game) {
    var info = D.lookup(game.name), ar = sysAr(game.system), g = GENRE[genreOf(game)];
    if (info) return { title: info.title, systemAr: ar, year: info.year, story: info.story, known: true };
    var yr = game.year || 0, wk = wikiFor(game);
    if (wk) return { title: game.name, systemAr: ar, year: yr || null, known: true, story: wk[0], source: 'https://en.wikipedia.org/wiki/' + wk[1] };
    var line = g ? 'لعبة ' + g[0] + (ar ? ' على ' + ar : '') + (yr ? '، نزلت سنة ' + yr : '') + '. ' + g[1]
      : 'لعبة' + (ar ? ' على ' + ar : '') + (yr ? '، نزلت سنة ' + yr : '') + '. لسه معنديش معلومات أكتر عنها.';
    return { title: game.name, systemAr: ar, year: yr || null, known: !!yr, story: line };
  }

  // -> [{ year: 1991|'unknown', n: count }], newest first, unknown bucket last (only when not empty).
  function yearsList(games) {
    var m = {}, unknown = 0;
    games.forEach(function (g) {
      var info = D.lookup(g.name), yr = info ? info.year : (g.year || 0);
      if (yr) m[yr] = (m[yr] || 0) + 1; else unknown++;
    });
    var years = Object.keys(m).map(Number).sort(function (a, b) { return b - a; })
      .map(function (y) { return { year: y, n: m[y] }; });
    return years;
  }

  // Games of one year ('unknown' = no DB entry), each with its card, sorted by name.
  function gamesForYear(games, year) {
    return games.filter(function (g) {
      var info = D.lookup(g.name), yr = info ? info.year : (g.year || 0);
      return year !== UNKNOWN && yr === year;
    }).map(function (g) { return { game: g, card: cardFor(g) }; })
      .sort(function (a, b) { return a.game.name.localeCompare(b.game.name); });
  }

  // dateStr 'YYYY-MM-DD' -> one game, stable for the whole day. null when the library is empty.
  function gameOfTheDay(games, dateStr) {
    if (!games || !games.length) return null;
    var sorted = games.slice().sort(function (a, b) { return (a.path || a.name).localeCompare(b.path || b.name); });
    var g = sorted[hashStr(dateStr) % sorted.length];
    return { game: g, card: cardFor(g) };
  }

  var api = { UNKNOWN: UNKNOWN, hashStr: hashStr, cardFor: cardFor, yearsList: yearsList, gamesForYear: gamesForYear, gameOfTheDay: gameOfTheDay };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.ZG_extras = api;

  // Hooks app.js calls (loaded before app.js). extras-ui.js (loaded after app.js) attaches .ui
  // and replays the last list, so script order never loses a render.
  if (typeof window !== 'undefined') {
    root.ZG_extrasUI = {
      _games: null, _filter: 'all', ui: null,
      reset: function () { this._games = null; if (this.ui) this.ui.hideRow(); },
      onGames: function (games, filter) { this._games = games; this._filter = filter || 'all'; if (this.ui) this.ui.showRow(games, this._filter); }
    };
  }
})(typeof window !== 'undefined' ? window : this);
