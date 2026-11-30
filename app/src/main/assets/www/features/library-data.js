// كتالوج مدمج: ألعاب حرة قانونية بس (مفتوحة المصدر)، كل واحدة برابط تنزيل مباشر من صفحة إصدارات صاحبها على GitHub،
// وتم فحص كل رابط فعلا (حجم الملف وصيغته) يوم 29/11/2026. الرخصة والمصدر مكتوبين مع كل لعبة.
// الألعاب اللي ليها رابط حرة وقانونية بس. الأسماء المشهورة تحتها بدون أي رابط (اسم ومعلومة بس). مفيش هنا رابط لموقع ألعاب.
(function (root) {
  var G = [
  [
    "nes",
    "Thwaite",
    "دافع عن مدنك من الصواريخ. لعبة صغيرة من الـNES.",
    "GPL-3+",
    "https://github.com/pinobatch/thwaite-nes/releases/download/v0.04/thwaite.nes",
    "https://github.com/pinobatch/thwaite-nes (Damian Yerrick)"
  ],
  [
    "nes",
    "Concentration Room",
    "لعبة ذاكرة وتركيز بالكروت.",
    "GPL-3+",
    "https://github.com/pinobatch/croom-nes/releases/download/v0.02a/croom.nes",
    "https://github.com/pinobatch/croom-nes (Damian Yerrick)"
  ],
  [
    "gb",
    "Libbet and the Magic Floor",
    "لغز بالبلاطات على جيم بوي.",
    "zlib",
    "https://github.com/pinobatch/libbet/releases/download/v0.08/libbet.gb",
    "https://github.com/pinobatch/libbet (Damian Yerrick)"
  ],
  [
    "gba",
    "Minicraft GBA",
    "نسخة ميني كرافت على جيم بوي أدفانس.",
    "GPL-3",
    "https://github.com/Vulcalien/minicraft-gba/releases/download/2.0/minicraft-gba_2.0.zip",
    "https://github.com/Vulcalien/minicraft-gba (Vulcalien)"
  ],
  [
    "gba",
    "Rhino Express",
    "لغز وحيد القرن والأرقام.",
    "GPL-3",
    "https://github.com/Vulcalien/rhino-express-gba/releases/download/1.1/rhino-express-gba_1.1.zip",
    "https://github.com/Vulcalien/rhino-express-gba (Vulcalien)"
  ],
  [
    "mastersystem",
    "Skyhaul",
    "طيران وتوصيل في الجو.",
    "MIT",
    "https://github.com/haroldo-ok/skyhaul-sms/releases/download/v0.0.1/skyhaul.0.0.1.sms.zip",
    "https://github.com/haroldo-ok/skyhaul-sms (ABA Games)"
  ],
  [
    "atari",
    "Berta and Butterflies",
    "لعبة أتاري 2600 جديدة عن الفراشات.",
    "MIT",
    "https://github.com/vandalton/BertaAndButterflies/releases/download/v1.00/berta-and-butterflies.v1.00.ntsc.en.bin",
    "https://github.com/vandalton/BertaAndButterflies (vandalton)"
  ]
,
  // أسماء مشهورة بس (اسم + جهاز + معلومة قصيرة). مفيش هنا أي رابط: المستخدم هو اللي بيضيف الرابط.
  ["nes", "Super Mario Bros.", "سباك بيجري ويقفز لحد القلعة. أشهر لعبة على الجهاز.", "", "", ""],
  ["nes", "Contra", "جنديين وسلاح وأعداء من كل ناحية. لعبة تعاون كلاسيك.", "", "", ""],
  ["nes", "Mega Man 2", "روبوت أزرق بيواجه 8 زعماء.", "", "", ""],
  ["nes", "Battle City", "دبابات بتحمي القاعدة من الأعداء.", "", "", ""],
  ["snes", "Super Mario World", "مغامرة ماريو ويوشي في عالم كبير.", "", "", ""],
  ["snes", "Street Fighter II Turbo", "قتال شوارع كلاسيك.", "", "", ""],
  ["snes", "Donkey Kong Country", "مغامرة غابة بجرافيك مجسّم.", "", "", ""],
  ["snes", "The Legend of Zelda: A Link to the Past", "مغامرة وألغاز وزنازين.", "", "", ""],
  ["gb", "Tetris", "مربعات بتنزل ولازم ترصها.", "", "", ""],
  ["gb", "Pokemon Red", "اصطياد وتدريب كائنات.", "", "", ""],
  ["gbc", "The Legend of Zelda: Link's Awakening DX", "جزيرة غامضة وألغاز بالألوان.", "", "", ""],
  ["gba", "Pokemon Emerald", "مغامرة بوكيمون كاملة.", "", "", ""],
  ["gba", "Advance Wars", "استراتيجية بالدور بين جيوش.", "", "", ""],
  ["gba", "Mario Kart: Super Circuit", "سباق ماريو على المحمول.", "", "", ""],
  ["genesis", "Sonic the Hedgehog", "قنفذ أزرق سريع.", "", "", ""],
  ["genesis", "Streets of Rage 2", "ضرب شوارع تعاوني.", "", "", ""],
  ["genesis", "Mortal Kombat II", "قتال بالدم والحركات الخاصة.", "", "", ""],
  ["mastersystem", "Alex Kidd in Miracle World", "ولد بيضرب بإيده ويخوض مغامرة.", "", "", ""],
  ["mastersystem", "Sonic the Hedgehog", "سونيك على ماستر سيستم.", "", "", ""],
  ["atari", "Pac-Man", "كُل النقط واهرب من الأشباح.", "", "", ""],
  ["atari", "Pitfall!", "جري وقفز فوق عوائق الغابة.", "", "", ""],
  ["atari", "River Raid", "طيارة فوق نهر وبترول وأعداء.", "", "", ""],
  ["psx", "Crash Bandicoot", "جري وقفز بجرافيك مجسّم.", "", "", ""],
  ["psx", "Tekken 3", "قتال ثلاثي الأبعاد.", "", "", ""],
  ["psx", "Metal Gear Solid", "تسلل وقصة سينمائية.", "", "", ""],
  ["psx", "Gran Turismo 2", "سباقات وسيارات حقيقية.", "", "", ""],
  ["psp", "God of War: Chains of Olympus", "أكشن أسطوري على المحمول.", "", "", ""],
  ["psp", "Tekken 6", "قتال متطور على PSP.", "", "", ""],
  ["n64", "Super Mario 64", "ماريو يدخل عالم ثلاثي الأبعاد.", "", "", ""],
  ["n64", "The Legend of Zelda: Ocarina of Time", "أشهر مغامرات زيلدا.", "", "", ""],
  ["n64", "GoldenEye 007", "تصويب وتسلل وتعدد لاعبين.", "", "", ""],
  ["nds", "New Super Mario Bros.", "ماريو جانبي بشاشتين.", "", "", ""],
  ["nds", "Pokemon Diamond", "بوكيمون بسينو.", "", "", ""],
  ["nds", "Mario Kart DS", "سباق ماريو مع لعب أونلاين قديم.", "", "", ""],
  ["dc", "Sonic Adventure", "سونيك في مغامرة ثلاثية الأبعاد.", "", "", ""],
  ["dc", "Crazy Taxi", "سواقة تاكسي جنونية.", "", "", ""],
  ["dc", "Soul Calibur", "قتال بالسيوف.", "", "", ""],
  ["ps2", "God of War", "أكشن أسطوري عن كريتوس.", "", "", ""],
  ["ps2", "Gran Turismo 4", "أشهر سباقات المحاكاة.", "", "", ""],
  ["ps2", "Shadow of the Colossus", "مغامرة مع عمالقة ضخمة.", "", "", ""],
  ["ps2", "Tekken 5", "قتال بجرافيك قوي.", "", "", ""],
  ["ps2", "Pro Evolution Soccer 6", "كورة قدم كلاسيك.", "", "", ""]
];
  root.ZG_libraryData = { games: G.map(function (r) { return { id: r[0] + '-' + r[1].toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, ''), system: r[0], name: r[1], info: r[2], cover: '', lic: r[3], url: r[4], src: r[5], page: '' }; }) };
})(typeof window !== 'undefined' ? window : this);
