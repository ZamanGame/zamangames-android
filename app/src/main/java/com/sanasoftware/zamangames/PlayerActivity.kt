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
    private var menu: View? = null
    private var menuBtn: TextView? = null
    private var status: TextView? = null
    private var srmFile: File? = null
    private var shape = "full"
    private var sys = ""
    private var gameKey = ""
    private var autoReady = false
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
        "n64" -> arrayOf(Variable("mupen64plus-43screensize", when (q) { "low" -> "320x240"; "high" -> "960x720"; else -> "640x480" }))
        "psx" -> arrayOf(Variable("pcsx_rearmed_neon_enhancement_enable", if (q == "high") "enabled" else "disabled"),
            Variable("pcsx_rearmed_pad1type", if (GamePadView.modeOf(getSharedPreferences("zaman", MODE_PRIVATE), "psx") != "dpad") "analog" else "standard"))
        else -> arrayOf()
    }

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

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        // the player runs in its own process (:player): a WebView there needs its own data directory, otherwise creating one throws (that made the new menu silently fall back to the old one)
        try { android.webkit.WebView.setDataDirectorySuffix("player") } catch (e: Throwable) { }
        ZgLog.init(this)
        ZgLog.w("player", "onCreate sys=" + intent.getStringExtra(X_SYS) + " core=" + intent.getStringExtra(X_CORE))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.BLACK))
        applyOrientation()
        hideBars()
        shape = "full"   // m40: picture shape is automatic per console (nativeRatio), the old saved choice is ignored
        sys = intent.getStringExtra(X_SYS) ?: ""
        gameKey = Integer.toHexString((intent.getStringExtra(X_PATH) ?: "").hashCode())
        GamePadView.gameMode = getSharedPreferences("zaman", MODE_PRIVATE).getString("gmode_$gameKey", null)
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
        setContentView(root)
        run { val d = resources.displayMetrics.density; root.addView(menuBtn, FrameLayout.LayoutParams((46 * d).toInt(), (40 * d).toInt(), Gravity.TOP or Gravity.LEFT).also { it.setMargins((8 * d).toInt(), (6 * d).toInt(), 0, 0) }) }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() { toggleMenu() } })

        val tree = Uri.parse(intent.getStringExtra(X_TREE) ?: ""); val path = intent.getStringExtra(X_PATH) ?: ""
        Thread {
            val res = try { prepare(tree, path) } catch (e: Exception) { Log.w("ZamanGames", "prepare failed", e); ZgLog.w("player", "prepare failed", e); null }
            runOnUiThread { if (res == null) fail("مقدرتش أقرا اللعبة من الفولدر. اتأكد إنها لسه موجودة وجرّب تاني.") else start(res) }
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
        fun copy(id: String, outName: String): File? {
            val direct = tree.toString() == "direct"
            val u = if (direct) null else DocumentsContract.buildDocumentUriUsingTree(tree, id)
            val out = File(cache, outName)
            return try { (if (direct) java.io.FileInputStream(File("/storage/emulated/0/" + id.removePrefix("primary:"))) else contentResolver.openInputStream(u!!))?.use { i -> FileOutputStream(out).use { o -> i.copyTo(o, 1 shl 16) } }; out } catch (e: Exception) { Log.w("ZamanGames", "copy $id", e); ZgLog.w("player", "copy failed $id", e); null }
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
        val sp = getSharedPreferences("zaman", MODE_PRIVATE)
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
        val gsp = getSharedPreferences("zaman", MODE_PRIVATE)
        gfxStep = gsp.getInt("gfxstep_$gameKey", 0)
        if (gsp.getBoolean("gfxrun_$gameKey", false) && !intent.getBooleanExtra("gfxretry", false) && CoreStore.isDownloaded(this, corePath)) { CoreStore.markBad(this, corePath); gsp.edit().putBoolean("gfxrun_$gameKey", false).apply(); ZgLog.w("cores", "downloaded core did not finish a run, falling back to the bundled one"); finish(); startActivity(intent); return }
        if (gsp.getBoolean("gfxrun_$gameKey", false) && !intent.getBooleanExtra("gfxretry", false)) { gfxStep = minOf(gfxStep + 1, 2); gsp.edit().putInt("gfxstep_$gameKey", gfxStep).apply(); ZgLog.w("gfx", "previous run did not finish cleanly: step -> $gfxStep") }
        gsp.edit().putBoolean("gfxrun_$gameKey", true).apply()
        val data = GLRetroViewData(this).apply {
            coreFilePath = corePath
            gameFilePath = gamePath
            systemDirectory = File(filesDir, "system").also { it.mkdirs() }.absolutePath      // no BIOS is bundled or downloaded
            savesDirectory = File(filesDir, "saves").also { it.mkdirs() }.absolutePath
            viewportAlignment = alignFor(shape)
            val spq = getSharedPreferences("zaman", MODE_PRIVATE)
            val q = if (spq.getBoolean("batt_$gameKey", spq.getBoolean("battDefault", false))) "low" else (spq.getString("gq_$gameKey", null) ?: spq.getString("quality", null) ?: Bridge.autoQuality(this@PlayerActivity))
            quality = q
            val vars = qualityVariables(sys, if (gfxStep >= 1 && sys != "psp") "low" else q, gfxStep)
            variables = vars
            val gf = (spq.getString("gf_$gameKey", "") ?: "").ifEmpty { spq.getString("filter", "auto") ?: "auto" }.let { if (it == "auto") "" else it }
            shader = if (gf == "sharp") ShaderConfig.Sharp else if (gf == "off") ShaderConfig.Default
                else if (q != "low" && sys in setOf("nes", "snes", "gb", "gbc", "gba", "genesis", "mastersystem", "atari", "nds")) ShaderConfig.Sharp else ShaderConfig.Default
            ZgLog.w("quality", "level=$q shader=" + shader.javaClass.simpleName + " vars=" + vars.joinToString { it.key + "=" + it.value })
            preferLowLatencyAudio = false     // bigger audio buffer: low-latency mode cuts out when the phone cannot keep a steady frame pace
        }
        srmFile = File(File(filesDir, "sram").also { it.mkdirs() }, Integer.toHexString((intent.getStringExtra(X_PATH) ?: "").hashCode()) + ".srm")
        srmFile?.takeIf { it.exists() && it.length() > 0 }?.let { data.saveRAMState = it.readBytes() }
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC     // volume keys change game sound
        val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        val vol = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        ZgLog.w("audio", "media volume=$vol/" + am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC) + " ringer=" + am.ringerMode)
        if (vol == 0) android.widget.Toast.makeText(this, "صوت الميديا صفر. ارفعه بزر الصوت.", android.widget.Toast.LENGTH_LONG).show()
        val v = GLRetroView(this, data)
        v.audioEnabled = true
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        var n = 0
        val tick = object : Runnable { override fun run() {
            if (isDestroyed) return
            try { ZgLog.w("audio", "t=" + (++n * 5) + "s " + v.audioStats()) } catch (e: Throwable) { }
            if (n < 24) h.postDelayed(this, 5000)     // first 2 minutes only: enough to see underruns, small log
        } }
        h.postDelayed(tick, 3000)
        // Stability hint: if the game runs under about 42 fps for 12 s on balanced/high, suggest a lower level once.
        run {
            var last0 = 0L; var lastT0 = android.os.SystemClock.elapsedRealtime(); var slow = 0; var told = false
            val mon = object : Runnable { override fun run() {
                if (isDestroyed) return
                val now = android.os.SystemClock.elapsedRealtime(); val f = v.emuFrames()
                val fps = if (now > lastT0) (f - last0) * 1000f / (now - lastT0) else 60f
                last0 = f; lastT0 = now
                val target = if (sys == "n64" || sys == "nds") 0f else 42f   // N64/DS games often run at 30 fps by design: not judged. PAL games run at 50 fps: 42 is safe
                if (menu == null && fps < target) slow++ else slow = 0
                if (slow >= 12 && !told && quality != "low") {
                    told = true; ZgLog.w("quality", "slow fps=" + fps)
                    android.widget.Toast.makeText(this@PlayerActivity, "اللعبة بطيئة. جرّب مستوى رسومات أقل من الإعدادات.", android.widget.Toast.LENGTH_LONG).show()
                }
                h.postDelayed(this, 1000)
            } }
            h.postDelayed(mon, 5000)
        }
        // FPS counter (emulated frames per second). Off by default; corner and on/off come from the launcher settings.
        val sp = getSharedPreferences("zaman", MODE_PRIVATE)
        if (sp.getBoolean("showFps", false)) {
            val corner = sp.getString("fpsCorner", "tr") ?: "tr"
            val tv = TextView(this).apply { setTextColor(0xFF9BE37A.toInt()); setBackgroundColor(0x88000000.toInt()); textSize = 12f; setPadding(12, 4, 12, 4); text = "-- FPS" }
            val g = (if (corner.startsWith("t")) Gravity.TOP else Gravity.BOTTOM) or (if (corner.endsWith("l")) Gravity.START else Gravity.END)
            root.addView(tv, FrameLayout.LayoutParams(-2, -2, g).also { it.setMargins(24, 24, 24, 24) })
            var last = 0L; var lastT = android.os.SystemClock.elapsedRealtime()
            val fpsTick = object : Runnable { override fun run() {
                if (isDestroyed) return
                val now = android.os.SystemClock.elapsedRealtime(); val f = v.emuFrames()
                if (now > lastT) tv.text = Math.round((f - last) * 1000f / (now - lastT)).toString() + " FPS"
                last = f; lastT = now; h.postDelayed(this, 1000)
            } }
            h.postDelayed(fpsTick, 1000)
        }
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
        padMap = PadBindings.parse(getSharedPreferences("zaman", MODE_PRIVATE).getString("padmap_$sys", ""))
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

    private fun orientPref() = getSharedPreferences("zaman", MODE_PRIVATE).getString("orient", "auto") ?: "auto"
    private fun applyOrientation() {
        requestedOrientation = when (orientPref()) {
            "port" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            "land" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        }
    }
    private fun orientName(o: String) = when (o) { "port" -> "طولي"; "land" -> "عرضي"; else -> "تلقائي" }

    private fun pictureShape() = getSharedPreferences("zaman", MODE_PRIVATE).getString("pictureShape", "fill") ?: "fill"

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
    }

    // ---- physical gamepad ----
    private var padMap: Map<Int, Int> = emptyMap()
    private var captureFor = -1
    private var capturePanel: TextView? = null
    private var padConnected = false
    private var editPanel: View? = null
    private var lastHx = 0f; private var lastHy = 0f
    private var trigL = false; private var trigR = false
    private val analogSys get() = sys == "n64" || sys == "dc"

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
        val sp = getSharedPreferences("zaman", MODE_PRIVATE)
        val next = gfxStep + 1
        sp.edit().putInt("gfxstep_$gameKey", next).putBoolean("gfxrun_$gameKey", false).apply()
        ZgLog.w("gfx", "$reason: step $gfxStep -> $next, reopening")
        android.widget.Toast.makeText(this, "الصورة مش تمام، بغيّر إعدادات الرسم لوحدي...", android.widget.Toast.LENGTH_LONG).show()
        val i = Intent(intent).putExtra("gfxretry", true)
        finish(); startActivity(i)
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
                getSharedPreferences("zaman", MODE_PRIVATE).edit().putString("padmap_$sys", PadBindings.format(m)).apply()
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
            setOnClickListener { padMap = emptyMap(); captureFor = -1; getSharedPreferences("zaman", MODE_PRIVATE).edit().remove("padmap_$sys").apply(); showBindings() }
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

    /** Tab look from the approved design: no box, a thin line under the chosen tab. */
    private fun tabUnderline(sel: Boolean): android.graphics.drawable.Drawable {
        val d = resources.displayMetrics.density
        val base = android.graphics.drawable.GradientDrawable().also { it.setColor(0x00000000) }
        val line = android.graphics.drawable.GradientDrawable().also { it.setColor(if (sel) 0xFF7FB0FF.toInt() else 0x1AFFFFFF) }
        val l = android.graphics.drawable.LayerDrawable(arrayOf(base, line))
        l.setLayerGravity(1, Gravity.BOTTOM); l.setLayerHeight(1, (if (sel) 3 * d else 1 * d).toInt().coerceAtLeast(1))
        return l
    }

    private fun View.bgR(c: Int) { val d = resources.displayMetrics.density; background = android.graphics.drawable.GradientDrawable().also { it.setColor(c); it.cornerRadius = 14 * d } }

    /** One clean panel: a title, then big buttons. [items] are (label, action); an action gets the button so it can change its own text. */
    private fun panel(title: String, items: List<Pair<String, (Button) -> Unit>>, extra: ((LinearLayout) -> Unit)? = null) {
        closeMenu()
        val d = resources.displayMetrics.density
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding((20 * d).toInt(), ((if (isLand()) 10 else 18) * d).toInt(), (20 * d).toInt(), ((if (isLand()) 10 else 18) * d).toInt()); background = android.graphics.drawable.GradientDrawable().also { g -> g.setColor(0xF20A1020.toInt()); g.cornerRadius = 24 * d; g.setStroke((1 * d).toInt().coerceAtLeast(1), 0x1AFFFFFF) } }
        TextView(this).apply { text = title; setTextColor(0xFF7FB0FF.toInt()); textSize = 20f; gravity = Gravity.CENTER; col.addView(this, LinearLayout.LayoutParams(-1, -2).also { it.bottomMargin = (6 * d).toInt() }) }
        for ((label, act) in items) Button(this).apply {
            text = label; setTextColor(0xFFE8EDF4.toInt()); bgR(0xFF141E36.toInt()); textSize = 17f; isAllCaps = false
            minHeight = (52 * d).toInt(); setOnClickListener { act(this) }
            col.addView(this, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = (10 * d).toInt() })
        }
        extra?.invoke(col)
        val wrap = LinearLayout(this).apply { gravity = Gravity.CENTER_HORIZONTAL; addView(col, LinearLayout.LayoutParams(minOf((resources.displayMetrics.widthPixels - 48 * d).toInt(), (420 * d).toInt()), -2)) }
        val sv = android.widget.ScrollView(this).apply { setBackgroundColor(0xCC050810.toInt()); isFillViewport = true; clipToPadding = false; setPadding(0, (46 * d).toInt(), 0, (20 * d).toInt()); addView(wrap, ViewGroup.LayoutParams(-1, -2)) }
        menu = sv
        sv.alpha = 0f
        root.addView(sv, FrameLayout.LayoutParams(-1, -1))
        sv.animate().alpha(1f).setDuration(160).start()
        menuBtn?.bringToFront()
    }

    // ---- menu building blocks (m46): one primary button, grouped sections, option rows that always show their current value ----
    private fun panel2(title: String, build: (LinearLayout) -> Unit) {
        panel(title, emptyList(), build)
    }

    private fun section(col: LinearLayout, text: String) {
        val d = resources.displayMetrics.density
        TextView(this).apply { this.text = text; setTextColor(0xFF8D9BB8.toInt()); textSize = 13f; gravity = Gravity.RIGHT; layoutDirection = View.LAYOUT_DIRECTION_RTL
            col.addView(this, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = (18 * d).toInt() }) }
    }

    private fun isLand() = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    private fun bigBtn(col: LinearLayout, text: String, kind: Int = 0, act: () -> Unit) {
        val d = resources.displayMetrics.density
        Button(this).apply {
            this.text = text; isAllCaps = false; textSize = if (kind == 3) 14f else if (isLand()) 16f else 17f; minHeight = ((if (kind == 3) 40 else if (isLand()) 44 else 52) * d).toInt()
            setTextColor(when (kind) { 2 -> 0xFFFF9A9A.toInt(); 3 -> 0xFF8D9BB8.toInt(); else -> 0xFFFFFFFF.toInt() })
            bgR(when (kind) { 1 -> 0xFF3B82F6.toInt(); 2 -> 0xFF1A1F2E.toInt(); 3 -> 0x00000000; else -> 0xFF141E36.toInt() })
            setOnClickListener { act() }
            col.addView(this, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = (8 * d).toInt() })
        }
    }

    /** One setting: its name on the right, its current value on the left. Tapping changes it and the value updates in place. */
    private fun optRow(col: LinearLayout, label: String, value: String, onTap: (TextView) -> Unit) {
        val d = resources.displayMetrics.density
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            bgR(0xFF141E36.toInt()); setPadding((16 * d).toInt(), 0, (12 * d).toInt(), 0); minimumHeight = (54 * d).toInt() }
        val l = TextView(this).apply { text = label; setTextColor(0xFFE8EDF4.toInt()); textSize = 16f }
        val v = TextView(this).apply { text = value; setTextColor(0xFF7FB0FF.toInt()); textSize = 15f; setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt()); bgR(0xFF12356E.toInt()) }
        row.addView(l, LinearLayout.LayoutParams(0, -2, 1f)); row.addView(v, LinearLayout.LayoutParams(-2, -2))
        row.setOnClickListener { onTap(v) }
        col.addView(row, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = (6 * d).toInt() })
    }

    // ---- m47: first-time hint, screenshot share ----
    private fun showFirstHint() {
        val sp = getSharedPreferences("zaman", MODE_PRIVATE)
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
    private var menuTab = 0
    private fun openMain() = openMenu(menuTab)

    private fun segRow(col: LinearLayout, label: String, opts: List<Pair<String, String>>, cur: () -> String, onPick: (String) -> Unit) {
        val d = resources.displayMetrics.density
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; bgR(0xFF141E36.toInt()); setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt()) }
        box.addView(TextView(this).apply { text = label; setTextColor(0xFFE8EDF4.toInt()); textSize = 16f; gravity = Gravity.START })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val btns = ArrayList<Button>()
        fun refresh() { for (i in btns.indices) btns[i].bgR(if (opts[i].first == cur()) 0xFF3B82F6.toInt() else 0xFF1F2A47.toInt()) }
        for ((k, t) in opts) {
            val bt = Button(this).apply { text = t; isAllCaps = false; textSize = 14f; setTextColor(0xFFFFFFFF.toInt()); minHeight = (44 * d).toInt(); minimumHeight = (44 * d).toInt(); setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0) }
            bt.setOnClickListener { onPick(k); refresh() }
            btns.add(bt); row.addView(bt, LinearLayout.LayoutParams(0, -2, 1f).also { it.marginEnd = (4 * d).toInt() })
        }
        refresh()
        box.addView(row, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = (6 * d).toInt() })
        col.addView(box, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = (8 * d).toInt() })
    }

    private fun tile(row: LinearLayout, text: String, sub: String, act: () -> Unit) {
        val d = resources.displayMetrics.density
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; bgR(0xFF141E36.toInt()); setPadding((4 * d).toInt(), (12 * d).toInt(), (4 * d).toInt(), (12 * d).toInt()) }
        t.addView(TextView(this).apply { this.text = text; setTextColor(0xFFFFFFFF.toInt()); textSize = 15f; setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER })
        t.addView(TextView(this).apply { this.text = sub; setTextColor(0xFF8D9BB8.toInt()); textSize = 11f; gravity = Gravity.CENTER })
        t.setOnClickListener { act() }
        row.addView(t, LinearLayout.LayoutParams(0, -2, 1f).also { it.marginEnd = (6 * d).toInt() })
    }

    private fun openMenu(tab: Int) {
        menuTab = tab
        val sp = getSharedPreferences("zaman", MODE_PRIVATE)
        val d = resources.displayMetrics.density
        panel("ألعاب زمان", emptyList()) { col ->
            val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
            listOf("اللعبة", "الشاشة", "الدراع").forEachIndexed { i, n ->
                tabs.addView(Button(this).apply { text = n; isAllCaps = false; textSize = 16f; minHeight = ((if (isLand()) 40 else 46) * d).toInt()
                    setTextColor(if (i == tab) 0xFFFFFFFF.toInt() else 0xFF8D9BB8.toInt()); setTypeface(typeface, if (i == tab) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                    background = tabUnderline(i == tab); setOnClickListener { openMenu(i) } },
                    LinearLayout.LayoutParams(0, -2, 1f).also { it.marginEnd = (4 * d).toInt() })
            }
            col.addView(tabs, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = (6 * d).toInt() })
            bigBtn(col, "كمّل اللعب", 1) { closeMenu() }
            when (tab) {
                0 -> {
                    val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
                    tile(r, "حفظ سريع", "خانة 1") {
                        val ok = saveState("slot1")
                        android.widget.Toast.makeText(this, if (ok) "اتحفظت في خانة 1" else "ماقدرتش أحفظ.", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    tile(r, "الخانات", "احفظ أو ارجع") { openSaves() }
                    tile(r, "صورة", "شاركها") { shareShot() }
                    tile(r, "من الأول", "بتأكيد") {
                        android.app.AlertDialog.Builder(this).setMessage("تبدأ اللعبة من الأول؟ اللي لعبته من غير حفظ هيضيع.").setPositiveButton("أيوه") { _, _ -> retro?.reset(); closeMenu() }.setNegativeButton("لأ", null).show()
                    }
                    col.addView(r, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = (10 * d).toInt() })
                    bigBtn(col, "اخرج للمكتبة (بيحفظ مكانك لوحده)", 2) { finish() }
                    bigBtn(col, "قايمة جديدة (تجريبي)", 3) { openHtmlMenu() }
                }
                1 -> {
                    segRow(col, "شكل الشاشة", listOf("fill" to "ملء الشاشة", "orig" to "الأصلي", "43" to "4:3"), { pictureShape() }) { v -> sp.edit().putString("pictureShape", v).apply(); applyShape() }
                    segRow(col, "اتجاه الشاشة", listOf("auto" to "تلقائي", "land" to "عرضي", "port" to "طولي"), { orientPref() }) { v -> sp.edit().putString("orient", v).apply(); applyOrientation() }
                    segRow(col, "وضوح الصورة", listOf("" to "زي الإعدادات", "low" to "خفيف", "balanced" to "متوسط", "high" to "عالي"), { sp.getString("gq_$gameKey", "") ?: "" }) { v ->
                        if (v.isEmpty()) sp.edit().remove("gq_$gameKey").apply() else sp.edit().putString("gq_$gameKey", v).apply()
                        android.widget.Toast.makeText(this, "هتتطبق لما تفتح اللعبة تاني.", android.widget.Toast.LENGTH_LONG).show()
                    }
                    segRow(col, "فلتر الشكل", listOf("" to "تلقائي", "off" to "عادي", "sharp" to "حاد"), { sp.getString("gf_$gameKey", "") ?: "" }) { v ->
                        if (v.isEmpty()) sp.edit().remove("gf_$gameKey").apply() else sp.edit().putString("gf_$gameKey", v).apply()
                        android.widget.Toast.makeText(this, "هتتطبق لما تفتح اللعبة تاني.", android.widget.Toast.LENGTH_LONG).show()
                    }
                    segRow(col, "توفير البطارية", listOf("0" to "مقفول", "1" to "شغّال"), { if (sp.getBoolean("batt_$gameKey", sp.getBoolean("battDefault", false))) "1" else "0" }) { v ->
                        sp.edit().putBoolean("batt_$gameKey", v == "1").apply()
                        android.widget.Toast.makeText(this, "هيشتغل لما تفتح اللعبة تاني. بيقلل الرسومات عشان البطارية والسخونة.", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
                else -> {
                    val modeNames = mapOf("dpad" to "أسهم", "analog" to "عصا", "both" to "أسهم + عصا")
                    val ms = GamePadView.modes(sys)
                    val perGame = { sp.getString("gmode_$gameKey", null) != null }
                    if (ms.size > 1) {
                        segRow(col, "نوع التحكم", ms.map { it to (modeNames[it] ?: it) }, { pad?.currentMode ?: ms[0] }) { nx ->
                            if (perGame()) { sp.edit().putString("gmode_$gameKey", nx).apply(); GamePadView.gameMode = nx }
                            else sp.edit().putString("padmode_$sys", nx).apply()
                            pad?.setMode(nx)
                        }
                        segRow(col, "الاختيار ده يتحفظ", listOf("sys" to "لكل النظام", "game" to "للعبة دي بس"), { if (perGame()) "game" else "sys" }) { v ->
                            if (v == "sys") { sp.edit().remove("gmode_$gameKey").apply(); GamePadView.gameMode = null; pad?.setMode(GamePadView.modeOf(sp, sys)) }
                            else { val cur = pad?.currentMode ?: ms[0]; sp.edit().putString("gmode_$gameKey", cur).apply(); GamePadView.gameMode = cur }
                        }
                    }
                    segRow(col, "مكان الأسهم", listOf("l" to "شمال", "r" to "يمين"), { if (pad?.swapped == true) "r" else "l" }) { v -> pad?.let { it.swapped = (v == "r") } }
                    segRow(col, "الاهتزاز عند اللمس", listOf("1" to "شغّال", "0" to "مقفول"), { if (sp.getBoolean("padHaptics", true)) "1" else "0" }) { v -> sp.edit().putBoolean("padHaptics", v == "1").apply() }
                    bigBtn(col, "عدّل الأزرار (حرّك، كبّر، اخفي)") { startEdit() }
                    bigBtn(col, "ظبّط أزرار الجويستيك الخارجي") { showBindings() }
                }
            }
        }
    }

    private fun openSaves() {
        panel("الخانات", listOf("رجوع" to { _ -> openMenu(0) })) { col ->
            slotRow(col, "احفظ في خانة", true)
            slotRow(col, "ارجع لخانة", false)
        }
    }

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

    private fun resumeAuto() {
        val sp = getSharedPreferences("zaman", MODE_PRIVATE)
        if (sp.getBoolean("autoresume", true) && stateFile("auto").exists()) {
            val ok = loadState("auto")
            ZgLog.w("state", "auto-resume ok=$ok")
            if (ok) android.widget.Toast.makeText(this, "كمّلنا من آخر مرة لعبت فيها", android.widget.Toast.LENGTH_SHORT).show()
        }
        autoReady = true
    }

    private fun slotRow(col: LinearLayout, title: String, save: Boolean) {
        TextView(this).apply { text = title; setTextColor(0xFFB8C7DB.toInt()); textSize = 13f; col.addView(this, LinearLayout.LayoutParams(-2, -2).also { it.topMargin = 10 }) }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (i in 1..4) {
            val exists = stateFile("slot$i").exists()
            Button(this).apply {
                text = if (exists) "$i \u2713" else "$i"; isAllCaps = false; textSize = 16f
                setTextColor(0xFFE8EDF4.toInt()); bgR(if (save || exists) 0xFF141E36.toInt() else 0xFF0F172A.toInt())
                isEnabled = save || exists
                setOnClickListener {
                    if (save) {
                        val ok = saveState("slot$i")
                        android.widget.Toast.makeText(this@PlayerActivity, if (ok) "اتحفظت في خانة $i" else "ماقدرتش أحفظ", android.widget.Toast.LENGTH_SHORT).show()
                        if (ok) { text = "$i \u2713"; }
                    } else {
                        val ok = loadState("slot$i")
                        android.widget.Toast.makeText(this@PlayerActivity, if (ok) "رجعنا لخانة $i" else "ماقدرتش أرجع الخانة دي", android.widget.Toast.LENGTH_SHORT).show()
                        if (ok) closeMenu()
                    }
                }
                row.addView(this, LinearLayout.LayoutParams(0, -2, 1f).also { it.marginEnd = 6 })
            }
        }
        col.addView(row, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = 4 })
    }

    private fun closeMenu() { menu?.let { root.removeView(it); if (it is android.webkit.WebView) { try { it.destroy() } catch (e: Exception) { } } }; menu = null }

    // ---- experimental HTML menu (opt-in from the native menu; the native menu stays the default). Back button and the menu button still close it through toggleMenu(). ----
    private inner class MenuJs {
        private val sp get() = getSharedPreferences("zaman", MODE_PRIVATE)
        @android.webkit.JavascriptInterface fun state(): String {
            val o = org.json.JSONObject()
            val ms = GamePadView.modes(sys)
            o.put("shape", pictureShape()).put("orient", orientPref())
            o.put("quality", sp.getString("gq_$gameKey", "") ?: "").put("filter", sp.getString("gf_$gameKey", "") ?: "")
            o.put("batt", if (sp.getBoolean("batt_$gameKey", sp.getBoolean("battDefault", false))) "1" else "0")
            o.put("mode", pad?.currentMode ?: ms[0]).put("modes", org.json.JSONArray(ms.toList()))
            o.put("scope", if (sp.getString("gmode_$gameKey", null) != null) "game" else "sys")
            o.put("swap", if (pad?.swapped == true) "r" else "l").put("haptics", if (sp.getBoolean("padHaptics", true)) "1" else "0")
            val sl = org.json.JSONArray(); for (i in 1..4) if (stateFile("slot$i").exists()) sl.put(i); o.put("slots", sl)
            return o.toString()
        }
        @android.webkit.JavascriptInterface fun set(key: String, v: String) { runOnUiThread {
            when (key) {
                "shape" -> { sp.edit().putString("pictureShape", v).apply(); applyShape() }
                "orient" -> { sp.edit().putString("orient", v).apply(); applyOrientation() }
                "quality" -> if (v.isEmpty()) sp.edit().remove("gq_$gameKey").apply() else sp.edit().putString("gq_$gameKey", v).apply()
                "filter" -> if (v.isEmpty()) sp.edit().remove("gf_$gameKey").apply() else sp.edit().putString("gf_$gameKey", v).apply()
                "batt" -> sp.edit().putBoolean("batt_$gameKey", v == "1").apply()
                "mode" -> { if (sp.getString("gmode_$gameKey", null) != null) { sp.edit().putString("gmode_$gameKey", v).apply(); GamePadView.gameMode = v } else sp.edit().putString("padmode_$sys", v).apply(); pad?.setMode(v) }
                "scope" -> { if (v == "sys") { sp.edit().remove("gmode_$gameKey").apply(); GamePadView.gameMode = null; pad?.setMode(GamePadView.modeOf(sp, sys)) } else { val cur = pad?.currentMode ?: GamePadView.modes(sys)[0]; sp.edit().putString("gmode_$gameKey", cur).apply(); GamePadView.gameMode = cur } }
                "swap" -> pad?.let { it.swapped = (v == "r") }
                "haptics" -> sp.edit().putBoolean("padHaptics", v == "1").apply()
            }
        } }
        @android.webkit.JavascriptInterface fun slot(n: Int, save: Boolean): Boolean {
            if (n !in 1..4) return false
            val latch = java.util.concurrent.CountDownLatch(1); var ok = false
            runOnUiThread { try { ok = if (save) saveState("slot$n") else loadState("slot$n"); if (ok && !save) closeMenu() } catch (e: Exception) { ok = false }; latch.countDown() }
            latch.await(3, java.util.concurrent.TimeUnit.SECONDS); return ok
        }
        @android.webkit.JavascriptInterface fun action(a: String) { runOnUiThread {
            when (a) {
                "resume" -> closeMenu()
                "old" -> openMenu(0)
                "exit" -> finish()
                "reset" -> { retro?.reset(); closeMenu() }
                "shot" -> shareShot()
                "edit" -> { closeMenu(); startEdit() }
                "bind" -> showBindings()
            }
        } }
    }

    private fun openHtmlMenu() {
        closeMenu()
        try {
            val wv = android.webkit.WebView(this)
            wv.settings.javaScriptEnabled = true
            wv.settings.allowFileAccess = false; wv.settings.allowContentAccess = false
            wv.setBackgroundColor(0x00000000)
            wv.addJavascriptInterface(MenuJs(), "ZGMenu")
            wv.webViewClient = object : android.webkit.WebViewClient() {
                override fun onReceivedError(v: android.webkit.WebView?, r: android.webkit.WebResourceRequest?, e: android.webkit.WebResourceError?) { if (r?.isForMainFrame == true) runOnUiThread { android.widget.Toast.makeText(this@PlayerActivity, "القايمة الجديدة ماتحمّلتش، رجعنا للقديمة.", android.widget.Toast.LENGTH_LONG).show(); openMenu(0) } }
                override fun shouldOverrideUrlLoading(v: android.webkit.WebView?, r: android.webkit.WebResourceRequest?) = true
            }
            wv.loadUrl("file:///android_asset/www/gamemenu.html")
            menu = wv
            root.addView(wv, FrameLayout.LayoutParams(-1, -1))
            menuBtn?.bringToFront()
        } catch (e: Throwable) { Log.w("ZamanGames", "html menu failed", e); android.widget.Toast.makeText(this, "القايمة الجديدة مش شغّالة على جهازك، رجعنا للقديمة.", android.widget.Toast.LENGTH_LONG).show(); openMenu(0) }
    }

    private fun saveSram() {
        val v = retro ?: return; val f = srmFile ?: return
        try { val d = v.serializeSRAM(); if (d.isNotEmpty()) { val t = File(f.path + ".tmp"); t.writeBytes(d); if (!t.renameTo(f)) { f.writeBytes(d); t.delete() } } } catch (e: Exception) { Log.w("ZamanGames", "sram save failed", e) }
    }

    override fun onStop() { try { (getSystemService(INPUT_SERVICE) as android.hardware.input.InputManager).unregisterInputDeviceListener(deviceListener) } catch (e: Exception) { }; super.onStop() }
    override fun onStart() { super.onStart(); if (retro != null) { (getSystemService(INPUT_SERVICE) as android.hardware.input.InputManager).registerInputDeviceListener(deviceListener, null); updatePadVisibility(false) } }
    override fun onPause() { if (autoReady && !loading && !errorShown) saveState("auto"); saveSram(); pad?.releaseAll(); super.onPause() }
    override fun onDestroy() { GamePadView.gameMode = null; if (gotFrame) getSharedPreferences("zaman", MODE_PRIVATE).edit().putBoolean("gfxrun_$gameKey", false).apply(); if (isFinishing) { saveSram(); File(cacheDir, "game").deleteRecursively() }; super.onDestroy()
        // m40: the player runs in its own process (":player"). Ending it after a normal exit drops the core's native state, so a crash or leak while a game closes can never take the library app down with it.
        if (isFinishing && !gfxRestarted) android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 400)
    }
}
