package dev.jiodive.vr

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Everything drawn on the virtual screen around the page: one small bar of large gaze targets and
 * two panels (settings, voice). Ordinary Android views inside the Presentation: the app injects
 * hover events at the gaze point, so whatever you look at lights up, and a press clicks it.
 * Nothing here scrolls: every panel fits the 1920x1080 screen.
 */
class VrUi(private val a: MainActivity, private val prefs: Prefs, private val r: VrRenderer) {

    val root = FrameLayout(a).apply { setBackgroundColor(Color.BLACK) }
    /**
     * Holds the page. The WebView keeps the phone's density (it was created in the Activity), which
     * on this small virtual screen gives pages only ~550 CSS px of width, so desktop sites get cut
     * off. The child is laid out k times larger and drawn scaled down by k, so pages see the
     * screen at the virtual display's density (1920 px wide = 1280 CSS px). Touch and hover
     * events are mapped through the scale by ViewGroup itself.
     */
    val browserSlot = object : FrameLayout(a) {
        private val k = a.resources.displayMetrics.density / (MainActivity.VD_DPI / 160f)
        override fun onMeasure(w: Int, h: Int) {
            setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
            val cw = (measuredWidth * k).toInt(); val ch = (measuredHeight * k).toInt()
            for (i in 0 until childCount) getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY))
        }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            for (i in 0 until childCount) getChildAt(i).apply {
                layout(0, 0, measuredWidth, measuredHeight)
                pivotX = 0f; pivotY = 0f; scaleX = 1 / k; scaleY = 1 / k
            }
        }
    }
    private val bar = LinearLayout(a)
    private val browseSet = LinearLayout(a)
    private val watchSet = LinearLayout(a)
    private val hint = label("", 26f).apply { gravity = Gravity.CENTER; setTextColor(Color.WHITE) }
    private val settings = LinearLayout(a)
    private val lens = LinearLayout(a)
    private val voice = LinearLayout(a)
    private val fpsLabel = label("", 24f)
    private val hit = Rect()
    private var watching = false

    val controlsVisible get() = bar.visibility == View.VISIBLE
    val panelOpen get() = listOf(settings, lens, voice).any { it.visibility == View.VISIBLE }


    fun setFps(fps: Int) {
        val t = "$fps fps"
        if (fpsLabel.text != t) {
            fpsLabel.text = t
            fpsLabel.setTextColor(if (fps >= 85) Color.rgb(120, 230, 140) else Color.rgb(255, 170, 60))
        }
    }

    /** A standing instruction above the bar (empty clears it). */
    fun say(text: String) { hint.text = text }

    fun showControls() { bar.visibility = View.VISIBLE }
    fun hideControls() { bar.visibility = View.INVISIBLE; hint.text = "" }

    /** Watching full screen: media buttons, page fills the whole screen. Browsing: page buttons. */
    fun setWatching(on: Boolean) {
        if (on == watching) return
        watching = on
        browseSet.visibility = if (on) View.GONE else View.VISIBLE
        watchSet.visibility = if (on) View.VISIBLE else View.GONE
        (browserSlot.layoutParams as FrameLayout.LayoutParams).bottomMargin = if (on) 0 else BAR_SPACE
        browserSlot.requestLayout()
    }

    fun isOverControls(x: Float, y: Float): Boolean =
        listOf(bar, settings, lens, voice).any { v ->
            v.visibility == View.VISIBLE && v.getHitRect(hit).let { hit.contains(x.toInt(), y.toInt()) }
        }

    fun closePanels() {
        settings.visibility = View.GONE; lens.visibility = View.GONE
        if (voice.visibility == View.VISIBLE) { voice.visibility = View.GONE; stopListening() }
    }

    /**
     * Voice panel. intoPage: a text box on the page has focus, so what you say is typed into it.
     * Otherwise what you say becomes a web search or address. notice: show a message, do not listen.
     */
    fun openVoice(intoPage: Boolean, notice: String? = null) {
        closePanels()
        this.intoPage = intoPage
        deleteBtn.visibility = if (intoPage) View.VISIBLE else View.GONE
        actionBtn.text = if (intoPage) "Enter" else "Search"
        heard.text = ""
        voice.visibility = View.VISIBLE
        if (notice != null) status.text = notice else listen()
    }

    // ------------------------------------------------------------ bar

    private fun buildBar() {
        bar.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        fun set(s: LinearLayout, vararg items: Triple<Int, String, () -> Unit>) = s.apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(14, 14, 14, 14)
            background = GradientDrawable().apply { setColor(Color.argb(235, 18, 18, 24)); cornerRadius = 90f }
            for ((icon, name, action) in items) addView(iconButton(icon, name, action), LinearLayout.LayoutParams(BTN, BTN).apply { setMargins(10, 0, 10, 0) })
        }
        set(browseSet,
            Triple(R.drawable.ic_back, "Back") { a.back() },
            Triple(R.drawable.ic_home, "Home") { closePanels(); a.home() },
            Triple(R.drawable.ic_scroll, "Scroll: grab the page and move your head") { closePanels(); a.armScroll() },
            Triple(R.drawable.ic_fullscreen, "Fill screen with the video") { a.toggleVideoFill() },
            Triple(R.drawable.ic_mic, "Voice") { if (voice.visibility == View.VISIBLE) closePanels() else a.focusKind { openVoice(intoPage = it == "text") } },
            Triple(R.drawable.ic_settings, "Settings") { val show = settings.visibility != View.VISIBLE; closePanels(); if (show) settings.visibility = View.VISIBLE },
        )
        set(watchSet,
            Triple(R.drawable.ic_fullscreen_exit, "Exit full screen") { a.leaveFull() },
            Triple(R.drawable.ic_rewind, "Back 10 s") { a.mediaSeek(-10) },
            Triple(R.drawable.ic_play_pause, "Play / pause") { a.mediaPlayPause() },
            Triple(R.drawable.ic_ffwd, "Forward 10 s") { a.mediaSeek(10) },
            Triple(R.drawable.ic_vol_down, "Quieter") { a.volume(false) },
            Triple(R.drawable.ic_vol_up, "Louder") { a.volume(true) },
        ).visibility = View.GONE
        bar.addView(hint, LinearLayout.LayoutParams(WRAP_CONTENT, 52))
        bar.addView(browseSet, WRAP_CONTENT, WRAP_CONTENT)
        bar.addView(watchSet, WRAP_CONTENT, WRAP_CONTENT)
        root.addView(bar, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = 18 })
    }

    // ------------------------------------------------------------ settings

    private fun buildSettings() {
        panel(settings)
        settings.addView(LinearLayout(a).apply {
            addView(label("Settings", 34f).apply { setTextColor(Color.WHITE) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(fpsLabel)
        })
        settings.addView(label("Screen", 24f))
        val presets = listOf(
            button("TV") { preset(1.8f, 2.5f, 0.15f) },
            button("Large") { preset(3.2f, 3.0f, 0.35f) },
            button("Theatre") { preset(7.0f, 5.0f, 0.5f) },
        )
        settings.addView(row(*presets.toTypedArray()))
        settings.addView(row(
            stepper("Size", { prefs.width }, { prefs.width = it.coerceIn(0.8f, 12f); shape() }, 0.2f, "%.1f m"),
            stepper("Distance", { prefs.distance }, { prefs.distance = it.coerceIn(1f, 12f); shape() }, 0.25f, "%.1f m"),
            stepper("Curve", { prefs.curve * 100 }, { prefs.curve = (it / 100).coerceIn(0f, 1f); shape() }, 10f, "%.0f %%"),
        ))
        val dwell = button("") { }
        fun dwellText() { dwell.text = if (prefs.dwell) "Look to click: on" else "Look to click: off" }
        dwellText()
        dwell.setOnClickListener { prefs.dwell = !prefs.dwell; dwellText() }
        settings.addView(row(
            dwell,
            button("Desktop / mobile site") { a.toggleDesktop() },
            button("Bookmark page") { a.bookmarkCurrent(); closePanels() },
            button("Lens setup") { settings.visibility = View.GONE; lens.visibility = View.VISIBLE },
        ))
        settings.addView(label("Hold the headset button for 3 seconds to bring the screen in front of you.", 22f))
        root.addView(settings, FrameLayout.LayoutParams(1480, WRAP_CONTENT, Gravity.CENTER).apply { bottomMargin = BAR_SPACE / 2 })
    }

    private fun buildLens() {
        panel(lens)
        lens.addView(label("Lens setup (JioDive)", 34f).apply { setTextColor(Color.WHITE) })
        val apply = { a.applyLens() }
        lens.addView(row(
            stepper("Lens gap", { prefs.ipd }, { prefs.ipd = it.coerceIn(50f, 80f); apply() }, 0.5f, "%.1f mm"),
            stepper("Screen to lens", { prefs.screenToLens }, { prefs.screenToLens = it.coerceIn(20f, 70f); apply() }, 0.5f, "%.1f mm"),
        ))
        lens.addView(row(
            stepper("Vertical", { prefs.trayToLens }, { prefs.trayToLens = it.coerceIn(10f, 60f); apply() }, 0.5f, "%.1f mm"),
            stepper("Field of view", { prefs.fov }, { prefs.fov = it.coerceIn(30f, 70f); apply() }, 1f, "%.0f°"),
        ))
        lens.addView(row(
            stepper("Distortion k1", { prefs.k1 }, { prefs.k1 = it.coerceIn(-1f, 2f); apply() }, 0.02f, "%.2f"),
            stepper("Distortion k2", { prefs.k2 }, { prefs.k2 = it.coerceIn(-1f, 2f); apply() }, 0.02f, "%.2f"),
        ))
        lens.addView(row(button("Done") { lens.visibility = View.GONE; settings.visibility = View.VISIBLE }))
        root.addView(lens, FrameLayout.LayoutParams(1480, WRAP_CONTENT, Gravity.CENTER).apply { bottomMargin = BAR_SPACE / 2 })
    }

    private fun preset(w: Float, d: Float, c: Float) {
        prefs.width = w; prefs.distance = d; prefs.curve = c
        shape()
        steppers.forEach { it() }
    }

    private fun shape() {
        r.screenWidth = prefs.width; r.distance = prefs.distance; r.curve = prefs.curve; r.meshDirty = true
    }

    // ------------------------------------------------------------ voice

    private var recognizer: SpeechRecognizer? = null
    private val heard = label("", 34f).apply { minHeight = 130; setTextColor(Color.WHITE) }
    private val status = label("", 24f)
    private val langBtn = button("") { }
    private var intoPage = false
    private val deleteBtn = button("Delete") { a.pageKey(KeyEvent.KEYCODE_DEL) }
    private val actionBtn = button("") {
        if (intoPage) a.pageKey(KeyEvent.KEYCODE_ENTER)
        else heard.text.toString().takeIf { it.isNotBlank() }?.let { a.go(it); closePanels() }
    }

    private fun buildVoice() {
        panel(voice)
        langBtn.setOnClickListener {
            prefs.lang = if (prefs.lang == "en-IN") "hi-IN" else "en-IN"; langLabel(); listen()
        }
        langLabel()
        voice.addView(LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(status, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(langBtn, LinearLayout.LayoutParams(360, ROW_H))
        })
        voice.addView(heard)
        voice.addView(row(button("Listen again") { listen() }, deleteBtn, actionBtn))
        voice.addView(label("Never say passwords. Log in on the phone screen, outside VR.", 20f))
        // At the bottom, so the search box and results at the top of the page stay in view.
        root.addView(voice, FrameLayout.LayoutParams(1300, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = BAR_SPACE + 8 })
    }

    private fun langLabel() { langBtn.text = if (prefs.lang == "en-IN") "English → हिंदी" else "हिंदी → English" }

    private fun typeHeard() {
        val t = heard.text.toString()
        if (t.isBlank()) return
        a.typeIntoPage(t) { res ->
            status.text = when (res) {
                "ok" -> "Typed into the box. Enter to submit, or Listen again."
                "password" -> "Refused: password field. Use the phone screen."
                "nofocus", "nofield" -> "Click a text box on the page first."
                else -> "Could not type here."
            }
        }
    }

    private fun listen() {
        if (!a.voiceAvailable()) { status.text = "Speech recognition not available on this phone."; return }
        stopListening()
        val sr = SpeechRecognizer.createSpeechRecognizer(a).also { recognizer = it }
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { status.text = "Listening…"; heard.text = "" }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { status.text = "Processing…" }
            override fun onError(e: Int) {
                status.text = when (e) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Didn't catch that."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission needed (allow it outside VR)."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error."
                    else -> "Speech error $e."
                }
            }
            override fun onResults(b: Bundle) {
                b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { heard.text = it }
                if (intoPage) typeHeard() else status.text = "Press Search, or Listen again."
            }
            override fun onPartialResults(b: Bundle) {
                b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { heard.text = it }
            }
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        sr.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.lang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        })
    }

    private fun stopListening() { recognizer?.destroy(); recognizer = null }

    // ------------------------------------------------------------ view helpers

    /** Dark shape that turns accent blue while you look at it (hover comes from the gaze). */
    private fun gazeBg(radius: Float, oval: Boolean = false): Drawable {
        fun shape(c: Int) = GradientDrawable().apply {
            setColor(c)
            if (oval) shape = GradientDrawable.OVAL else cornerRadius = radius
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_hovered), shape(ACCENT))
            addState(intArrayOf(), shape(Color.rgb(42, 42, 52)))
        }
    }

    private fun iconButton(icon: Int, name: String, onClick: () -> Unit) = ImageView(a).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(Color.WHITE)
        setPadding(36, 36, 36, 36)
        background = gazeBg(0f, oval = true)
        contentDescription = name
        isClickable = true
        setOnClickListener { onClick() }
        setOnHoverListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER -> hint.text = name
                MotionEvent.ACTION_HOVER_EXIT -> if (hint.text == name) hint.text = ""
            }
            false
        }
    }

    private fun panel(p: LinearLayout) = p.apply {
        orientation = LinearLayout.VERTICAL
        setPadding(40, 28, 40, 32)
        background = GradientDrawable().apply { setColor(Color.rgb(20, 20, 26)); cornerRadius = 36f }
        visibility = View.GONE
        isClickable = true // a press on the panel background must not fall through to the page
    }

    private fun label(s: String, sp: Float) = TextView(a).apply {
        text = s; setTextColor(Color.rgb(170, 170, 184)); setTextSize(TypedValue.COMPLEX_UNIT_PX, sp)
        gravity = Gravity.CENTER_VERTICAL; setPadding(8, 10, 8, 10)
    }

    private fun button(text: String, onClick: () -> Unit) = TextView(a).apply {
        this.text = text; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_PX, 30f)
        gravity = Gravity.CENTER; isSingleLine = true
        background = gazeBg(24f)
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun row(vararg views: View) = LinearLayout(a).apply {
        gravity = Gravity.CENTER_VERTICAL
        for (v in views) addView(v, LinearLayout.LayoutParams(0, ROW_H, 1f).apply { setMargins(8, 8, 8, 8) })
    }

    private val steppers = mutableListOf<() -> Unit>()

    /** "Label  [−] value [+]" with large gaze targets. */
    private fun stepper(name: String, get: () -> Float, set: (Float) -> Unit, step: Float, fmt: String): View {
        val value = label("", 30f).apply { gravity = Gravity.CENTER; setTextColor(Color.WHITE) }
        val refresh = { value.text = fmt.format(get()) }
        refresh(); steppers += refresh
        fun change(d: Float) { set(get() + d); refresh() }
        return LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label(name, 24f), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.2f))
            addView(button("−") { change(-step) }, LinearLayout.LayoutParams(ROW_H, ROW_H))
            addView(value, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(button("+") { change(step) }, LinearLayout.LayoutParams(ROW_H, ROW_H))
        }
    }

    // Last in the class: building the views uses the properties declared above.
    init {
        root.addView(browserSlot, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { bottomMargin = BAR_SPACE })
        buildBar()
        buildSettings()
        buildLens()
        buildVoice()
    }

    companion object {
        const val BTN = 128
        const val ROW_H = 96
        /** Screen pixels kept free under the page for the bar while browsing. */
        const val BAR_SPACE = 216
        val ACCENT = Color.rgb(10, 143, 207)
    }
}
