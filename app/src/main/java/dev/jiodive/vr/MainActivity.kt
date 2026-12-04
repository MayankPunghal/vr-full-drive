package dev.jiodive.vr

import android.Manifest
import android.annotation.SuppressLint
import android.app.Presentation
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.speech.SpeechRecognizer
import android.view.Choreographer
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import com.google.cardboard.sdk.CardboardView
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var web: WebView
    private lateinit var browserFrame: FrameLayout   // WebView + fullscreen-video layer; moves between modes
    private lateinit var normalRoot: LinearLayout
    private lateinit var normalSlot: FrameLayout
    private lateinit var address: EditText
    private lateinit var assetLoader: WebViewAssetLoader
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var defaultUa = ""
    private var desktopUa = ""

    // VR mode state.
    private var vr: VrSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
        web = createWebView()
        browserFrame = FrameLayout(this).apply { addView(web, MATCH_PARENT, MATCH_PARENT) }
        buildNormalUi()
        setContentView(normalRoot)
        go(intent?.dataString ?: HOME)
        // Ask for the mic here, in normal mode: a system dialog cannot be seen inside the headset.
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    player != null -> closeLocal()
                    customView != null -> web.webChromeClient?.onHideCustomView()
                    vr != null -> exitVr()
                    web.canGoBack() -> web.goBack()
                    else -> finish()
                }
            }
        })
    }

    // ---------------------------------------------------------------- browser

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(): WebView = WebView(this).apply {
        setBackgroundColor(Color.BLACK)
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(false)
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            saveFormData = false   // passwords/forms are left to Android Autofill, never stored by us
        }
        defaultUa = settings.userAgentString
        val chrome = Regex("Chrome/[\\d.]+").find(defaultUa)?.value ?: "Chrome/140.0.0.0"
        desktopUa = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
        val wv = this
        CookieManager.getInstance().apply { setAcceptCookie(true); setAcceptThirdPartyCookies(wv, true) }

        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                assetLoader.shouldInterceptRequest(request.url)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (url.scheme == "jiodive") { handleAppLink(url); return true }
                if (url.scheme != "http" && url.scheme != "https") return true // no intent:// or app jumps
                if (request.isForMainFrame && applyUa(url)) { view.loadUrl(url.toString()); return true }
                return false
            }

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) { videoFill = false }

            override fun onPageFinished(view: WebView, url: String) {
                if (vr == null) address.setText(if (url.startsWith(ASSET_ORIGIN)) "" else url)
                when (url) {
                    HOME -> view.evaluateJavascript("renderBookmarks(${prefs.bookmarksJson()});renderVideos(${prefs.videosJson()})", null)
                    DIAG -> view.evaluateJavascript("setNative(${Diagnostics.nativeInfo(this@MainActivity)})", null)
                }
            }
        }

        webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                // Protected media (DRM) only for the site the user opened at top level; nothing else.
                val top = Uri.parse(web.url ?: "").host
                val ok = request.resources.all { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID } &&
                    top != null && request.origin.host == top
                if (ok) request.grant(request.resources) else request.deny()
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                customView?.let { onHideCustomView() }
                customView = view; customViewCallback = callback
                browserFrame.addView(view, MATCH_PARENT, MATCH_PARENT)
                if (vr == null) immersive(true)
            }

            override fun onHideCustomView() {
                customView?.let { browserFrame.removeView(it) }
                customView = null
                customViewCallback?.onCustomViewHidden(); customViewCallback = null
                if (vr == null) immersive(false)
            }
        }
    }

    /** Sets the per-site user agent; returns true if it changed (caller must reload). */
    private fun applyUa(url: Uri): Boolean {
        val want = if (url.host?.let { prefs.isDesktop(it) } == true) desktopUa else defaultUa
        if (web.settings.userAgentString == want) return false
        web.settings.userAgentString = want
        return true
    }

    fun go(input: String) {
        val t = input.trim()
        val url = when {
            t.isEmpty() -> HOME
            t.startsWith("http://") || t.startsWith("https://") -> t
            ' ' !in t && '.' in t -> "https://$t"
            else -> "https://www.google.com/search?q=" + Uri.encode(t)
        }
        applyUa(Uri.parse(url))
        web.loadUrl(url)
    }

    private fun handleAppLink(url: Uri) {
        if (web.url != HOME) return // only the home page may use app links
        when (url.host) {
            "remove-bookmark" -> url.getQueryParameter("u")?.let { prefs.removeBookmark(it); web.reload() }
            "videos" -> if (vr == null) pickVideo.launch(arrayOf("video/*"))
            "play" -> url.getQueryParameter("u")?.let { playLocal(Uri.parse(it)) }
            "remove-video" -> url.getQueryParameter("u")?.let { prefs.removeVideo(it); web.reload() }
            "diag" -> web.loadUrl(DIAG)
        }
    }

    fun toggleDesktop() {
        val host = Uri.parse(web.url ?: return).host ?: return
        prefs.setDesktop(host, !prefs.isDesktop(host))
        applyUa(Uri.parse(web.url))
        web.reload()
        toast(if (prefs.isDesktop(host)) "Desktop site: $host" else "Mobile site: $host")
    }

    fun bookmarkCurrent() {
        val url = web.url ?: return
        if (url.startsWith(ASSET_ORIGIN)) return
        prefs.addBookmark(web.title ?: url, url)
        toast("Bookmarked")
    }

    // ---------------------------------------------------------------- normal mode UI

    private fun buildNormalUi() {
        address = EditText(this).apply {
            hint = "Search or address"
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = EditorInfo.TYPE_TEXT_VARIATION_URI
            setOnEditorActionListener { _, _, _ -> go(text.toString()); hideIme(); true }
        }
        fun btn(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label; isAllCaps = false; setOnClickListener { onClick() }
        }
        val vrButton = btn("ENTER VR") { enterVr() }.apply {
            setBackgroundColor(Color.rgb(0, 150, 200)); setTextColor(Color.WHITE); textSize = 18f
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val lp = { LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f) }
            addView(btn("⌂") { go(HOME) }, lp())
            addView(btn("◀") { if (web.canGoBack()) web.goBack() }, lp())
            addView(btn("☆") { bookmarkCurrent() }, lp())
            addView(btn("PC site") { toggleDesktop() }, lp())
            addView(btn("Videos") { pickVideo.launch(arrayOf("video/*")) }, lp())
            addView(vrButton, LinearLayout.LayoutParams(0, WRAP_CONTENT, 2f))
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(20, 20, 24))
            addView(address, MATCH_PARENT, WRAP_CONTENT)
            addView(buttons, MATCH_PARENT, WRAP_CONTENT)
        }
        normalSlot = FrameLayout(this).apply { addView(browserFrame, MATCH_PARENT, MATCH_PARENT) }
        normalRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(bar, MATCH_PARENT, WRAP_CONTENT)
            addView(normalSlot, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
    }

    private fun immersive(on: Boolean) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            c.hide(WindowInsetsCompat.Type.systemBars())
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else c.show(WindowInsetsCompat.Type.systemBars())
    }

    private fun hideIme() {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(window.decorView.windowToken, 0)
    }

    // ---------------------------------------------------------------- VR mode

    /** Everything that exists only while in VR. */
    private inner class VrSession {
        val renderer = VrRenderer(VD_W, VD_H) { st -> runOnUiThread { onTexture(st) } }
        val cardboard = CardboardView(this@MainActivity)
        var display: VirtualDisplay? = null
        var surface: Surface? = null
        var presentation: Presentation? = null
        var ui: VrUi? = null
        var ticking = true
        var dwellStart = 0L; var dwellX = 0f; var dwellY = 0f
        var lastControlsSeen = SystemClock.uptimeMillis()

        fun onTexture(st: SurfaceTexture) {
            if (vr !== this) return
            val s = Surface(st).also { surface = it }
            val dm = getSystemService(DisplayManager::class.java)
            val vd = dm.createVirtualDisplay(
                "jiodive-screen", VD_W, VD_H, VD_DPI, s,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
            )
            display = vd
            val ui = VrUi(this@MainActivity, prefs, renderer).also { this.ui = it }
            (browserFrame.parent as? ViewGroup)?.removeView(browserFrame)
            ui.browserSlot.addView(browserFrame, MATCH_PARENT, MATCH_PARENT)
            presentation = Presentation(this@MainActivity, vd.display).apply {
                // The soft keyboard cannot be seen in the headset: keep IME away from this window.
                window?.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
                setContentView(ui.root)
                setCancelable(false)
                show()
            }
        }
    }

    fun enterVr() {
        if (vr != null) return
        hideIme()
        val s = VrSession()
        vr = s
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            preferredDisplayModeId = HighRefresh.bestModeId(display)
        }
        immersive(true)

        s.renderer.screenWidth = prefs.width
        s.renderer.distance = prefs.distance
        s.renderer.curve = prefs.curve
        s.cardboard.setRenderer(s.renderer)
        s.cardboard.setStereoRenderMode(true)
        // Hide Cardboard's own overlay (close/gear/divider): the headset button must not hit it.
        if (s.cardboard.childCount > 1) s.cardboard.getChildAt(1).visibility = View.GONE

        // Mode toggle sits in a phone-screen corner outside the lens view, so it can only be pressed
        // with the phone out of the headset. Top-left: the JioDive button presses near the bottom right.
        val exitButton = android.widget.TextView(this).apply {
            text = "Exit VR"; setTextColor(Color.argb(200, 255, 255, 255)); textSize = 14f
            setPadding(36, 28, 36, 28); setBackgroundColor(Color.argb(150, 60, 60, 70))
        }
        val container = object : FrameLayout(this) {
            override fun onInterceptTouchEvent(ev: MotionEvent) = true
            @SuppressLint("ClickableViewAccessibility")
            override fun onTouchEvent(ev: MotionEvent): Boolean {
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                    val b = exitButton
                    if (ev.x >= b.left && ev.x <= b.right && ev.y >= b.top && ev.y <= b.bottom) exitVr() else onHeadsetTap()
                }
                return true
            }
        }
        container.addView(s.cardboard, MATCH_PARENT, MATCH_PARENT)
        container.addView(exitButton, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START))
        setContentView(container)
        s.cardboard.onResume()
        Choreographer.getInstance().postFrameCallback(tick)
    }

    fun exitVr() {
        val s = vr ?: return
        vr = null
        s.ticking = false
        customView?.let { web.webChromeClient?.onHideCustomView() }
        (browserFrame.parent as? ViewGroup)?.removeView(browserFrame)
        s.presentation?.dismiss()
        s.display?.release()
        s.surface?.release()
        s.cardboard.onPause()
        s.cardboard.onDestroy()
        normalSlot.addView(browserFrame, MATCH_PARENT, MATCH_PARENT)
        setContentView(normalRoot)
        address.setText(web.url?.takeUnless { it.startsWith(ASSET_ORIGIN) } ?: "")
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { preferredDisplayModeId = 0 }
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        immersive(false)
        prefs.save()
    }

    /** The headset's single button: a tap anywhere on the phone screen. */
    private fun onHeadsetTap() {
        val s = vr ?: return
        val r = s.renderer
        if (r.dragging) { r.dragging = false; return }
        if (s.ui == null) return
        android.util.Log.d("JioDive", "tap hitOk=${r.hitOk} u=${r.hitU} v=${r.hitV}")
        if (r.hitOk) click(r.hitU * VD_W, r.hitV * VD_H)
    }

    fun click(x: Float, y: Float) {
        val root = vr?.ui?.root ?: return
        val down = SystemClock.uptimeMillis()
        inject(root, MotionEvent.ACTION_DOWN, x, y, down)
        root.postDelayed({ inject(root, MotionEvent.ACTION_UP, x, y, down) }, 60)
    }

    /** Vertical swipe on the page centre; works on sites with inner scroll containers too. */
    fun swipe(up: Boolean) {
        val root = vr?.ui?.root ?: return
        val x = VD_W / 2f; val y0 = VD_H * 0.5f; val dy = (if (up) 1 else -1) * VD_H * 0.35f
        val down = SystemClock.uptimeMillis()
        inject(root, MotionEvent.ACTION_DOWN, x, y0, down)
        for (i in 1..8) root.postDelayed({ inject(root, MotionEvent.ACTION_MOVE, x, y0 + dy * i / 8, down) }, i * 16L)
        root.postDelayed({ inject(root, MotionEvent.ACTION_UP, x, y0 + dy, down) }, 9 * 16L)
    }

    private fun inject(target: View, action: Int, x: Float, y: Float, downTime: Long) {
        val ev = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
        ev.source = InputDevice.SOURCE_TOUCHSCREEN
        target.dispatchTouchEvent(ev)
        ev.recycle()
    }

    /** Per-frame UI-thread work while in VR: dwell clicks, auto-hide, FPS label. */
    private val tick = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val s = vr ?: return
            if (!s.ticking) return
            Choreographer.getInstance().postFrameCallback(this)
            val ui = s.ui ?: return
            val r = s.renderer
            val now = SystemClock.uptimeMillis()
            val x = r.hitU * VD_W; val y = r.hitV * VD_H
            ui.setFps(r.fps)

            // Full-screen viewing (site fullscreen or our video fill): controls show only while you look
            // down (bottom of the screen or below) or at the controls, and hide 1.2 s after you look away.
            val fullView = customView != null || videoFill || player != null
            if (!fullView || ui.panelOpen || r.lookingDown || (r.hitOk && ui.isOverControls(x, y))) s.lastControlsSeen = now
            if (now - s.lastControlsSeen > 1200) { if (ui.controlsVisible) ui.hideControls() }
            else if (!ui.controlsVisible) ui.showControls()

            // Dwell-to-click, only on our own controls (never on the page or video).
            if (prefs.dwell && r.hitOk && ui.controlsVisible && ui.isOverControls(x, y)) {
                if (s.dwellStart == 0L || kotlin.math.hypot(x - s.dwellX, y - s.dwellY) > 24f) {
                    s.dwellStart = now; s.dwellX = x; s.dwellY = y
                }
                val p = (now - s.dwellStart) / DWELL_MS.toFloat()
                if (p >= 1f) { click(x, y); s.dwellStart = now }
                r.dwellProgress = p.coerceIn(0f, 1f)
            } else { s.dwellStart = 0L; r.dwellProgress = 0f }
        }
    }

    // ---------------------------------------------------------------- media + page helpers (VR toolbar)

    fun js(code: String) = web.evaluateJavascript(code, null)

    fun mediaPlayPause() = player?.let { if (it.isPlaying) it.pause() else it.play() } ?: js("(function(){var v=$BIGGEST_VIDEO;if(v){v.paused?v.play():v.pause()}})()")
    fun mediaSeek(sec: Int) = player?.let { it.seekTo((it.currentPosition + sec * 1000L).coerceAtLeast(0)) } ?: js("(function(){var v=$BIGGEST_VIDEO;if(v){v.currentTime+=$sec}})()")
    fun volume(up: Boolean) = getSystemService(AudioManager::class.java)
        .adjustStreamVolume(AudioManager.STREAM_MUSIC, if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0)

    private var videoFill = false

    /** Fills the page with the main video via CSS (no user-gesture fullscreen API needed). */
    fun toggleVideoFill() = web.evaluateJavascript(
        "(function(){var id='jiodive-fill',s=document.getElementById(id);if(s){s.remove();return 'off'}" +
            "var v=$BIGGEST_VIDEO;if(!v)return 'off';v.setAttribute('data-jiodive','1');s=document.createElement('style');s.id=id;" +
            "s.textContent='video[data-jiodive]{position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;" +
            "z-index:2147483647!important;background:#000!important;object-fit:contain!important}';document.head.appendChild(s);return 'on'})()"
    ) { videoFill = it == "\"on\"" }

    fun back() { if (player != null) closeLocal() else if (customView != null) web.webChromeClient?.onHideCustomView() else if (web.canGoBack()) web.goBack() }
    fun forward() { if (web.canGoForward()) web.goForward() }
    fun reload() = web.reload()
    fun home() = go(HOME)
    fun webView() = web

    /** Types recognised speech into the focused field. Refuses password fields. */
    fun typeIntoPage(text: String, done: (String) -> Unit) {
        web.evaluateJavascript(
            "(function(t){var e=document.activeElement;if(!e)return 'nofocus';" +
                "if((e.type||'').toLowerCase()==='password')return 'password';" +
                "if(!(e.isContentEditable||/^(INPUT|TEXTAREA)$/.test(e.tagName)))return 'nofield';" +
                "document.execCommand('insertText',false,t);return 'ok'})(${JSONObject.quote(text)})"
        ) { done(it.trim('"')) }
    }

    fun pageKey(code: Int) {
        web.requestFocus()
        web.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        web.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    fun recenter() { vr?.renderer?.recenterRequested = true }
    fun startDrag() { vr?.renderer?.dragging = true }
    fun applyLens() {
        Lens.save(this, prefs)
        vr?.cardboard?.loadDeviceParams()
    }

    fun voiceAvailable() = SpeechRecognizer.isRecognitionAvailable(this)

    fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    // ---------------------------------------------------------------- videos from phone storage

    private var player: ExoPlayer? = null
    private var playerView: PlayerView? = null

    // System file picker: covers Downloads, gallery and any other storage, no storage permission needed.
    private val pickVideo = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching { contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val name = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "Video"
        prefs.addVideo(name, uri.toString())
        playLocal(uri)
    }

    /** Plays a local video over the page, inside browserFrame, so it moves into VR with it. */
    fun playLocal(uri: Uri) {
        closeLocal()
        val p = ExoPlayer.Builder(this).build()
        val v = layoutInflater.inflate(R.layout.local_player, browserFrame, false) as PlayerView
        v.player = p
        browserFrame.addView(v)
        player = p; playerView = v
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                toast("Can't play this video: ${error.errorCodeName}")
                closeLocal()
            }
        })
        p.setMediaItem(MediaItem.fromUri(uri))
        p.prepare()
        p.play()
    }

    fun closeLocal() {
        player?.release(); player = null
        playerView?.let { browserFrame.removeView(it) }; playerView = null
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        intent.dataString?.let { go(it) }
    }

    override fun onResume() {
        super.onResume()
        vr?.cardboard?.onResume()
    }

    override fun onStop() {
        player?.pause() // screen off or app left: don't keep playing a movie unseen
        super.onStop()
    }

    override fun onPause() {
        vr?.cardboard?.onPause()
        CookieManager.getInstance().flush()
        prefs.save()
        super.onPause()
    }

    override fun onDestroy() {
        closeLocal()
        exitVr()
        web.destroy()
        super.onDestroy()
    }

    companion object {
        const val ASSET_ORIGIN = "https://appassets.androidplatform.net"
        const val HOME = "$ASSET_ORIGIN/assets/home.html"
        const val DIAG = "$ASSET_ORIGIN/assets/diag.html"

        // Virtual screen the browser renders into. 1920x1080 at 240 dpi = 1280x720 CSS pixels.
        const val VD_W = 1920
        const val VD_H = 1080
        const val VD_DPI = 240
        const val DWELL_MS = 1200L

        const val BIGGEST_VIDEO =
            "[].slice.call(document.querySelectorAll('video')).sort(function(a,b){return b.clientWidth*b.clientHeight-a.clientWidth*a.clientHeight})[0]"
    }
}

/** Small settings store. Never holds credentials. */
class Prefs(c: Context) {
    private val sp = c.getSharedPreferences("jiodive", Context.MODE_PRIVATE)
    var width = sp.getFloat("width", 3.2f)
    var distance = sp.getFloat("distance", 3.0f)
    var curve = sp.getFloat("curve", 0.35f)
    var dwell = sp.getBoolean("dwell", false)
    var lang = sp.getString("lang", "en-IN")!!
    // Lens calibration (mm / coefficients / degrees). Defaults: Cardboard v2-like viewer.
    var ipd = sp.getFloat("ipd", 64f)
    var screenToLens = sp.getFloat("stl", 39f)
    var trayToLens = sp.getFloat("tray", 35f)
    var k1 = sp.getFloat("k1", 0.34f)
    var k2 = sp.getFloat("k2", 0.55f)
    var fov = sp.getFloat("fov", 50f)

    fun save() = sp.edit()
        .putFloat("width", width).putFloat("distance", distance).putFloat("curve", curve)
        .putBoolean("dwell", dwell).putString("lang", lang)
        .putFloat("ipd", ipd).putFloat("stl", screenToLens).putFloat("tray", trayToLens)
        .putFloat("k1", k1).putFloat("k2", k2).putFloat("fov", fov)
        .apply()

    fun isDesktop(host: String) = host in (sp.getStringSet("desktop", emptySet())!!)
    fun setDesktop(host: String, on: Boolean) {
        val s = sp.getStringSet("desktop", emptySet())!!.toMutableSet()
        if (on) s += host else s -= host
        sp.edit().putStringSet("desktop", s).apply()
    }

    fun videosJson(): String = sp.getString("videos", "[]")!!
    fun addVideo(name: String, uri: String) {
        val a = org.json.JSONArray(videosJson())
        val out = org.json.JSONArray().put(JSONObject().put("title", name).put("url", uri))
        for (i in 0 until a.length()) if (a.getJSONObject(i).getString("url") != uri && out.length() < 12) out.put(a.getJSONObject(i))
        sp.edit().putString("videos", out.toString()).apply()
    }
    fun removeVideo(uri: String) {
        val a = org.json.JSONArray(videosJson())
        val out = org.json.JSONArray()
        for (i in 0 until a.length()) if (a.getJSONObject(i).getString("url") != uri) out.put(a.getJSONObject(i))
        sp.edit().putString("videos", out.toString()).apply()
    }

    fun bookmarksJson(): String = sp.getString("bookmarks", "[]")!!
    fun addBookmark(title: String, url: String) {
        val a = org.json.JSONArray(bookmarksJson())
        for (i in 0 until a.length()) if (a.getJSONObject(i).getString("url") == url) return
        a.put(JSONObject().put("title", title).put("url", url))
        sp.edit().putString("bookmarks", a.toString()).apply()
    }
    fun removeBookmark(url: String) {
        val a = org.json.JSONArray(bookmarksJson())
        val out = org.json.JSONArray()
        for (i in 0 until a.length()) if (a.getJSONObject(i).getString("url") != url) out.put(a.getJSONObject(i))
        sp.edit().putString("bookmarks", out.toString()).apply()
    }
}
