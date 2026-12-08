// m45: automatic game identification from the file name. Offline. Uses the bundled popular-games list
// (clean title + release year) and the chdstation page index (clean titles), with smart cleaning and fuzzy matching.
// resolve(rawName, systemId) -> { title, year|0, known }. A game we cannot place keeps a cleaned-up name and year 0.
(function (root) {
  var YEARS = {
nes:[1985,1988,1988,1986,1987,1986,1986,1989,1987,1988,1990,1991,1988,1990,1984,1993,1987,1988,1990,1987,1989,1987,1986,1984,1987,1989,1990,1984,1983,1983,1984,1985,1986,1987,1988,1985,1985,1985,1986,1989,1990,1989,1990,1991,1987,1987,1985,1987,1988,1990,1986,1992,1993,1987,1986,1990,1987,1985,1987,1987,1987,1988,1989,1992,1990,1990,1987,1988,1990,1983,1985,1988,1992,1988,1987,1988,1987,1988,1991,1990,1987,1988,1990,1987,1985,1986,1991,1989,1993,1992,1991,1986,1989,1993,1987,1987,1989,1990,1990,1990],
snes:[1990,1993,1992,1995,1991,1994,1994,1995,1996,1995,1994,1991,1993,1994,1996,1991,1992,1993,1994,1995,1995,1993,1994,1995,1992,1991,1990,1993,1996,1997,1994,1991,1992,1991,1990,1994,1991,1995,0,1993,1993,1996,1993,1995,1994,1995,1994,1993,1994,1992,1995,1996,1999,1995,1996,1995,1993,1995,1992,1992,1995,1995,1995,1998,1991,1992,1993,1994,1994,1992,1990,1993,1992,1995,1993,1992,1991,1992,1990,1991,1994,1992,1994,1992,1994,1996,1993,1994,1994,1996,1996,1993,1992,1991,1994,1992,1992,1991,1992,1994],
gb:[1989,1989,1992,1996,1996,1993,1992,1995,1991,1994,1994,1990,1989,1991,1991,1992,1993,1989,1991,1994,1993,1995,1990,0,0,1990,1990,1990,1991,1990,1991,1990,1991,1990,1989,1989,1989,1991,1990,1989,1996,1991,1996,1994,1995,1995,1991,1990,0,0,1993,1996,1993,1994,1997,1991,1997,1997,1995,1996,1997,1997,1997,1994,1995,1995,1994,1998,1999,1996,1993,1992,1994,1994,1994,0,1992,1997,1994,1995,1995,1998,1991,1993,1990,1998,1991,1988,1996,1992,1990,1991,1992,1991,1990,1990,1991,1992,1992,1994],
gbc:[1998,1999,1999,2000,1998,1999,2001,2001,1998,1998,2000,1999,1998,2001,1990,2002,2000,2000,2001,1999,2000,2001,2000,1999,2000,1999,2001,1999,1998,1990,2000,1999,1999,2001,2000,1999,1999,1999,2001,1999,2001,2000,0,2001,0,1999,0,2000,1999,2000,1998,0,2000,1999,2001,1999,2001,2002,2002,2000,2001,2000,1999,1999,2001,1998,1999,2000,2001,2000,1999,2000,2002,1999,2000,2000,2000,1999,1999,2002,1999,2000],
gba:[2004,2004,2004,2002,2002,2004,2002,2002,2004,2001,2001,2003,2002,2001,2003,2001,2002,2003,2003,2004,2001,2003,2003,2002,2002,2004,2001,2004,2002,2001,2003,2001,2002,2003,2002,2002,2003,2004,2004,2001,2001,2003,2003,2002,2005,2001,2003,2002,2006,2005,2005,2004,2004,2005,2006,2006,2003,2001,2002,2002,0,2003,2003,2004,2004,2004,2004,2004,2005,2003,2002,2002,2004,2003,2005,2003,2001,2004,2003,2003,2001,2001,2001,2004,2003,2003,2003,2002,2001,2002,2002,2003,2003,2001,2003,2003,2004,2004,2002,2001],
genesis:[1991,1992,1994,1994,1991,1992,1994,1989,1991,1993,1994,1995,1993,1988,1993,1989,1993,1994,1993,1989,1992,1993,1994,1992,1994,1995,1991,1995,1994,1993,1994,1990,1994,1989,1992,1995,1994,1993,1993,1993,1993,1992,1991,1989,1990,1993,1993,1992,1994,1996,1993,1994,1995,1990,1992,1993,1994,1992,1990,1989,1994,1995,1994,1993,1996,1992,1993,1990,1989,0,1994,1995,1994,1995,1994,1995,1994,1995,1995,1995,1994,1993,1993,1993,1993,1992,1994,1990,1995,1996,1997,1996,1994,1991,1995,1994,1994,1990,1992,1990],
mastersystem:[1986,1990,1991,1992,1993,1987,1986,1989,1987,1988,1989,1990,1991,1988,1988,1993,1993,1989,1988,1988,1991,1993,1986,1987,1988,1986,1987,1987,1987,1991,1985,1986,1990,1986,1989,0,1990,1989,1988,1990,1994,1994,1991,1992,1989,1989,1987,1990,1989,1986,1986,1987,1993,1988,1988,1987,1987,1988,1989,1989,1986,1989,1988,1989,1987,0,0,0,0,1988,0,1986,1987,1987,0,0,1986,0,1992,1988,0,1990,0,1990,1987,1994,1992,1992,1990,1991,1991,1987,1985,1991,1987,1987,1987,1990],
atari:[1982,1983,1980,1981,1983,1981,1983,1982,1982,1980,1982,1982,1982,1982,1983,1977,1978,1977,1982,1982,1981,1981,1983,1983,1983,1980,1981,1982,1983,1983,1983,1983,1981,1984,1984,1982,1979,1983,1983,1984,1986,1982,1980,1983,1983,1981,1980,1980,1987,1982,1984,1982,1989,1984,1982,1982,1982,1988,1981,1983,1983,1983,1982,1981,1980,1982,1982,1982,1982,1983,1983,1984,1982,1983,0,1983,1982,1983,1984,1984,1983,1980,1977,1980,0,1979,1978,1980,1980,0,0,1983,1983,1982,1980,1982,1984],
psx:[1998,1996,1995,1996,1997,1998,1999,2000,1998,1999,1997,1999,2000,1997,1996,1997,1999,1999,1999,1997,1999,1998,1999,1996,1996,1999,2000,2001,1997,1998,2000,1997,1999,1998,1996,1997,1995,1999,2000,1997,1998,1997,1997,1999,1995,1996,1999,1999,1999,2000,1995,1999,2002,2001,1999,1998,0,1999,1998,1999,1997,2000,1996,1997,1997,1998,1997,2000,1998,0,1998,1999,1998,2000,1995,1996,1999,2000,1997,1999,1994,1995,1996,1997,1997,1998,1996,1997,1995,1997,1999,0,0,1997,1997,1998,1999,1996,1999,2000],
psp:[2008,2010,2009,2006,2005,2006,2008,2005,2007,2007,2008,2010,2009,2009,2010,2006,2006,2009,2007,2011,2007,2005,2005,2004,2005,2009,2011,2011,2005,2006,2006,2006,2006,0,2004,2007,2008,2006,2007,2006,2007,2006,2006,2006,2005,2006,2009,2006,2010,2009,2007,2009,2006,2009,2007,2006,2005,2009,2010,2011,2007,2007,2011,2011,0,2006,2006,2007,2009,0,2007,2009,2006,2008,2009,2009,2006,2007,2009,2009,2004,2007,2006,2009,2010,2007,2009,2005,2006,2007,2007,2008,2007,2005,2006,2008,2006,2006,2005,2006],
n64:[1996,1998,2000,1996,1999,1997,2000,1998,2000,1999,2001,1997,1998,1997,2000,1998,1999,2000,2000,1999,0,1999,2000,1997,1996,1998,1996,1997,2000,1999,1996,1997,1998,1999,1999,1997,2000,1998,1997,1996,1998,1996,1998,1997,1999,1998,1996,1997,1998,2000,1996,1999,1999,1998,1998,1999,2000,1997,1998,1999,1998,2000,1999,1999,1999,1997,1997,1999,1998,1998,1998,1998,1996,1998,1996,1998,2000,2000,2000,1999,1999,1998,1997,1998,1998,1997,1997,1998,1999,1997,1999,1999,1998,1999,1999,1999,1999,2000,1999,1999],
nds:[2006,2004,2005,2006,2006,2008,2009,2009,2010,2010,2007,2009,2005,2005,2005,2007,2007,2005,2009,2008,2005,2006,2005,2006,2008,2006,2007,2009,2008,2005,2008,0,0,0,2009,2009,0,2004,2008,2005,2009,2009,2007,2005,2007,2004,2006,2005,2006,2006,2011,2007,2007,2009,2006,2005,2007,2011,2006,2006,2006,2007,2007,2012,2012,2012,2007,2007,2008,2010,2006,2007,2008,2009,2010,2007,2010,2006,2005,2005,2009,2007,2008,2009,0,2006,2010,2008,2006,2007,2007,2005,2005,2005,2010,2005,2008,2010,2005,2007],
dc:[1998,2001,1999,2001,1999,0,0,1999,0,2000,1999,2000,1999,2000,1999,2000,2001,2001,2000,2001,2000,2000,1999,2000,1999,2001,2000,2000,2000,2000,2000,2000,2000,1999,1999,1999,1999,2001,0,2000,2000,0,2001,0,2000,2000,2000,1999,0,2000,0,2000,2002,1999,2001,1999,2002,0,2000,2000,1999,2006,1999,1999,2001,1998,2001,1999,1999,2000,1999,1999,2000,2000,2001,0,0,0,1999,2000,1999,1999,1999,2001,2001,1999,2000,2001,2000,2001,2001,2001,2001,1999,2001,2001,2001,2000,1999,1999],
ps2:[2005,2007,2001,2004,2005,2001,2004,2000,2001,2002,2004,2001,2004,2005,2001,2001,2005,2002,2005,2001,2006,2008,2004,2005,2001,2001,2003,2002,2002,2005,2004,2004,2005,2007,2006,2005,2005,2005,2006,2004,2004,0,2003,2004,2002,2006,2001,2003,2006,2006,2003,0,2003,2004,2003,2003,2005,2003,2006,2003,2002,2004,2005,2003,2006,2006,2005,2000,2002,2003,2003,2002,2003,2003,2002,2000,2005,2002,2000,2005,2000,2003,0,2007,2006,2005,2004,2003,2004,2003,2003,2003,2006,2004,2002,2004,2004,2005,2004,2005]
};
  var P = root.ZG_libraryPopular || (typeof require === 'function' ? tryReq('./library-popular.js') : null);
  var SL = root.ZG_chdSlugs || null;
  function tryReq(p) { try { return require(p); } catch (e) { return null; } }
  var ROM = { ii: 2, iii: 3, iv: 4, vi: 6, vii: 7, viii: 8, ix: 9, xi: 11, xii: 12, xiii: 13 };
  function norm(s) { return String(s || '').toLowerCase().replace(/&/g, ' and ').split(/[^a-z0-9]+/).map(function (w) { return ROM[w] ? String(ROM[w]) : w; }).join(''); }
  var EXTRA = { 'metalslugx': 1999, 'metalslug': 1996, 'metalslug2': 1998, 'metalslug3': 2000, 'kingoffighters98': 1998, 'kingoffighters97': 1997, 'samuraishodown': 1993, 'fifastreet2': 2006, 'fifastreet': 2005, 'fifa99': 1998, 'fifa2000': 1999, 'fifa2001': 2000, 'fifa2002': 2001, 'fifa2003': 2002, 'fifa2004': 2003, 'fifa2005': 2004, 'crashteamracing': 1999, 'crashbash': 2000, 'tekken3': 1998, 'bomberman': 1983, 'pacman': 1980, 'streetfighter2': 1991, 'sonic3': 1994 };
  var ALIAS = { ctr: 'crash team racing', ff7: 'final fantasy 7', ff8: 'final fantasy 8', ff9: 'final fantasy 9', re2: 'resident evil 2', re3: 'resident evil 3', gt2: 'gran turismo 2', mk3: 'mortal kombat 3', sf2: 'street fighter 2', smb: 'super mario bros', smb3: 'super mario bros 3', sotn: 'castlevania symphony of the night' };
  function digitsOf(s) { return (String(s).match(/[0-9]+/g) || []).join(','); }
  var ACR = { nfs: 'NFS', ssx: 'SSX', '3do': '3DO', fifa: 'FIFA', nba: 'NBA', nfl: 'NFL', nhl: 'NHL', gta: 'GTA', wwe: 'WWE', wwf: 'WWF', dbz: 'DBZ', ufc: 'UFC', mlb: 'MLB', pga: 'PGA', iss: 'ISS', pes: 'PES', ii: 'II', iii: 'III', iv: 'IV', vi: 'VI', vii: 'VII', viii: 'VIII', ix: 'IX', xi: 'XI', xii: 'XII', xiii: 'XIII', gba: 'GBA', ds: 'DS', ps: 'PS', rpg: 'RPG', tmnt: 'TMNT', gt: 'GT', ea: 'EA', hd: 'HD', '3d': '3D', '2d': '2D', dx: 'DX', ex: 'EX', cd: 'CD', fc: 'FC', tv: 'TV', usa: 'USA', uk: 'UK', ai: 'AI', mx: 'MX', atv: 'ATV', bmx: 'BMX', nascar: 'NASCAR', sd: 'SD', gp: 'GP', f1: 'F1', x: 'X' };
  var SMALL = { of: 1, the: 1, and: 1, in: 1, a: 1, to: 1, vs: 1, on: 1, for: 1, at: 1, de: 1 };
  function pretty(words) {
    return words.map(function (w, i) {
      if (!w) return w;
      var lw = w.toLowerCase();
      if (ACR[lw] && !(lw === 'x' && words.length > 1 && i === 0)) return ACR[lw];
      if (i > 0 && SMALL[lw]) return lw;
      if (!/[aeiouy]/i.test(w) && w.length <= 4) return w.toUpperCase();
      return w.charAt(0).toUpperCase() + w.slice(1);
    }).join(' ');
  }
  var IDX = null, WORDS = null;
  function add(map, key, rec, force) { if (key && key.length >= 3 && (force || !map[key])) map[key] = rec; }
  function build() {
    IDX = {}; WORDS = {};
    var cnt = {};
    if (P && P.games) {
      var per = {};
      P.games.forEach(function (g) {
        var i = (per[g.system] = (per[g.system] || 0) + 1) - 1, y = (YEARS[g.system] || [])[i] || 0;
        var rec = { title: g.name, year: y, sys: g.system };
        add(IDX, g.system + ':' + norm(g.name), rec, true);
        add(IDX, '*:' + norm(g.name), rec, false);
        var base = g.name.split(/:\s/)[0];
        if (base !== g.name) { add(IDX, g.system + ':' + norm(base), rec, false); }
        g.name.toLowerCase().split(/[^a-z0-9]+/).forEach(function (w) { if (w.length > 1) cnt[w] = (cnt[w] || 0) + 1; });
      });
    }
    if (SL) Object.keys(SL).forEach(function (sys) {
      SL[sys].forEach(function (slug) {
        var ws = slug.split('-'), rec = { title: pretty(ws), year: 0, sys: sys };
        add(IDX, sys + ':' + norm(slug), rec, false); add(IDX, '*:' + norm(slug), rec, false);
        ws.forEach(function (w) { if (w.length > 1 || /^[0-9]$/.test(w)) cnt[w] = (cnt[w] || 0) + 1; });
      });
    });
    Object.keys(cnt).forEach(function (w) { if (cnt[w] >= 1) WORDS[w] = cnt[w]; });
  }
  function ed(a, b, max) {
    if (Math.abs(a.length - b.length) > max) return max + 1;
    var p = [], i, j;
    for (j = 0; j <= b.length; j++) p[j] = j;
    for (i = 1; i <= a.length; i++) {
      var c = [i], mn = i;
      for (j = 1; j <= b.length; j++) { c[j] = Math.min(p[j] + 1, c[j - 1] + 1, p[j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1)); if (c[j] < mn) mn = c[j]; }
      if (mn > max) return max + 1; p = c;
    }
    return p[b.length];
  }
  // split "crashbash2" into known words with the fewest pieces
  function segment(s) {
    var n = s.length, best = [], i, j;
    best[0] = { c: 0, p: -1 };
    for (i = 1; i <= n; i++) {
      for (j = Math.max(0, i - 14); j < i; j++) {
        if (!best[j]) continue;
        var w = s.slice(j, i), ok = WORDS[w] || /^[0-9]+$/.test(w);
        if (!ok) continue;
        var c = best[j].c + (/^[0-9]+$/.test(w) ? 0.3 : 1) + (w.length < 3 ? 0.8 : 0) - Math.min(0.6, (WORDS[w] || 0) / 4000);
        if (!best[i] || c < best[i].c) best[i] = { c: c, p: j };
      }
    }
    if (!best[n]) return null;
    var out = []; for (i = n; i > 0; i = best[i].p) out.unshift(s.slice(best[i].p, i));
    return out;
  }
  function clean(raw) {
    var s = String(raw || '').replace(/\.[A-Za-z0-9]{2,4}$/, '');
    s = s.replace(/[\[(][^\])]*[\])]/g, ' ').replace(/[_.]+/g, ' ').replace(/\s+-\s+/g, ' - ');
    s = s.replace(/([a-z])([A-Z])/g, '$1 $2').replace(/([A-Za-z])([0-9])/g, '$1 $2');
    s = s.replace(/\b(disc|cd)\s*[0-9]\b/ig, ' ').replace(/\b(usa|europe|japan|eur|ntsc|pal|rev [a-z0-9]+|v[0-9.]+|proper|en|fr|de|es|it)\b/ig, ' ');
    return s.replace(/\s+/g, ' ').trim();
  }
  var cache = {};
  function resolve(raw, sys) {
    var ck = sys + '|' + raw;
    if (cache[ck]) return cache[ck];
    if (!IDX) build();
    var cl = clean(raw), key = norm(cl), r = null;
    cl = cl.replace(/^(ctr|ff|re|gt|mk|sf)\s+-\s+/i, ''); key = norm(cl);
    var first = cl.toLowerCase().split(' ')[0];
    if (ALIAS[first]) { cl = cl.replace(/^\S+/, ALIAS[first]); key = norm(cl); }
    else if (ALIAS[cl.toLowerCase().replace(/\s/g, '')]) { cl = ALIAS[cl.toLowerCase().replace(/\s/g, '')]; key = norm(cl); }
    var alt = key.replace(/^the/, '');
    r = IDX[sys + ':' + key] || IDX['*:' + key] || IDX[sys + ':' + alt] || IDX['*:' + alt];
    if (!r && key.length >= 7) {
      var best = null, bd = 99;
      Object.keys(IDX).forEach(function (k) {
        var i = k.indexOf(':'), ks = k.slice(0, i), kn = k.slice(i + 1);
        if (ks !== sys && ks !== '*') return;
        if (digitsOf(key) !== digitsOf(kn)) return;
        var d = ed(key, kn, key.length >= 12 ? 2 : 1);
        if (ks === '*') d += 0.5;
        if (d < bd) { bd = d; best = IDX[k]; }
      });
      if (best && bd <= (key.length >= 12 ? 2 : 1)) r = best;
    }
    var out;
    if (r) out = { title: r.title, year: r.year || 0, known: true };
    else {
      // m46: اللعبة مش في الداتابيز: نفصل أي كلمة ملزوقة لكلمات معروفة بدل ما نعرضها زي اسم الملف
      var words = [];
      cl.split(' ').forEach(function (w) {
        var lw = w.toLowerCase();
        if (/^[0-9]+$/.test(w) || WORDS[lw] || ACR[lw] || ROM[lw] || w.length < 4) { words.push(w); return; }
        var sg = segment(lw);
        if (sg && sg.length >= 2 && sg.length <= 8) { for (var k = 0; k < sg.length; k++) words.push(sg[k]); return; }
        var pf = /^(the|a|my|super|mega|ultra|grand|micro|mini|neo|pro)([a-z]{4,})$/.exec(lw);
        if (pf) {
          words.push(pf[1]);
          var sg2 = segment(pf[2]);
          if (sg2 && sg2.length >= 2) { for (var k2 = 0; k2 < sg2.length; k2++) words.push(sg2[k2]); } else words.push(pf[2]);
          return;
        }
        words.push(w);
      });
      out = { title: pretty(words) || String(raw), year: 0, known: false };
    }
    if (!out.year) {
      var kk = norm(out.title), y = EXTRA[kk] || EXTRA[key] || 0;
      if (!y && root.ZG_gamedata && root.ZG_gamedata.lookup) { var gi = root.ZG_gamedata.lookup(out.title) || root.ZG_gamedata.lookup(cl); if (gi && gi.year) y = gi.year; }
      out.year = y;
    }
    if (!out.year) { var ym = String(raw).match(/(19[7-9][0-9]|20[0-2][0-9])/); if (ym) out.year = Number(ym[1]); }
    cache[ck] = out; return out;
  }
  var api = { resolve: resolve, clean: clean, norm: norm, YEARS: YEARS };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.ZG_names = api;
})(typeof window !== 'undefined' ? window : this);
