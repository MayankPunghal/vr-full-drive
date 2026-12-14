package dev.jiodive.vr

import android.Manifest
import android.annotation.SuppressLint
import android.app.Presentation
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.PopupMenu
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
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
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
    private var cast: CastServer? = null
    private var defaultUa = ""
    private var desktopUa = ""
    private var defaultUaMeta: UserAgentMetadata? = null

    // VR mode state.
    private var vr: VrSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        prefs = Prefs(this)
        assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
        web = createWebView()
        browserFrame = FrameLayout(this).apply { addView(web, MATCH_PARENT, MATCH_PARENT) }
        buildNormalUi()
        setContentView(normalRoot)
        go(intent?.dataString ?: HOME)
        CrashLog.takePending(this)?.let { CrashLog.show(this, "JioDive VR stopped last time", it) }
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
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) defaultUaMeta = WebSettingsCompat.getUserAgentMetadata(settings)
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

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) { videoFill = false; if (url != LAPTOP) stopCast() }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                // Only real pages: a blocked intent:// or app link must not show in the address bar.
                if (url.startsWith("http")) pageUrl = if (url.startsWith(ASSET_ORIGIN)) "" else url
                if (!address.hasFocus()) showAddress(false)
                updateNav()
            }

            override fun onPageFinished(view: WebView, url: String) {
                when (url) {
                    HOME -> view.evaluateJavascript("renderBookmarks(${prefs.bookmarksJson()});renderVideos(${prefs.videosJson()});setVr(${vr != null})", null)
                    DIAG -> view.evaluateJavascript("setNative(${Diagnostics.nativeInfo(this@MainActivity)})", null)
                    LAPTOP -> startCast()
                }
            }
        }

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) {
                this@MainActivity.progress.progress = p
                this@MainActivity.progress.visibility = if (p in 1..99) View.VISIBLE else View.INVISIBLE
            }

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
        val desktop = url.host?.let { prefs.isDesktop(it) } == true
        val want = if (desktop) desktopUa else defaultUa
        if (web.settings.userAgentString == want) return false
        web.settings.userAgentString = want
        // Keep the client hints (Sec-CH-UA-*) consistent with the user agent, as Chrome does for
        // "Desktop site". A Linux UA with "Android, mobile" hints looks like two devices to a site
        // and can end the login session.
        defaultUaMeta?.let { m ->
            WebSettingsCompat.setUserAgentMetadata(web.settings,
                if (desktop) UserAgentMetadata.Builder(m).setPlatform("Linux").setPlatformVersion("").setModel("").setMobile(false).build() else m)
        }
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
            "laptop" -> web.loadUrl(LAPTOP)
            "voice" -> vr?.ui?.openVoice(intoPage = false)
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

    private lateinit var progress: ProgressBar
    private lateinit var backBtn: View
    private lateinit var fwdBtn: View
    private var pageUrl = ""   // last real page (http/https); "" on our own pages

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun pill(color: Int, radiusDp: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radiusDp).toFloat() }

    /** Phone layout: address on top, navigation and Enter VR at the bottom where the thumb is. */
    private fun buildNormalUi() {
        address = EditText(this).apply {
            hint = "Search or type a web address"
            setTextColor(Color.WHITE); setHintTextColor(C_MUTED); textSize = 15f
            background = pill(C_FIELD, 22); setPadding(dp(18), 0, dp(18), 0)
            setSingleLine(); setSelectAllOnFocus(true)
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_URI
            setOnFocusChangeListener { _, focused -> showAddress(focused) }
            setOnEditorActionListener { v, _, _ -> go(text.toString()); v.clearFocus(); hideIme(); true }
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; visibility = View.INVISIBLE
            progressTintList = ColorStateList.valueOf(C_ACCENT)
            progressBackgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), 0)
            addView(address, MATCH_PARENT, dp(44))
            addView(progress, LinearLayout.LayoutParams(MATCH_PARENT, dp(3)).apply { topMargin = dp(5) })
        }

        val ripple = TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }.resourceId
        fun icon(res: Int, desc: String, onClick: (View) -> Unit) = ImageButton(this).apply {
            setImageResource(res); contentDescription = desc; tooltipText = desc
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            setBackgroundResource(ripple)
            setOnClickListener(onClick)
        }
        backBtn = icon(R.drawable.ic_back, "Back") { if (web.canGoBack()) web.goBack() }
        fwdBtn = icon(R.drawable.ic_forward, "Forward") { if (web.canGoForward()) web.goForward() }
        val vrButton = TextView(this).apply {
            text = "Enter VR"; textSize = 15f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER; setPadding(dp(16), 0, dp(20), 0)
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_vr, 0, 0, 0)
            compoundDrawablePadding = dp(8); compoundDrawableTintList = ColorStateList.valueOf(Color.WHITE)
            background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), pill(C_ACCENT, 22), null)
            isClickable = true; isFocusable = true
            setOnClickListener { enterVr() }
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(6), dp(12), dp(6))
            val lp = { LinearLayout.LayoutParams(0, dp(48), 1f) }
            addView(backBtn, lp())
            addView(fwdBtn, lp())
            addView(icon(R.drawable.ic_home, "Home") { go(HOME) }, lp())
            addView(icon(R.drawable.ic_videos, "Phone videos") { pickVideo.launch(arrayOf("video/*")) }, lp())
            addView(icon(R.drawable.ic_more, "More") { showMenu(it) }, lp())
            addView(vrButton, LinearLayout.LayoutParams(WRAP_CONTENT, dp(44)).apply { marginStart = dp(6) })
        }
        normalSlot = FrameLayout(this).apply { addView(browserFrame, MATCH_PARENT, MATCH_PARENT) }
        normalRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(C_BAR)
            addView(top, MATCH_PARENT, WRAP_CONTENT)
            addView(normalSlot, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(View(context).apply { setBackgroundColor(C_LINE) }, MATCH_PARENT, 1)
            addView(bottom, MATCH_PARENT, WRAP_CONTENT)
        }
        updateNav()
    }

    /** Full address while editing; just the site name otherwise. */
    private fun showAddress(editing: Boolean) {
        val host = Uri.parse(pageUrl).host?.removePrefix("www.")
        address.setText(if (editing || host == null) pageUrl else host)
        if (editing) address.selectAll()
    }

    private fun updateNav() {
        backBtn.alpha = if (web.canGoBack()) 1f else 0.35f
        fwdBtn.alpha = if (web.canGoForward()) 1f else 0.35f
    }

    private fun showMenu(anchor: View) = PopupMenu(this, anchor).apply {
        val host = Uri.parse(pageUrl).host
        menu.add(0, 1, 0, "Reload")
        menu.add(0, 2, 0, "Bookmark this page").isEnabled = host != null
        menu.add(0, 3, 0, "Desktop site").apply { isCheckable = true; isChecked = host?.let(prefs::isDesktop) == true; isEnabled = host != null }
        menu.add(0, 4, 0, "Playback test page")
        setOnMenuItemClickListener {
            when (it.itemId) { 1 -> web.reload(); 2 -> bookmarkCurrent(); 3 -> toggleDesktop(); 4 -> web.loadUrl(DIAG) }
            true
        }
        show()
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
        var pressStart = 0L; var pressLong = false
        var hoverX = -1f; var hoverY = -1f
        var pageVideo = false; var lastVideoPoll = 0L
        // Scroll by grabbing: armed by the Scroll button, then a press grabs the page, the head drags it.
        var grabArmed = false; var grabbing = false; var grabDown = 0L
        var grabX0 = 0f; var grabY0 = 0f; var gazeX0 = 0f; var gazeY0 = 0f; var grabX = 0f; var grabY = 0f
        var dotYaw = 0f; var dotPitch = 0f; var dotStill = 0L; var pressRevealed = false

        fun onTexture(st: SurfaceTexture) {
            if (vr !== this) return
            try { startScreen(st) } catch (t: Throwable) { vrFailed(t) }
        }

        private fun startScreen(st: SurfaceTexture) {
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
        try { startVr() } catch (t: Throwable) { vrFailed(t) }
    }

    /** VR could not start: go back to the phone layout and show what failed instead of crashing. */
    private fun vrFailed(t: Throwable) {
        android.util.Log.e("JioDive", "VR failed", t)
        runCatching { exitVr() }.onFailure { setContentView(normalRoot) }
        CrashLog.show(this, "VR mode could not start", CrashLog.report(this, t, "VR start failed"))
    }

    private fun startVr() {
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
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        val b = exitButton
                        if (ev.x >= b.left && ev.x <= b.right && ev.y >= b.top && ev.y <= b.bottom) exitVr()
                        else {
                            s.pressStart = SystemClock.uptimeMillis(); s.pressLong = false
                            // A press while the gaze dot is hidden only brings the dot back; it does not click.
                            s.pressRevealed = !s.renderer.reticleVisible
                            s.renderer.reticleVisible = true
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        val held = SystemClock.uptimeMillis() - s.pressStart
                        if (s.pressStart != 0L && !s.pressLong && !s.pressRevealed && held < TAP_MS) onHeadsetTap()
                        s.pressStart = 0L
                    }
                    MotionEvent.ACTION_CANCEL -> s.pressStart = 0L
                }
                return true
            }
        }
        if (web.url == HOME) js("setVr(true)")
        container.addView(s.cardboard, MATCH_PARENT, MATCH_PARENT)
        container.addView(exitButton, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START))
        setContentView(container)
        s.cardboard.onResume()
        compassOn(true)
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
        compassOn(false)
        s.cardboard.onDestroy()
        browserFrame.scaleX = 1f; browserFrame.scaleY = 1f // VR draws it scaled down
        normalSlot.addView(browserFrame, MATCH_PARENT, MATCH_PARENT)
        setContentView(normalRoot)
        showAddress(false); updateNav()
        if (web.url == HOME) js("setVr(false)")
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
        val ui = s.ui ?: return
        if (!r.hitOk) return
        val x = r.hitU * VD_W; val y = r.hitV * VD_H
        // With a panel open, a press anywhere outside it closes the panel instead of clicking the page.
        if (s.grabbing) {
            inject(ui.root, MotionEvent.ACTION_UP, s.grabX, s.grabY, s.grabDown)
            s.grabbing = false; ui.say(""); return
        }
        if (ui.isOverControls(x, y)) { s.grabArmed = false; ui.say(""); click(x, y); return }
        if (ui.panelOpen) { ui.closePanels(); return }
        if (s.grabArmed) {
            s.grabArmed = false; s.grabbing = true; s.grabDown = SystemClock.uptimeMillis()
            s.grabX0 = x; s.grabY0 = y; s.gazeX0 = x; s.gazeY0 = y; s.grabX = x; s.grabY = y
            inject(ui.root, MotionEvent.ACTION_DOWN, x, y, s.grabDown)
            ui.say("Move your head to scroll. Press to let go.")
            return
        }
        click(x, y)
        // Pressed a text box on the page: there is no keyboard in VR, so open voice typing for it.
        web.postDelayed({
            focusKind { kind ->
                when (kind) {
                    "text" -> vr?.ui?.openVoice(intoPage = true)
                    "password" -> vr?.ui?.openVoice(intoPage = false, notice = "Password box: type passwords on the phone screen, outside VR.")
                }
            }
        }, 250)
    }

    /** What has focus on the page: "text" (a text box), "password", or "" (nothing typeable). */
    fun focusKind(done: (String) -> Unit) = web.evaluateJavascript(
                "(function(){var e=document.activeElement;if(!e)return '';" +
                    "if((e.type||'').toLowerCase()==='password')return 'password';" +
                    "return (e.isContentEditable||/^(INPUT|TEXTAREA)$/.test(e.tagName))&&!/^(button|submit|checkbox|radio|range|file|color)$/i.test(e.type||'')?'text':''})()"
    ) { done(it.trim('"')) }

    /** Scroll button: the next press on the page grabs it. */
    fun armScroll() { vr?.let { it.grabArmed = true; it.ui?.say("Look at what to scroll and press to grab it.") } }

    fun leaveFull() { if (videoFill) toggleVideoFill() else back() }

    fun click(x: Float, y: Float) {
        val root = vr?.ui?.root ?: return
        val down = SystemClock.uptimeMillis()
        inject(root, MotionEvent.ACTION_DOWN, x, y, down)
        root.postDelayed({ inject(root, MotionEvent.ACTION_UP, x, y, down) }, 60)
    }

    private fun inject(target: View, action: Int, x: Float, y: Float, downTime: Long) {
        val ev = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
        ev.source = InputDevice.SOURCE_TOUCHSCREEN
        target.dispatchTouchEvent(ev)
        ev.recycle()
    }

    /** Mouse hover at the gaze point: our buttons light up and pages get :hover, like a pointer. */
    private fun hover(target: View, action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val ev = MotionEvent.obtain(now, now, action, x, y, 0)
        ev.source = InputDevice.SOURCE_MOUSE
        target.dispatchGenericMotionEvent(ev)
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
            ui.setWatching(fullView)
            // A big video playing inside the page also hides the bar, like full screen does.
            if (now - s.lastVideoPoll > 1000) {
                s.lastVideoPoll = now
                // Also: a page that overflows by only a sliver (a strip under an app-like 100vh layout) is
                // locked, so looking at its bottom edge cannot scroll that strip into view.
                web.evaluateJavascript(
                    "(function(){var e=document.scrollingElement||document.documentElement,o=e.scrollHeight-innerHeight;" +
                        "if(o>0&&o<innerHeight*0.15&&!window.__jdLock){window.__jdLock=1;document.documentElement.style.setProperty('overflow','hidden','important');e.scrollTop=0}" +
                        "var v=$BIGGEST_VIDEO;if(!v||v.clientWidth<=innerWidth*0.6)return '';return v.paused?'paused':'playing'})()"
                ) { s.pageVideo = it == "\"playing\"" }
            }
            val overControls = r.hitOk && ui.isOverControls(x, y)
            if (!(fullView || s.pageVideo) || ui.panelOpen || r.lookingDown || overControls) s.lastControlsSeen = now
            if (now - s.lastControlsSeen > 1200) { if (ui.controlsVisible) ui.hideControls() }
            else if (!ui.controlsVisible) ui.showControls()

            // Gaze dot: while watching, it hides after the head has been still for 2 s, and comes back on a
            // real head move (more than 12 degrees, e.g. towards the bar or a corner) or a button press.
            val moved = kotlin.math.hypot(VrRenderer.wrap(r.gazeYaw - s.dotYaw), r.gazePitch - s.dotPitch)
            val watching = fullView || s.pageVideo
            val wake = !watching || ui.panelOpen || s.pressStart != 0L || s.grabbing ||
                (if (r.reticleVisible) moved > DOT_STILL_RAD else moved > DOT_WAKE_RAD)
            if (wake) { r.reticleVisible = true; s.dotYaw = r.gazeYaw; s.dotPitch = r.gazePitch; s.dotStill = now }
            else if (r.reticleVisible && now - s.dotStill > DOT_HIDE_MS) r.reticleVisible = false

            // Gaze hover lights up our buttons (and the tiles on our own Home). Web pages get no mouse:
            // a pointer that never rests keeps their video controls on screen and closes their hover
            // menus as you look across to them. They get taps only, like a touchscreen laptop.
            if (r.hitOk && (overControls || web.url == HOME)) {
                if (kotlin.math.abs(x - s.hoverX) + kotlin.math.abs(y - s.hoverY) > 3f) {
                    hover(ui.root, if (s.hoverX < 0) MotionEvent.ACTION_HOVER_ENTER else MotionEvent.ACTION_HOVER_MOVE, x, y)
                    s.hoverX = x; s.hoverY = y
                }
            } else if (s.hoverX >= 0) { hover(ui.root, MotionEvent.ACTION_HOVER_EXIT, s.hoverX, s.hoverY); s.hoverX = -1f; s.hoverY = -1f }

            // Grabbed: the touch point follows the gaze (amplified), so the page drags with the head.
            if (s.grabbing && r.hitOk) {
                val tx = s.grabX0 + (x - s.gazeX0) * DRAG_GAIN; val ty = s.grabY0 + (y - s.gazeY0) * DRAG_GAIN
                if (kotlin.math.abs(tx - s.grabX) + kotlin.math.abs(ty - s.grabY) > 1f) {
                    s.grabX = tx; s.grabY = ty
                    inject(ui.root, MotionEvent.ACTION_MOVE, tx, ty, s.grabDown)
                }
            }

            // Dwell-to-click, only on our own controls (never on the page or video).
            if (prefs.dwell && overControls && ui.controlsVisible) {
                if (s.dwellStart == 0L || kotlin.math.hypot(x - s.dwellX, y - s.dwellY) > 24f) {
                    s.dwellStart = now; s.dwellX = x; s.dwellY = y
                }
                val p = (now - s.dwellStart) / DWELL_MS.toFloat()
                if (p >= 1f) { click(x, y); s.dwellStart = now }
                r.dwellProgress = p.coerceIn(0f, 1f)
            } else { s.dwellStart = 0L; r.dwellProgress = 0f }

            // Hold the headset button: the reticle ring fills, and at 3 s the screen comes to where you look.
            if (s.pressStart != 0L && !s.pressLong) {
                val held = now - s.pressStart
                if (held >= RECENTER_MS) {
                    s.pressLong = true; r.dwellProgress = 0f
                    recenter()
                    window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                } else if (held > TAP_MS) r.dwellProgress = (held - TAP_MS).toFloat() / (RECENTER_MS - TAP_MS)
            }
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

    /** Feeds the renderer a heading that does not drift (the rotation vector uses the magnetometer). */
    private val compass = object : SensorEventListener {
        private val rm = FloatArray(9)
        override fun onSensorChanged(e: SensorEvent) {
            // A poorly calibrated or disturbed compass would move the screen: hold the last correction instead.
            if (e.accuracy < SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM) { vr?.renderer?.compassYaw = Float.NaN; return }
            SensorManager.getRotationMatrixFromVector(rm, e.values)
            // The head looks out of the back of the phone (-Z); its direction in East/North/Up:
            val east = -rm[2]; val north = -rm[5]
            // A compass heading turns clockwise; the renderer's yaw grows turning left.
            vr?.renderer?.compassYaw = -kotlin.math.atan2(east, north)
        }
        override fun onAccuracyChanged(s: Sensor, a: Int) {}
    }

    private fun compassOn(on: Boolean) {
        val sm = getSystemService(SensorManager::class.java)
        if (!on) { sm.unregisterListener(compass); return }
        sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let { sm.registerListener(compass, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    fun recenter() { vr?.renderer?.recenterRequested = true }
    fun applyLens() {
        Lens.save(this, prefs)
        vr?.cardboard?.loadDeviceParams()
    }

    fun voiceAvailable() = SpeechRecognizer.isRecognitionAvailable(this)

    fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    /** Laptop page open: start the LAN cast server and show its address and code on the page. */
    private fun startCast() {
        stopCast()
        // Android 17 blocks home-network traffic (connections just time out) until the user allows it.
        if (android.os.Build.VERSION.SDK_INT >= 37 && checkSelfPermission(LOCAL_NET) != PackageManager.PERMISSION_GRANTED) {
            if (vr == null) requestPermissions(arrayOf(LOCAL_NET), REQ_LOCAL_NET) // no system dialogs in the headset
            js("needPermission(${vr != null})")
            return
        }
        val page = assets.open("cast-sender.html").bufferedReader().use { it.readText() }
        val c = try { CastServer(page) { sdp -> runOnUiThread { onCastOffer(sdp) } } } catch (e: java.io.IOException) {
            js("say('Could not start: '+" + JSONObject.quote(e.message ?: "port busy") + ")"); return
        }
        if (c.host.isEmpty()) { c.close(); js("noNetwork()"); return } // mobile data only: a laptop cannot reach it
        cast = c
        wifiLock.acquire()
        js("setInfo(" + JSONObject.quote("http://${c.host}:${CastServer.PORT}") + ",'${c.code}')")
    }

    private fun stopCast() { cast?.close(); cast = null; if (wifiLock.isHeld) wifiLock.release() }

    // Phone Wi-Fi power saving delays packets by 100+ ms; this lock turns it off while the Laptop page is open.
    private val wifiLock by lazy {
        (applicationContext.getSystemService(WIFI_SERVICE) as android.net.wifi.WifiManager)
            .createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "jiodive:cast").apply { setReferenceCounted(false) }
    }

    // The page answers asynchronously; poll its window.__answer for up to 6 s.
    private fun onCastOffer(sdp: String) {
        val c = cast ?: return
        js("castOffer(" + JSONObject.quote(sdp) + ")")
        var tries = 0
        fun poll() {
            web.evaluateJavascript("window.__answer||''") { r ->
                val a = runCatching { org.json.JSONArray("[$r]").getString(0) }.getOrDefault("")
                if (cast !== c) return@evaluateJavascript
                if (a.isNotEmpty()) c.setAnswer(a) else if (++tries < 24) web.postDelayed({ poll() }, 250)
            }
        }
        poll()
    }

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

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (requestCode != REQ_LOCAL_NET || web.url != LAPTOP) return
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) startCast() else js("permissionDenied()")
    }

    override fun onResume() {
        super.onResume()
        vr?.cardboard?.onResume()
        if (vr != null) compassOn(true)
    }

    override fun onStop() {
        player?.pause() // screen off or app left: don't keep playing a movie unseen
        super.onStop()
    }

    override fun onPause() {
        vr?.cardboard?.onPause()
        compassOn(false)
        CookieManager.getInstance().flush()
        prefs.save()
        super.onPause()
    }

    override fun onDestroy() {
        stopCast()
        closeLocal()
        exitVr()
        web.destroy()
        super.onDestroy()
    }

    companion object {
        const val ASSET_ORIGIN = "https://appassets.androidplatform.net"
        const val HOME = "$ASSET_ORIGIN/assets/home.html"
        const val DIAG = "$ASSET_ORIGIN/assets/diag.html"
        const val LAPTOP = "$ASSET_ORIGIN/assets/laptop.html"
        const val LOCAL_NET = "android.permission.ACCESS_LOCAL_NETWORK"
        const val REQ_LOCAL_NET = 2

        // Virtual screen the browser renders into. 1920x1080 at 240 dpi = 1280x720 CSS pixels.
        const val VD_W = 1920
        const val VD_H = 1080
        const val VD_DPI = 240
        const val DWELL_MS = 1200L
        const val TAP_MS = 600L          // a press shorter than this is a click
        const val DOT_HIDE_MS = 2000L       // head still this long while watching: hide the gaze dot
        const val DOT_STILL_RAD = 0.035f    // ~2 degrees: smaller moves count as still
        const val DOT_WAKE_RAD = 0.21f      // ~12 degrees: a move this big brings the dot back
        const val RECENTER_MS = 3000L    // hold this long to recenter
        const val DRAG_GAIN = 2f         // page drag per unit of head movement while grabbed

        // Phone-mode colours.
        val C_BAR = Color.rgb(14, 14, 18)
        val C_FIELD = Color.rgb(32, 32, 40)
        val C_LINE = Color.rgb(38, 38, 46)
        val C_MUTED = Color.rgb(140, 140, 154)
        val C_ACCENT = Color.rgb(10, 143, 207)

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

    // Streaming sites refuse to play on their phone sites ("use the app"), so they start on the desktop site.
    private val defaultDesktop = setOf("www.netflix.com", "www.primevideo.com", "www.crunchyroll.com", "www.hotstar.com")
    // A listed host also covers its domain and subdomains (www.netflix.com covers netflix.com and
    // help.netflix.com), so the user agent does not flip in the middle of a login.
    fun isDesktop(host: String) = sp.getStringSet("desktop", defaultDesktop)!!.any { covers(it, host) }
    private fun covers(entry: String, host: String): Boolean {
        val d = entry.removePrefix("www.")
        return host == entry || host == d || host.endsWith(".$d")
    }
    fun setDesktop(host: String, on: Boolean) {
        val s = sp.getStringSet("desktop", defaultDesktop)!!.toMutableSet()
        if (on) s += host else s.removeAll { covers(it, host) }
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
