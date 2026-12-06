package com.sanasoftware.zamangames

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View

/**
 * Multi-touch on-screen pad that follows the console: each system shows its own controller
 * (NES 2 buttons, SNES diamond, Genesis A/B/C, PS1 symbols, N64 with C buttons, Dreamcast with triggers ...).
 * Control types: D-pad, analog stick (virtual joystick), or both, where the system supports it.
 * In edit mode the user drags each control and sets its size; layout and opacity are saved per system and orientation.
 */
class GamePadView(
    ctx: Context, private val sys: String,
    private val onKey: (Int, Boolean) -> Unit,
    private val onAxis: (Boolean, Float, Float) -> Unit     // (right stick?, x, y) in -1..1
) : View(ctx) {
    private enum class Kind { ROUND, PILL, DPAD, STICK, CBTN }
    private class El(val id: String, val label: String, val code: Int, val kind: Kind, val symbol: Int = 0) {
        val base = RectF(); val r = RectF(); var down = false
        var fx = -1f; var fy = -1f; var scale = 1f
        var op = 1f; var hidden = false      // m47: per-control opacity, and "hidden" (only pills that are not Start can be hidden)
        var kx = 0f; var ky = 0f; var pointer = -1       // stick knob (-1..1) and owning pointer
    }
    private val prefs = PlayerPrefs.get(ctx)
    private val els = ArrayList<El>()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = 0x778FC1EA.toInt() }
    private val selLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5f; color = 0xFFFFC857.toInt() }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE8EDF4.toInt(); textAlign = Paint.Align.CENTER }
    private val sym = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val dirDown = BooleanArray(4)
    private val dirCodes = intArrayOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)
    private var land = true
    private val path = Path()

    var editMode = false
        set(v) { field = v; if (!v) save(); selected = null; invalidate() }
    private var selected: El? = null
    var onSelect: ((Float) -> Unit)? = null

    var opacity: Float
        get() = prefs.getFloat("padalpha_$sys", 0.8f)
        set(v) { prefs.edit().putFloat("padalpha_$sys", v.coerceIn(0.25f, 1f)).apply(); alpha = if (editMode) maxOf(0.6f, v) else v }

    companion object {
        const val B = KeyEvent.KEYCODE_BUTTON_B; const val A = KeyEvent.KEYCODE_BUTTON_A
        const val X = KeyEvent.KEYCODE_BUTTON_X; const val Y = KeyEvent.KEYCODE_BUTTON_Y
        const val L1 = KeyEvent.KEYCODE_BUTTON_L1; const val R1 = KeyEvent.KEYCODE_BUTTON_R1
        const val L2 = KeyEvent.KEYCODE_BUTTON_L2; const val R2 = KeyEvent.KEYCODE_BUTTON_R2
        const val SEL = KeyEvent.KEYCODE_BUTTON_SELECT; const val STA = KeyEvent.KEYCODE_BUTTON_START
        /** Systems with analog input, and their default control type. */
        fun modes(sys: String): List<String> = when (sys) { "psx", "ps2" -> listOf("dpad", "analog", "both"); "psp" -> listOf("dpad", "analog"); "n64" -> listOf("analog", "both"); "dc" -> listOf("both", "analog", "dpad"); else -> listOf("dpad", "analog") }
        /** Systems whose core only reads the d-pad: the virtual stick drives the four directions (8-way). */
        fun digitalStick(sys: String) = sys != "psp" && sys != "ps2" && sys != "n64" && sys != "dc"
        fun defaultMode(sys: String) = modes(sys)[0].let { if (sys == "psx") "dpad" else it }
        @JvmStatic var gameMode: String? = null
        fun modeOf(p: android.content.SharedPreferences, sys: String): String { val m = gameMode ?: p.getString("padmode_$sys", null); return if (m != null && m in modes(sys)) m else defaultMode(sys) }
    }
    /** Button names on the face diamond (SNES, DS, PS1, PSP, Dreamcast): "console" (own names), "ps" (cross circle square triangle), "nintendo" (X Y A B), "xbox" (Y X B A). Only the picture changes, never the key codes. */
    var labelStyle: String
        get() = prefs.getString("padlabels_$sys", "console") ?: "console"
        set(v) { prefs.edit().putString("padlabels_$sys", v).apply(); releaseAll(); build(currentMode); if (width > 0) { layoutBase(width, height); load(); place() }; invalidate() }
    private val mode = modeOf(prefs, sys)
    var currentMode = mode
        private set

    private fun build(m: String) {
        build0(m)
        val st = labelStyle
        if (st != "console" && sys in setOf("snes", "nds", "psx", "ps2", "psp", "dc")) {
            els.removeAll { it.id == "X" || it.id == "B" || it.id == "A" || it.id == "Y" }
            fun rd(id: String, l: String, c: Int) = El(id, l, c, Kind.ROUND)
            fun sy(id: String, sm: Int, c: Int) = El(id, "", c, Kind.ROUND, sm)
            when (st) {
                "ps" -> els.addAll(listOf(sy("X", 4, X), sy("B", 1, B), sy("A", 2, A), sy("Y", 3, Y)))
                "xbox" -> els.addAll(listOf(rd("X", "Y", X), rd("B", "A", B), rd("A", "B", A), rd("Y", "X", Y)))
                else -> els.addAll(listOf(rd("X", "X", X), rd("B", "B", B), rd("A", "A", A), rd("Y", "Y", Y)))
            }
        }
    }

    private fun build0(m: String) {
        els.clear()
        val dpad = El("dpad", "", 0, Kind.DPAD); val ls = El("ls", "", 0, Kind.STICK); val rs = El("rs", "", 0, Kind.STICK)
        fun round(id: String, l: String, c: Int) = El(id, l, c, Kind.ROUND)
        fun pill(id: String, l: String, c: Int) = El(id, l, c, Kind.PILL)
        fun symb(id: String, s: Int, c: Int) = El(id, "", c, Kind.ROUND, s)       // 1 cross, 2 circle, 3 square, 4 triangle
        val stickOk = modes(sys).size > 1
        if (!stickOk || m != "analog") els.add(dpad)
        if (stickOk && m != "dpad") els.add(ls)
        when (sys) {
            "nes", "gb", "gbc" -> els.addAll(listOf(round("B", "B", B), round("A", "A", A), pill("SELECT", "SELECT", SEL), pill("START", "START", STA)))
            "gba" -> els.addAll(listOf(round("B", "B", B), round("A", "A", A), pill("L", "L", L1), pill("R", "R", R1), pill("SELECT", "SELECT", SEL), pill("START", "START", STA)))
            "snes", "nds" -> els.addAll(listOf(round("X", "X", X), round("B", "B", B), round("A", "A", A), round("Y", "Y", Y), pill("L", "L", L1), pill("R", "R", R1), pill("SELECT", "SELECT", SEL), pill("START", "START", STA)))
            "mastersystem" -> els.addAll(listOf(round("B", "1", B), round("A", "2", A), pill("START", "PAUSE", STA)))
            "atari" -> els.addAll(listOf(round("B", "FIRE", B), pill("SELECT", "SELECT", SEL), pill("START", "RESET", STA)))
            "genesis" -> els.addAll(listOf(round("Y", "A", Y), round("B", "B", B), round("A", "C", A), pill("START", "START", STA)))
            "psp" -> els.addAll(listOf(symb("X", 4, X), symb("B", 1, B), symb("A", 2, A), symb("Y", 3, Y), pill("L", "L", L1), pill("R", "R", R1), pill("SELECT", "SELECT", SEL), pill("START", "START", STA)))
            "psx", "ps2" -> els.addAll(listOf(symb("X", 4, X), symb("B", 1, B), symb("A", 2, A), symb("Y", 3, Y), pill("L", "L1", L1), pill("L2", "L2", L2), pill("R", "R1", R1), pill("R2", "R2", R2), pill("SELECT", "SELECT", SEL), pill("START", "START", STA)))
            "n64" -> els.addAll(listOf(round("Y", "B", Y), round("B", "A", B), pill("L2", "Z", L2), pill("L", "L", L1), pill("R", "R", R1), pill("START", "START", STA),
                El("cu", "C\u25B2", 0, Kind.CBTN), El("cd", "C\u25BC", 0, Kind.CBTN), El("cl", "C\u25C0", 0, Kind.CBTN), El("cr", "C\u25B6", 0, Kind.CBTN)))
            "dc" -> els.addAll(listOf(round("X", "Y", X), round("B", "A", B), round("A", "B", A), round("Y", "X", Y), pill("L2", "LT", L2), pill("R2", "RT", R2), pill("START", "START", STA)))
            else -> els.addAll(listOf(round("X", "X", X), round("B", "B", B), round("A", "A", A), round("Y", "Y", Y), pill("L", "L", L1), pill("R", "R", R1), pill("SELECT", "SELECT", SEL), pill("START", "START", STA)))
        }
    }

    init { build(mode); isFocusable = false; alpha = opacity }

    /** Switches the control type (D-pad / analog / both) and redraws. The caller saves the choice. */
    fun setMode(m: String) {
        releaseAll(); currentMode = m; build(m)
        if (width > 0) { layoutBase(width, height); load(); place() }
        invalidate()
    }

    /** Top edge (px) of the highest on-screen control, so the game picture can sit above it in portrait. */
    fun controlsTop(): Float = els.minOfOrNull { it.r.top } ?: height.toFloat()
    private fun el(id: String) = els.firstOrNull { it.id == id }
    private fun buttons() = els.filter { !it.hidden && (it.kind == Kind.ROUND || it.kind == Kind.PILL || it.kind == Kind.CBTN) }
    private fun layKey() = "padlay_" + sys + "_" + (if (land) "l" else "p")

    private fun load() {
        for (e in els) { e.fx = -1f; e.fy = -1f; e.scale = 1f; e.op = 1f; e.hidden = false }
        val s = prefs.getString(layKey(), "") ?: ""
        for (part in s.split(";")) {
            val p = part.split(":")
            if (p.size < 4) continue
            val e = el(p[0]) ?: continue
            e.fx = p[1].toFloatOrNull() ?: -1f; e.fy = p[2].toFloatOrNull() ?: -1f; e.scale = (p[3].toFloatOrNull() ?: 1f).coerceIn(0.5f, 2.2f)
            if (p.size >= 6) { e.op = (p[4].toFloatOrNull() ?: 1f).coerceIn(0.15f, 1f); e.hidden = p[5] == "1" && canHide(e) }
        }
    }

    private fun save() {
        val old = (prefs.getString(layKey(), "") ?: "").split(";").filter { it.isNotEmpty() && el(it.substringBefore(':')) == null }   // keep entries of controls hidden in this mode
        val sb = StringBuilder(old.joinToString(";")); if (sb.isNotEmpty()) sb.append(';')
        for (e in els) if (e.fx >= 0f && e.fy >= 0f || e.scale != 1f || e.op != 1f || e.hidden) sb.append(e.id).append(':').append(e.fx).append(':').append(e.fy).append(':').append(e.scale).append(':').append(e.op).append(':').append(if (e.hidden) "1" else "0").append(';')
        prefs.edit().putString(layKey(), sb.toString()).apply()
    }

    fun resetLayout() { pushUndo(); for (e in els) { e.fx = -1f; e.fy = -1f; e.scale = 1f; e.op = 1f; e.hidden = false }; prefs.edit().remove(layKey()).apply(); place(); selected = null; onSelect?.invoke(0f); notifySel(); invalidate() }

    // ---- m47 editor: per-control opacity, hide / restore, undo ----
    private fun canHide(e: El) = e.id in setOf("L", "R", "L2", "R2", "SELECT")
    private val undoStack = ArrayList<Map<String, FloatArray>>()
    var onSelInfo: ((scale: Float, op: Float, canHide: Boolean) -> Unit)? = null
    var onHiddenChanged: (() -> Unit)? = null
    private fun snap(): Map<String, FloatArray> = els.associate { it.id to floatArrayOf(it.fx, it.fy, it.scale, it.op, if (it.hidden) 1f else 0f) }
    private fun pushUndo() { undoStack.add(snap()); if (undoStack.size > 30) undoStack.removeAt(0) }
    private fun notifySel() { val s0 = selected; onSelInfo?.invoke(s0?.scale ?: 0f, s0?.op ?: 1f, s0 != null && canHide(s0)); onHiddenChanged?.invoke() }
    fun undo(): Boolean {
        val m = undoStack.removeLastOrNull() ?: return false
        for (e in els) m[e.id]?.let { a -> e.fx = a[0]; e.fy = a[1]; e.scale = a[2]; e.op = a[3]; e.hidden = a[4] == 1f }
        selected = null; place(); notifySel(); invalidate(); return true
    }
    fun setSelectedOpacity(v: Float) { selected?.let { it.op = v.coerceIn(0.15f, 1f); invalidate() } }
    fun beginChange() = pushUndo()
    fun hideSelected(): Boolean { val s0 = selected ?: return false; if (!canHide(s0)) return false; pushUndo(); s0.hidden = true; selected = null; notifySel(); invalidate(); return true }
    fun hiddenControls(): List<Pair<String, String>> = els.filter { it.hidden }.map { it.id to (if (it.label.isNotEmpty()) it.label else it.id) }
    fun restoreControl(id: String) { el(id)?.let { pushUndo(); it.hidden = false; notifySel(); invalidate() } }
    fun setAllScale(s: Float) { pushUndo(); for (e in els) e.scale = s; place(); invalidate(); selected?.let { onSelect?.invoke(it.scale) } }
    fun setSelectedScale(s: Float) { selected?.let { it.scale = s.coerceIn(0.5f, 2.2f); place(); invalidate() } }

    /** Area (px) the controls must keep free, e.g. the menu button. Set by the player. */
    val menuRect = RectF()
    var onMenuSpot: ((RectF) -> Unit)? = null

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { layoutBase(w, h); load(); place(); if (selfCheck()) { load(); place() }; onMenuSpot?.invoke(menuRect) }

    /**
     * Launch self-check (m40): a saved layout that is off screen, covers the menu button, or piles buttons on top of each other is dropped
     * and the console's default layout comes back. Layouts saved before this version are dropped once, because the control set changed.
     * Returns true when it reset something.
     */
    private fun selfCheck(): Boolean {
        val w = width.toFloat(); val h = height.toFloat()
        var bad = false
        if (prefs.getInt("padlay_ver", 0) < 40) { prefs.edit().remove("padlay_" + sys + "_l").remove("padlay_" + sys + "_p").putInt("padlay_ver", 40).apply(); return true }
        for (e in els) { val r = e.r; if (r.left < -2f || r.top < -2f || r.right > w + 2f || r.bottom > h + 2f) bad = true; if (RectF.intersects(menuRect, r)) bad = true }
        val bs = buttons()
        for (i in bs.indices) for (j in i + 1 until bs.size) {
            val a = bs[i].r; val b = bs[j].r
            val ix = minOf(a.right, b.right) - maxOf(a.left, b.left); val iy = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
            if (ix > 0 && iy > 0 && ix * iy > 0.3f * minOf(a.width() * a.height(), b.width() * b.height())) bad = true
        }
        if (bad) { prefs.edit().remove(layKey()).apply(); ZgLog.w("pad", "self-check: layout reset for $sys") }
        return bad
    }

    /** Display cutout / rounded corner space (px) the controls keep out of, landscape sides only. The picture itself still fills the whole screen. */
    private var safeL = 0f; private var safeR = 0f
    fun setSafe(l: Int, r: Int) {
        if (safeL == l.toFloat() && safeR == r.toFloat()) return
        safeL = l.toFloat(); safeR = r.toFloat()
        if (width > 0 && height > 0) { layoutBase(width, height); load(); place(); onMenuSpot?.invoke(menuRect); invalidate() }
    }
    private fun layoutBase(w: Int, h: Int) {
        land = w > h
        val u = if (land) h / 11f else w / 14f
        val m = if (land) u * 0.35f else u * 0.7f
        val ml = m + (if (land) safeL else 0f); val mr = m + (if (land) safeR else 0f)   // horizontal margins keep clear of the cutout
        val hd = u * 1.45f
        val bothSticks = els.any { it.id == "ls" } && els.any { it.id == "dpad" }
        fun box(e: El?, cx: Float, cy: Float, hw: Float, hh: Float = hw) { e?.base?.set(cx - hw, cy - hh, cx + hw, cy + hh) }
        val py = minOf(h - u * 4.6f, h * 0.72f)   // portrait: lift the controls a little so the picture and the controls sit closer together
        val dc = if (land) Pair(ml + hd, h - m - hd) else Pair(ml + hd, py)
        box(el("dpad"), dc.first, dc.second, hd)
        val sr = u * 1.15f                                              // stick radius when shown next to the d-pad
        if (bothSticks) {
            val y = if (land) h - m - sr else h - m - sr
            box(el("ls"), w * (if (sys == "psx") 0.37f else 0.33f), y, sr)
            box(el("rs"), w * 0.63f, y, sr)
        } else {
            box(el("ls"), dc.first, dc.second, hd * 1.12f)
            box(el("rs"), w * 0.63f, h - m - sr, sr)
        }
        var fc = if (land) Pair(w - mr - u * 1.7f, h - m - u * 1.7f) else Pair(w - mr - u * 1.7f, py)
        val bs = u * 0.62f
        val sp = u * 1.05f
        when (sys) {
            "nes", "gb", "gbc", "gba" -> { val s2 = u * 1.25f; box(el("B"), fc.first - s2 * 0.6f, fc.second + s2 * 0.3f, bs); box(el("A"), fc.first + s2 * 0.6f, fc.second - s2 * 0.3f, bs) }
            "mastersystem" -> { val s2 = u * 1.25f; box(el("B"), fc.first - s2 * 0.6f, fc.second + s2 * 0.2f, bs); box(el("A"), fc.first + s2 * 0.6f, fc.second - s2 * 0.2f, bs) }
            "atari" -> box(el("B"), fc.first, fc.second, bs * 1.35f)
            "genesis" -> { val s2 = u * 1.15f; val cx = fc.first - u * 0.4f; box(el("Y"), cx - s2, fc.second + s2 * 0.25f, bs); box(el("B"), cx, fc.second, bs); box(el("A"), cx + s2, fc.second - s2 * 0.25f, bs) }
            "n64" -> {
                box(el("Y"), fc.first - sp * 0.9f, fc.second + sp * 0.5f, bs); box(el("B"), fc.first + sp * 0.1f, fc.second + sp * 0.95f, bs * 1.1f)
                val cc = Pair(fc.first + u * 0.1f, fc.second - u * 1.9f); val cs = u * 0.82f; val cb = u * 0.4f
                box(el("cu"), cc.first, cc.second - cs, cb); box(el("cd"), cc.first, cc.second + cs, cb); box(el("cl"), cc.first - cs, cc.second, cb); box(el("cr"), cc.first + cs, cc.second, cb)
            }
            else -> {   // diamond: N=X, S=B, E=A, W=Y (SNES / PS1 / DS / Dreamcast, as on the real pads)
                box(el("X"), fc.first, fc.second - sp, bs); box(el("B"), fc.first, fc.second + sp, bs)
                box(el("A"), fc.first + sp, fc.second, bs); box(el("Y"), fc.first - sp, fc.second, bs)
            }
        }
        val sh = if (land) u * 0.34f else u * 0.38f; val sw = if (land) u * 0.85f else u * 1.0f
        val shoulderY = if (land) h * (if (sys == "n64") 0.30f else 0.40f) else (els.filter { it.kind != Kind.PILL }.minOfOrNull { it.base.top } ?: (h - u * 6f)) - u * 1.2f - sh   // portrait: above the highest control of any kind (stick-only and N64 C-buttons too)
        box(el("L"), ml + sw, shoulderY, sw, sh); box(el("R"), w - mr - sw, shoulderY, sw, sh)
        val y2 = shoulderY + sh * 2.5f
        box(el("L2"), ml + sw, if (sys == "n64" || sys == "dc") shoulderY + (if (el("L") != null) sh * 2.5f else 0f) else y2, sw, sh)
        box(el("R2"), w - mr - sw, y2, sw, sh)
        if (el("L") == null) el("L2")?.base?.let { b -> val cy = shoulderY; b.set(ml, cy - sh, ml + 2 * sw, cy + sh) }
        if (el("R") == null) el("R2")?.base?.let { b -> val cy = shoulderY; b.set(w - mr - 2 * sw, cy - sh, w - mr, cy + sh) }
        val dpBottom = el("dpad")?.base?.bottom ?: (h - m)
        val my = if (land) h - m * 0.6f - sh else dc.second   // portrait with sticks + d-pad: Select/Start go between d-pad and buttons, not on top of the left stick
        val two = el("SELECT") != null
        if (land) {
            val sx = (if (el("dpad") != null) el("dpad")!!.base.right else if (el("ls") != null) el("ls")!!.base.right else ml + hd * 2) + u * 1.0f
            val ex = fc.first - sp - bs - u * 1.0f
            if (two) box(el("SELECT"), sx, my, u * 0.7f, sh)
            box(el("START"), if (two) ex else sx, my, u * 0.7f, sh)
        } else {
            if (two) box(el("SELECT"), w / 2f - u * 1.1f, my, u * 0.9f, sh)
            box(el("START"), if (two) w / 2f + u * 1.1f else w / 2f, my, u * 0.9f, sh)
        }
        if (swapped) {
            for (e in els) if (e.kind == Kind.DPAD || e.kind == Kind.STICK || e.kind == Kind.ROUND || e.kind == Kind.CBTN) {
                val cx = e.base.centerX(); val hw = e.base.width() / 2; val ncx = w - cx
                e.base.set(ncx - hw, e.base.top, ncx + hw, e.base.bottom)
            }
            if (land) {
                val sh2 = u * 0.38f
                val two2 = el("SELECT") != null
                if (two2) box(el("SELECT"), w / 2f - u * 1.1f, my, u * 0.9f, sh2)
                box(el("START"), if (two2) w / 2f + u * 1.1f else w / 2f, my, u * 0.9f, sh2)
            }
        }
        txt.textSize = u * 0.5f
        // The menu button sits in the top-left corner (right of the L shoulder button when that one is there), never in the middle.
        val d = resources.displayMetrics.density; val bw = 46 * d; val bh = 40 * d
        val lb = el("L")?.base ?: el("L2")?.base
        if (land) {
            var left = 8 * d + safeL
            val top = 4 * d
            if (lb != null && RectF.intersects(RectF(left, top, left + bw, top + bh), lb)) left = lb.right + 8 * d
            menuRect.set(left, top, left + bw, top + bh)
        }
        else menuRect.set(8 * d, 6 * d, 8 * d + bw, 6 * d + bh)
    }

    /** Swaps the sides: d-pad/stick on the right, face buttons on the left (default layout only; a saved custom layout is cleared). */
    var swapped: Boolean
        get() = prefs.getBoolean("padswap_$sys", false)
        set(v) {
            prefs.edit().putBoolean("padswap_$sys", v).remove("padlay_" + sys + "_l").remove("padlay_" + sys + "_p").apply()
            releaseAll()
            if (width > 0) { layoutBase(width, height); load(); place() }
            invalidate()
        }

    private fun place() {
        val w = width.toFloat(); val h = height.toFloat()
        for (e in els) {
            val cx = if (e.fx >= 0f) e.fx * w else e.base.centerX()
            val cy = if (e.fy >= 0f) e.fy * h else e.base.centerY()
            val hw = e.base.width() / 2 * e.scale; val hh = e.base.height() / 2 * e.scale
            e.r.set(cx - hw, cy - hh, cx + hw, cy + hh)
        }
    }

    fun hasDiamond() = sys in setOf("snes", "nds", "psx", "ps2", "psp", "dc")
    private fun skin() = prefs.getString("padskin", "modern") ?: "modern"

    private fun drawGlass(c: Canvas, r0: RectF, round: Boolean, down: Boolean, selected: Boolean, sk: String) {
        val r = RectF(r0)
        if (down) r.inset(r.width() * 0.04f, r.height() * 0.04f)
        val rad = if (round) r.width() / 2 else r.height() / 2
        fill.style = Paint.Style.FILL
        when (sk) {
            "minimal" -> { fill.shader = null; fill.color = if (down) 0x66FFFFFF else 0x14FFFFFF }
            "classic" -> { fill.shader = null; fill.color = if (down) 0xAA0465A6.toInt() else 0x33071F45 }
            else -> fill.shader = android.graphics.LinearGradient(r.left, r.top, r.left, r.bottom,
                if (down) intArrayOf(0xF28A93A3.toInt(), 0xF0555C69.toInt()) else intArrayOf(0xEE3A3F4A.toInt(), 0xEE15181E.toInt()), null, android.graphics.Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(r, rad, rad, fill); fill.shader = null
        if (sk == "modern") {
            val hl = RectF(r.left + r.width() * 0.08f, r.top + r.height() * 0.05f, r.right - r.width() * 0.08f, r.top + r.height() * 0.48f)
            fill.color = if (down) 0x22FFFFFF else 0x30FFFFFF; c.drawRoundRect(hl, rad * 0.8f, rad * 0.8f, fill)
        }
        line.strokeWidth = if (sk == "minimal") 2f else if (sk == "modern") 4f else 3f
        line.color = if (down) 0xFFFFFFFF.toInt() else if (sk == "minimal") 0xAAE8EDF4.toInt() else if (sk == "modern") 0xEEDDE2EA.toInt() else 0x998FC1EA.toInt()
        c.drawRoundRect(r, rad, rad, if (selected) selLine else line)
    }

    /** PlayStation symbols drawn as shapes (fonts do not have them). 1 cross, 2 circle, 3 square, 4 triangle. */
    private fun drawSymbol(c: Canvas, s: Int, r: RectF) {
        val cx = r.centerX(); val cy = r.centerY(); val k = r.width() * 0.22f
        sym.strokeWidth = r.width() * 0.11f
        sym.color = when (s) { 1 -> 0xFF5B9BFF.toInt(); 2 -> 0xFFFF4D5E.toInt(); 3 -> 0xFFFF8FCB.toInt(); else -> 0xFF35E0A1.toInt() }
        when (s) {
            1 -> { c.drawLine(cx - k, cy - k, cx + k, cy + k, sym); c.drawLine(cx - k, cy + k, cx + k, cy - k, sym) }
            2 -> c.drawCircle(cx, cy, k * 1.15f, sym)
            3 -> c.drawRect(cx - k, cy - k, cx + k, cy + k, sym)
            else -> { path.reset(); path.moveTo(cx, cy - k * 1.2f); path.lineTo(cx + k * 1.15f, cy + k * 0.9f); path.lineTo(cx - k * 1.15f, cy + k * 0.9f); path.close(); c.drawPath(path, sym) }
        }
    }

    private fun drawDpad(c: Canvas, e: El, sk: String) {
        val d = e.r; val cx = d.centerX(); val cy = d.centerY(); val a = d.width() / 2
        val arm = d.width() * 0.34f; val rr = arm * 0.35f
        val sel = selected === e
        if (sk == "classic") {
            fill.style = Paint.Style.FILL; fill.shader = null; fill.color = 0x33071F45
            c.drawRoundRect(d, a, a, fill); line.strokeWidth = 2f; line.color = 0x778FC1EA.toInt(); c.drawRoundRect(d, a, a, if (sel) selLine else line)
        } else {
            path.reset()
            path.addRoundRect(RectF(cx - arm / 2, d.top, cx + arm / 2, d.bottom), rr, rr, Path.Direction.CW)
            path.addRoundRect(RectF(d.left, cy - arm / 2, d.right, cy + arm / 2), rr, rr, Path.Direction.CW)
            fill.style = Paint.Style.FILL
            if (sk == "modern") fill.shader = android.graphics.LinearGradient(d.left, d.top, d.left, d.bottom, intArrayOf(0xEE3A3F4A.toInt(), 0xEE15181E.toInt()), null, android.graphics.Shader.TileMode.CLAMP) else fill.color = 0x14FFFFFF
            c.drawPath(path, fill); fill.shader = null
            fill.color = 0xDDB4BCCB.toInt()
            if (dirDown[0]) c.drawRoundRect(RectF(cx - arm / 2, d.top, cx + arm / 2, cy), rr, rr, fill)
            if (dirDown[1]) c.drawRoundRect(RectF(cx - arm / 2, cy, cx + arm / 2, d.bottom), rr, rr, fill)
            if (dirDown[2]) c.drawRoundRect(RectF(d.left, cy - arm / 2, cx, cy + arm / 2), rr, rr, fill)
            if (dirDown[3]) c.drawRoundRect(RectF(cx, cy - arm / 2, d.right, cy + arm / 2), rr, rr, fill)
            line.strokeWidth = if (sk == "minimal") 2f else if (sk == "modern") 4f else 3f; line.color = if (sk == "minimal") 0xAAE8EDF4.toInt() else if (sk == "modern") 0xEEDDE2EA.toInt() else 0x998FC1EA.toInt()
            c.drawPath(path, if (sel) selLine else line)
            fill.color = 0x33FFFFFF; c.drawCircle(cx, cy, arm * 0.22f, fill)
        }
        val marks = arrayOf(Triple(0f, -0.66f, "\u25B2"), Triple(0f, 0.66f, "\u25BC"), Triple(-0.66f, 0f, "\u25C0"), Triple(0.66f, 0f, "\u25B6"))
        val base = txt.textSize
        txt.textSize = base * e.scale * 0.8f
        for (i in 0..3) { val mk = marks[i]; txt.alpha = if (dirDown[i]) 255 else 150; c.drawText(mk.third, cx + mk.first * a, cy + mk.second * a + txt.textSize / 3, txt) }
        txt.alpha = 255; txt.textSize = base
    }

    /** PlayStation-style stick: round base with rim and shadow, dished well, knob with concentric grooves and a soft highlight. */
    private fun drawStick(c: Canvas, e: El, sk: String) {
        val r = e.r; val cx = r.centerX(); val cy = r.centerY(); val rad = r.width() / 2
        val sel = selected === e
        val down = e.pointer != -1
        fill.style = Paint.Style.FILL
        // soft drop shadow under the base
        fill.shader = android.graphics.RadialGradient(cx, cy + rad * 0.07f, rad * 1.12f, intArrayOf(0x00000000, 0x00000000, 0x66000000, 0x00000000), floatArrayOf(0f, 0.86f, 0.93f, 1f), android.graphics.Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy + rad * 0.07f, rad * 1.12f, fill)
        // base plate with a raised rim
        fill.shader = android.graphics.RadialGradient(cx - rad * 0.3f, cy - rad * 0.35f, rad * 1.5f, intArrayOf(0xFF3A3F4A.toInt(), 0xFF14171D.toInt()), null, android.graphics.Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, rad, fill)
        line.strokeWidth = rad * 0.045f; line.color = 0xEEDDE2EA.toInt()
        c.drawCircle(cx, cy, rad - line.strokeWidth / 2, if (sel) selLine else line)
        // dished well inside the rim (dark at the edge, lighter in the middle)
        val wr = rad * 0.84f
        fill.shader = android.graphics.RadialGradient(cx, cy, wr, intArrayOf(0xFF1C1F26.toInt(), 0xFF111318.toInt(), 0xFF07080B.toInt()), floatArrayOf(0f, 0.7f, 1f), android.graphics.Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, wr, fill)
        line.strokeWidth = rad * 0.02f; line.color = 0x55000000
        c.drawCircle(cx, cy, wr, line)
        // direction ticks on the plate
        line.strokeWidth = rad * 0.03f; line.color = 0x668FC1EA.toInt()
        for (i in 0..3) { val ang = Math.PI / 2 * i; val x1 = cx + Math.cos(ang).toFloat() * wr * 0.9f; val y1 = cy + Math.sin(ang).toFloat() * wr * 0.9f; val x2 = cx + Math.cos(ang).toFloat() * wr * 0.78f; val y2 = cy + Math.sin(ang).toFloat() * wr * 0.78f; c.drawLine(x1, y1, x2, y2, line) }
        // knob (moves with the finger)
        val kr = rad * 0.5f; val kx = cx + e.kx * (rad - kr - rad * 0.06f); val ky = cy + e.ky * (rad - kr - rad * 0.06f)
        fill.shader = android.graphics.RadialGradient(kx, ky + kr * 0.12f, kr * 1.12f, intArrayOf(0x88000000.toInt(), 0x00000000), floatArrayOf(0.8f, 1f), android.graphics.Shader.TileMode.CLAMP)
        c.drawCircle(kx, ky + kr * 0.12f, kr * 1.12f, fill)
        val hi = if (down) 0xFF8A93A3.toInt() else 0xFF565C69.toInt(); val lo = if (down) 0xFF3A404C.toInt() else 0xFF1F232B.toInt()
        fill.shader = android.graphics.RadialGradient(kx - kr * 0.35f, ky - kr * 0.4f, kr * 1.6f, intArrayOf(hi, lo), null, android.graphics.Shader.TileMode.CLAMP)
        c.drawCircle(kx, ky, kr, fill)
        fill.shader = null
        line.strokeWidth = kr * 0.05f; line.color = if (down) 0xFFFFFFFF.toInt() else 0xCCDDE2EA.toInt()
        c.drawCircle(kx, ky, kr - line.strokeWidth / 2, line)
        // concentric grooves on the top of the knob
        line.strokeWidth = kr * 0.045f
        for (i in 1..3) { line.color = if (i % 2 == 1) 0x66000000 else 0x33FFFFFF; c.drawCircle(kx, ky, kr * (0.22f + 0.2f * i), line) }
        // soft highlight
        fill.shader = android.graphics.RadialGradient(kx - kr * 0.38f, ky - kr * 0.42f, kr * 0.5f, intArrayOf(0x55FFFFFF, 0x00FFFFFF), null, android.graphics.Shader.TileMode.CLAMP)
        c.drawCircle(kx - kr * 0.38f, ky - kr * 0.42f, kr * 0.5f, fill)
        fill.shader = null
    }

    override fun onDraw(c: Canvas) {
        val sk = skin()
        if (editMode) {
            fill.style = Paint.Style.FILL; fill.shader = null; fill.color = 0x55000000; c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
            val step = 48 * resources.displayMetrics.density; line.strokeWidth = 1f; line.color = 0x22FFFFFF
            var gx = 0f; while (gx < width) { c.drawLine(gx, 0f, gx, height.toFloat(), line); gx += step }
            var gy = 0f; while (gy < height) { c.drawLine(0f, gy, width.toFloat(), gy, line); gy += step }
        }
        for (e in els) if (e.kind == Kind.DPAD) { val sv = if (e.op < 1f) c.saveLayerAlpha(RectF(e.r).also { it.inset(-12f, -12f) }, (e.op * 255).toInt()) else -1; drawDpad(c, e, sk); if (sv >= 0) c.restoreToCount(sv) }
        for (e in els) if (e.kind == Kind.STICK) { val sv = if (e.op < 1f) c.saveLayerAlpha(RectF(e.r).also { it.inset(-16f, -16f) }, (e.op * 255).toInt()) else -1; drawStick(c, e, sk); if (sv >= 0) c.restoreToCount(sv) }
        val base = txt.textSize
        for (bt in buttons()) {
            val svB = if (bt.op < 1f) c.saveLayerAlpha(RectF(bt.r).also { it.inset(-8f, -8f) }, (bt.op * 255).toInt()) else -1
            try { drawBtn(c, bt, sk, base) } finally { if (svB >= 0) c.restoreToCount(svB) }
        }
        txt.isFakeBoldText = false
    }

    private fun drawBtn(c: Canvas, bt: El, sk: String, base: Float) {
        run {
            drawGlass(c, bt.r, bt.kind != Kind.PILL, bt.down, selected === bt, sk)
            if (bt.symbol != 0) { drawSymbol(c, bt.symbol, bt.r); return }
            val small = bt.label.length > 2
            txt.textSize = base * bt.scale * (if (bt.kind == Kind.CBTN) 0.62f else if (small) 0.5f else 1f)
            txt.isFakeBoldText = sk != "classic"
            c.drawText(bt.label, bt.r.centerX(), bt.r.centerY() + txt.textSize / 3, txt)
            txt.textSize = base
        }
    }

    private fun buzz() { if (!editMode && prefs.getBoolean("padHaptics", true)) performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY) }

    private fun setDirs(up: Boolean, down: Boolean, left: Boolean, right: Boolean) {
        val n = booleanArrayOf(up, down, left, right)
        for (i in 0..3) if (n[i] != dirDown[i]) { dirDown[i] = n[i]; if (n[i]) buzz(); onKey(dirCodes[i], n[i]) }
    }

    private fun editTouch(e: MotionEvent): Boolean {
        val x = e.x; val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { selected = els.lastOrNull { !it.hidden && it.r.contains(x, y) }; if (selected != null) pushUndo(); onSelect?.invoke(selected?.scale ?: 0f); notifySel() }
            MotionEvent.ACTION_MOVE -> selected?.let { it.fx = (x / width).coerceIn(0.03f, 0.97f); it.fy = (y / height).coerceIn(0.03f, 0.97f); place() }
        }
        invalidate()
        return true
    }

    private var lastLx = 0f; private var lastLy = 0f; private var lastRx = 0f; private var lastRy = 0f
    private fun sendAxes(cu: Boolean, cd: Boolean, cl: Boolean, cr: Boolean, sticks: List<El>) {
        if (digitalStick(sys)) return
        var lx = 0f; var ly = 0f; var rx = 0f; var ry = 0f
        for (s in sticks) { if (s.id == "ls") { lx = s.kx; ly = s.ky } else { rx = s.kx; ry = s.ky } }
        if (sys == "n64") { rx = (if (cr) 1f else 0f) - (if (cl) 1f else 0f); ry = (if (cd) 1f else 0f) - (if (cu) 1f else 0f) }
        if (lx != lastLx || ly != lastLy) { lastLx = lx; lastLy = ly; onAxis(false, lx, ly) }
        if (rx != lastRx || ry != lastRy) { lastRx = rx; lastRy = ry; onAxis(true, rx, ry) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (editMode) return editTouch(e)
        val act = e.actionMasked
        if (act != MotionEvent.ACTION_DOWN && act != MotionEvent.ACTION_POINTER_DOWN && act != MotionEvent.ACTION_MOVE && act != MotionEvent.ACTION_UP &&
            act != MotionEvent.ACTION_POINTER_UP && act != MotionEvent.ACTION_CANCEL) return false
        val upIdx = if (act == MotionEvent.ACTION_POINTER_UP || act == MotionEvent.ACTION_UP) e.actionIndex else -1
        val cancel = act == MotionEvent.ACTION_CANCEL
        val list = buttons()
        val dpad = el("dpad"); val sticks = els.filter { it.kind == Kind.STICK }
        // DS: touches outside every control go to the game (the bottom screen is a touch screen)
        if (act == MotionEvent.ACTION_DOWN && sys == "nds") {
            val x = e.x; val y = e.y
            if (list.none { it.r.contains(x, y) } && dpad?.r?.contains(x, y) != true) return false
        }
        val nowBtn = BooleanArray(list.size)
        var u = false; var d = false; var l = false; var r = false
        val owners = HashSet<Int>()
        for (i in 0 until e.pointerCount) {
            if (i == upIdx || cancel) continue
            val pid = e.getPointerId(i); val x = e.getX(i); val y = e.getY(i)
            // a stick keeps its finger once it was touched inside the base
            val st = sticks.firstOrNull { it.pointer == pid } ?: sticks.firstOrNull { it.pointer == -1 && (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_POINTER_DOWN) && i == e.actionIndex && Math.hypot((x - it.r.centerX()).toDouble(), (y - it.r.centerY()).toDouble()) <= it.r.width() / 2 }
            if (st != null) {
                if (st.pointer == -1) { st.pointer = pid; buzz() }
                owners.add(pid)
                val rad = st.r.width() / 2; val kr = rad * 0.46f; val range = rad - kr
                var dx = (x - st.r.centerX()) / range; var dy = (y - st.r.centerY()) / range
                val len = Math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
                if (len > 1f) { dx /= len; dy /= len }
                st.kx = dx; st.ky = dy
                continue
            }
            val bi = list.indexOfFirst { it.r.contains(x, y) }
            if (bi >= 0) { nowBtn[bi] = true; continue }
            if (dpad != null && dpad.r.contains(x, y)) {
                val dx = x - dpad.r.centerX(); val dy = y - dpad.r.centerY(); val dead = dpad.r.width() * 0.14f
                if (dy < -dead) u = true; if (dy > dead) d = true; if (dx < -dead) l = true; if (dx > dead) r = true
                if (Math.abs(dx) > Math.abs(dy) * 2.2f) { u = false; d = false }
                if (Math.abs(dy) > Math.abs(dx) * 2.2f) { l = false; r = false }
            }
        }
        for (s in sticks) if (s.pointer != -1 && (s.pointer !in owners || cancel)) { s.pointer = -1; s.kx = 0f; s.ky = 0f }
        var cu = false; var cd = false; var cl = false; var cr = false
        for ((i, bt) in list.withIndex()) {
            if (bt.down != nowBtn[i]) { bt.down = nowBtn[i]; if (nowBtn[i]) buzz(); if (bt.kind != Kind.CBTN) onKey(bt.code, nowBtn[i]) }
            if (bt.kind == Kind.CBTN && bt.down) when (bt.id) { "cu" -> cu = true; "cd" -> cd = true; "cl" -> cl = true; else -> cr = true }
        }
        // PS1: the core runs as a digital pad, so the one left stick drives the four directions (like the d-pad)
        if (digitalStick(sys)) for (s in sticks) { if (s.ky < -0.38f) u = true; if (s.ky > 0.38f) d = true; if (s.kx < -0.38f) l = true; if (s.kx > 0.38f) r = true }
        setDirs(u, d, l, r)
        sendAxes(cu, cd, cl, cr, sticks)
        invalidate()
        return true
    }

    fun releaseAll() {
        for (bt in buttons()) if (bt.down) { bt.down = false; if (bt.kind != Kind.CBTN) onKey(bt.code, false) }
        for (s in els) if (s.kind == Kind.STICK) { s.pointer = -1; s.kx = 0f; s.ky = 0f }
        setDirs(false, false, false, false); sendAxes(false, false, false, false, els.filter { it.kind == Kind.STICK }); invalidate()
    }
}
