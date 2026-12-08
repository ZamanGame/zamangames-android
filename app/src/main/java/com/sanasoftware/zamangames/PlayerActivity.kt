package com.sanasoftware.zamangames

import android.app.Activity
import android.graphics.Color
import android.net.Uri
import android.content.Intent
import android.os.Bundle
import android.provider.DocumentsContract
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.ShaderConfig
import com.swordfish.libretrodroid.Variable
import com.swordfish.libretrodroid.ViewportAlignment
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

/**
 * Our own player. Runs a libretro core that ships inside the APK (jniLibs) with LibretroDroid (GPL-3.0).
 * The game is copied from the folder the user picked into our private cache (we have no storage permission),
 * so no path outside the app is ever opened.
 */
class PlayerActivity : ComponentActivity() {
    companion object {
        var playerGeneration = 0
        const val X_TREE = "tree"; const val X_PATH = "path"; const val X_CORE = "core"; const val X_SYS = "sys"; const val X_NAME = "name"
        fun docIdOf(path: String): String? {
            if (path.startsWith("/storage/emulated/0/")) return "primary:" + path.substring(20)
            val m = Regex("^/storage/([0-9A-Fa-f]{4}-[0-9A-Fa-f]{4})/(.*)$").find(path)
            if (m != null) return m.groupValues[1] + ":" + m.groupValues[2]
            return null
        }
    }

    private lateinit var root: FrameLayout
    private lateinit var holder: ShapeHolder
    private var retro: GLRetroView? = null
    private var pad: GamePadView? = null
    private var activeActionMode: android.view.ActionMode? = null
    private var menu: View? = null
    private var menuBtn: TextView? = null
    private var status: TextView? = null
    private var prepBar: android.widget.ProgressBar? = null
    @Volatile private var failMsg: String? = null
    private fun prepProgress(done: Long, total: Long) {
        runOnUiThread {
            if (status == null) return@runOnUiThread
            val mb = { b: Long -> (b / 1048576).toString() }
            if (total > 0) {
                val pct = (done * 100 / total).toInt()
                status?.text = "بنجهّز اللعبة... $pct%\n${mb(done)} من ${mb(total)} ميجا\nأول مرة بس بياخد وقت، الألعاب الكبيرة (زي PS2) ممكن تاخد كام دقيقة."
                prepBar?.let { it.isIndeterminate = false; it.progress = (done * 1000 / total).toInt() }
            } else status?.text = "بنجهّز اللعبة... ${mb(done)} ميجا"
        }
    }
    private var myGeneration = 0
    private var restartingPlayer = false
    private val statsWorker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var srmFile: File? = null
    private var shape = "full"
    private var sys = ""
    private var gameKey = ""
    private var autoReady = false
    private var bgJob: Runnable? = null
    private val uiH = android.os.Handler(android.os.Looper.getMainLooper())
    private var diagSent = false
    private val fpsSamples = ArrayList<Int>()
    /** Last pacing numbers the core reported (rolling window + per-10-second timeline), sent with the session report. */
    private var coreOptsLogged = false
    private var lastTiming = ""
    private var lastTimeline = ""
    /** Per-10-second sums of the core's phase counters, so a collapse can be read second by second in the report. */
    private val phaseBuckets = ArrayList<String>()
    private var pWin = 0
    private var pGs = 0L
    private var pEe = 0L
    private var pTx = 0L
    private var pDp = 0L
    private var pPresent = 0L
    private var pRuns = 0L
    private val audioFill = ArrayList<Int>()
    private var userPickedHigh = false
    private var ps2AutoRes: String? = null      // PS2 resolution picked from the device tier; null = the user chose
    private var ps2AutoLogged = false
    private var benchOn = false                 // PS2 bench window running (started from the in-game PS2 menu)
    private var benchStart = 0L
    private var benchBanner: android.widget.TextView? = null
    private val startedMs = android.os.SystemClock.elapsedRealtime()
    @Volatile private var loading = true

    private var quality = "balanced"

    /**
     * Per-core internal resolution for the three graphics levels. Option names come from each core's documented options;
     * a core that does not know a key ignores it. Not verified on a phone yet: the log line shows what was set.
     */

    private fun qualityVariables(system: String, q: String, step: Int = 0): Array<Variable> = when (system) {
        // PSP (m40). Option names are from the core's own libretro_core_options.h (github.com/hrydgard/ppsspp). Opengl backend is explicit because LibretroDroid gives the core a GLES context.
        // Crop to 16x9 stays on (default) so the picture is exactly 16:9. Step 2 is the last resort: software rendering.
        "psp" -> arrayOf(Variable("ppsspp_backend", "opengl"),
            Variable("ppsspp_software_rendering", if (step >= 2) "enabled" else "disabled"),
            Variable("ppsspp_internal_resolution", if (step >= 1 || q == "low") "480x272" else if (q == "high") "1440x816" else "960x544"),
            Variable("ppsspp_cropto16x9", "enabled"),
            Variable("ppsspp_frameskip", "0"),
            Variable("ppsspp_auto_frameskip", if (step >= 1 || q == "low") "enabled" else "disabled"),
            Variable("ppsspp_texture_filtering", "auto"),
            Variable("ppsspp_lower_resolution_for_effects", if (step >= 1) "enabled" else "disabled"),
            Variable("ppsspp_button_preference", "cross"))
        "dc" -> { // the bundled core is Flycast with the old "reicast_" option prefix (checked in the .so); the "flycast_" key is kept in case a newer core is swapped in
            val r = if (q == "high") "1280x960" else "640x480"   // SD and balanced = the console's own 640x480 (conservative for weak phones), HD = 2x
            arrayOf(Variable("reicast_internal_resolution", r), Variable("flycast_internal_resolution", r)) }
        // PS2 (Play!). Option names/values from the core's main_libretro.cpp. Native 1x unless the user picked HD on purpose: the automatic pick must not push a mid-range GPU to 2x.
        "ps2" -> arrayOf(Variable("play_res_multi", ps2AutoRes ?: if (q == "high" && step == 0 && userPickedHigh) "2x" else "1x"),
            Variable("play_presentation_mode", "Fit Screen"), Variable("play_ee_speed", "100%"))
        // Saturn (Yabause): built-in HLE BIOS, so no BIOS file is ever needed from the user (option seen in the core's own strings: "Force HLE BIOS" disabled|enabled)
        "saturn" -> arrayOf(Variable("yabause_force_hle_bios", "enabled"))
        "n64" -> arrayOf(Variable("mupen64plus-43screensize", when (q) { "low" -> "320x240"; "high" -> "960x720"; else -> "640x480" }))
        "psx" -> arrayOf(Variable("pcsx_rearmed_neon_enhancement_enable", if (q == "high") "enabled" else "disabled"),
            Variable("pcsx_rearmed_pad1type", if (GamePadView.modeOf(PlayerPrefs.get(this@PlayerActivity), "psx") != "dpad") "analog" else "standard"))
        else -> arrayOf()
    }

    /**
     * PS2 internal resolution when the user has not chosen a graphics level.
     * High tier (6 GB+ with a strong GPU) gets 2x; mid, low and an unknown device stay at the console's own 1x.
     * Returns null when the user chose, so the old rule applies and the user's pick is never overridden.
     */
    private fun ps2AutoPick(spq: android.content.SharedPreferences, step: Int): String? {
        val chosen = spq.getString("gq_$gameKey", null) ?: spq.getString("quality", null)
        if (chosen != null) {
            if (!ps2AutoLogged) {
                ps2AutoLogged = true
                ZgLog.w("ps2auto", "tier=" + tierParts()[0] + " ram_gb=" + ramGbText() + " cores=" + Runtime.getRuntime().availableProcessors()
                        + " decision=" + (if (chosen == "high" && step == 0) "2x" else "1x") + " reason=user-choice(" + chosen + ")")
            }
            return null
        }
        if (step != 0) return "1x"
        val parts = tierParts()
        val res = if (parts[0] == "high") "2x" else "1x"
        if (!ps2AutoLogged) {
            ps2AutoLogged = true
            ZgLog.w("ps2auto", "tier=" + parts[0] + " ram_gb=" + ramGbText() + " cores=" + Runtime.getRuntime().availableProcessors()
                    + " decision=" + res + " reason=" + parts[1] + " source=auto")
        }
        return res
    }

    /** Device tier as [level, reason], from the same rules the graphics default uses. */
    private fun tierParts(): Array<String> {
        val t = try { Bridge.tierNoLog(this).split("|") } catch (e: Throwable) { emptyList<String>() }
        return arrayOf(t.getOrElse(0) { "balanced" }, t.getOrElse(1) { "unknown" })
    }

    private fun ramGbText(): String = String.format(java.util.Locale.US, "%.1f", try { Bridge.ramGb(this) } catch (e: Throwable) { 0.0 })

    /** Puts the game view in the screen: whole screen (stretch), or a centred 4:3 box. */
    private class ShapeHolder(ctx: android.content.Context) : FrameLayout(ctx) {
        var ratio = 0f   // 0 = fill, else width/height
        var topAlign = false
        var topInset = 0
        var bottomReserve = 0
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val w = r - l; val h = b - t
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                val ah = if (topAlign) maxOf(h - topInset - bottomReserve, h / 4) else h
                var cw = w; var ch = ah
                if (ratio > 0f) { if (w.toFloat() / ah > ratio) cw = (ah * ratio).toInt() else ch = (w / ratio).toInt() }
                val x = (w - cw) / 2; val y = if (topAlign) topInset + maxOf(0, (ah - ch) / 2) else (h - ch) / 2
                c.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY))
                c.layout(x, y, x + cw, y + ch)
            }
        }
    }

    override fun finish() {
        try { ZgLog.w("player", "finish() from " + Throwable().stackTrace.drop(1).take(5).joinToString(" < ") { it.methodName + ":" + it.lineNumber }) } catch (e: Throwable) { }
        // Stop the emulator before the window goes away: otherwise the pause that follows waits on a GL thread
        // that is in the middle of a frame (that wait is the 4-8 s UI stall seen in the logs).
        try { retro?.pauseForExit() } catch (e: Throwable) { }
        super.finish()
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        playerGeneration++; myGeneration = playerGeneration
        try { ZgLog.w("player", "build vc=" + packageManager.getPackageInfo(packageName, 0).longVersionCode) } catch (e: Throwable) { }
        // the player runs in its own process (:player): a WebView there needs its own data directory, otherwise creating one throws (that made the new menu silently fall back to the old one)
        try { android.webkit.WebView.setDataDirectorySuffix("player") } catch (e: Throwable) { }
        ZgLog.init(this)
        PlayerPrefs.initialize(this, intent.getStringExtra("player_defaults"))
        SettingsOps.verify(this, PlayerPrefs.get(this))
        try { Diag.noteGame(this, intent.getStringExtra(X_CORE) ?: "", intent.getStringExtra(X_SYS) ?: "", intent.getStringExtra(X_PATH) ?: "") } catch (e: Throwable) { }
        PlayFix.recordCrashes(this)
        PlayFix.armCrumbs(this)
        ZgLog.w("player", "onCreate sys=" + intent.getStringExtra(X_SYS) + " core=" + intent.getStringExtra(X_CORE))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.BLACK))
        hideBars()
        shape = "full"   // m40: picture shape is automatic per console (nativeRatio), the old saved choice is ignored
        sys = intent.getStringExtra(X_SYS) ?: ""
        gameKey = Integer.toHexString((intent.getStringExtra(X_PATH) ?: "").hashCode())
        GamePadView.gameMode = PlayerPrefs.get(this@PlayerActivity).getString("gmode_$gameKey", null)
        ZgLog.w("settings", "launch store=" + PlayerPrefs.NAME + " game=" + gameKey + " profile_off=" + PlayerPrefs.get(this).getBoolean("noprof_$gameKey", false) + " batt=" + PlayerPrefs.get(this).getBoolean("batt_$gameKey", false) + " quality=" + PlayerPrefs.get(this).getString("gq_$gameKey", "inherit") + " mode=" + PlayerPrefs.get(this).getString("padmode_$sys", "default"))
        applyOrientation()   // per game: saved choice, else landscape for every console except DS
        root = FrameLayout(this); root.setBackgroundColor(Color.BLACK)
        menuBtn = TextView(this).apply {
            text = "\u2630"; textSize = 20f; gravity = Gravity.CENTER; setTextColor(0xFFE8EDF4.toInt()); setBackgroundColor(0x99141E36.toInt())
            contentDescription = "قايمة اللعبة"; setOnClickListener { toggleMenu() }
        }
        holder = ShapeHolder(this)
        root.addView(holder, ViewGroup.LayoutParams(-1, -1))
        val st = TextView(this).apply { text = "بحضّر اللعبة..."; setTextColor(0xFFE8EDF4.toInt()); textSize = 18f; gravity = Gravity.CENTER }
        status = st
        root.addView(st, FrameLayout.LayoutParams(-1, -1))
        // moving bar under the text while a big game is copied (otherwise the screen looks frozen)
        prepBar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000; isIndeterminate = true; visibility = View.VISIBLE }
        run { val d = resources.displayMetrics.density; root.addView(prepBar, FrameLayout.LayoutParams((260 * d).toInt(), (6 * d).toInt(), Gravity.CENTER).also { it.topMargin = (70 * d).toInt() }) }
        setContentView(root)
        run { val d = resources.displayMetrics.density; root.addView(menuBtn, FrameLayout.LayoutParams((46 * d).toInt(), (40 * d).toInt(), Gravity.TOP or Gravity.LEFT).also { it.setMargins((8 * d).toInt(), (6 * d).toInt(), 0, 0) }) }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() { toggleMenu() } })

        val tree = Uri.parse(intent.getStringExtra(X_TREE) ?: ""); val path = intent.getStringExtra(X_PATH) ?: ""
        Thread {
            val res = try { prepare(tree, path) } catch (e: Exception) { Log.w("ZamanGames", "prepare failed", e); ZgLog.w("player", "prepare failed", e); null }
            runOnUiThread { prepBar?.visibility = View.GONE; if (res == null) fail(failMsg ?: "مقدرتش أقرا اللعبة من الفولدر. اتأكد إنها لسه موجودة وجرّب تاني.") else start(res) }
        }.start()
    }

    private fun hideBars() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        if (android.os.Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.also { it.layoutInDisplayCutoutMode = if (android.os.Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { c -> c.hide(android.view.WindowInsets.Type.systemBars()); c.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideBars() }

    private fun fail(msg: String) {
        loading = false
        status?.text = msg + "\n\n(دوس رجوع)"
    }

    /** Copies the game (and the files it points to) into cache. Returns the path to open, or null. */
    private fun prepare(tree: Uri, path: String): String? {
        val cache = File(cacheDir, "game"); cache.deleteRecursively(); cache.mkdirs()
        val docId = docIdOf(path) ?: return null
        val name = path.substringAfterLast('/')
        val parentId = docId.substringBeforeLast('/', "")
        val ext0 = name.substringAfterLast('.', "").lowercase()
        // big single-file game on shared storage that we can already read: open it where it is, no multi-GB copy
        if (tree.toString() == "direct" && ext0 != "cue" && ext0 != "m3u") {
            val f = File("/storage/emulated/0/" + docId.removePrefix("primary:"))
            if (f.isFile && f.canRead() && f.length() > 256L * 1048576) { ZgLog.w("player", "open in place " + f.length() / 1048576 + " MB"); return f.absolutePath }
        }
        fun sizeOf(id: String): Long = try {
            if (tree.toString() == "direct") File("/storage/emulated/0/" + id.removePrefix("primary:")).length()
            else contentResolver.query(DocumentsContract.buildDocumentUriUsingTree(tree, id), arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L } ?: 0L
        } catch (e: Exception) { 0L }
        fun copy(id: String, outName: String): File? {
            val direct = tree.toString() == "direct"
            val u = if (direct) null else DocumentsContract.buildDocumentUriUsingTree(tree, id)
            val out = File(cache, outName)
            val total = sizeOf(id)
            if (total > 0 && cache.usableSpace < total + 200L * 1048576) { failMsg = "المساحة على الموبايل مش كفاية لتجهيز اللعبة. محتاج حوالي ${(total / 1048576) + 200} ميجا فاضية (المتاح ${cache.usableSpace / 1048576} ميجا). امسح حاجة وجرّب تاني."; ZgLog.w("player", "not enough space"); return null }
            return try { (if (direct) java.io.FileInputStream(File("/storage/emulated/0/" + id.removePrefix("primary:"))) else contentResolver.openInputStream(u!!))?.use { i -> FileOutputStream(out).use { o -> val buf = ByteArray(1 shl 16); var done = 0L; var last = 0L; var n: Int; while (i.read(buf).also { n = it } > 0) { o.write(buf, 0, n); done += n; val now = System.currentTimeMillis(); if (now - last > 300) { last = now; prepProgress(done, total) } } } }; out } catch (e: Exception) { Log.w("ZamanGames", "copy $id", e); ZgLog.w("player", "copy failed $id", e); null }
        }
        val main = copy(docId, name) ?: return null
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext == "cue" || ext == "m3u") {
            for (line in main.readLines(Charsets.ISO_8859_1)) {
                val ref = if (ext == "cue") Regex("FILE\\s+\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1) else line.trim().takeIf { it.isNotEmpty() && !it.startsWith("#") }
                if (ref == null || ref.contains("..")) continue
                val rel = ref.replace('\\', '/')
                val sub = File(cache, rel).parentFile; sub?.mkdirs()
                if (!File(cache, rel).exists()) copy(if (parentId.isEmpty()) rel else "$parentId/$rel", rel)
                // a .m3u points to .cue files that point to .bin files: follow one more level
                if (ext == "m3u" && rel.lowercase().endsWith(".cue")) {
                    for (l2 in File(cache, rel).takeIf { it.exists() }?.readLines(Charsets.ISO_8859_1) ?: emptyList()) {
                        val r2 = Regex("FILE\\s+\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(l2)?.groupValues?.get(1)?.replace('\\', '/') ?: continue
                        if (r2.contains("..") || File(cache, r2).exists()) continue
                        copy(if (parentId.isEmpty()) r2 else "$parentId/$r2", r2)
                    }
                }
            }
        }
        return main.absolutePath
    }

    /** PPSSPP needs its own resource files (graphics atlas, fonts, shaders, per-game compat flags) in system/PPSSPP. Without them the game stays on a grey loading picture (docs.libretro.com/library/ppsspp). They are PPSSPP's open-source assets, not BIOS or firmware. */
    private fun ensurePspAssets() {
        val sp = PlayerPrefs.get(this@PlayerActivity)
        val dest = File(File(filesDir, "system"), "PPSSPP")
        if (sp.getInt("psp_assets_ver", 0) >= 1 && File(dest, "ppge_atlas.zim").exists()) return
        fun copy(path: String, out: File) {
            val kids = assets.list(path) ?: emptyArray()
            if (kids.isEmpty()) { out.parentFile?.mkdirs(); assets.open(path).use { i -> out.outputStream().use { o -> i.copyTo(o) } } }
            else { out.mkdirs(); for (k in kids) copy("$path/$k", File(out, k)) }
        }
        try { copy("ppsspp", dest); sp.edit().putInt("psp_assets_ver", 1).apply(); ZgLog.w("psp", "assets copied to " + dest.path + " ok=" + File(dest, "ppge_atlas.zim").exists()) }
        catch (e: Exception) { ZgLog.w("psp", "assets copy failed", e) }
    }

    private fun start(gamePath: String) {
        if (sys == "psp") ensurePspAssets()
        val core = intent.getStringExtra(X_CORE) ?: ""
        val corePath = CoreStore.pick(this, core) ?: (applicationInfo.nativeLibraryDir + "/lib" + core + "_libretro_android.so")
        if (!File(corePath).exists()) { ZgLog.w("player", "core missing $corePath"); fail("الـ Core ($core) مش جوه التطبيق."); return }
        ZgLog.w("player", "start core=$corePath exists=" + File(corePath).exists() + " game=$gamePath size=" + File(gamePath).length() + " shape=$shape")
        // m40 automatic graphics fallback: a run that never produced a frame, or died, makes the next run use a safer profile; it is remembered per game.
        val gsp = PlayerPrefs.get(this@PlayerActivity)
        gfxStep = gsp.getInt("gfxstep_$gameKey", 0)
        if (core != "play" && gsp.getBoolean("gfxrun_$gameKey", false) && !intent.getBooleanExtra("gfxretry", false) && CoreStore.isDownloaded(this, corePath)) {   // never for Play!: it has no bundled copy to fall back to, and its exit ends in a signal
             CoreStore.markBad(this, corePath); gsp.edit().putBoolean("gfxrun_$gameKey", false).apply(); ZgLog.w("cores", "downloaded core did not finish a run, falling back to the bundled one"); restartingPlayer = true; finish(); startActivity(intent); return }
        if (core != "play" && gsp.getBoolean("gfxrun_$gameKey", false) && !intent.getBooleanExtra("gfxretry", false)) { gfxStep = minOf(gfxStep + 1, 2); gsp.edit().putInt("gfxstep_$gameKey", gfxStep).apply(); ZgLog.w("gfx", "previous run did not finish cleanly: step -> $gfxStep") }
        gsp.edit().putBoolean("gfxrun_$gameKey", true).apply()
        // Play! (PS2) builds its files folder from the EXTERNAL_STORAGE variable at init; a missing one can crash it right at start, so always give it a writable app folder
        if (core == "play") {
            // Play! builds its files folder from EXTERNAL_STORAGE ("Play Data Files" inside it) and needs the JavaVM set (PlayFix); without it the PS2 thread crashed right after start
            try { val home = File(filesDir, "play-home").also { it.mkdirs() }; File(home, "Play Data Files").mkdirs(); val old = System.getenv("EXTERNAL_STORAGE"); android.system.Os.setenv("EXTERNAL_STORAGE", home.absolutePath, true); ZgLog.w("player", "EXTERNAL_STORAGE was=" + old + " now=" + home.absolutePath) } catch (e: Throwable) { ZgLog.w("player", "setenv failed", e) }
            ZgLog.w("player", "playfix result=" + PlayFix.apply(corePath))
            ZgLog.w("player", "gpu check for Play!: " + GlInfo.logForPlay(this))
        }
        val data = GLRetroViewData(this).apply {
            coreFilePath = corePath
            gameFilePath = gamePath
            systemDirectory = File(filesDir, "system").also { it.mkdirs() }.absolutePath      // no BIOS is bundled or downloaded
            savesDirectory = File(filesDir, "saves").also { it.mkdirs() }.absolutePath
            viewportAlignment = alignFor(shape)
            val spq = PlayerPrefs.get(this@PlayerActivity)
            val q = if (spq.getBoolean("batt_$gameKey", spq.getBoolean("battDefault", false))) "low" else (spq.getString("gq_$gameKey", null) ?: spq.getString("quality", null) ?: Bridge.autoQuality(this@PlayerActivity))
            quality = q
            userPickedHigh = (spq.getString("gq_$gameKey", null) ?: spq.getString("quality", null)) == "high" && !spq.getBoolean("batt_$gameKey", spq.getBoolean("battDefault", false))
            // PS2 graphics level: the user's own choice always wins; with no choice on record the device tier decides.
            if (sys == "ps2") ps2AutoRes = ps2AutoPick(spq, gfxStep)
            var vars = qualityVariables(sys, if (gfxStep >= 1 && sys != "psp") "low" else q, gfxStep)
            try {
                val hit = GameProfiles.find(this@PlayerActivity, sys, File(gamePath).name, spq.getBoolean("noprof_$gameKey", false))
                if (hit != null) {
                    vars = vars.filter { v -> !hit.options.containsKey(v.key) }.toTypedArray() + hit.options.map { Variable(it.key, it.value) }.toTypedArray()
                    ZgLog.w("profile", "profile.applied id=" + hit.id + " evidence=" + hit.evidence + " options=" + hit.options)
                }
            } catch (e: Throwable) { ZgLog.w("profile", "apply failed", e) }
            if (sys == "ps2") {
                vars += Variable("play_audio_queue", if(spq.getBoolean("ps2AudioQueue", true)) "enabled" else "disabled")
                vars += Variable("play_bounded_wait", if(spq.getBoolean("ps2BoundedWait", true)) "enabled" else "disabled")
                vars += Variable("play_gs_threaded", if(spq.getBoolean("ps2GsThreaded", false)) "true" else "false")   // off = today's build; only if the user turns it on
                // Experimental EE speed: only what the user chose for THIS game. No value saved = 100% (the profile and default stay as they are). Never automatic.
                val eeUser = spq.getString("ee_$gameKey", null)
                if (eeUser != null && eeUser in setOf("100%", "85%", "70%", "55%")) {
                    vars = vars.filter { it.key != "play_ee_speed" }.toTypedArray() + Variable("play_ee_speed", eeUser)
                    ZgLog.w("eespeed", "user setting for this game: play_ee_speed=$eeUser (experimental, set from the game menu)")
                }
            }
            variables = vars
            val gf = (spq.getString("gf_$gameKey", "") ?: "").ifEmpty { spq.getString("filter", "auto") ?: "auto" }.let { if (it == "auto") "" else it }
            shader = if (gf == "sharp") ShaderConfig.Sharp else if (gf == "off") ShaderConfig.Default
                else if (q != "low" && sys in setOf("nes", "snes", "gb", "gbc", "gba", "genesis", "mastersystem", "atari", "nds")) ShaderConfig.Sharp else ShaderConfig.Default
            ZgLog.w("quality", "level=$q shader=" + shader.javaClass.simpleName + " vars=" + vars.joinToString { it.key + "=" + it.value })
            preferLowLatencyAudio = false     // bigger audio buffer: low-latency mode cuts out when the phone cannot keep a steady frame pace
        }
        srmFile = File(File(filesDir, "sram").also { it.mkdirs() }, Integer.toHexString((intent.getStringExtra(X_PATH) ?: "").hashCode()) + ".srm")
        srmFile?.let { sf -> val bak = File(sf.path + ".bak"); val src = listOf(sf, bak).firstOrNull { it.isFile && it.length() > 0 && runCatching { it.readBytes(); true }.getOrDefault(false) }; src?.let { data.saveRAMState = it.readBytes() } }   // main file, else the previous good copy
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC     // volume keys change game sound
        val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        val vol = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        ZgLog.w("audio", "media volume=$vol/" + am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC) + " ringer=" + am.ringerMode)
        if (vol == 0) android.widget.Toast.makeText(this, "صوت الميديا صفر. ارفعه بزر الصوت.", android.widget.Toast.LENGTH_LONG).show()
        val v = GLRetroView(this, data)
        v.audioEnabled = true
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        var n = 0
        var lastCb = 0L; var lastUn = 0L
        var lastF = 0L; var lastTm = android.os.SystemClock.elapsedRealtime(); var pausedLogged = false
        val tick = object : Runnable { override fun run() {
            if (isDestroyed) return
            // Once per session: the options the bundled core declares, so we tune knobs that really exist.
            if (!coreOptsLogged) try { val co = v.coreOptions(); if (co.isNotEmpty()) { coreOptsLogged = true; ZgLog.w("coreopts", "declared: " + co) } } catch (e: Throwable) { }
            if (sys == "ps2") { val ph = com.swordfish.libretrodroid.LibretroDroid.getPhaseStats(); if (ph.isNotEmpty()) { ZgLog.w("phase", ph.trim()); pGs += phaseNum(ph, "gs_us"); pEe += phaseNum(ph, "ee_vu_us"); pTx += phaseNum(ph, "tx_n"); pDp += phaseNum(ph, "dp_n"); pPresent += phaseNum(ph, "present"); pRuns += phaseNum(ph, "runs"); pWin++ }; val phb = com.swordfish.libretrodroid.LibretroDroid.getPhaseStatsB(); if (phb.isNotEmpty()) ZgLog.w("phase", phb.trim()) }
            var fillTxt = ""; if (n % 3 == 0) try { statsWorker.execute { try { ZgLog.w("device", MemInfoLine.get(this@PlayerActivity)); ZgLog.w("threads", ThreadProbe.threadLine()); ZgLog.w("threads", ThreadProbe.coreLine()) } catch (e: Throwable) { } } } catch (e: Throwable) { }
            try {
                val st = v.audioStats(); ZgLog.w("audio", "t=" + (++n * 5) + "s " + st)
                val m = Regex("callbacks=(\\d+) underruns=(\\d+)").find(st)
                if (m != null) {
                    val cb = m.groupValues[1].toLong(); val un = m.groupValues[2].toLong()
                    if (cb > lastCb) { val fill = Math.round(100f * (1f - (un - lastUn).toFloat() / (cb - lastCb))); fillTxt = " audio_fill=$fill%"; if (n >= 7) audioFill.add(fill) }
                    lastCb = cb; lastUn = un
                }
            } catch (e: Throwable) { }
            // emulated frames per second over this window, so a game that runs slower than the console shows up in the log with its real speed
            try { val nowT = android.os.SystemClock.elapsedRealtime(); val f = v.emuFrames(); if (nowT > lastTm) { val efps = Math.round((f - lastF) * 10000f / (nowT - lastTm)) / 10f; if (n >= 2) fpsSamples.add(Math.round(efps)); val live = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED); if (live) { pausedLogged = false; val vs = v.videoStats(); lastTiming = vs; ZgLog.w("speed", "sys=$sys t=" + (n * 5) + "s emu_fps=" + efps + " menu=" + (menu != null) + fillTxt + " " + vs) } else if (!pausedLogged) { pausedLogged = true; ZgLog.w("speed", "paused sys=$sys t=" + (n * 5) + "s the app is in the background, counters are not advancing, so no fps is reported here") } }; lastF = f; lastTm = nowT } catch (e: Throwable) { }
            // Frame pacing per 10 seconds, once a minute: warm-up and steady state stay readable apart in the log.
            if (n > 0 && n % 12 == 0) try { val tl = v.frameTimeline(); if (tl.isNotEmpty()) { lastTimeline = tl; ZgLog.w("frametime", "t=" + (n * 5) + "s " + tl) } } catch (e: Throwable) { }
            // One bucket every 10 seconds: the core's own counters, so a collapse shows up with the second it started.
            if (pWin > 0 && n % 2 == 0) { phaseBuckets.add("b" + (n / 2) + " win=" + pWin + " gs_us=" + pGs + " ee_us=" + pEe + " tx=" + pTx + " dp=" + pDp + " present=" + pPresent + " runs=" + pRuns); if (phaseBuckets.size > 200) phaseBuckets.removeAt(0); pWin = 0; pGs = 0L; pEe = 0L; pTx = 0L; pDp = 0L; pPresent = 0L; pRuns = 0L }
            if (n < 120) h.postDelayed(this, 5000)     // first 2 minutes only: enough to see underruns, small log
        } }
        h.postDelayed(tick, 3000)
        // Watchdog: if the UI thread does not answer for 3 s, log where it is stuck (this is what an ANR dialog looks like from the inside)
        run {
            val mainT = android.os.Looper.getMainLooper().thread
            val alive = java.util.concurrent.atomic.AtomicLong(android.os.SystemClock.elapsedRealtime())
            val beat = object : Runnable { override fun run() { if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) alive.set(android.os.SystemClock.elapsedRealtime()); if (!isDestroyed) h.postDelayed(this, 500) } }
            h.post(beat)
            val th = Thread({
                var logged = 0L
                while (!isDestroyed) {
                    try { Thread.sleep(1000) } catch (e: InterruptedException) { break }
                    if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) { logged = 0L; alive.set(android.os.SystemClock.elapsedRealtime()); continue }   // background freeze is not an ANR
                    val nowMs = android.os.SystemClock.elapsedRealtime()
                    val blocked = nowMs - alive.get()
                    val st = mainT.stackTrace
                    // An idle main thread parked in nativePollOnce is not a block, and a gap over a minute is a stale timestamp
                    // (the system kills a real ANR at ~5 s). Both used to produce bogus 1146 s / 8118 s reports.
                    val idle = st.isNotEmpty() && (st[0].methodName == "nativePollOnce" || st[0].className == "android.os.MessageQueue")
                    if (blocked > 60000) { alive.set(nowMs); logged = 0L }
                    else if (blocked >= 3000 && !idle && blocked - logged >= 4000) {
                        logged = blocked
                        ZgLog.w("ANR-watch", "UI thread blocked " + blocked / 1000 + "s while resumed, sys=$sys; stack: " + st.take(14).joinToString(" < ") { it.className.substringAfterLast('.') + "." + it.methodName + ":" + it.lineNumber })
                    } else if (blocked < 1500) logged = 0L
                }
            }, "zg-watchdog"); th.isDaemon = true; th.start()
        }
        // Stability hint: if the game runs under about 42 fps for 12 s on balanced/high, suggest a lower level once.
        run {
            var last0 = 0L; var lastT0 = android.os.SystemClock.elapsedRealtime(); val t00 = lastT0; var slow = 0; var told = false
            val mon = object : Runnable { override fun run() {
                if (isDestroyed) return
                val now = android.os.SystemClock.elapsedRealtime(); val f = v.emuFrames()
                val fps = if (now > lastT0) (f - last0) * 1000f / (now - lastT0) else 60f
                last0 = f; lastT0 = now
                val target = if (sys == "n64" || sys == "nds") 0f else 42f   // N64/DS games often run at 30 fps by design: not judged. PAL games run at 50 fps: 42 is safe
                if (menu == null && fps < target) slow++ else slow = 0
                if (slow >= 12 && !told && quality != "low" && now - t00 > 60000) {   // not during warm-up
                    told = true; ZgLog.w("quality", "slow fps=" + fps)
                    android.widget.Toast.makeText(this@PlayerActivity, "اللعبة بطيئة. جرّب مستوى رسومات أقل من الإعدادات.", android.widget.Toast.LENGTH_LONG).show()
                }
                h.postDelayed(this, 1000)
            } }
            h.postDelayed(mon, 5000)
        }
        // The existing FPS setting also controls the detailed PS2 panel, live.
        val sp = PlayerPrefs.get(this@PlayerActivity)
        val tv = TextView(this).apply { setTextColor(0xFF9BE37A.toInt()); setBackgroundColor(0xAA000000.toInt()); textSize = 12f; setPadding(12, 6, 12, 6) }
        root.addView(tv, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).also { it.setMargins(24, 70, 24, 24) })
        var phasePrevious=""; var phaseChanged=android.os.SystemClock.elapsedRealtime()
        var last = v.emuFrames(); var lastT = android.os.SystemClock.elapsedRealtime()
        val fpsTick = object : Runnable { override fun run() {
            if (isDestroyed) return
            val enabled = sp.getBoolean("showPerf", sp.getBoolean("showFps", false))
            tv.visibility = if (enabled) View.VISIBLE else View.GONE
            val corner = sp.getString("fpsCorner", "tr") ?: "tr"
            (tv.layoutParams as FrameLayout.LayoutParams).also { it.gravity = (if(corner.startsWith("t")) Gravity.TOP else Gravity.BOTTOM) or (if(corner.endsWith("l")) Gravity.START else Gravity.END); tv.layoutParams=it }
            if(enabled) try { statsWorker.execute { try {
                val now = android.os.SystemClock.elapsedRealtime(); val f = v.emuFrames()
                if(now > lastT) {
                    val fps = Math.round((f-last)*1000f/(now-lastT))
                    val phase = if(sys == "ps2") com.swordfish.libretrodroid.LibretroDroid.getPhaseStats() else ""
                    if(phase != phasePrevious) { phasePrevious=phase; phaseChanged=now }
                    val txt = "$fps run/s" + if(sys == "ps2") "\n" + PhaseStats.display(phase) + "\nعمر القياس: " + ((now-phaseChanged)/1000) + "s" else " FPS"
                    runOnUiThread { try { tv.text = txt } catch (e: Throwable) { } }
                }
                last=f; lastT=now
            } catch (e: Throwable) { } } } catch (e: Throwable) { }
            h.postDelayed(this,1000)
        } }
        h.post(fpsTick)
        lifecycle.addObserver(v)
        retro = v
        holder.addView(v, ViewGroup.LayoutParams(-1, -1))
        applyShape()
        v.isFocusable = true; v.requestFocus()
        val p = GamePadView(this, sys, { code, down -> retro?.sendKeyEvent(if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, code, 0) },
            { right, x, y -> retro?.sendMotionEvent(if (right) GLRetroView.MOTION_SOURCE_ANALOG_RIGHT else GLRetroView.MOTION_SOURCE_ANALOG_LEFT, x, y, 0) })
        pad = p
        p.onMenuSpot = { r -> menuBtn?.let { b -> val lp = FrameLayout.LayoutParams(r.width().toInt(), r.height().toInt(), Gravity.TOP or Gravity.LEFT); lp.leftMargin = r.left.toInt(); lp.topMargin = r.top.toInt(); b.layoutParams = lp } }
        root.addView(p, FrameLayout.LayoutParams(-1, -1))
        p.post { applyShape() }
        menuBtn?.bringToFront()
        padMap = PadBindings.parse(PlayerPrefs.get(this@PlayerActivity).getString("padmap_$sys", ""))
        (getSystemService(INPUT_SERVICE) as android.hardware.input.InputManager).registerInputDeviceListener(deviceListener, null)
        updatePadVisibility(false)
        status?.let { root.removeView(it) }; status = null
        loading = false
        updatePadVisibility(false)
        lifecycleScope.launch {
            var done = false
            v.getGLRetroEvents().collect { ev -> if (!done && ev is GLRetroView.GLRetroEvents.FrameRendered) { done = true; gotFrame = true; ZgLog.w("video", "first frame holder=" + holder.width + "x" + holder.height + " view=" + v.width + "x" + v.height + " ratio=" + holder.ratio); runOnUiThread { resumeAuto() } } }
        }
        h.postDelayed({ if (!gotFrame && !isFinishing) escalateGfx("no frame in 15 s") }, 15000)
        showFirstHint()
        lifecycleScope.launch { v.getGLRetroErrors().collect { runOnUiThread { showError(it) } } }
    }

    private fun showError(code: Int) {
        ZgLog.w("player", "core error code=$code")
        if (!errorShown && escalateGfx("core error $code")) return
        errorShown = true
        pad?.visibility = View.GONE
        val t = TextView(this).apply {
            text = "اللعبة ماشتغلتش (كود $code). ممكن الملف تالف أو النوع غلط.\n\n(دوس رجوع)"
            setTextColor(0xFFE8EDF4.toInt()); setBackgroundColor(0xEE0A1020.toInt()); textSize = 17f; gravity = Gravity.CENTER; setPadding(40, 40, 40, 40)
        }
        root.addView(t, FrameLayout.LayoutParams(-1, -1))
    }

    private fun alignFor(s: String) = if (s == "full") ViewportAlignment.STRETCH else ViewportAlignment.CENTER

    /** Display aspect of each console. The picture is put in a box of this shape, so a wrong size reported by a core cannot make a thin strip. 0 = let the core decide (DS, two screens). */
    private fun nativeRatio(s: String): Float = when (s) {
        "psp" -> 16f / 9f; "gba" -> 3f / 2f; "gb", "gbc" -> 10f / 9f; "nds" -> 0f
        else -> 4f / 3f
    }

    /** Picture shape: "fill" (default, the picture covers the whole screen, stretched) or "orig" (the console's own shape, black bars). */
    override fun onConfigurationChanged(c: android.content.res.Configuration) {
        super.onConfigurationChanged(c)
        if (::holder.isInitialized) { applyShape(); hideBars() }
    }

    /** Per-game choice first. Otherwise landscape (the consoles we run are all landscape, DS is the exception), unless the old global choice was portrait. */
    private fun orientPref(): String {
        val sp = PlayerPrefs.get(this@PlayerActivity)
        sp.getString("orient_$gameKey", null)?.let { if (it == "auto" || it == "land" || it == "port") return it }
        if (sp.getString("orient", "auto") == "port") return "port"
        return if (sys == "nds") "auto" else "land"
    }
    private fun applyOrientation() {
        requestedOrientation = when (orientPref()) {
            "port" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            "land" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE   // opens landscape even when the phone's auto-rotate is off
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        }
    }

    /** Landscape: tell the on-screen controls how much of each side the display cutout takes, so no button sits under the notch. The picture still fills the whole screen. */
    private fun applySafe() {
        val dc = if (android.os.Build.VERSION.SDK_INT >= 28) window.decorView.rootWindowInsets?.displayCutout else null
        pad?.setSafe(dc?.safeInsetLeft ?: 0, dc?.safeInsetRight ?: 0)
    }

    private fun pictureShape() = PlayerPrefs.get(this@PlayerActivity).getString("pictureShape", "fill") ?: "fill"

    private fun applyShape() {
        val dm = resources.displayMetrics
        val portrait = dm.heightPixels > dm.widthPixels
        // portrait: never stretch the picture tall. Correct shape, full width, at the top, controls below it.
        val fill = pictureShape() == "fill" && !portrait
        val r = if (fill) 0f else if (pictureShape() == "43") 4f / 3f else nativeRatio(sys)
        holder.ratio = r
        holder.topAlign = portrait
        holder.topInset = if (portrait) (window.decorView.rootWindowInsets?.displayCutout?.safeInsetTop ?: 0) else 0
        holder.bottomReserve = if (portrait) (pad?.let { p2 -> if (p2.height > 0) (p2.height - p2.controlsTop()).toInt() + (8 * dm.density).toInt() else 0 } ?: 0) else 0
        retro?.viewportAlignment = if (fill || r > 0f) ViewportAlignment.STRETCH else ViewportAlignment.CENTER
        holder.requestLayout()
        applySafe()
    }

    // ---- physical gamepad ----
    private var padMap: Map<Int, Int> = emptyMap()
    private var captureFor = -1
    private var padConnected = false
    private var editPanel: View? = null
    private var lastHx = 0f; private var lastHy = 0f
    private var trigL = false; private var trigR = false
    /** One counter out of a core phase line, 0 when the core did not report it. */
    private fun phaseNum(line: String, key: String): Long = Regex("(?:^|\\s)" + key + "=(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L

    private val analogSys get() = sys == "n64" || sys == "dc" || sys == "ps2" || sys == "psp"

    private fun isPadDevice(d: android.view.InputDevice?): Boolean {
        if (d == null || d.isVirtual) return false
        val src = d.sources
        return (src and android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD ||
            (src and android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK
    }

    private fun anyPad(): Boolean = android.view.InputDevice.getDeviceIds().any { isPadDevice(android.view.InputDevice.getDevice(it)) }

    private val deviceListener = object : android.hardware.input.InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) { updatePadVisibility(true) }
        override fun onInputDeviceRemoved(id: Int) { updatePadVisibility(true) }
        override fun onInputDeviceChanged(id: Int) { updatePadVisibility(false) }
    }

    /** Hides the on-screen pad while a real controller is connected (except while editing it). */
    private fun updatePadVisibility(announce: Boolean) {
        val now = anyPad()
        if (announce && now != padConnected) {
            android.widget.Toast.makeText(this, if (now) "الجويستيك اتوصل. أزرار الشاشة اتخفت." else "الجويستيك اتفصل. أزرار الشاشة رجعت.", android.widget.Toast.LENGTH_SHORT).show()
            ZgLog.w("pad", "controller " + (if (now) "connected" else "disconnected"))
        }
        padConnected = now
        if (!loading && errorShown.not()) pad?.visibility = if (now && editPanel == null) View.GONE else View.VISIBLE
    }
    private var errorShown = false
    private var gfxStep = 0
    private var gotFrame = false
    private var gfxRestarted = false

    /** Moves this game to the next safer graphics profile and reopens it once. Returns false when there is nothing safer left. */
    private fun escalateGfx(reason: String): Boolean {
        if (gfxRestarted || gfxStep >= 2) return false
        gfxRestarted = true
        val sp = PlayerPrefs.get(this@PlayerActivity)
        val next = gfxStep + 1
        sp.edit().putInt("gfxstep_$gameKey", next).putBoolean("gfxrun_$gameKey", false).apply()
        ZgLog.w("gfx", "$reason: step $gfxStep -> $next, reopening")
        android.widget.Toast.makeText(this, "الصورة مش تمام، بغيّر إعدادات الرسم لوحدي...", android.widget.Toast.LENGTH_LONG).show()
        val i = Intent(intent).putExtra("gfxretry", true)
        restartingPlayer = true; finish(); startActivity(i)
        return true
    }

    override fun dispatchKeyEvent(ev: KeyEvent): Boolean {
        val code = ev.keyCode
        val fromPad = isPadDevice(ev.device) && (ev.source and android.view.InputDevice.SOURCE_KEYBOARD) != android.view.InputDevice.SOURCE_KEYBOARD || (ev.source and android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD
        if (!fromPad) return super.dispatchKeyEvent(ev)
        if (code == KeyEvent.KEYCODE_BUTTON_MODE) { if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0) toggleMenu(); return true }
        if (!PadBindings.isPadKey(code)) return super.dispatchKeyEvent(ev)
        if (captureFor != -1) {
            if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0) {
                val m = padMap.toMutableMap(); PadBindings.bind(m, code, captureFor); padMap = m
                PlayerPrefs.get(this@PlayerActivity).edit().putString("padmap_$sys", PadBindings.format(m)).commit(); SettingsOps.record(this@PlayerActivity, PlayerPrefs.get(this@PlayerActivity), sys, "padmap", PadBindings.format(m), true, "pad_bind")
                ZgLog.w("pad", "bind " + KeyEvent.keyCodeToString(code) + " -> " + KeyEvent.keyCodeToString(captureFor))
                captureFor = -1; showBindings()
            }
            return true
        }
        if (menu != null || editPanel != null || retro == null || loading) return super.dispatchKeyEvent(ev)
        if (ev.repeatCount > 0) return true
        val out = PadBindings.translate(padMap, code)
        if (out != -1) retro?.sendKeyEvent(if (ev.action == KeyEvent.ACTION_DOWN) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, out, 0)
        return true
    }

    override fun dispatchGenericMotionEvent(ev: android.view.MotionEvent): Boolean {
        if ((ev.source and android.view.InputDevice.SOURCE_JOYSTICK) != android.view.InputDevice.SOURCE_JOYSTICK || ev.action != android.view.MotionEvent.ACTION_MOVE)
            return super.dispatchGenericMotionEvent(ev)
        val r = retro
        if (r == null || loading || menu != null || editPanel != null) return true
        fun ax(a: Int): Float { val d = ev.device?.getMotionRange(a, ev.source) ?: return 0f; val v = ev.getAxisValue(a); return if (Math.abs(v) > d.flat.coerceAtLeast(0.12f)) v else 0f }
        val hx = ev.getAxisValue(android.view.MotionEvent.AXIS_HAT_X); val hy = ev.getAxisValue(android.view.MotionEvent.AXIS_HAT_Y)
        val lx = ax(android.view.MotionEvent.AXIS_X); val ly = ax(android.view.MotionEvent.AXIS_Y)
        var dx = hx; var dy = hy
        if (analogSys) {
            r.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, lx, ly, 0)
            val rx = if (ax(android.view.MotionEvent.AXIS_Z) != 0f || ax(android.view.MotionEvent.AXIS_RZ) != 0f) ax(android.view.MotionEvent.AXIS_Z) else ax(android.view.MotionEvent.AXIS_RX)
            val ry = if (ax(android.view.MotionEvent.AXIS_Z) != 0f || ax(android.view.MotionEvent.AXIS_RZ) != 0f) ax(android.view.MotionEvent.AXIS_RZ) else ax(android.view.MotionEvent.AXIS_RY)
            r.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, rx, ry, 0)
        } else if (dx == 0f && dy == 0f) {
            // digital systems: the left stick drives the d-pad
            dx = if (Math.abs(lx) > 0.5f) Math.signum(lx) else 0f; dy = if (Math.abs(ly) > 0.5f) Math.signum(ly) else 0f
        }
        if (dx != lastHx || dy != lastHy) { lastHx = dx; lastHy = dy; r.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, dx, dy, 0) }
        val lt = maxOf(ev.getAxisValue(android.view.MotionEvent.AXIS_LTRIGGER), ev.getAxisValue(android.view.MotionEvent.AXIS_BRAKE)) > 0.5f
        val rt = maxOf(ev.getAxisValue(android.view.MotionEvent.AXIS_RTRIGGER), ev.getAxisValue(android.view.MotionEvent.AXIS_GAS)) > 0.5f
        if (lt != trigL) { trigL = lt; r.sendKeyEvent(if (lt) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, PadBindings.translate(padMap, KeyEvent.KEYCODE_BUTTON_L2).takeIf { it != -1 } ?: KeyEvent.KEYCODE_BUTTON_L2, 0) }
        if (rt != trigR) { trigR = rt; r.sendKeyEvent(if (rt) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, PadBindings.translate(padMap, KeyEvent.KEYCODE_BUTTON_R2).takeIf { it != -1 } ?: KeyEvent.KEYCODE_BUTTON_R2, 0) }
        return true
    }

    // ---- remap screen ----
    private fun logicalName(c: Int): String = when (c) {
        KeyEvent.KEYCODE_BUTTON_A -> "A"; KeyEvent.KEYCODE_BUTTON_B -> "B"; KeyEvent.KEYCODE_BUTTON_X -> "X"; KeyEvent.KEYCODE_BUTTON_Y -> "Y"
        KeyEvent.KEYCODE_BUTTON_L1 -> "L"; KeyEvent.KEYCODE_BUTTON_R1 -> "R"; KeyEvent.KEYCODE_BUTTON_L2 -> "L2"; KeyEvent.KEYCODE_BUTTON_R2 -> "R2"
        KeyEvent.KEYCODE_BUTTON_START -> "START"; KeyEvent.KEYCODE_BUTTON_SELECT -> "SELECT"
        KeyEvent.KEYCODE_DPAD_UP -> "فوق"; KeyEvent.KEYCODE_DPAD_DOWN -> "تحت"; KeyEvent.KEYCODE_DPAD_LEFT -> "شمال"; else -> "يمين"
    }

    private fun physicalFor(logical: Int): String {
        val ps = padMap.filter { it.value == logical }.keys
        if (ps.isNotEmpty()) return ps.joinToString(" + ") { KeyEvent.keyCodeToString(it).removePrefix("KEYCODE_") }
        return if (padMap[logical] == -1) "مش مربوط" else "الافتراضي"
    }

    private fun showBindings() {
        closeMenu()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setBackgroundColor(0xF002183F.toInt()); setPadding(40, 30, 40, 30) }
        TextView(this).apply { text = if (captureFor == -1) "ربط أزرار الجويستيك" else "دوس على الزرار اللي عايزه لـ " + logicalName(captureFor); setTextColor(0xFF7FB0FF.toInt()); textSize = 20f; gravity = Gravity.CENTER; col.addView(this) }
        TextView(this).apply { text = if (anyPad()) "الجويستيك متوصل." else "مفيش جويستيك متوصل دلوقتي. وصّله الأول."; setTextColor(0xFFE8EDF4.toInt()); textSize = 14f; gravity = Gravity.CENTER; col.addView(this) }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (c in PadBindings.LOGICAL) {
            Button(this).apply {
                text = logicalName(c) + "   <-   " + physicalFor(c); setTextColor(0xFFE8EDF4.toInt()); isAllCaps = false; textSize = 15f
                setBackgroundColor(if (captureFor == c) 0xFF3B82F6.toInt() else 0xFF141E36.toInt())
                setOnClickListener { captureFor = c; showBindings() }
                list.addView(this, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = 8 })
            }
        }
        col.addView(android.widget.ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        Button(this).apply {
            text = "رجّع الافتراضي"; setTextColor(0xFFE8EDF4.toInt()); setBackgroundColor(0xFF141E36.toInt()); isAllCaps = false
            setOnClickListener { padMap = emptyMap(); captureFor = -1; PlayerPrefs.get(this@PlayerActivity).edit().remove("padmap_$sys").commit(); SettingsOps.record(this@PlayerActivity, PlayerPrefs.get(this@PlayerActivity), sys, "padmap", "<reset>", true, "pad_bind"); showBindings() }
            col.addView(this, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = 8 })
        }
        Button(this).apply {
            text = "تمام"; setTextColor(0xFFE8EDF4.toInt()); setBackgroundColor(0xFF3B82F6.toInt()); isAllCaps = false
            setOnClickListener { captureFor = -1; closeMenu() }
            col.addView(this, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = 8 })
        }
        val sv = android.widget.ScrollView(this).apply { setBackgroundColor(0xEE0A1020.toInt()); isFillViewport = true; addView(col, ViewGroup.LayoutParams(-1, -2)) }
        menu = sv
        root.addView(sv, FrameLayout.LayoutParams(-1, -1))
    }

    // ---- on-screen pad editor ----
    private fun startEdit() {
        val p = pad ?: return
        closeMenu()
        p.visibility = View.VISIBLE
        p.editMode = true
        p.alpha = 1f
        val d = resources.displayMetrics.density
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xEE0C1730.toInt()); setPadding((14 * d).toInt(), (8 * d).toInt(), (14 * d).toInt(), (8 * d).toInt()); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        TextView(this).apply { text = "وضع تعديل الأزرار: اسحب أي زر لمكانه"; setTextColor(0xFFFFFFFF.toInt()); textSize = 15f; setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER; col.addView(this, LinearLayout.LayoutParams(-1, -2)) }
        fun seekRow(label: String, cur: Int, f: (Int) -> Unit): android.widget.SeekBar {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
            TextView(this).apply { text = label; setTextColor(0xFFE8EDF4.toInt()); textSize = 13f; row.addView(this, LinearLayout.LayoutParams((78 * d).toInt(), -2)) }
            val sb = android.widget.SeekBar(this).apply {
                max = 100; progress = cur; layoutDirection = View.LAYOUT_DIRECTION_LTR
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: android.widget.SeekBar?, v: Int, user: Boolean) { if (user) f(v) }
                    override fun onStartTrackingTouch(sb: android.widget.SeekBar?) { p.beginChange() }
                    override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
                })
            }
            row.addView(sb, LinearLayout.LayoutParams(0, -2, 1f)); col.addView(row, LinearLayout.LayoutParams(-1, -2))
            return sb
        }
        val sizeBar = seekRow("حجم الزر", 33) { v -> p.setSelectedScale(0.5f + v / 100f * 1.5f) }
        val opBar = seekRow("شفافية الزر", 100) { v -> p.setSelectedOpacity(0.15f + v / 100f * 0.85f) }
        val hideRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        fun chip(t: String, bg: Int = 0xFF141E36.toInt(), f: () -> Unit) = Button(this).apply {
            text = t; textSize = 13f; isAllCaps = false; setTextColor(0xFFFFFFFF.toInt()); bgR(bg); minHeight = 0; minimumHeight = (36 * d).toInt(); setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0); setOnClickListener { f() }
        }
        fun lp() = LinearLayout.LayoutParams(-2, -2).also { it.marginEnd = (6 * d).toInt(); it.topMargin = (4 * d).toInt() }
        val hideBtn = chip("إخفاء الزر") { if (!p.hideSelected()) android.widget.Toast.makeText(this, "الزر ده أساسي ومينفعش يتخفي. اختار L أو R أو Select.", android.widget.Toast.LENGTH_SHORT).show() }
        hideBtn.isEnabled = false
        val tray = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val trayTitle = TextView(this).apply { text = "أزرار مخفية: "; setTextColor(0xFFE8EDF4.toInt()); textSize = 13f }
        fun refreshTray() {
            tray.removeAllViews(); val hs = p.hiddenControls()
            if (hs.isEmpty()) { tray.visibility = View.GONE; return }
            tray.visibility = View.VISIBLE; tray.addView(trayTitle.also { (it.parent as? ViewGroup)?.removeView(it) })
            for ((id, lab) in hs) tray.addView(chip("$lab +") { p.restoreControl(id) }, lp())
        }
        p.onSelInfo = { sc, op, ch ->
            sizeBar.isEnabled = sc > 0f; opBar.isEnabled = sc > 0f; hideBtn.isEnabled = ch
            if (sc > 0f) { sizeBar.progress = ((sc - 0.5f) / 1.5f * 100f).toInt().coerceIn(0, 100); opBar.progress = ((op - 0.15f) / 0.85f * 100f).toInt().coerceIn(0, 100) }
        }
        p.onHiddenChanged = { refreshTray() }
        sizeBar.isEnabled = false; opBar.isEnabled = false
        col.addView(tray, LinearLayout.LayoutParams(-1, -2))
        refreshTray()
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; gravity = Gravity.CENTER }
        row.addView(hideBtn, lp())
        row.addView(chip("تراجع") { if (!p.undo()) android.widget.Toast.makeText(this, "مفيش حاجة تتراجع عنها.", android.widget.Toast.LENGTH_SHORT).show() }, lp())
        row.addView(chip("رجّعه للأصل", 0xFF4A1D1D.toInt()) {
            android.app.AlertDialog.Builder(this).setMessage("ترجّع كل أزرار الجهاز ده لمكانها الأصلي؟").setPositiveButton("أيوه") { _, _ -> p.resetLayout() }.setNegativeButton("لأ", null).show()
        }, lp())
        row.addView(chip("تم", 0xFF3B82F6.toInt()) { endEdit() }, lp())
        col.addView(row, LinearLayout.LayoutParams(-1, -2))
        editPanel = col
        val pw = minOf(resources.displayMetrics.widthPixels - (24 * d).toInt(), (440 * d).toInt())
        root.addView(col, FrameLayout.LayoutParams(pw, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).also { it.topMargin = (8 * d).toInt() })
    }

    private fun endEdit() {
        val p = pad ?: return
        p.editMode = false; p.onSelect = null; p.onSelInfo = null; p.onHiddenChanged = null; p.alpha = p.opacity
        editPanel?.let { root.removeView(it) }; editPanel = null
        updatePadVisibility(false)
    }

    // ---- pause menu (m40: a short main list, details live in two sub screens) ----
    private fun toggleMenu() {
        if (loading || retro == null) { finish(); return }
        if (editPanel != null) { endEdit(); return }
        if (captureFor != -1) { captureFor = -1; closeMenu(); return }
        if (menu != null) { closeMenu(); return }
        pad?.releaseAll()
        openMain()
    }


    private fun View.bgR(c: Int) { val d = resources.displayMetrics.density; background = android.graphics.drawable.GradientDrawable().also { it.setColor(c); it.cornerRadius = 14 * d } }






    // ---- m47: first-time hint, screenshot share ----
    private fun showFirstHint() {
        val sp = PlayerPrefs.get(this@PlayerActivity)
        if (sp.getBoolean("hint_$gameKey", false)) return
        sp.edit().putBoolean("hint_$gameKey", true).apply()
        val txt = when (sys) {
            "psx", "psp", "dc" -> "الأزرار على الشاشة زي الجويستيك. زر ☰ فوق للقايمة."
            "n64" -> "العصا للحركة والأزرار على اليمين. زر ☰ فوق للقايمة."
            else -> "الأسهم شمال والأزرار يمين. زر ☰ فوق للقايمة."
        }
        val d = resources.displayMetrics.density
        val t = TextView(this).apply { text = txt; setTextColor(0xFFFFFFFF.toInt()); textSize = 15f; gravity = Gravity.CENTER; bgR(0xE6141E36.toInt()); setPadding((16 * d).toInt(), (12 * d).toInt(), (16 * d).toInt(), (12 * d).toInt()); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        root.addView(t, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL or Gravity.TOP).also { it.topMargin = (60 * d).toInt() })
        val gone = Runnable { try { root.removeView(t) } catch (e: Exception) { } }
        t.setOnClickListener { gone.run() }
        t.postDelayed(gone, 4000)
    }

    private fun shareShot() {
        val v = retro ?: return
        closeMenu()
        val bmp = android.graphics.Bitmap.createBitmap(maxOf(v.width, 1), maxOf(v.height, 1), android.graphics.Bitmap.Config.ARGB_8888)
        try {
            android.view.PixelCopy.request(v, bmp, { res ->
                if (res != android.view.PixelCopy.SUCCESS) { android.widget.Toast.makeText(this, "ماقدرتش ألتقط الصورة.", android.widget.Toast.LENGTH_SHORT).show(); return@request }
                try {
                    val f = File(File(cacheDir, "updates").also { it.mkdirs() }, "zaman-shot.png")
                    f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                    val uri = androidx.core.content.FileProvider.getUriForFile(this, "com.sanasoftware.zamangames.fileprovider", f)
                    val i = Intent(Intent.ACTION_SEND).apply { type = "image/png"; putExtra(Intent.EXTRA_STREAM, uri); putExtra(Intent.EXTRA_TEXT, "من ألعاب زمان"); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    startActivity(Intent.createChooser(i, "شارك الصورة"))
                } catch (e: Exception) { android.widget.Toast.makeText(this, "ماقدرتش أشارك الصورة.", android.widget.Toast.LENGTH_SHORT).show() }
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        } catch (e: Exception) { android.widget.Toast.makeText(this, "ماقدرتش ألتقط الصورة.", android.widget.Toast.LENGTH_SHORT).show() }
    }

    // ---- m48: one sheet with three tabs (اللعبة / الشاشة / التحكم). No duplicates: every function appears once. ----
    private fun openMain() = openHtmlMenu()







    // ---- saved moments: 4 slots plus an automatic one ----
    private fun stateFile(slot: String) = File(File(File(filesDir, "states"), gameKey).also { it.mkdirs() }, "$slot.state")

    private fun saveState(slot: String): Boolean {
        val v = retro ?: return false
        return try {
            val d = v.serializeState()
            if (d.isEmpty()) false else { val f = stateFile(slot); val t = File(f.path + ".tmp"); t.writeBytes(d); t.renameTo(f); true }
        } catch (e: Throwable) { ZgLog.w("state", "save $slot failed", e); false }
    }

    private fun loadState(slot: String): Boolean {
        val v = retro ?: return false
        val f = stateFile(slot); if (!f.exists()) return false
        return try { v.unserializeState(f.readBytes()) } catch (e: Throwable) { ZgLog.w("state", "load $slot failed", e); false }
    }

    /** Two minutes in the background: write a verified PS2 state so a LOW_MEMORY kill does not lose the session. The core stays alive, so a normal return is still instant. */
    private fun scheduleBgState() {
        cancelBgState()
        val job = Runnable {
            if (isFinishing || isDestroyed || autoReady.not()) return@Runnable
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return@Runnable
            try { statsWorker.execute { try {
                if (retro == null) return@execute
                val ok = saveState("bg")
                val f = stateFile("bg"); val bytes = if (f.exists()) f.length() else 0L
                if (ok && bytes > 0) { File(f.path + ".pending").writeText("1"); ZgLog.w("state", "bg state saved while backgrounded bytes=" + bytes) }
                else { ZgLog.w("state", "bg state save failed, the session is left as it is") }
            } catch (e: Throwable) { ZgLog.w("state", "bg state save crashed", e) } } } catch (e: Throwable) { }
        }
        bgJob = job; uiH.postDelayed(job, 120000)
    }

    private fun cancelBgState() { bgJob?.let { try { uiH.removeCallbacks(it) } catch (e: Throwable) { } }; bgJob = null }

    /** A restored PS2 state once ran at 0 fps; if no frame moves in 5 s, drop it and start the game normally instead of leaving a frozen picture. */
    private fun watchRestoreHealth() {
        val v0 = retro ?: return
        val f0 = v0.emuFrames()
        uiH.postDelayed({ try {
            val moved = (retro?.emuFrames() ?: f0) - f0
            ZgLog.w("state", "restore health frames_in_5s=" + moved)
            if (moved <= 0) {
                ZgLog.w("state", "restored state produced no frames, starting the game cold")
                try { stateFile("bg").delete() } catch (e: Exception) { }
                restartingPlayer = true; finish(); startActivity(intent)
            }
        } catch (e: Throwable) { } }, 5000)
    }

    private fun resumeAuto() {
        val sp = PlayerPrefs.get(this@PlayerActivity)
        // PS2 (Play!): a state saved while the game was frozen or half loaded kept the next run at 0 fps, so PS2 does not auto-save or auto-resume
        if (sys == "ps2") {
            try { stateFile("auto").delete() } catch (e: Exception) { }
            val bg = stateFile("bg"); val marker = File(bg.path + ".pending")
            if (bg.exists() && marker.exists() && bg.length() > 0) {
                val ok = loadState("bg")
                ZgLog.w("state", "ps2: background state restore ok=" + ok + " bytes=" + bg.length())
                try { marker.delete() } catch (e: Exception) { }
                if (ok) { android.widget.Toast.makeText(this, "كمّلنا من آخر لحظة قبل ما النظام يقفل التطبيق", android.widget.Toast.LENGTH_SHORT).show(); watchRestoreHealth() }
                else { try { bg.delete() } catch (e: Exception) { } }
            } else { ZgLog.w("state", "ps2: no background state to restore"); try { if (bg.exists()) bg.delete() } catch (e: Exception) { } }
            autoReady = true; return
        }
        if (sp.getBoolean("autoresume", true) && stateFile("auto").exists()) {
            val ok = loadState("auto")
            ZgLog.w("state", "auto-resume ok=$ok")
            if (ok) android.widget.Toast.makeText(this, "كمّلنا من آخر مرة لعبت فيها", android.widget.Toast.LENGTH_SHORT).show()
        }
        autoReady = true
    }


    private fun closeMenu() {
        activeActionMode?.let { runCatching { it.finish() } }; activeActionMode=null
        val old=menu; menu=null
        old?.let { root.removeView(it); if(it is android.webkit.WebView) { runCatching { it.stopLoading(); it.removeJavascriptInterface("ZGMenu"); it.destroy() } } }
    }
    override fun onActionModeStarted(mode: android.view.ActionMode) { super.onActionModeStarted(mode); activeActionMode=mode }
    override fun onActionModeFinished(mode: android.view.ActionMode) { if(activeActionMode === mode) activeActionMode=null; super.onActionModeFinished(mode) }


    // ---- in-game menu (HTML). Back button and the menu button close it through toggleMenu(). ----
    private inner class MenuJs {
        private val sp get() = PlayerPrefs.get(this@PlayerActivity)
        @android.webkit.JavascriptInterface fun state(): String {
            val o = org.json.JSONObject()
            val ms = GamePadView.modes(sys)
            o.put("waitguard", if(sp.getBoolean("ps2BoundedWait", true)) "1" else "0")
            o.put("eespeed", sp.getString("ee_$gameKey", "100%") ?: "100%")
            o.put("gfile", java.io.File(intent.getStringExtra(X_PATH) ?: "").name).put("ps2", sys == "ps2").put("audioq", if(sp.getBoolean("ps2AudioQueue", true)) "1" else "0")
            o.put("gsthread", if(sp.getBoolean("ps2GsThreaded", false)) "1" else "0")
            o.put("bench", if (benchOn) "1" else "0")
            o.put("perf", if(sp.getBoolean("showPerf", sp.getBoolean("showFps", false))) "1" else "0")
            o.put("shape", pictureShape()).put("orient", orientPref())
            o.put("quality", sp.getString("gq_$gameKey", "") ?: "").put("filter", sp.getString("gf_$gameKey", "") ?: "")
            o.put("profile", if (sp.getBoolean("noprof_$gameKey", false)) "0" else "1")
            o.put("batt", if (sp.getBoolean("batt_$gameKey", sp.getBoolean("battDefault", false))) "1" else "0")
            o.put("mode", pad?.currentMode ?: ms[0]).put("modes", org.json.JSONArray(ms.toList()))
            o.put("scope", if (sp.getString("gmode_$gameKey", null) != null) "game" else "sys")
            o.put("swap", if (pad?.swapped == true) "r" else "l").put("haptics", if (sp.getBoolean("padHaptics", true)) "1" else "0")
            val sl = org.json.JSONArray(); for (i in 1..4) if (stateFile("slot$i").exists()) sl.put(i); o.put("slots", sl)
            return o.toString()
        }
        @android.webkit.JavascriptInterface fun set(key: String, v: String) { runOnUiThread {
            if(isFinishing || isDestroyed) return@runOnUiThread
            when (key) {
                "waitguard" -> sp.edit().putBoolean("ps2BoundedWait", v == "1").commit()
                "audioq" -> sp.edit().putBoolean("ps2AudioQueue", v == "1").commit()
                "gsthread" -> sp.edit().putBoolean("ps2GsThreaded", v == "1").commit()
                "bench" -> if (v == "1") benchStart() else benchFinish()
                "perf" -> sp.edit().putBoolean("showPerf", v == "1").commit()
                "shape" -> { sp.edit().putString("pictureShape", v).commit(); applyShape() }
                "orient" -> { sp.edit().putString("orient_$gameKey", v).commit(); applyOrientation() }
                "quality" -> if (v.isEmpty()) sp.edit().remove("gq_$gameKey").commit() else sp.edit().putString("gq_$gameKey", v).commit()
                "filter" -> if (v.isEmpty()) sp.edit().remove("gf_$gameKey").commit() else sp.edit().putString("gf_$gameKey", v).commit()
                "eespeed" -> if (v == "100%" || v == "85%" || v == "70%" || v == "55%") { if (v == "100%") sp.edit().remove("ee_$gameKey").commit() else sp.edit().putString("ee_$gameKey", v).commit() }
                "profile" -> sp.edit().putBoolean("noprof_$gameKey", v == "0").commit()
                "batt" -> sp.edit().putBoolean("batt_$gameKey", v == "1").commit()
                "mode" -> { if (sp.getString("gmode_$gameKey", null) != null) { sp.edit().putString("gmode_$gameKey", v).commit(); GamePadView.gameMode = v } else sp.edit().putString("padmode_$sys", v).commit(); pad?.setMode(v) }
                "scope" -> { if (v == "sys") { sp.edit().remove("gmode_$gameKey").commit(); GamePadView.gameMode = null; pad?.setMode(GamePadView.modeOf(sp, sys)) } else { val cur = pad?.currentMode ?: GamePadView.modes(sys)[0]; sp.edit().putString("gmode_$gameKey", cur).commit(); GamePadView.gameMode = cur } }
                "swap" -> pad?.let { it.swapped = (v == "r") }
                "haptics" -> sp.edit().putBoolean("padHaptics", v == "1").commit()
            }
            ZgLog.w("settings", "saved game=" + gameKey + " key=" + key + " value=" + v)
            SettingsOps.record(this@PlayerActivity, sp, gameKey, key, v, true, "player_menu")
            val saved = state()
            (menu as? android.webkit.WebView)?.evaluateJavascript("window.ZGMenuSaved && window.ZGMenuSaved(" + saved + ")", null)
        } }
        @android.webkit.JavascriptInterface fun slot(n: Int, save: Boolean) {
            if (n !in 1..4) return
            runOnUiThread {
                var ok = false
                try { ok = if (save) saveState("slot$n") else loadState("slot$n") } catch (e: Exception) { ZgLog.w("state", "slot failed", e) }
                ZgLog.w("state", "slot completed n=$n save=$save ok=$ok")
                (menu as? android.webkit.WebView)?.evaluateJavascript("window.ZGMenuSlotDone && window.ZGMenuSlotDone(" + n + "," + save + "," + ok + ")", null)
            }
        }
        @android.webkit.JavascriptInterface fun action(a: String) { runOnUiThread {
            if(isFinishing || isDestroyed) return@runOnUiThread
            when (a) {
                "resume" -> closeMenu()
                "exit" -> { try { retro?.pauseForExit() } catch (e: Throwable) { }; closeMenu(); try { ZgLog.w("player", "exit pressed by user (menu action)") } catch (e: Throwable) { }; finish() }
                "reset" -> { retro?.reset(); closeMenu() }
                "shot" -> shareShot()
                "perflog" -> sharePerfLog()
                "edit" -> { closeMenu(); startEdit() }
                "bind" -> showBindings()
            }
        } }
    }

    /**
     * PS2 bench, one button in the PS2 menu: clears the session samples and starts a measured window on the game
     * already running, so the user only plays. The summary reads the same numbers the report would send.
     */
    private fun benchStart() {
        benchOn = true; benchStart = android.os.SystemClock.elapsedRealtime()
        fpsSamples.clear(); audioFill.clear(); phaseBuckets.clear()
        ZgLog.w("bench", "started")
        runOnUiThread {
            try {
                if (isFinishing || isDestroyed) return@runOnUiThread
                benchBanner?.let { root.removeView(it) }
                val t = android.widget.TextView(this)
                t.text = "قياس الأداء شغال. العب دقيقتين، وبعدين افتح القائمة واضغط «ابعت القياس»."
                t.setTextColor(0xFFFFFFFF.toInt()); t.textSize = 14f
                t.setBackgroundColor(0xB3000000.toInt()); t.setPadding(24, 16, 24, 16)
                t.isClickable = false; t.isFocusable = false; t.isLongClickable = false   // touches go through to the game
                val lp = FrameLayout.LayoutParams(-2, -2)
                lp.gravity = android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL
                lp.topMargin = 48
                root.addView(t, lp); benchBanner = t
                // Safety: the banner takes itself off after 5 minutes even if nothing else runs.
                root.postDelayed({
                    try { if (benchBanner === t) { root.removeView(t); benchBanner = null } } catch (e: Throwable) { }
                    if (benchOn) { benchOn = false; ZgLog.w("bench", "auto-stopped after 300s, nothing was sent") }
                }, 300000L)
            } catch (e: Throwable) { }
        }
    }

    /** The three numbers the summary shows, straight from the per-second samples. Never throws. */
    private fun benchStats(): IntArray {
        return try {
            val a = fpsSamples.toIntArray()
            if (a.isEmpty()) return intArrayOf(0, 0, 0)
            val sorted = a.clone(); java.util.Arrays.sort(sorted)
            var sum = 0L; for (v in a) sum += v
            val avg = Math.round(sum / a.size.toFloat())
            val p1 = sorted[Math.min(sorted.size - 1, Math.max(0, (sorted.size * 0.01).toInt()))]
            var dropped = 0; for (v in a) if (v in 1..29) dropped++      // seconds that ran under 30 fps
            intArrayOf(avg, p1, dropped)
        } catch (e: Throwable) { intArrayOf(0, 0, 0) }
    }

    /** Ends the bench window and shows the Arabic summary with «ابعت» / «بعدين». Nothing is sent before the tap. */
    private fun benchFinish() {
        if (!benchOn) { toast("مفيش قياس شغال. اضغط «جرّب الأداء» الأول."); return }
        benchOn = false
        try { benchBanner?.let { b -> runOnUiThread { root.removeView(b) } }; benchBanner = null } catch (e: Throwable) { }
        val secs = (android.os.SystemClock.elapsedRealtime() - benchStart) / 1000
        val st = benchStats()
        if (st[0] == 0 && st[1] == 0) {   // the core gave no numbers: say so and leave the game exactly as it is
            toast("الكور مارجّعش أرقام في القياس ده. اللعبة شغالة عادي، جرّب تاني.")
            ZgLog.w("bench", "no samples, nothing shown")
            return
        }
        val fps = fpsSamples.toIntArray()
        val report = try {
            Diag.sessionJson(this, gotFrame, fps, secs, if (audioFill.isEmpty()) -1 else audioFill.sum() / audioFill.size, lastTiming, lastTimeline, phaseBuckets.joinToString(";"))
        } catch (e: Throwable) { null }
        val avg = st[0]; val p1 = st[1]; val dropped = st[2]
        val neck = report?.optString("bottleneck", "unknown") ?: "unknown"
        ZgLog.w("bench", "summary secs=" + secs + " avg=" + avg + " p1=" + p1 + " under30=" + dropped + " neck=" + neck + " report=" + (report != null))
        runOnUiThread {
            try {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val msg = "متوسط الإطارات: " + avg + "\n" +
                        "أدنى 1%: " + p1 + "\n" +
                        "ثواني تحت 30 إطار: " + dropped
                android.app.AlertDialog.Builder(this)
                    .setTitle("نتيجة قياس PS2")
                    .setMessage(msg)
                    .setPositiveButton("ابعت") { _, _ ->
                        try {
                            val r = report ?: Diag.sessionJson(this, gotFrame, fps, secs, if (audioFill.isEmpty()) -1 else audioFill.sum() / audioFill.size, lastTiming, lastTimeline, phaseBuckets.joinToString(";"))
                            if (r != null) { Diag.sendNow(this, r); toast("اتبعت، شكرًا.") } else toast("التشخيص مقفول من الإعدادات، فالقياس ماتبعتش.")
                        } catch (e: Throwable) { toast("مقدرتش أبعت القياس، اللعبة زي ما هي.") }
                    }
                    .setNegativeButton("بعدين") { _, _ -> }
                    .show()
            } catch (e: Throwable) { }
        }
    }

    private fun toast(m: String) { try { runOnUiThread { android.widget.Toast.makeText(this, m, android.widget.Toast.LENGTH_LONG).show() } } catch (e: Throwable) { } }

    /** PS2 only. Writes the current session's lines (phase counters, ee_ns, ee_pc, settings, device) to a text file and opens the share sheet. */
    private fun sharePerfLog() {
        statsWorker.execute {
            try {
                try { com.swordfish.libretrodroid.LibretroDroid.getPhaseStats().trim().let { if (it.isNotEmpty()) ZgLog.w("phase", it) } } catch (e: Throwable) { }
                try { com.swordfish.libretrodroid.LibretroDroid.getPhaseStatsB().trim().let { if (it.isNotEmpty()) ZgLog.w("phase", it) } } catch (e: Throwable) { }
                // One button: the same report the session end sends, so five minutes of play is enough data.
                try { Diag.session(this, true, fpsSamples.toIntArray(), (android.os.SystemClock.elapsedRealtime() - startedMs) / 1000, if (audioFill.isEmpty()) -1 else audioFill.sum() / audioFill.size, lastTiming, lastTimeline, phaseBuckets.joinToString(";")) } catch (e: Throwable) { }
                val all = ZgLog.readAll(this).split("\n")
                val start = all.indexOfLast { it.contains(" player onCreate ") }.let { if (it < 0) 0 else it }
                val keep = all.drop(start).filter { l -> l.contains(" phase ") || l.contains(" player ") || l.contains(" quality ") || l.contains(" profile ") || l.contains(" eespeed ") || l.contains(" device ") || l.contains(" threads ") || l.contains(" audio ") || l.contains(" settings ") || l.contains(" EXIT ") || l.contains(" NATIVE ") }
                val phaseB = keep.count { it.contains("phase_v1b") }
                val head = "Zaman Games PS2 perf log | game=" + java.io.File(intent.getStringExtra(X_PATH) ?: "").name + " | ee_speed_setting=" + (PlayerPrefs.get(this).getString("ee_$gameKey", "100%")) + " | " +
                    android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + " | Android " + android.os.Build.VERSION.RELEASE + " | phase_v1b_lines=" + phaseB + "\n"
                val text = head + keep.takeLast(1500).joinToString("\n") + "\n"
                val dir = File(cacheDir, "updates"); dir.mkdirs()
                val f = File(dir, "zaman-ps2-perf.txt")
                f.writeText(text, Charsets.UTF_8)
                runOnUiThread {
                    try {
                        val uri = androidx.core.content.FileProvider.getUriForFile(this, "com.sanasoftware.zamangames.fileprovider", f)
                        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, "Zaman Games PS2 perf log").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        startActivity(Intent.createChooser(i, "ابعت سجل الأداء").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    } catch (e: Throwable) { ZgLog.w("log", "perf share failed", e) }
                }
                ZgLog.w("log", "perf log shared lines=" + keep.size + " v1b=" + phaseB)
            } catch (e: Throwable) { ZgLog.w("log", "perf log failed", e) }
        }
    }

    private fun openHtmlMenu() {
        if(isFinishing || isDestroyed) return
        try { ZgLog.w("player", "menu open " + MemInfoLine.get(this)) } catch (e: Throwable) { }
        closeMenu()
        try {
            val wv = android.webkit.WebView(this)
            wv.isLongClickable=false
            wv.setOnLongClickListener { true }
            wv.settings.javaScriptEnabled = true
            wv.settings.allowFileAccess = false; wv.settings.allowContentAccess = false
            wv.setBackgroundColor(0x00000000)
            wv.addJavascriptInterface(MenuJs(), "ZGMenu")
            wv.webViewClient = object : android.webkit.WebViewClient() {
                override fun onReceivedError(v: android.webkit.WebView?, r: android.webkit.WebResourceRequest?, e: android.webkit.WebResourceError?) { if (r?.isForMainFrame == true) runOnUiThread { closeMenu(); android.widget.Toast.makeText(this@PlayerActivity, "القايمة ماتحمّلتش. دوس زر القايمة تاني.", android.widget.Toast.LENGTH_LONG).show() } }
                override fun shouldOverrideUrlLoading(v: android.webkit.WebView?, r: android.webkit.WebResourceRequest?) = true
            }
            wv.loadUrl("file:///android_asset/www/gamemenu.html")
            menu = wv
            root.addView(wv, FrameLayout.LayoutParams(-1, -1))
            menuBtn?.bringToFront()
        } catch (e: Throwable) { Log.w("ZamanGames", "html menu failed", e); android.widget.Toast.makeText(this, "القايمة الجديدة مش شغّالة على جهازك، جرّب تاني.", android.widget.Toast.LENGTH_LONG).show() }
    }

    private fun saveSram() {
        val v = retro ?: return; val f = srmFile ?: return
        try { val d = v.serializeSRAM(); if (d.isNotEmpty()) { val t = File(f.path + ".tmp"); t.writeBytes(d); if (f.isFile && f.length() > 0) runCatching { f.copyTo(File(f.path + ".bak"), true) }; if (!t.renameTo(f)) { f.writeBytes(d); t.delete() } } } catch (e: Exception) { Log.w("ZamanGames", "sram save failed", e) }
    }

    override fun onStop() { try { ZgLog.w("player", "onStop") } catch (e: Throwable) { }; try { (getSystemService(INPUT_SERVICE) as android.hardware.input.InputManager).unregisterInputDeviceListener(deviceListener) } catch (e: Exception) { }; super.onStop(); if (sys == "ps2" && !isFinishing) scheduleBgState() }

    override fun onResume() { super.onResume(); cancelBgState() }
    override fun onStart() { super.onStart(); if (retro != null) { (getSystemService(INPUT_SERVICE) as android.hardware.input.InputManager).registerInputDeviceListener(deviceListener, null); updatePadVisibility(false) } }
    override fun onPause() {
        val tPause = android.os.SystemClock.elapsedRealtime()
        try { ZgLog.w("player", "onPause finishing=" + isFinishing + " " + MemInfoLine.get(this)) } catch (e: Throwable) { }
        if (autoReady && !loading && !errorShown && sys != "ps2") saveState("auto")
        saveSram(); pad?.releaseAll()
        if (isFinishing) {
            // An action mode (text selection toolbar) left alive here tries to show itself on a dying window and
            // crashes the app with BadTokenException. Close it and drop focus while the window is still valid.
            try { activeActionMode?.finish() } catch (e: Throwable) { }; activeActionMode = null
            try { currentFocus?.clearFocus(); window?.decorView?.clearFocus() } catch (e: Throwable) { }
        }
        super.onPause()
        try { val ms = android.os.SystemClock.elapsedRealtime() - tPause; if (ms > 250) ZgLog.w("player", "onPause took " + ms + "ms finishing=" + isFinishing + " (this is the wait on the GL thread)") } catch (e: Throwable) { }
    }
    override fun onDestroy() { PlayFix.markDestroying(this); closeMenu(); try { if (isFinishing && !diagSent) { diagSent = true; try { retro?.frameTimeline()?.let { if (it.isNotEmpty()) lastTimeline = it } } catch (e: Throwable) { }
                Diag.session(this, gotFrame, fpsSamples.toIntArray(), (android.os.SystemClock.elapsedRealtime() - startedMs) / 1000, if (audioFill.isEmpty()) -1 else audioFill.sum() / audioFill.size, lastTiming, lastTimeline, phaseBuckets.joinToString(";")) } } catch (e: Throwable) { }; try { ZgLog.w("player", "onDestroy finishing=" + isFinishing + " gotFrame=" + gotFrame) } catch (e: Throwable) { }; GamePadView.gameMode = null; if (gotFrame) PlayerPrefs.get(this@PlayerActivity).edit().putBoolean("gfxrun_$gameKey", false).apply(); if (isFinishing) { File(cacheDir, "game").deleteRecursively(); try { stateFile("bg").delete(); File(stateFile("bg").path + ".pending").delete() } catch (e: Exception) { } }; cancelBgState(); statsWorker.shutdown(); super.onDestroy()

    }
}
