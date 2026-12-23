package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Rational
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.example.databinding.ActivityMainBinding
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PrefsManager
    private lateinit var adBlocker: AdBlocker
    private val volumeBoostManager = VolumeBoostManager()
    private lateinit var downloadManager: VideoDownloadManager

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private var isWatchPage = false
    private var isVideoPlaying = false
    private var currentVideoId = ""
    private var currentVideoTitle = ""
    private var currentVideoChannel = ""
    private var currentWatchUrl = ""
    private var lastMiniPlayerUrl = ""
    private var lastMiniPlayerTitle = ""
    private var lastMiniPlayerChannel = ""

    private var currentZoomScale = 1.0f
    private var panX = 0f
    private var panY = 0f
    private var isPinching = false
    private var isVolumeSwiping = false
    private var volumeSwipeStartY = 0f
    private var volumeSwipeStartBoost = 100
    private var lastTouchX = 0f
    private var lastTouchY = 0f

    private var cachedThemeCss: String? = null
    private var cachedAdblockJs: String? = null
    private var cachedPlayerJs: String? = null
    private var cachedHideShortsJs: String? = null
    private var suppressBottomNavCallback = false
    private var searchSuggestJob: Job? = null

    companion object {
        const val EXTRA_LOAD_URL = "extra_load_url"
        private const val ACTION_PIP_CONTROL = "com.example.action.PIP_CONTROL"
        private const val EXTRA_CONTROL_TYPE = "extra_control_type"
        private const val CONTROL_REWIND = 1
        private const val CONTROL_PLAY_PAUSE = 2
        private const val CONTROL_FORWARD = 3

        private const val URL_HOME = "https://m.youtube.com/"
        private const val URL_SHORTS = "https://m.youtube.com/shorts"
        private const val URL_SUBSCRIPTIONS = "https://m.youtube.com/feed/subscriptions"
        private const val URL_YOU = "https://m.youtube.com/feed/library"
        private const val URL_HISTORY = "https://m.youtube.com/feed/history"
        private const val URL_PLAYLISTS = "https://m.youtube.com/feed/playlists"
        private const val URL_GOOGLE_LOGIN =
            "https://accounts.google.com/ServiceLogin?service=youtube&passive=true&continue=https://m.youtube.com/"
        private const val URL_GOOGLE_HISTORY = "https://myactivity.google.com/product/youtube/search"

        private const val CHROME_MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }

    private val settingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        prefs.applyThemeMode()
        applyUserPreferencesToUi()
        syncAllScriptsConfig()
        val urlToLoad = result.data?.getStringExtra(EXTRA_LOAD_URL)
        if (!urlToLoad.isNullOrBlank()) {
            binding.webView.loadUrl(urlToLoad)
        }
    }

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_PIP_CONTROL) return
            when (intent.getIntExtra(EXTRA_CONTROL_TYPE, -1)) {
                CONTROL_REWIND -> evalPlayerControl("seekBack10")
                CONTROL_PLAY_PAUSE -> {
                    evalPlayerControl("toggle")
                    isVideoPlaying = !isVideoPlaying
                    updatePipParamsIfSupported()
                }
                CONTROL_FORWARD -> evalPlayerControl("seekForward10")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = PrefsManager.getInstance(this)
        prefs.applyThemeMode()
        super.onCreate(savedInstanceState)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adBlocker = AdBlocker(prefs)
        downloadManager = VideoDownloadManager.getInstance(this)
        volumeBoostManager.initLoudnessEnhancer(0)

        setupEdgeToEdge()
        setupTopBarAndSearch()
        setupBottomNavigation()
        setupWatchOverlayControls()
        setupMiniPlayer()
        setupWebView()
        setupBackNavigation()
        registerPipReceiver()
        requestNotificationPermissionIfNeeded()

        applyUserPreferencesToUi()
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        val urlFromExtra = incoming?.getStringExtra(EXTRA_LOAD_URL)
        val dataUri = incoming?.data
        val targetUrl = when {
            !urlFromExtra.isNullOrBlank() -> urlFromExtra
            dataUri != null && dataUri.scheme == "streamplay" -> URL_HOME
            dataUri != null && (dataUri.scheme == "https" || dataUri.scheme == "http") ->
                rewriteShortsIfNeeded(dataUri.toString())
            else -> null
        }
        if (targetUrl != null) {
            binding.webView.loadUrl(targetUrl)
        } else if (binding.webView.url == null) {
            binding.webView.loadUrl(URL_HOME)
        }
    }

    private fun setupEdgeToEdge() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, binding.root).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            if (!isInPictureInPictureMode && customView == null) {
                binding.topBar.updatePadding(top = sysBars.top)
                binding.searchOverlay.updatePadding(top = sysBars.top + dpToPx(6))
                binding.bottomNav.updatePadding(bottom = sysBars.bottom)
            } else {
                binding.topBar.updatePadding(top = 0)
                binding.bottomNav.updatePadding(bottom = 0)
            }
            insets
        }
    }

    private fun setupTopBarAndSearch() {
        binding.btnSearch.setOnClickListener { openSearchOverlay() }
        binding.btnSearchClose.setOnClickListener { closeSearchOverlay() }
        binding.btnSearchSubmit.setOnClickListener { submitSearchQuery() }
        binding.btnSearchClear.setOnClickListener {
            binding.etSearchInput.setText("")
            binding.searchSuggestionsContainer.removeAllViews()
            binding.searchSuggestionsContainer.visibility = View.GONE
        }

        binding.etSearchInput.setOnEditorActionListener { _, actionId, event ->
            val isSearchAction = actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_NULL ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER)
            if (isSearchAction) {
                submitSearchQuery()
                true
            } else {
                false
            }
        }

        binding.etSearchInput.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_UP) {
                submitSearchQuery()
                true
            } else {
                false
            }
        }

        binding.etSearchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString().orEmpty()
                binding.btnSearchClear.isVisible = query.isNotEmpty()
                fetchSearchSuggestions(query)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        binding.btnEraseSearchHistory.setOnClickListener {
            confirmEraseSearchHistory()
        }

        binding.btnSettings.setOnClickListener {
            settingsLauncher.launch(Intent(this, SettingsActivity::class.java))
        }

        binding.chipAccountStatus.setOnClickListener {
            showAccountDialog()
        }

        binding.btnOpenCustomTabsAuth.setOnClickListener {
            binding.oauthFallbackBanner.visibility = View.GONE
            openGoogleSignInCustomTabs()
        }

        binding.chipYouDownloads.setOnClickListener {
            startActivity(Intent(this, DownloadsActivity::class.java))
        }
        binding.chipYouHistory.setOnClickListener {
            binding.webView.loadUrl(URL_HISTORY)
        }
        binding.chipYouPlaylists.setOnClickListener {
            binding.webView.loadUrl(URL_PLAYLISTS)
        }
        binding.chipYouSettings.setOnClickListener {
            settingsLauncher.launch(Intent(this, SettingsActivity::class.java))
        }
    }

    private fun setupBottomNavigation() {
        binding.bottomNav.setOnItemSelectedListener { item ->
            if (suppressBottomNavCallback) return@setOnItemSelectedListener true

            val targetUrl = when (item.itemId) {
                R.id.nav_home -> URL_HOME
                R.id.nav_shorts -> URL_SHORTS
                R.id.nav_subscriptions -> URL_SUBSCRIPTIONS
                R.id.nav_you -> URL_YOU
                else -> return@setOnItemSelectedListener false
            }

            val isYou = (item.itemId == R.id.nav_you)
            binding.youQuickStrip.isVisible = isYou
            binding.btnSettings.isVisible = isYou
            if (isWatchPage && currentVideoId.isNotBlank()) {
                lastMiniPlayerUrl = currentWatchUrl.ifBlank { "https://m.youtube.com/watch?v=$currentVideoId" }
                lastMiniPlayerTitle = currentVideoTitle.ifBlank { getString(R.string.app_name) }
                lastMiniPlayerChannel = currentVideoChannel
                showMiniPlayerIfAvailable()
            }
            binding.webView.loadUrl(targetUrl)
            true
        }
    }

    private fun setupWatchOverlayControls() {
        binding.btnZoomFit.setOnClickListener {
            applyZoomMode(PrefsManager.ZOOM_FIT)
        }
        binding.btnZoomFill.setOnClickListener {
            applyZoomMode(PrefsManager.ZOOM_FILL)
        }
        binding.btnZoomReset.setOnClickListener {
            applyZoomMode(PrefsManager.ZOOM_FIT)
        }
        binding.btnVolumeBoost.setOnClickListener {
            binding.volumeBoostPanel.isVisible = !binding.volumeBoostPanel.isVisible
        }
        binding.btnCloseBoostPanel.setOnClickListener {
            binding.volumeBoostPanel.visibility = View.GONE
        }
        binding.sliderVolumeBoost.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                val pct = value.toInt()
                updateVolumeBoost(pct, showPanel = true)
            }
        }
        binding.btnWatchDownload.setOnClickListener {
            handleWatchDownloadClick()
        }
        binding.btnEnterPip.setOnClickListener {
            enterPipModeNow()
        }
    }

    private fun setupMiniPlayer() {
        binding.miniPlayerContainer.setOnClickListener {
            if (lastMiniPlayerUrl.isNotBlank()) {
                binding.miniPlayerContainer.visibility = View.GONE
                binding.webView.loadUrl(lastMiniPlayerUrl)
            }
        }
        binding.btnMiniPlayPause.setOnClickListener {
            evalPlayerControl("toggle")
            isVideoPlaying = !isVideoPlaying
            updateMiniPlayerIcon()
        }
        binding.btnMiniClose.setOnClickListener {
            evalPlayerControl("pause")
            lastMiniPlayerUrl = ""
            binding.miniPlayerContainer.visibility = View.GONE
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun setupWebView() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(binding.webView, true)

        binding.webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            userAgentString = CHROME_MOBILE_UA
        }

        binding.webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        binding.webView.addJavascriptInterface(StreamPlayJsBridge(), "StreamPlayBridge")

        binding.swipeRefresh.setColorSchemeColors(ContextCompat.getColor(this, R.color.yt_red))
        binding.swipeRefresh.setOnChildScrollUpCallback { _, _ ->
            binding.webView.scrollY > 0 || isWatchPage
        }
        binding.swipeRefresh.setOnRefreshListener {
            binding.webView.reload()
        }

        val scaleDetector = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                    if (!isWatchPage && customView == null) return false
                    isPinching = true
                    binding.swipeRefresh.isEnabled = false
                    return true
                }

                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val maxScale = (prefs.maxZoomPercent / 100f).coerceIn(1.5f, 3.0f)
                    currentZoomScale = (currentZoomScale * detector.scaleFactor).coerceIn(1.0f, maxScale)
                    if (currentZoomScale <= 1.01f) {
                        panX = 0f
                        panY = 0f
                    }
                    applyCustomZoomToWebView()
                    return true
                }

                override fun onScaleEnd(detector: ScaleGestureDetector) {
                    isPinching = false
                    binding.swipeRefresh.isEnabled = !isWatchPage
                }
            }
        )

        binding.webView.setOnTouchListener { view, event ->
            if (!isWatchPage && customView == null) {
                return@setOnTouchListener false
            }

            scaleDetector.onTouchEvent(event)
            if (isPinching || event.pointerCount >= 2) {
                return@setOnTouchListener true
            }

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastTouchX = event.x
                    lastTouchY = event.y
                    volumeSwipeStartY = event.y
                    volumeSwipeStartBoost = volumeBoostManager.getCurrentBoostPercent()
                    isVolumeSwiping = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    lastTouchX = event.x
                    lastTouchY = event.y

                    // Right-side vertical swipe for 0%–200% Volume Boost
                    val isRightEdge = event.x > view.width * 0.74f
                    val totalDy = volumeSwipeStartY - event.y
                    if (!isVolumeSwiping && isRightEdge && abs(totalDy) > dpToPx(20) && currentZoomScale <= 1.05f) {
                        isVolumeSwiping = true
                        binding.swipeRefresh.isEnabled = false
                    }
                    if (isVolumeSwiping) {
                        val deltaPercent = ((totalDy / (view.height * 0.45f)) * 200f).toInt()
                        val targetBoost = (volumeSwipeStartBoost + deltaPercent).coerceIn(0, 200)
                        updateVolumeBoost(targetBoost, showPanel = true)
                        return@setOnTouchListener true
                    }

                    // Drag/pan when zoomed above 100%
                    if (currentZoomScale > 1.05f && (abs(dx) > 1f || abs(dy) > 1f)) {
                        val maxPan = (view.width * (currentZoomScale - 1f)) / 2f
                        panX = (panX + dx).coerceIn(-maxPan, maxPan)
                        panY = (panY + dy).coerceIn(-maxPan, maxPan)
                        applyCustomZoomToWebView()
                        return@setOnTouchListener true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isVolumeSwiping) {
                        isVolumeSwiping = false
                        binding.swipeRefresh.isEnabled = !isWatchPage
                        return@setOnTouchListener true
                    }
                }
            }
            false
        }

        binding.webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val url = request?.url?.toString() ?: return null
                if (adBlocker.shouldBlock(url)) {
                    return adBlocker.emptyResponse()
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false

                if (url.startsWith("intent://", ignoreCase = true) ||
                    url.startsWith("vnd.youtube:", ignoreCase = true)
                ) {
                    val resolved = resolveYouTubeAppIntentUrl(url)
                    if (resolved != null) {
                        view?.loadUrl(rewriteShortsIfNeeded(resolved))
                    }
                    return true
                }

                if (url.contains("disallowed_useragent", ignoreCase = true)) {
                    runOnUiThread {
                        binding.oauthFallbackBanner.visibility = View.VISIBLE
                    }
                    return false
                }

                val rewritten = rewriteShortsIfNeeded(url)
                if (rewritten != url) {
                    view?.loadUrl(rewritten)
                    return true
                }

                val host = Uri.parse(url).host?.lowercase() ?: ""
                val isInternalHost =
                    host.endsWith("youtube.com") ||
                        host == "youtu.be" ||
                        host == "accounts.google.com" ||
                        host == "myactivity.google.com" ||
                        host.endsWith(".google.com")

                if (isInternalHost) {
                    return false
                }

                openCustomTab(url)
                return true
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (url != null) {
                    updateUrlUiState(url)
                    syncAllScriptsConfig()
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (url != null) {
                    updateUrlUiState(url)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                binding.swipeRefresh.isRefreshing = false
                CookieManager.getInstance().flush()
                updateAccountStatusChip()

                if (url != null) {
                    updateUrlUiState(url)
                }
                injectAllAssets()
                syncAllScriptsConfig()
            }
        }

        binding.webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                binding.loadingProgress.isVisible = newProgress in 1..99
                binding.loadingProgress.setProgressCompat(newProgress, true)
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (customView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customView = view
                customViewCallback = callback
                binding.fullscreenVideoContainer.addView(
                    view,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                binding.fullscreenVideoContainer.visibility = View.VISIBLE
                binding.topBar.visibility = View.GONE
                binding.bottomNav.visibility = View.GONE
                binding.miniPlayerContainer.visibility = View.GONE
                setImmersiveSystemBars(true)
            }

            override fun onHideCustomView() {
                customView?.let { binding.fullscreenVideoContainer.removeView(it) }
                customView = null
                customViewCallback?.onCustomViewHidden()
                customViewCallback = null
                binding.fullscreenVideoContainer.visibility = View.GONE
                if (!isInPictureInPictureMode) {
                    binding.topBar.visibility = View.VISIBLE
                    binding.bottomNav.visibility = View.VISIBLE
                }
                setImmersiveSystemBars(false)
            }
        }
    }

    private fun updateUrlUiState(url: String) {
        val watch = url.contains("/watch")
        isWatchPage = watch
        binding.watchControlsBar.isVisible = watch && !isInPictureInPictureMode
        binding.swipeRefresh.isEnabled = !watch

        if (watch) {
            currentWatchUrl = url
            binding.miniPlayerContainer.visibility = View.GONE
            if (prefs.defaultZoomMode == PrefsManager.ZOOM_FILL && currentZoomScale <= 1.01f) {
                applyZoomMode(PrefsManager.ZOOM_FILL)
            }
        } else {
            binding.volumeBoostPanel.visibility = View.GONE
            binding.zoomHudBadge.visibility = View.GONE
            showMiniPlayerIfAvailable()
        }

        val matchingTab = when {
            url.contains("/shorts") && !prefs.hideShorts -> R.id.nav_shorts
            url.contains("/feed/subscriptions") -> R.id.nav_subscriptions
            url.contains("/feed/library") ||
                url.contains("/feed/history") ||
                url.contains("/feed/playlists") ||
                url.contains("/feed/you") ||
                url.contains("/feed/downloads") -> R.id.nav_you
            url == URL_HOME || url == "https://m.youtube.com" -> R.id.nav_home
            else -> null
        }

        if (matchingTab != null) {
            suppressBottomNavCallback = true
            binding.bottomNav.selectedItemId = matchingTab
            suppressBottomNavCallback = false
            val isYou = (matchingTab == R.id.nav_you)
            binding.youQuickStrip.isVisible = isYou
            binding.btnSettings.isVisible = isYou
        } else if (!watch) {
            binding.youQuickStrip.visibility = View.GONE
            binding.btnSettings.visibility = View.GONE
        }

        if (url.contains("accounts.google.com") && url.contains("disallowed_useragent", ignoreCase = true)) {
            binding.oauthFallbackBanner.visibility = View.VISIBLE
        } else if (!url.contains("accounts.google.com")) {
            binding.oauthFallbackBanner.visibility = View.GONE
        }
    }

    private fun injectAllAssets() {
        val css = cachedThemeCss ?: loadAssetText("youtube_theme.css").also { cachedThemeCss = it }
        val adJs = cachedAdblockJs ?: loadAssetText("adblock.js").also { cachedAdblockJs = it }
        val playerJs = cachedPlayerJs ?: loadAssetText("player_enhancer.js").also { cachedPlayerJs = it }
        val shortsJs = cachedHideShortsJs ?: loadAssetText("hide_shorts.js").also { cachedHideShortsJs = it }

        val isNight = when (prefs.themeMode) {
            PrefsManager.THEME_DARK -> true
            PrefsManager.THEME_LIGHT -> false
            else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }

        val escapedCss = JSONObject.quote(css)
        val themeClass = if (isNight) "sp-theme-dark" else "sp-theme-light"
        val removeThemeClass = if (isNight) "sp-theme-light" else "sp-theme-dark"

        val injectThemeScript = """
            (function() {
              var style = document.getElementById('sp-injected-theme');
              if (!style) {
                style = document.createElement('style');
                style.id = 'sp-injected-theme';
                (document.head || document.documentElement).appendChild(style);
              }
              style.textContent = $escapedCss;
              document.documentElement.classList.remove('$removeThemeClass');
              document.documentElement.classList.add('$themeClass');
            })();
        """.trimIndent()

        binding.webView.evaluateJavascript(injectThemeScript, null)
        binding.webView.evaluateJavascript(adJs, null)
        binding.webView.evaluateJavascript(playerJs, null)
        binding.webView.evaluateJavascript(shortsJs, null)
    }

    private fun syncAllScriptsConfig() {
        val maxScale = (prefs.maxZoomPercent / 100f).coerceIn(1.5f, 3.0f)
        val boost = prefs.volumeBoostPercent
        val speed = prefs.playbackSpeed
        val adEnabled = prefs.adBlockEnabled
        val cosmeticEnabled = prefs.cosmeticFilteringEnabled
        val hideShorts = prefs.hideShorts

        val js = """
            if (window.__spSetAdBlockConfig) window.__spSetAdBlockConfig($adEnabled, $cosmeticEnabled);
            if (window.__spSetHideShorts) window.__spSetHideShorts($hideShorts);
            if (window.__spSetMaxZoom) window.__spSetMaxZoom($maxScale);
            if (window.__spSetVolumeBoost) window.__spSetVolumeBoost($boost);
            if (window.__spPlayerControl) window.__spPlayerControl('setSpeed', $speed);
        """.trimIndent()

        binding.webView.evaluateJavascript(js, null)
        updateVolumeBoost(boost, showPanel = false)
    }

    private fun applyUserPreferencesToUi() {
        val shortsItem = binding.bottomNav.menu.findItem(R.id.nav_shorts)
        shortsItem?.isVisible = !prefs.hideShorts

        val subsItem = binding.bottomNav.menu.findItem(R.id.nav_subscriptions)
        subsItem?.isVisible = prefs.subscriptionsInCenterNav

        binding.sliderVolumeBoost.value = prefs.volumeBoostPercent.toFloat().coerceIn(0f, 200f)
        updateAccountStatusChip()
    }

    private fun applyZoomMode(mode: String) {
        if (mode == PrefsManager.ZOOM_FIT) {
            currentZoomScale = 1.0f
            panX = 0f
            panY = 0f
            binding.webView.evaluateJavascript(
                "if (window.__spSetZoomMode) window.__spSetZoomMode('fit');",
                null
            )
            binding.zoomHudBadge.visibility = View.GONE
        } else {
            binding.webView.evaluateJavascript(
                "window.__spSetZoomMode ? window.__spSetZoomMode('fill') : 125;"
            ) { raw ->
                val pct = raw?.trim()?.toIntOrNull() ?: 125
                currentZoomScale = (pct / 100f).coerceAtLeast(1.0f)
                updateZoomBadge(pct)
            }
        }
    }

    private fun applyCustomZoomToWebView() {
        val js = "window.__spSetZoomScale ? window.__spSetZoomScale($currentZoomScale, $panX, $panY) : 100;"
        binding.webView.evaluateJavascript(js) { raw ->
            val pct = raw?.trim()?.toIntOrNull() ?: (currentZoomScale * 100).toInt()
            updateZoomBadge(pct)
        }
    }

    private fun updateZoomBadge(percent: Int) {
        if (percent > 101 && isWatchPage && !isInPictureInPictureMode) {
            binding.tvZoomPercent.text = getString(R.string.zoom_percent_format, percent)
            binding.zoomHudBadge.visibility = View.VISIBLE
        } else {
            binding.zoomHudBadge.visibility = View.GONE
        }
    }

    private fun updateVolumeBoost(percent: Int, showPanel: Boolean) {
        val clamped = percent.coerceIn(0, 200)
        prefs.volumeBoostPercent = clamped
        volumeBoostManager.applyBoost(binding.webView, clamped)

        binding.btnVolumeBoost.text = getString(R.string.volume_boost_format, clamped)
        binding.tvBoostPercent.text = getString(R.string.volume_boost_format, clamped)
        binding.tvBoostZoneLabel.isVisible = clamped > 100
        binding.sliderVolumeBoost.value = clamped.toFloat()

        val highlightColor = when {
            clamped > 150 -> ContextCompat.getColor(this, R.color.yt_boost_red)
            clamped > 100 -> ContextCompat.getColor(this, R.color.yt_boost_amber)
            else -> ContextCompat.getColor(this, R.color.white)
        }
        binding.tvBoostPercent.setTextColor(highlightColor)
        binding.btnVolumeBoost.setTextColor(highlightColor)

        if (showPanel && isWatchPage && !isInPictureInPictureMode) {
            binding.volumeBoostPanel.visibility = View.VISIBLE
        }
    }

    private fun isSignedIn(): Boolean {
        val cookies = CookieManager.getInstance().getCookie("https://m.youtube.com") ?: return false
        return cookies.contains("SID=") || cookies.contains("SAPISID=") || cookies.contains("__Secure-3PAPISID=")
    }

    private fun updateAccountStatusChip() {
        val signedIn = isSignedIn()
        binding.chipAccountStatus.text = getString(if (signedIn) R.string.signed_in else R.string.sign_in)
    }

    private fun showAccountDialog() {
        val signedIn = isSignedIn()
        val message = if (signedIn) {
            getString(R.string.google_sign_in_desc)
        } else {
            getString(R.string.google_sign_in_desc)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.google_sign_in_title)
            .setMessage(message)
            .setPositiveButton(R.string.sign_in_webview) { _, _ ->
                binding.webView.loadUrl(URL_GOOGLE_LOGIN)
            }
            .setNeutralButton(R.string.sign_in_custom_tabs) { _, _ ->
                openGoogleSignInCustomTabs()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun openGoogleSignInCustomTabs() {
        openCustomTab(URL_GOOGLE_LOGIN)
    }

    private fun openCustomTab(url: String) {
        try {
            val colors = CustomTabColorSchemeParams.Builder()
                .setToolbarColor(Color.parseColor("#0F0F0F"))
                .build()
            val intent = CustomTabsIntent.Builder()
                .setDefaultColorSchemeParams(colors)
                .setShowTitle(true)
                .build()
            intent.launchUrl(this, Uri.parse(url))
        } catch (_: Exception) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    private fun handleWatchDownloadClick() {
        if (!isSignedIn()) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.sign_in)
                .setMessage(R.string.download_sign_in_required)
                .setPositiveButton(R.string.sign_in_webview) { _, _ ->
                    binding.webView.loadUrl(URL_GOOGLE_LOGIN)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }

        binding.webView.evaluateJavascript(
            "window.__spGetVideoDetails ? JSON.stringify(window.__spGetVideoDetails()) : '{}';"
        ) { raw ->
            val cleaned = raw?.trim()?.removeSurrounding("\"")
                ?.replace("\\\"", "\"")
                ?.replace("\\\\", "\\")
                ?: "{}"

            val json = runCatching { JSONObject(cleaned) }.getOrElse { JSONObject() }
            val title = json.optString("title").ifBlank { currentVideoTitle.ifBlank { "YouTube Video" } }
            val channel = json.optString("channel").ifBlank { currentVideoChannel.ifBlank { "YouTube" } }
            val videoId = json.optString("videoId").ifBlank { currentVideoId }
            val directStream = json.optString("directStreamUrl")

            showWatchDownloadDialog(videoId, title, channel, directStream)
        }
    }

    private fun showWatchDownloadDialog(
        videoId: String,
        title: String,
        channel: String,
        directStreamUrl: String
    ) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(20), dpToPx(12), dpToPx(20), dpToPx(4))
        }

        val urlInput = EditText(this).apply {
            hint = getString(R.string.download_direct_url_hint)
            setText(directStreamUrl)
            maxLines = 2
        }
        container.addView(urlInput)

        MaterialAlertDialogBuilder(this)
            .setTitle("${getString(R.string.download_options_title)} (${prefs.downloadQuality})")
            .setMessage("${title}\n\n${getString(R.string.download_native_desc)}")
            .setView(container)
            .setPositiveButton(R.string.download_native_yt_btn) { _, _ ->
                binding.webView.evaluateJavascript("window.__spTriggerNativeDownload && window.__spTriggerNativeDownload();") { triggered ->
                    if (triggered != "true") {
                        Toast.makeText(
                            this,
                            getString(R.string.download_requires_direct_stream),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
            .setNeutralButton(R.string.download_manager_btn) { _, _ ->
                val enteredUrl = urlInput.text?.toString()?.trim().orEmpty()
                if (enteredUrl.startsWith("http://") || enteredUrl.startsWith("https://")) {
                    downloadManager.enqueueDownload(
                        videoId = videoId,
                        title = title,
                        channel = channel,
                        quality = prefs.downloadQuality,
                        sourceUrl = enteredUrl
                    )
                }
                startActivity(Intent(this, DownloadsActivity::class.java))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // --- Search Overlay & Erase Search History ---

    private fun openSearchOverlay() {
        binding.searchOverlay.visibility = View.VISIBLE
        refreshRecentSearchChips()
        val currentText = binding.etSearchInput.text?.toString().orEmpty()
        binding.btnSearchClear.isVisible = currentText.isNotEmpty()
        binding.etSearchInput.requestFocus()
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(binding.etSearchInput, 0)
    }

    private fun closeSearchOverlay() {
        searchSuggestJob?.cancel()
        binding.searchOverlay.visibility = View.GONE
        binding.searchSuggestionsContainer.visibility = View.GONE
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etSearchInput.windowToken, 0)
    }

    private fun submitSearchQuery(overrideQuery: String? = null) {
        val query = (overrideQuery ?: binding.etSearchInput.text?.toString()).orEmpty().trim()
        if (query.isEmpty()) return
        binding.etSearchInput.setText(query)
        prefs.addSearchQuery(query)
        closeSearchOverlay()
        binding.youQuickStrip.visibility = View.GONE
        binding.btnSettings.visibility = View.GONE
        val encoded = Uri.encode(query)
        binding.webView.loadUrl("https://m.youtube.com/results?search_query=$encoded")
    }

    private fun fetchSearchSuggestions(rawQuery: String) {
        searchSuggestJob?.cancel()
        val q = rawQuery.trim()
        if (q.length < 2) {
            binding.searchSuggestionsContainer.removeAllViews()
            binding.searchSuggestionsContainer.visibility = View.GONE
            return
        }
        searchSuggestJob = lifecycleScope.launch {
            delay(180L)
            val suggestions = withContext(Dispatchers.IO) {
                runCatching {
                    val endpoint = "https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&q=${Uri.encode(q)}"
                    val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 4000
                        readTimeout = 4000
                    }
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    conn.disconnect()
                    val rootArr = JSONArray(body)
                    val listArr = rootArr.optJSONArray(1) ?: return@runCatching emptyList()
                    buildList {
                        for (i in 0 until minOf(6, listArr.length())) {
                            val item = listArr.optString(i)
                            if (item.isNotBlank()) add(item)
                        }
                    }
                }.getOrDefault(emptyList())
            }
            renderSearchSuggestions(suggestions)
        }
    }

    private fun renderSearchSuggestions(suggestions: List<String>) {
        binding.searchSuggestionsContainer.removeAllViews()
        if (suggestions.isEmpty() || !binding.searchOverlay.isVisible) {
            binding.searchSuggestionsContainer.visibility = View.GONE
            return
        }
        val textColor = ContextCompat.getColor(this, R.color.yt_text_primary)
        for (item in suggestions) {
            val row = TextView(this).apply {
                text = item
                setTextColor(textColor)
                textSize = 14f
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dpToPx(48)
                setPadding(dpToPx(8), dpToPx(8), dpToPx(8), dpToPx(8))
                setOnClickListener { submitSearchQuery(item) }
            }
            binding.searchSuggestionsContainer.addView(row)
        }
        binding.searchSuggestionsContainer.visibility = View.VISIBLE
    }

    private fun resolveYouTubeAppIntentUrl(rawUrl: String): String? {
        return try {
            if (rawUrl.startsWith("vnd.youtube:", ignoreCase = true)) {
                val id = rawUrl.substringAfter("vnd.youtube:", "").substringBefore("?").trim('/')
                if (id.isNotBlank()) return "https://m.youtube.com/watch?v=$id"
            }
            val parsed = Intent.parseUri(rawUrl, Intent.URI_INTENT_SCHEME)
            val fallback = parsed.getStringExtra("browser_fallback_url")
            if (!fallback.isNullOrBlank()) return fallback
            parsed.dataString?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        } catch (_: Exception) {
            null
        }
    }

    private fun refreshRecentSearchChips() {
        binding.chipGroupRecentSearches.removeAllViews()
        val history = prefs.getSearchHistory()
        for (query in history) {
            val chip = Chip(this).apply {
                text = query
                isClickable = true
                setOnClickListener {
                    binding.etSearchInput.setText(query)
                    submitSearchQuery()
                }
            }
            binding.chipGroupRecentSearches.addView(chip)
        }
    }

    private fun confirmEraseSearchHistory() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.erase_search_confirm_title)
            .setMessage(R.string.erase_search_confirm_msg)
            .setPositiveButton(R.string.erase_confirm_btn) { _, _ ->
                eraseAllSearchHistory()
            }
            .setNeutralButton(R.string.open_google_history_btn) { _, _ ->
                closeSearchOverlay()
                binding.webView.loadUrl(URL_GOOGLE_HISTORY)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun eraseAllSearchHistory() {
        prefs.clearSearchHistory()
        binding.etSearchInput.setText("")
        refreshRecentSearchChips()
        @Suppress("DEPRECATION")
        WebViewDatabase.getInstance(this).clearFormData()
        binding.webView.clearFormData()
        binding.webView.evaluateJavascript("if (window.__spClearSearchHistory) window.__spClearSearchHistory();", null)
        Toast.makeText(this, R.string.search_history_erased, Toast.LENGTH_SHORT).show()
    }

    // --- Picture-in-Picture (PiP) ---

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (prefs.autoPip && isWatchPage && isVideoPlaying) {
            enterPipModeNow()
        }
    }

    private fun enterPipModeNow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            val params = buildPipParams()
            enterPictureInPictureMode(params)
        }
    }

    private fun buildPipParams(): PictureInPictureParams {
        val actions = ArrayList<RemoteAction>()
        actions.add(createPipAction(R.drawable.ic_replay_10, R.string.pip_action_rewind, CONTROL_REWIND))
        actions.add(
            createPipAction(
                if (isVideoPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                if (isVideoPlaying) R.string.pip_action_pause else R.string.pip_action_play,
                CONTROL_PLAY_PAUSE
            )
        )
        actions.add(createPipAction(R.drawable.ic_forward_10, R.string.pip_action_forward, CONTROL_FORWARD))

        return PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(actions)
            .build()
    }

    private fun createPipAction(iconRes: Int, titleRes: Int, controlType: Int): RemoteAction {
        val intent = Intent(ACTION_PIP_CONTROL).apply {
            setPackage(packageName)
            putExtra(EXTRA_CONTROL_TYPE, controlType)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            this,
            controlType,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val label = getString(titleRes)
        return RemoteAction(Icon.createWithResource(this, iconRes), label, label, pendingIntent)
    }

    private fun updatePipParamsIfSupported() {
        if (isInPictureInPictureMode) {
            setPictureInPictureParams(buildPipParams())
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        binding.topBar.isVisible = !isInPictureInPictureMode && customView == null
        binding.bottomNav.isVisible = !isInPictureInPictureMode && customView == null
        binding.watchControlsBar.isVisible = !isInPictureInPictureMode && isWatchPage
        binding.zoomHudBadge.isVisible = !isInPictureInPictureMode && isWatchPage && currentZoomScale > 1.01f
        if (isInPictureInPictureMode) {
            binding.searchOverlay.visibility = View.GONE
            binding.volumeBoostPanel.visibility = View.GONE
            binding.miniPlayerContainer.visibility = View.GONE
            binding.youQuickStrip.visibility = View.GONE
        } else {
            showMiniPlayerIfAvailable()
        }
        binding.webView.evaluateJavascript(
            "if (window.__spSetPipMode) window.__spSetPipMode($isInPictureInPictureMode);",
            null
        )
    }

    private fun showMiniPlayerIfAvailable() {
        val show = !isWatchPage && !isInPictureInPictureMode && lastMiniPlayerUrl.isNotBlank()
        binding.miniPlayerContainer.isVisible = show
        if (show) {
            binding.tvMiniTitle.text = lastMiniPlayerTitle.ifBlank { getString(R.string.app_name) }
            binding.tvMiniChannel.text = lastMiniPlayerChannel.ifBlank { getString(R.string.nav_home) }
            updateMiniPlayerIcon()
        }
    }

    private fun updateMiniPlayerIcon() {
        binding.btnMiniPlayPause.setImageResource(
            if (isVideoPlaying) R.drawable.ic_pause else R.drawable.ic_play
        )
    }

    private fun evalPlayerControl(action: String) {
        binding.webView.post {
            binding.webView.evaluateJavascript(
                "if (window.__spPlayerControl) window.__spPlayerControl('$action');",
                null
            )
        }
    }

    private fun rewriteShortsIfNeeded(url: String): String {
        if (!prefs.hideShorts) return url
        val match = Regex("""https?://[^/]+/shorts/([A-Za-z0-9_-]{6,})""").find(url) ?: return url
        val id = match.groupValues.getOrNull(1) ?: return url
        return "https://m.youtube.com/watch?v=$id"
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customView != null -> binding.webView.webChromeClient?.onHideCustomView()
                    binding.searchOverlay.isVisible -> closeSearchOverlay()
                    binding.volumeBoostPanel.isVisible -> binding.volumeBoostPanel.visibility = View.GONE
                    binding.webView.canGoBack() -> binding.webView.goBack()
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    private fun registerPipReceiver() {
        val filter = IntentFilter(ACTION_PIP_CONTROL)
        ContextCompat.registerReceiver(this, pipReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun setImmersiveSystemBars(immersive: Boolean) {
        val controller = WindowInsetsControllerCompat(window, binding.root)
        if (immersive) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun loadAssetText(fileName: String): String {
        return try {
            assets.open(fileName).bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            ""
        }
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { unregisterReceiver(pipReceiver) }
        volumeBoostManager.release()
        binding.webView.destroy()
    }

    inner class StreamPlayJsBridge {
        @JavascriptInterface
        fun onPlayerStateChanged(jsonStr: String) {
            runOnUiThread {
                try {
                    val obj = JSONObject(jsonStr)
                    val url = obj.optString("url", "")
                    val watch = obj.optBoolean("isWatchPage", false)
                    val playing = obj.optBoolean("isPlaying", false)
                    val videoId = obj.optString("videoId", "")
                    val title = obj.optString("title", "")
                    val channel = obj.optString("channel", "")

                    val watchChanged = (watch != isWatchPage)
                    isWatchPage = watch
                    isVideoPlaying = playing
                    if (videoId.isNotBlank()) currentVideoId = videoId
                    if (title.isNotBlank()) currentVideoTitle = title
                    if (channel.isNotBlank()) currentVideoChannel = channel

                    if (watch && videoId.isNotBlank()) {
                        lastMiniPlayerUrl = "https://m.youtube.com/watch?v=$videoId"
                        lastMiniPlayerTitle = currentVideoTitle
                        lastMiniPlayerChannel = currentVideoChannel
                    }
                    if (url.isNotBlank() && (watchChanged || !isInPictureInPictureMode)) {
                        updateUrlUiState(url)
                    }
                    updatePipParamsIfSupported()
                    updateMiniPlayerIcon()
                } catch (_: Exception) {
                }
            }
        }
    }
}
