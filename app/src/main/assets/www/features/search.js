// بحث الألعاب (ميزة البحث الصوتي والمكتوب). منطق نقي من غير DOM ولا Android عشان يتختبر بـ node.
// الفلترة: تطبيع عربي/لاتيني ثم مطابقة كلمات. لو مفيش نتايج عربية مطابقة والاسم لاتيني،
// بنجرّب مطابقة صوتية تقريبية (حروف ساكنة بس) عشان "ماريو" يلاقي "Mario". المطابقة الصوتية
// تقريبية وممكن تجيب نتايج زيادة، عشان كده بنستخدمها بس لما المطابقة العادية ترجع صفر.
(function (root) {
  'use strict';

  // نفس فكرة norm في logic.js: حروف صغيرة، شيل التشكيل والتطويل، توحيد الألف والياء والتاء المربوطة.
  // هنا بنسيب مسافة بين الكلمات عشان المطابقة بالكلمات.
  function norm(s) {
    return String(s == null ? '' : s).toLowerCase()
      .replace(/[\u064B-\u0652\u0640]/g, '')
      .replace(/[أإآٱ]/g, 'ا').replace(/ى/g, 'ي').replace(/ؤ/g, 'و').replace(/ئ/g, 'ي').replace(/ة/g, 'ه')
      .replace(/[^a-z0-9\u0600-\u06FF]+/g, ' ')
      .replace(/\s+/g, ' ').trim();
  }

  function hasArabic(s) { return /[\u0600-\u06FF]/.test(s); }

  // تحويل تقريبي حرف-بحرف من العربي للاتيني (للمطابقة الصوتية بس، مش للعرض).
  var AR2LAT = {
    'ا': 'a', 'ب': 'b', 'ت': 't', 'ث': 't', 'ج': 'g', 'ح': 'h', 'خ': 'kh', 'د': 'd', 'ذ': 'd',
    'ر': 'r', 'ز': 'z', 'س': 's', 'ش': 'sh', 'ص': 's', 'ض': 'd', 'ط': 't', 'ظ': 'z', 'ع': 'a',
    'غ': 'gh', 'ف': 'f', 'ق': 'q', 'ك': 'k', 'ل': 'l', 'م': 'm', 'ن': 'n', 'ه': 'h', 'و': 'w', 'ي': 'i'
  };
  function arabicToLatin(s) {
    var out = '';
    for (var i = 0; i < s.length; i++) out += AR2LAT[s[i]] || (/[a-z0-9 ]/.test(s[i]) ? s[i] : '');
    return out;
  }

  // هيكل الحروف الساكنة: نشيل a e i o u w y عشان "ماريو" (m-r) يلاقي "Mario" (m-r).
  function skeleton(s) { return s.replace(/[aeiouwy]/g, ''); }

  function tokenMatch(nameNorm, queryNorm) {
    if (!queryNorm) return true;
    if (nameNorm.indexOf(queryNorm) >= 0) return true;
    var q = queryNorm.split(' ');
    for (var i = 0; i < q.length; i++) if (q[i] && nameNorm.indexOf(q[i]) < 0) return false;
    return true;
  }

  // games: [{name, system, path}] -> الألعاب اللي تطابق الاستعلام. استعلام فاضي = كل الألعاب بنفس الترتيب.
  function filter(games, query) {
    var q = norm(query);
    if (!q) return games.slice();
    var exact = [];
    for (var i = 0; i < games.length; i++) if (tokenMatch(norm(games[i].name), q)) exact.push(games[i]);
    if (exact.length || !hasArabic(query)) return exact;
    // مطابقة صوتية تقريبية: بس لما العادي يفشل والاستعلام عربي.
    var qLat = arabicToLatin(norm(query));
    var qSkel = skeleton(qLat.replace(/\s+/g, ''));
    if (qSkel.length < 2) return exact;
    var loose = [];
    for (var j = 0; j < games.length; j++) {
      var nameLat = norm(games[j].name);
      if (hasArabic(nameLat)) continue;
      var tokens = nameLat.split(' ');
      for (var t = 0; t < tokens.length; t++) {
        var sk = skeleton(tokens[t]);
        if (sk && (sk.indexOf(qSkel) >= 0 || qSkel.indexOf(sk) >= 0)) { loose.push(games[j]); break; }
      }
    }
    return loose;
  }

  var api = { norm: norm, filter: filter, arabicToLatin: arabicToLatin, skeleton: skeleton };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.ZG_search = api;
})(typeof window !== 'undefined' ? window : this);
