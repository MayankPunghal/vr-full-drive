package dev.jiodive.vr

import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Everything drawn on the virtual screen around the page: toolbar, settings and voice panels.
 * These are ordinary Android views inside the Presentation, so gaze clicks reach them exactly
 * like they reach the web page. No custom GL UI.
 */
class VrUi(private val a: MainActivity, private val prefs: Prefs, private val r: VrRenderer) {

    val root = FrameLayout(a).apply { setBackgroundColor(Color.BLACK) }
    val browserSlot = FrameLayout(a)
    private val toolbar = LinearLayout(a)
    private val settings = LinearLayout(a)
    private val voice = LinearLayout(a)
    private val fpsLabel = text("-- fps", 18f)
    private val hit = Rect()

    val controlsVisible get() = toolbar.visibility == View.VISIBLE
    val panelOpen get() = settings.visibility == View.VISIBLE || voice.visibility == View.VISIBLE

    fun setFps(fps: Int) {
        val t = "$fps fps"
        if (fpsLabel.text != t) {
            fpsLabel.text = t
            fpsLabel.setTextColor(if (fps >= 85) Color.rgb(120, 230, 140) else Color.rgb(255, 170, 60))
        }
    }

    fun showControls() { toolbar.visibility = View.VISIBLE }
    fun hideControls() { toolbar.visibility = View.INVISIBLE }

    fun isOverControls(x: Float, y: Float): Boolean =
        listOf(toolbar, settings, voice).any { v ->
            v.visibility == View.VISIBLE && v.getHitRect(hit).let { hit.contains(x.toInt(), y.toInt()) }
        }

    // ------------------------------------------------------------ toolbar

    private fun buildToolbar() {
        toolbar.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.argb(225, 16, 16, 20))
            setPadding(8, 6, 8, 6)
        }
        val items = listOf<Pair<String, () -> Unit>>(
            "◀" to { a.back() },
            "▶" to { a.forward() },
            "⌂" to { a.home() },
            "⟳" to { a.reload() },
            "▲" to { a.swipe(up = false) },
            "▼" to { a.swipe(up = true) },
            "⏯" to { a.mediaPlayPause() },
            "−10" to { a.mediaSeek(-10) },
            "+10" to { a.mediaSeek(10) },
            "🔉" to { a.volume(false) },
            "🔊" to { a.volume(true) },
            "⛶" to { a.toggleVideoFill() },
            "🎤" to { toggle(voice) },
            "Move" to { a.startDrag() },
            "⚙" to { toggle(settings) },
        )
        for ((label, action) in items) toolbar.addView(button(label, action), LinearLayout.LayoutParams(0, 84, if (label.length > 2) 1.6f else 1f).apply { setMargins(3, 0, 3, 0) })
        toolbar.addView(fpsLabel, LinearLayout.LayoutParams(110, WRAP_CONTENT))
        root.addView(toolbar, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
    }

    private fun toggle(panel: View) {
        val show = panel.visibility != View.VISIBLE
        settings.visibility = View.GONE
        voice.visibility = View.GONE
        if (show) panel.visibility = View.VISIBLE
        if (panel === voice && !show) stopListening()
    }

    // ------------------------------------------------------------ settings

    private fun buildSettings() {
        panel(settings)
        settings.addView(text("Screen", 26f))
        settings.addView(row(
            button("TV") { preset(1.8f, 2.5f, 0.15f) },
            button("Large screen") { preset(3.2f, 3.0f, 0.35f) },
            button("Theatre") { preset(7.0f, 5.0f, 0.5f) },
        ))
        settings.addView(stepper("Size", { prefs.width }, { prefs.width = it.coerceIn(0.8f, 12f); shape() }, 0.2f, "%.1f m"))
        settings.addView(stepper("Distance", { prefs.distance }, { prefs.distance = it.coerceIn(1f, 12f); shape() }, 0.25f, "%.2f m"))
        settings.addView(stepper("Curve", { prefs.curve * 100 }, { prefs.curve = (it / 100).coerceIn(0f, 1f); shape() }, 5f, "%.0f %%"))
        val dwellBtn = button("") { prefs.dwell = !prefs.dwell }
        fun dwellLabel() { dwellBtn.text = if (prefs.dwell) "Dwell click: ON" else "Dwell click: OFF" }
        dwellLabel()
        dwellBtn.setOnClickListener { prefs.dwell = !prefs.dwell; dwellLabel() }
        settings.addView(row(
            button("Recenter") { a.recenter() },
            dwellBtn,
            button("Desktop/mobile site") { a.toggleDesktop() },
            button("☆ Bookmark") { a.bookmarkCurrent() },
        ))
        settings.addView(text("Lens calibration (JioDive)", 26f))
        val lens = { a.applyLens() }
        settings.addView(row(
            stepper("Lens gap (IPD)", { prefs.ipd }, { prefs.ipd = it.coerceIn(50f, 80f); lens() }, 0.5f, "%.1f mm"),
            stepper("Screen-lens", { prefs.screenToLens }, { prefs.screenToLens = it.coerceIn(20f, 70f); lens() }, 0.5f, "%.1f mm"),
        ))
        settings.addView(row(
            stepper("Vertical", { prefs.trayToLens }, { prefs.trayToLens = it.coerceIn(10f, 60f); lens() }, 0.5f, "%.1f mm"),
            stepper("Field of view", { prefs.fov }, { prefs.fov = it.coerceIn(30f, 70f); lens() }, 1f, "%.0f°"),
        ))
        settings.addView(row(
            stepper("Distortion k1", { prefs.k1 }, { prefs.k1 = it.coerceIn(-1f, 2f); lens() }, 0.02f, "%.2f"),
            stepper("Distortion k2", { prefs.k2 }, { prefs.k2 = it.coerceIn(-1f, 2f); lens() }, 0.02f, "%.2f"),
        ))
        settings.addView(row(
            button("DRM test page") { a.go(MainActivity.DIAG); toggle(settings) },
            button("Close") { toggle(settings) },
        ))
        root.addView(settings, FrameLayout.LayoutParams(1300, WRAP_CONTENT, Gravity.CENTER).apply { bottomMargin = 60 })
    }

    private fun preset(w: Float, d: Float, c: Float) {
        prefs.width = w; prefs.distance = d; prefs.curve = c
        shape()
        // Refresh stepper labels.
        root.removeView(settings); settings.removeAllViews(); buildSettings(); settings.visibility = View.VISIBLE
    }

    private fun shape() {
        r.screenWidth = prefs.width; r.distance = prefs.distance; r.curve = prefs.curve; r.meshDirty = true
    }

    // ------------------------------------------------------------ voice

    private var recognizer: SpeechRecognizer? = null
    private val heard = text("", 30f).apply { minHeight = 120; setTextColor(Color.WHITE) }
    private val status = text("", 20f)
    private val langBtn = button("") { }

    init {
        root.addView(browserSlot, MATCH_PARENT, MATCH_PARENT)
        buildToolbar()
        buildSettings()
        buildVoice()
    }

    private fun buildVoice() {
        panel(voice)
        langBtn.setOnClickListener {
            prefs.lang = if (prefs.lang == "en-IN") "hi-IN" else "en-IN"; langLabel(); listen()
        }
        langLabel()
        voice.addView(row(langBtn, status))
        voice.addView(heard)
        voice.addView(row(
            button("🎤 Listen / Retry") { listen() },
            button("Search / Go") { heard.text.toString().takeIf { it.isNotBlank() }?.let { a.go(it); toggle(voice) } },
            button("Type into page") { typeHeard() },
        ))
        voice.addView(row(
            button("⌫") { a.pageKey(KeyEvent.KEYCODE_DEL) },
            button("Enter ⏎") { a.pageKey(KeyEvent.KEYCODE_ENTER) },
            button("Close") { toggle(voice) },
        ))
        voice.addView(text("Never use voice for passwords. Log in in normal mode.", 16f))
        root.addView(voice, FrameLayout.LayoutParams(1200, WRAP_CONTENT, Gravity.CENTER).apply { bottomMargin = 60 })
    }

    private fun langLabel() { langBtn.text = if (prefs.lang == "en-IN") "Language: English (IN) → हिंदी" else "भाषा: हिंदी → English" }

    private fun typeHeard() {
        val t = heard.text.toString()
        if (t.isBlank()) return
        a.typeIntoPage(t) { res ->
            status.text = when (res) {
                "ok" -> "Typed."
                "password" -> "Refused: password field. Use normal mode."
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
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Didn't catch that. Retry."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission needed (grant it in normal mode)."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error. Retry."
                    else -> "Speech error $e. Retry."
                }
            }
            override fun onResults(b: Bundle) {
                b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { heard.text = it }
                status.text = "Check the text, then choose an action."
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

    private fun panel(p: LinearLayout) = p.apply {
        orientation = LinearLayout.VERTICAL
        setPadding(28, 20, 28, 20)
        background = GradientDrawable().apply { setColor(Color.argb(240, 22, 22, 28)); cornerRadius = 24f }
        visibility = View.GONE
    }

    private fun text(s: String, sp: Float) = TextView(a).apply {
        text = s; setTextColor(Color.rgb(200, 200, 210)); setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        gravity = Gravity.CENTER_VERTICAL; setPadding(8, 8, 8, 8)
    }

    private fun pill(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = 16f }

    private fun button(label: String, onClick: () -> Unit) = Button(a).apply {
        text = label; isAllCaps = false; setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        isSingleLine = true
        background = pill(Color.rgb(48, 48, 58)); setPadding(10, 0, 10, 0)
        minWidth = 0; minimumWidth = 0
        setOnClickListener { onClick() }
    }

    private fun row(vararg views: View) = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        for (v in views) addView(v, LinearLayout.LayoutParams(0, if (v is Button) 84 else WRAP_CONTENT, 1f).apply { setMargins(6, 6, 6, 6) })
    }

    /** "Label [−] value [+]" with big gaze targets. */
    private fun stepper(label: String, get: () -> Float, set: (Float) -> Unit, step: Float, fmt: String): View {
        val value = text(fmt.format(get()), 22f).apply { gravity = Gravity.CENTER; setTextColor(Color.WHITE) }
        fun change(d: Float) { set(get() + d); value.text = fmt.format(get()) }
        return LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(text(label, 20f), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.3f))
            addView(button("−") { change(-step) }, LinearLayout.LayoutParams(90, 84))
            addView(value, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(button("+") { change(step) }, LinearLayout.LayoutParams(90, 84))
        }
    }
}
