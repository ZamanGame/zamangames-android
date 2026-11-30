// يوميات الذكريات: سجل محلي بس (localStorage) لكل لعبة: امتى اتلعبت وكم مرة، وسطر واحد المستخدم يكتبه.
// منطق نقي من غير DOM: التخزين بيتحقن عشان يتختبر بـ node. مفيش أي بيانات بتطلع بره الجهاز.
(function (root) {
  'use strict';

  var KEY = 'zg.memories.v1';
  var MAX_GAMES = 200;   // أقصى عدد ألعاب في اليوميات
  var MAX_PLAYS = 50;    // أقصى عدد مرات لعب متسجلة للعبة واحدة
  var MAX_NOTE = 500;    // أقصى طول للسطر اللي المستخدم يكتبه

  function keyOf(game) { return game.system + '|' + game.path; }

  function load(store) {
    try {
      var raw = store.getItem(KEY);
      var d = raw ? JSON.parse(raw) : {};
      return d && typeof d === 'object' && d !== null ? d : {};
    } catch (e) { return {}; }
  }

  function save(store, data) {
    try { store.setItem(KEY, JSON.stringify(data)); return true; } catch (e) { return false; }
  }

  // ترتيب الألعاب: الأحدث لعباً الأول. لو عدينا الحد بنشيل الأقدم خالص.
  function prune(data) {
    var keys = Object.keys(data);
    if (keys.length <= MAX_GAMES) return;
    keys.sort(function (a, b) { return lastOf(data[a]).localeCompare(lastOf(data[b])); });
    for (var i = 0; i < keys.length - MAX_GAMES; i++) delete data[keys[i]];
  }
  function lastOf(e) { return e.plays && e.plays.length ? e.plays[e.plays.length - 1] : ''; }

  function recordPlay(store, game, now) {
    if (!game || !game.path) return false;
    var data = load(store);
    var k = keyOf(game);
    var e = data[k] || { name: game.name || '', system: game.system || '', plays: [], note: '' };
    e.name = game.name || e.name;
    e.system = game.system || e.system;
    e.plays.push(now || new Date().toISOString());
    if (e.plays.length > MAX_PLAYS) e.plays = e.plays.slice(e.plays.length - MAX_PLAYS);
    data[k] = e;
    prune(data);
    return save(store, data);
  }

  function setNote(store, game, text) {
    if (!game || !game.path) return false;
    var data = load(store);
    var k = keyOf(game);
    var e = data[k];
    if (!e) return false;                       // مفيش ذكرى من غير ما اللعبة تتلعب مرة
    e.note = String(text == null ? '' : text).slice(0, MAX_NOTE);
    data[k] = e;
    return save(store, data);
  }

  function get(store, game) {
    if (!game || !game.path) return null;
    return load(store)[keyOf(game)] || null;
  }

  // كل المدخلات مرتبة بالأحدث، مع مفتاح كل لعبة عشان التعديل.
  function list(store) {
    var data = load(store);
    return Object.keys(data).map(function (k) {
      var e = data[k];
      return { key: k, name: e.name, system: e.system, plays: e.plays || [], note: e.note || '', lastPlayed: lastOf(e) };
    }).sort(function (a, b) { return b.lastPlayed.localeCompare(a.lastPlayed); });
  }

  function clearAll(store) { try { store.removeItem(KEY); return true; } catch (e) { return false; } }

  // التخزين الافتراضي في المتصفح/الويب فيو; في التيستات بنحقن store شكل {getItem,setItem,removeItem}.
  function defaultStore() {
    try { if (typeof window !== 'undefined' && window.localStorage) return window.localStorage; } catch (e) { }
    var mem = {};
    return { getItem: function (k) { return k in mem ? mem[k] : null; }, setItem: function (k, v) { mem[k] = String(v); }, removeItem: function (k) { delete mem[k]; } };
  }

  var api = {
    KEY: KEY, MAX_GAMES: MAX_GAMES, MAX_PLAYS: MAX_PLAYS, MAX_NOTE: MAX_NOTE,
    keyOf: keyOf,
    recordPlay: function (game, now) { return recordPlay(defaultStore(), game, now); },
    setNote: function (game, text) { return setNote(defaultStore(), game, text); },
    get: function (game) { return get(defaultStore(), game); },
    list: function () { return list(defaultStore()); },
    clearAll: function () { return clearAll(defaultStore()); },
    // نسخة بحقن التخزين للتيستات:
    withStore: function (store) {
      return {
        recordPlay: function (game, now) { return recordPlay(store, game, now); },
        setNote: function (game, text) { return setNote(store, game, text); },
        get: function (game) { return get(store, game); },
        list: function () { return list(store); },
        clearAll: function () { return clearAll(store); }
      };
    }
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.ZG_memories = api;
})(typeof window !== 'undefined' ? window : this);
