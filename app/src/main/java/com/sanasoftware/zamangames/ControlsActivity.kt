package com.sanasoftware.zamangames

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Standalone screen for the on-screen controls: pick a console, see the real pad live (touch it to feel it), and choose
 * stick or d-pad, sides, button names, opacity and skin. Buttons can be dragged and resized in edit mode, opacity and size are sliders. Everything is saved per console right away (the same prefs the player reads).
 * Runs in the player process so both see the same saved values.
 */
class ControlsActivity : Activity() {
    private val systems = listOf("psx" to "PS1", "ps2" to "PS2", "psp" to "PSP", "nes" to "NES", "snes" to "SNES", "gba" to "GBA", "gb" to "GB", "gbc" to "GBC",
        "n64" to "N64", "nds" to "NDS", "genesis" to "Genesis", "mastersystem" to "SMS", "atari" to "Atari", "dc" to "DC")
    private var sys = "psx"
    private lateinit var previewBox: FrameLayout
    private lateinit var options: LinearLayout
    private var pad: GamePadView? = null
    private lateinit var previewHolder: FrameLayout
    private var portrait = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        PlayerPrefs.initialize(this, intent.getStringExtra("player_defaults"))
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF0A1020.toInt()))
        val prefs = PlayerPrefs.get(this)
        sys = intent.getStringExtra("sys") ?: prefs.getString("ctl_last", "psx") ?: "psx"
        val d = resources.displayMetrics.density
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((14 * d).toInt(), (28 * d).toInt(), (14 * d).toInt(), (10 * d).toInt()); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val title = TextView(this).apply { text = "التحكم على الشاشة"; textSize = 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER_VERTICAL }
        root.addView(title, LinearLayout.LayoutParams(-1, -2))
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_LTR }
        for ((k, n) in systems) chips.addView(Button(this).apply {
            text = n; isAllCaps = false; textSize = 14f; setTextColor(Color.WHITE); tag = k
            setOnClickListener { sys = k; prefs.edit().putString("ctl_last", k).apply(); rebuild() }
        }, LinearLayout.LayoutParams(-2, (44 * d).toInt()).also { it.setMargins(4, 8, 4, 8) })
        root.addView(HorizontalScrollView(this).apply { addView(chips); isHorizontalScrollBarEnabled = false }, LinearLayout.LayoutParams(-1, -2))
        previewBox = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        previewHolder = FrameLayout(this)
        previewHolder.addView(previewBox, FrameLayout.LayoutParams(-1, (230 * d).toInt(), Gravity.CENTER_HORIZONTAL))
        root.addView(previewHolder, LinearLayout.LayoutParams(-1, -2))
        options = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(options, LinearLayout.LayoutParams(-1, -2))
        setContentView(ScrollView(this).apply { addView(root); isFillViewport = true })
        rebuild()
    }

    private fun btn(text: String, onClick: (Button) -> Unit): Button {
        val d = resources.displayMetrics.density
        val bt = Button(this).apply { this.text = text; isAllCaps = false; textSize = 16f; setTextColor(Color.WHITE); setBackgroundColor(0xFF141E36.toInt()); setOnClickListener { onClick(this) } }
        options.addView(bt, LinearLayout.LayoutParams(-1, (50 * d).toInt()).also { it.topMargin = (8 * d).toInt() })
        return bt
    }

    private fun label(text: String) {
        val d = resources.displayMetrics.density
        options.addView(TextView(this).apply { this.text = text; setTextColor(0xFF8D9BB8.toInt()); textSize = 13f }, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = (14 * d).toInt() })
    }

    /** A labelled slider with a live value. 0..100 progress; show() turns it into the text. onChange fires while dragging. */
    private fun slider(title: String, cur: Int, show: (Int) -> String, onStart: () -> Unit = {}, onChange: (Int) -> Unit): android.widget.SeekBar {
        val d = resources.displayMetrics.density
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF141E36.toInt()); setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (8 * d).toInt()) }
        val tv = TextView(this).apply { text = title + ": " + show(cur); setTextColor(Color.WHITE); textSize = 15f }
        col.addView(tv)
        val sb = android.widget.SeekBar(this).apply {
            max = 100; progress = cur; layoutDirection = View.LAYOUT_DIRECTION_LTR
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: android.widget.SeekBar?, v: Int, user: Boolean) { tv.text = title + ": " + show(v); if (user) onChange(v) }
                override fun onStartTrackingTouch(s: android.widget.SeekBar?) { onStart() }
                override fun onStopTrackingTouch(s: android.widget.SeekBar?) { pad?.let { commit(it) } }
            })
        }
        col.addView(sb, LinearLayout.LayoutParams(-1, (40 * d).toInt()))
        options.addView(col, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = (8 * d).toInt() })
        return sb
    }

    /** GamePadView writes its layout to prefs when edit mode turns off, so toggling it is the save. */
    private fun commit(p: GamePadView) {
        if (p.editMode) { p.editMode = false; p.editMode = true } else { p.editMode = true; p.editMode = false }
    }

    private fun applyPreviewShape() {
        val d = resources.displayMetrics.density
        val lp = previewBox.layoutParams as FrameLayout.LayoutParams
        if (portrait) { lp.width = (230 * d).toInt(); lp.height = (410 * d).toInt() } else { lp.width = -1; lp.height = (230 * d).toInt() }
        previewBox.layoutParams = lp
    }

    override fun onPause() { pad?.let { if (it.editMode) it.editMode = false }; super.onPause() }

    private fun rebuild() {
        val prefs = PlayerPrefs.get(this)
        GamePadView.gameMode = null
        pad?.let { if (it.editMode) it.editMode = false }
        previewBox.removeAllViews(); options.removeAllViews()
        applyPreviewShape()
        val p = GamePadView(this, sys, { _, _ -> }, { _, _, _ -> })
        pad = p
        previewBox.addView(p, FrameLayout.LayoutParams(-1, -1))
        p.alpha = 1f
        val d = resources.displayMetrics.density
        val modeNames = mapOf("dpad" to "أسهم", "analog" to "عصا", "both" to "أسهم + عصا")

        btn("شكل الشاشة: " + (if (portrait) "طولي" else "عرضي") + " (كل واحد بيتحفظ لوحده)") { _ -> portrait = !portrait; rebuild() }

        // ---- edit mode: drag any button, size and opacity of the selected one are sliders ----
        label("تعديل الأزرار")
        val edit = Button(this).apply { isAllCaps = false; textSize = 16f; setTextColor(Color.WHITE); setBackgroundColor(0xFF3B82F6.toInt()) }
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        edit.text = "عدّل الأزرار (اسحب وكبّر)"
        options.addView(edit, LinearLayout.LayoutParams(-1, (50 * d).toInt()).also { it.topMargin = (8 * d).toInt() })
        options.addView(panel, LinearLayout.LayoutParams(-1, -2))
        val hint = TextView(this).apply { text = "دوس على زرار في المعاينة وبعدين اسحبه. استخدم السلايدر عشان تكبّره أو تغيّر شفافيته."; setTextColor(0xFFE8EDF4.toInt()); textSize = 13f }
        panel.addView(hint)
        fun seek(title: String, cur: Int, show: (Int) -> String, f: (Int) -> Unit): android.widget.SeekBar {
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF141E36.toInt()); setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (8 * d).toInt()) }
            val tv = TextView(this).apply { text = title + ": " + show(cur); setTextColor(Color.WHITE); textSize = 15f }
            col.addView(tv)
            val sb = android.widget.SeekBar(this).apply {
                max = 100; progress = cur; layoutDirection = View.LAYOUT_DIRECTION_LTR
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: android.widget.SeekBar?, v: Int, user: Boolean) { tv.text = title + ": " + show(v); if (user) f(v) }
                    override fun onStartTrackingTouch(s: android.widget.SeekBar?) { p.beginChange() }
                    override fun onStopTrackingTouch(s: android.widget.SeekBar?) {}
                })
            }
            col.addView(sb, LinearLayout.LayoutParams(-1, (40 * d).toInt()))
            panel.addView(col, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = (8 * d).toInt() })
            return sb
        }
        val sizeBar = seek("حجم الزر المختار", 33, { (50 + it * 1.5).toInt().toString() + "%" }) { v -> p.setSelectedScale(0.5f + v / 100f * 1.5f) }
        val opBar = seek("شفافية الزر المختار", 100, { (15 + it * 0.85).toInt().toString() + "%" }) { v -> p.setSelectedOpacity(0.15f + v / 100f * 0.85f) }
        sizeBar.isEnabled = false; opBar.isEnabled = false
        val rowBtns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        fun chip(t: String, bg: Int = 0xFF141E36.toInt(), f: (Button) -> Unit) = Button(this).apply {
            text = t; textSize = 13f; isAllCaps = false; setTextColor(Color.WHITE); setBackgroundColor(bg); setOnClickListener { f(this) }
        }
        fun lp() = LinearLayout.LayoutParams(0, (44 * d).toInt(), 1f).also { it.marginEnd = (6 * d).toInt(); it.topMargin = (8 * d).toInt() }
        val hideBtn = chip("إخفاء الزر") { if (!p.hideSelected()) android.widget.Toast.makeText(this, "الزر ده أساسي ومينفعش يتخفي. اختار L أو R أو Select.", android.widget.Toast.LENGTH_SHORT).show() }
        hideBtn.isEnabled = false
        rowBtns.addView(hideBtn, lp())
        rowBtns.addView(chip("تراجع") { if (!p.undo()) android.widget.Toast.makeText(this, "مفيش حاجة تتراجع عنها.", android.widget.Toast.LENGTH_SHORT).show() }, lp())
        panel.addView(rowBtns)
        val tray = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        fun refreshTray() {
            tray.removeAllViews(); val hs = p.hiddenControls()
            if (hs.isEmpty()) { tray.visibility = View.GONE; return }
            tray.visibility = View.VISIBLE
            tray.addView(TextView(this).apply { text = "مخفي: "; setTextColor(Color.WHITE); textSize = 13f })
            for ((id, lab) in hs) tray.addView(chip("$lab +") { p.restoreControl(id) }, LinearLayout.LayoutParams(-2, (40 * d).toInt()).also { it.marginEnd = (6 * d).toInt() })
        }
        panel.addView(tray, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = (6 * d).toInt() })
        refreshTray()
        p.onSelInfo = { sc, op, ch ->
            sizeBar.isEnabled = sc > 0f; opBar.isEnabled = sc > 0f; hideBtn.isEnabled = ch
            if (sc > 0f) { sizeBar.progress = ((sc - 0.5f) / 1.5f * 100f).toInt().coerceIn(0, 100); opBar.progress = ((op - 0.15f) / 0.85f * 100f).toInt().coerceIn(0, 100) }
        }
        p.onHiddenChanged = { refreshTray() }
        edit.setOnClickListener {
            if (!p.editMode) { p.editMode = true; p.alpha = 1f; panel.visibility = View.VISIBLE; edit.text = "خلّصت التعديل (بيتحفظ)"; edit.setBackgroundColor(0xFF2F9E6B.toInt()) }
            else { p.editMode = false; p.alpha = 1f; panel.visibility = View.GONE; edit.text = "عدّل الأزرار (اسحب وكبّر)"; edit.setBackgroundColor(0xFF3B82F6.toInt()) }
        }

        // ---- sliders for the numbers ----
        label("الشفافية والحجم")
        slider("شفافية الدراع كله", ((p.opacity - 0.25f) / 0.75f * 100f).toInt().coerceIn(0, 100), { (25 + it * 0.75).toInt().toString() + "%" }) { v -> p.opacity = 0.25f + v / 100f * 0.75f; p.alpha = 1f }
        slider("حجم كل الأزرار", 33, { (50 + it * 1.5).toInt().toString() + "%" }, { p.beginChange() }) { v -> p.setAllScale((0.5f + v / 100f * 1.5f).coerceIn(0.5f, 2.2f)) }

        label("الشكل")
        val ms = GamePadView.modes(sys)
        if (ms.size > 1) btn("التحكم: " + modeNames[p.currentMode]) { b ->
            val nx = ms[(ms.indexOf(p.currentMode) + 1) % ms.size]
            prefs.edit().putString("padmode_$sys", nx).apply(); p.setMode(nx); b.text = "التحكم: " + modeNames[nx]
        }
        btn("مكان الأزرار: " + (if (p.swapped) "الأسهم يمين" else "الأسهم شمال")) { b -> p.swapped = !p.swapped; b.text = "مكان الأزرار: " + (if (p.swapped) "الأسهم يمين" else "الأسهم شمال") }
        if (p.hasDiamond()) {
            val order = listOf("console", "ps", "nintendo", "xbox")
            val nm = mapOf("console" to "زي الجهاز الأصلي", "ps" to "رموز PlayStation", "nintendo" to "X Y A B", "xbox" to "Y X B A")
            btn("أسماء الأزرار: " + nm[p.labelStyle]) { b -> val nx = order[(order.indexOf(p.labelStyle) + 1) % order.size]; p.labelStyle = nx; b.text = "أسماء الأزرار: " + nm[nx] }
        }
        val skins = listOf("modern", "classic", "minimal")
        val sn = mapOf("modern" to "PS4", "classic" to "كلاسيك", "minimal" to "خفيف")
        btn("الشكل: " + sn[prefs.getString("padskin", "modern")]) { b -> val cur = skins.indexOf(prefs.getString("padskin", "modern")); val nx = skins[(cur + 1) % skins.size]; prefs.edit().putString("padskin", nx).apply(); p.invalidate(); b.text = "الشكل: " + sn[nx] }
        btn("رجّع أماكن الأزرار الأصلية") { _ -> android.app.AlertDialog.Builder(this).setMessage("ترجّع كل أزرار " + sys.uppercase() + " لمكانها الأصلي؟").setPositiveButton("أيوه") { _, _ -> p.resetLayout(); rebuild() }.setNegativeButton("لأ", null).show() }
        btn("خلصت") { _ -> finish() }
    }
}
