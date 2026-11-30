// UI glue for the m20 extras (time machine, story card, game of the day). Loads after app.js.
// app.js calls window.ZG_extrasUI.reset()/onGames() from render() and exposes window.ZG_preLaunch;
// everything else (buttons, overlays, styles) lives in our own files to keep shared-file edits tiny.
(function () {
  var $ = function (id) { return document.getElementById(id); };
  var X = window.ZG_extras, HUB = window.ZG_extrasUI;
  if (!X || !HUB) return; // extras.js did not load: stay invisible, the app works without us
  function el(tag, cls, text) { var e = document.createElement(tag); if (cls) e.className = cls; if (text !== undefined) e.textContent = text; return e; }
  function todayStr() {
    var d = new Date();
    var p = function (n) { return (n < 10 ? '0' : '') + n; };
    return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate());
  }

  var storyGame = null, tmYear = null;

  // ---- story card ----
  function openStory(game, isGotd) {
    var card = X.cardFor(game);
    storyGame = game;
    $('storyTitle').textContent = card.title;
    $('storyMeta').textContent = card.systemAr + (card.year ? ' - نزلت سنة ' + card.year : '');
    $('storyBadge').hidden = !isGotd;
    $('storyText').textContent = card.story;
    if ($('storySrc')) $('storySrc').hidden = !card.source;
    $('story').hidden = false;
  }

  // ---- time machine ----
  function drawTmGames() {
    var box = $('tmGames');
    box.textContent = '';
    var rows = X.gamesForYear(HUB._games || [], tmYear);
    $('tmEmpty').hidden = rows.length > 0;
    rows.forEach(function (r) {
      var b = el('button', 'game tmGame');
      var tx = el('div', 'gtext');
      tx.appendChild(el('div', 'gname', r.card.title));
      tx.appendChild(el('div', 'gsub', r.card.systemAr + (r.card.year ? ' - ' + r.card.year : '')));
      b.appendChild(tx);
      b.appendChild(el('div', 'gstoryHint', 'حكايتها'));
      b.onclick = function () { openStory(r.game, false); };
      box.appendChild(b);
    });
  }
  function drawTmYears() {
    var box = $('tmYears');
    box.textContent = '';
    var years = X.yearsList(HUB._games || []);
    if (!years.length) { $('tmEmpty').hidden = false; $('tmEmpty').textContent = 'المكتبة فاضية. حط ألعابك الأول.'; return; }
    $('tmEmpty').hidden = true;
    if (tmYear === null || !years.some(function (y) { return y.year === tmYear; })) tmYear = years[0].year;
    years.forEach(function (y) {
      var label = y.year === X.UNKNOWN ? 'مش معروفة (' + y.n + ')' : y.year + ' (' + y.n + ')';
      var b = el('button', 'sysChip' + (tmYear === y.year ? ' on' : ''), label);
      b.onclick = function () { tmYear = y.year; drawTmYears(); };
      box.appendChild(b);
    });
    drawTmGames();
  }
  function openTm() { tmYear = null; drawTmYears(); $('tm').hidden = false; }

  // ---- game of the day ----
  function openGotd() {
    var pick = X.gameOfTheDay(HUB._games || [], todayStr());
    if (!pick) return;
    openStory(pick.game, true);
  }

  // ---- home row + per-card info buttons ----
  function addInfoButtons(games, filter) {
    var list = (filter && filter !== 'all') ? games.filter(function (g) { return g.system === filter; }) : games;
    var cards = document.querySelectorAll ? document.querySelectorAll('#games .game') : [];
    for (var i = 0; i < cards.length && i < list.length; i++) {
      (function (card, game) {
        if (card._zgInfo) return;
        card._zgInfo = true;
        var info = el('span', 'ginfo', '؟');
        info.setAttribute('role', 'button');
        info.setAttribute('aria-label', 'حكاية اللعبة');
        info.addEventListener('click', function (e) { if (e && e.stopPropagation) e.stopPropagation(); openStory(game, false); });
        if (card.insertBefore && card.children.length) card.insertBefore(info, card.children[card.children.length - 1]); else card.appendChild(info);
      })(cards[i], list[i]);
    }
  }
  var ui = {
    showRow: function (games, filter) {
      var has = !!(games && games.length);
      $('funRow').hidden = !has;
      if (has) addInfoButtons(games, filter);
    },
    hideRow: function () {
      $('funRow').hidden = true;
      $('tm').hidden = true;
      $('story').hidden = true;
    }
  };
  HUB.ui = ui;

  // ---- wiring ----
  $('gotdBtn').onclick = openGotd;
  $('tmBtn').onclick = openTm;
  $('tmClose').onclick = function () { $('tm').hidden = true; };
  $('storyClose').onclick = function () { $('story').hidden = true; };
  $('storyPlay').onclick = function () {
    var g = storyGame;
    $('story').hidden = true; $('tm').hidden = true;
    if (g && window.ZG_preLaunch) window.ZG_preLaunch(g);
  };

  // Back button closes our overlays first, then whatever app.js handles.
  var origBack = window.zgBack;
  window.zgBack = function () {
    if (!$('story').hidden) { $('story').hidden = true; return true; }
    if (!$('tm').hidden) { $('tm').hidden = true; return true; }
    return origBack ? origBack() : false;
  };

  // We load after app.js: replay the last list if render already ran.
  if (HUB._games) ui.showRow(HUB._games, HUB._filter);
})();
