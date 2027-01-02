package com.example.ui.browser

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.R
import com.example.adblock.AdBlockSnapshot
import com.example.adblock.AdBlocker
import com.example.adblock.BypassPaywallsScripts
import com.example.adblock.CookieBannerScript
import com.example.adblock.PaywallCookiePolicy
import com.example.adblock.inferRequestType
import com.example.data.RuntimePermissionTracker
import com.example.data.SitePermissions
import com.example.ui.browser.components.GlideChromeMetrics
import com.example.ui.theme.GlideMotion
import com.example.web.MediaStreamDetector
import com.example.web.UrlUtils
import com.example.web.WebPageScripts
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.UUID
import kotlin.math.abs

private class PendingRuntimePermission(
    val permissions: List<String>,
    val webRequest: PermissionRequest? = null,
    val isAlreadySatisfied: () -> Boolean,
    val onResult: () -> Unit,
    var cancelled: Boolean = false,
)

/**
 * Hosts HTML5 fullscreen video views above the whole window and hides the system bars while a
 * regular page video is fullscreen.
 */
class WebFullscreenController(context: Context) {
    private val activity: Activity? = context.findActivity()

    var isFullscreen by mutableStateOf(false)
        private set

    private var host: FrameLayout? = null
    private var callback: WebChromeClient.CustomViewCallback? = null

    fun show(view: View, cb: WebChromeClient.CustomViewCallback?) {
        val act = activity
        val decor = act?.window?.decorView as? ViewGroup
        if (act == null || decor == null) {
            cb?.onCustomViewHidden()
            return
        }
        hide()
        (view.parent as? ViewGroup)?.removeView(view)
        val container =
            FrameLayout(act).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                layoutParams =
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                addView(
                    view,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
        decor.addView(container)
        host = container
        callback = cb
        isFullscreen = true
        act.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = WindowCompat.getInsetsController(act.window, decor)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    fun hide() {
        val container = host ?: return
        host = null
        val cb = callback
        callback = null
        if (container.childCount > 0) {
            container.removeViewAt(0)
        }
        (container.parent as? ViewGroup)?.removeView(container)
        isFullscreen = false
        activity?.let { act ->
            act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val controller = WindowCompat.getInsetsController(act.window, act.window.decorView)
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        cb?.onCustomViewHidden()
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

/**
 * Custom WebView supporting pull-to-refresh strictly when scrolled to the very top,
 * smooth scroll delta reporting for auto-hiding bottom chrome, and periodic nav color sampling.
 */
class GlideWebView(context: Context) : WebView(context) {
    @Volatile var topPageUrl: String? = null
    internal val paywallBridgeNonce: String = UUID.randomUUID().toString().replace("-", "")
    internal var defaultUserAgent: String = ""
    var onScrollDelta: ((scrollY: Int, deltaY: Int) -> Unit)? = null
    var onPullProgressChanged: ((Float) -> Unit)? = null
    var onPullRefreshTriggered: (() -> Unit)? = null
    var onPlayingVideoLongPressed: ((rawJson: String?, userAgent: String?) -> Unit)? = null

    private enum class PullCheckState {
        BLOCKED,
        CHECKING,
        ALLOWED,
    }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressTimeoutMs = ViewConfiguration.getLongPressTimeout().toLong()
    private val refreshThresholdPx = 110f * resources.displayMetrics.density
    private var startX = 0f
    private var startY = 0f
    private var isPulling = false
    private var pullCheckState = PullCheckState.BLOCKED
    private var touchGeneration = 0L
    private var currentPullProgress = 0f
    private var lastReportedScrollY = 0
    private var pendingVideoLongPress = false

    var isImeOpen: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            removeCallbacks(ensureFocusedInputRunnable)
            if (value) {
                postDelayed(ensureFocusedInputRunnable, 180L)
            }
        }

    private val ensureFocusedInputRunnable = Runnable {
        if (!isImeOpen || !isAttachedToWindow) return@Runnable
        evaluateJavascript(WebPageScripts.ENSURE_FOCUSED_INPUT_VISIBLE_JS, null)
    }

    private val videoLongPressRunnable = Runnable {
        if (!pendingVideoLongPress || isPulling || width <= 0 || height <= 0) return@Runnable
        pendingVideoLongPress = false
        val normX = (startX / width.toFloat()).toDouble().coerceIn(0.0, 1.0)
        val normY = (startY / height.toFloat()).toDouble().coerceIn(0.0, 1.0)
        evaluateJavascript(WebPageScripts.hitTestPlayingVideoJs(normX, normY)) { raw ->
            if (!raw.isNullOrBlank() && raw != "null" && raw != "\"null\"") {
                // Cancel WebView's own text selection/context menu when popping out a playing video.
                cancelLongPress()
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                val now = android.os.SystemClock.uptimeMillis()
                val cancelEvent = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, startX, startY, 0)
                super.onTouchEvent(cancelEvent)
                cancelEvent.recycle()

                val ua = settings.userAgentString
                onPlayingVideoLongPressed?.invoke(raw, ua)
            }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (isImeOpen && oldh > 0 && w == oldw && h < oldh) {
            removeCallbacks(ensureFocusedInputRunnable)
            postDelayed(ensureFocusedInputRunnable, 120L)
        }
    }

    override fun onDetachedFromWindow() {
        pendingVideoLongPress = false
        touchGeneration++
        pullCheckState = PullCheckState.BLOCKED
        removeCallbacks(videoLongPressRunnable)
        removeCallbacks(ensureFocusedInputRunnable)
        super.onDetachedFromWindow()
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        val deltaY = t - lastReportedScrollY
        lastReportedScrollY = t
        if (deltaY != 0 || t == 0) {
            onScrollDelta?.invoke(t, deltaY)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                isPulling = false
                currentPullProgress = 0f
                val gen = ++touchGeneration
                if (scrollY == 0 && width > 0 && height > 0) {
                    pullCheckState = PullCheckState.CHECKING
                    val normX = (event.x / width.toFloat()).toDouble().coerceIn(0.0, 1.0)
                    val normY = (event.y / height.toFloat()).toDouble().coerceIn(0.0, 1.0)
                    evaluateJavascript(WebPageScripts.canPullToRefreshAtJs(normX, normY)) { raw ->
                        if (gen != touchGeneration || pullCheckState != PullCheckState.CHECKING) {
                            return@evaluateJavascript
                        }
                        pullCheckState =
                            if (raw == "\"true\"" || raw == "true") {
                                PullCheckState.ALLOWED
                            } else {
                                PullCheckState.BLOCKED
                            }
                    }
                } else {
                    pullCheckState = PullCheckState.BLOCKED
                }
                pendingVideoLongPress = true
                removeCallbacks(videoLongPressRunnable)
                postDelayed(videoLongPressRunnable, (longPressTimeoutMs - 100L).coerceAtLeast(180L))
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                pendingVideoLongPress = false
                pullCheckState = PullCheckState.BLOCKED
                removeCallbacks(videoLongPressRunnable)
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - startX
                val dy = event.y - startY
                if (pendingVideoLongPress && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    pendingVideoLongPress = false
                    removeCallbacks(videoLongPressRunnable)
                }
                if (
                    !isPulling &&
                        pullCheckState == PullCheckState.CHECKING &&
                        (abs(dx) > touchSlop * 2.5f || abs(dy) > touchSlop * 2.5f)
                ) {
                    // Don't hijack an already active scroll if JS evaluation arrives late.
                    pullCheckState = PullCheckState.BLOCKED
                }
                if (
                    !isPulling &&
                        pullCheckState == PullCheckState.ALLOWED &&
                        scrollY == 0 &&
                        dy > touchSlop &&
                        dy > abs(dx) * 1.4f
                ) {
                    isPulling = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    val cancelEvent =
                        MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    super.onTouchEvent(cancelEvent)
                    cancelEvent.recycle()
                }
                if (isPulling) {
                    if (dy <= 0f) {
                        isPulling = false
                        currentPullProgress = 0f
                        onPullProgressChanged?.invoke(0f)
                        return super.onTouchEvent(event)
                    }
                    val damped = (dy * 0.52f) / refreshThresholdPx
                    currentPullProgress = damped.coerceIn(0f, 1.4f)
                    onPullProgressChanged?.invoke(currentPullProgress)
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pendingVideoLongPress = false
                touchGeneration++
                pullCheckState = PullCheckState.BLOCKED
                removeCallbacks(videoLongPressRunnable)
                if (isPulling) {
                    val shouldRefresh =
                        event.actionMasked == MotionEvent.ACTION_UP && currentPullProgress >= 1f
                    isPulling = false
                    currentPullProgress = 0f
                    onPullProgressChanged?.invoke(0f)
                    if (shouldRefresh) {
                        onPullRefreshTriggered?.invoke()
                    }
                    return true
                }
            }
        }
        return super.onTouchEvent(event)
    }
}

/**
 * HorizontalPager hosting pooled GlideWebView instances so tab transitions slide
 * smoothly in lockstep with the floating capsule pill indicator while preserving
 * each tab's WebView scroll position and history.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GlideWebViewPager(
    tabs: List<BrowserTab>,
    activeTabId: String? = null,
    pagerState: PagerState,
    commands: List<WebCommand>,
    onConsumeCommand: (WebCommand) -> Unit,
    onRetryTab: (String) -> Unit,
    onPageStarted: (tabId: String, url: String, canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    onPageFinished: (tabId: String, url: String, title: String?, canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    onProgressChanged: (tabId: String, progress: Int) -> Unit,
    onTitleChanged: (tabId: String, title: String?) -> Unit,
    onHistoryChanged: (tabId: String, canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    onFaviconReceived: (tabId: String, bitmap: Bitmap?) -> Unit,
    onMetadataExtracted: (tabId: String, pageUrl: String, rawJson: String?) -> Unit,
    onNavColorExtracted: (tabId: String, rawJson: String?) -> Unit,
    onFixedHeightDetected: (tabId: String, rawJson: String?) -> Unit,
    onArticleExtracted: (sourceUrl: String, rawJson: String?) -> Unit,
    onPageError: (tabId: String, description: String?) -> Unit,
    onScrollChanged: (tabId: String, scrollY: Int, deltaY: Int) -> Unit,
    onPullProgress: (Float) -> Unit,
    onPullRefresh: () -> Unit,
    onPlayingVideoLongPressed: (tabId: String, rawJson: String?, userAgent: String?) -> Unit,
    onMediaStreamDetected: (tabId: String, url: String, requestHeaders: Map<String, String>?) -> Unit =
        { _, _, _ -> },
    sitePermissions: Map<String, SitePermissions> = emptyMap(),
    fullscreenController: WebFullscreenController? = null,
    suspendBackgroundWebViews: Boolean = false,
    isImeOpen: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val webViewPool = remember { mutableStateMapOf<String, GlideWebView>() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val lastColorSampleTime = remember { mutableMapOf<String, Long>() }
    val lastRequestedUrls = remember { mutableMapOf<String, String>() }

    val latestOnPageStarted by rememberUpdatedState(onPageStarted)
    val latestOnPageFinished by rememberUpdatedState(onPageFinished)
    val latestOnProgressChanged by rememberUpdatedState(onProgressChanged)
    val latestOnTitleChanged by rememberUpdatedState(onTitleChanged)
    val latestOnHistoryChanged by rememberUpdatedState(onHistoryChanged)
    val latestOnFaviconReceived by rememberUpdatedState(onFaviconReceived)
    val latestOnMetadataExtracted by rememberUpdatedState(onMetadataExtracted)
    val latestOnNavColorExtracted by rememberUpdatedState(onNavColorExtracted)
    val latestOnFixedHeightDetected by rememberUpdatedState(onFixedHeightDetected)
    val latestOnArticleExtracted by rememberUpdatedState(onArticleExtracted)
    val latestOnPageError by rememberUpdatedState(onPageError)
    val latestOnScrollChanged by rememberUpdatedState(onScrollChanged)
    val latestOnPullProgress by rememberUpdatedState(onPullProgress)
    val latestOnPullRefresh by rememberUpdatedState(onPullRefresh)
    val latestOnPlayingVideoLongPressed by rememberUpdatedState(onPlayingVideoLongPressed)
    val latestOnMediaStreamDetected by rememberUpdatedState(onMediaStreamDetected)
    val latestSitePermissions = rememberUpdatedState(sitePermissions)
    val latestFullscreenController = rememberUpdatedState(fullscreenController)
    val permissionContext = LocalContext.current
    val adBlocker = remember(permissionContext) { AdBlocker.getInstance(permissionContext) }
    val paywallDocumentInterceptor = remember { PaywallDocumentInterceptor() }
    val pendingPermissionQueue = remember { mutableListOf<PendingRuntimePermission>() }
    val activeRuntimePermission = remember { mutableStateOf<PendingRuntimePermission?>(null) }

    fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    val launchNextHolder = remember { arrayOf<(() -> Unit)?>(null) }
    val runtimePermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            val active = activeRuntimePermission.value
            activeRuntimePermission.value = null
            if (active != null && !active.cancelled) {
                runOnMain { active.onResult() }
            }
            launchNextHolder[0]?.invoke()
        }

    fun launchNextPendingPermission() {
        if (activeRuntimePermission.value != null) return
        while (pendingPermissionQueue.isNotEmpty()) {
            val next = pendingPermissionQueue.removeAt(0)
            if (next.cancelled) continue
            if (next.isAlreadySatisfied()) {
                runOnMain { next.onResult() }
                continue
            }
            val missing =
                next.permissions.filter {
                    ContextCompat.checkSelfPermission(permissionContext, it) !=
                        PackageManager.PERMISSION_GRANTED
                }
            if (missing.isEmpty()) {
                runOnMain { next.onResult() }
                continue
            }
            activeRuntimePermission.value = next
            RuntimePermissionTracker.markRequested(permissionContext, missing)
            val launched =
                runCatching { runtimePermissionLauncher.launch(next.permissions.toTypedArray()) }
                    .isSuccess
            if (!launched) {
                activeRuntimePermission.value = null
                runOnMain { next.onResult() }
                continue
            }
            return
        }
    }
    launchNextHolder[0] = { launchNextPendingPermission() }

    fun ensureRuntimePermissions(
        permissions: List<String>,
        webRequest: PermissionRequest? = null,
        isAlreadySatisfied: () -> Boolean,
        onResult: () -> Unit,
    ) {
        runOnMain {
            if (isAlreadySatisfied()) {
                onResult()
                return@runOnMain
            }
            val missing =
                permissions.filter {
                    ContextCompat.checkSelfPermission(permissionContext, it) !=
                        PackageManager.PERMISSION_GRANTED
                }
            if (missing.isEmpty()) {
                onResult()
                return@runOnMain
            }
            pendingPermissionQueue.add(
                PendingRuntimePermission(
                    permissions = permissions,
                    webRequest = webRequest,
                    isAlreadySatisfied = isAlreadySatisfied,
                    onResult = onResult,
                )
            )
            launchNextPendingPermission()
        }
    }

    fun paywallHeadersForUrl(url: String): Map<String, String> {
        val snapshot = adBlocker.currentSnapshot()
        val blocking = effectiveAdBlockSettings(snapshot, latestSitePermissions.value, url)
        if (!blocking.paywallBypass) return emptyMap()
        return snapshot.paywallHeadersFor(url, paywallBypass = true)
    }

    fun applyPaywallUserAgent(webView: WebView, headers: Map<String, String>) {
        val glide = webView as? GlideWebView ?: return
        val defaultUa = glide.defaultUserAgent
        if (defaultUa.isEmpty()) return
        val spoofedUa =
            headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
        val target = if (!spoofedUa.isNullOrBlank()) spoofedUa else defaultUa
        if (glide.settings.userAgentString != target) {
            glide.settings.userAgentString = target
        }
    }

    fun loadUrlWithPaywallHeaders(webView: WebView, url: String) {
        val headers = paywallHeadersForUrl(url)
        applyPaywallUserAgent(webView, headers)
        val extra = headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
        if (extra.isEmpty()) webView.loadUrl(url) else webView.loadUrl(url, extra)
    }

    fun createConfiguredWebView(context: Context, tabId: String): GlideWebView {
        return GlideWebView(context).apply {
            val ownerWebView = this
            layoutParams =
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            overScrollMode = View.OVER_SCROLL_NEVER
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                useWideViewPort = true
                loadWithOverviewMode = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                cacheMode = WebSettings.LOAD_DEFAULT
            }
            defaultUserAgent = settings.userAgentString
            addJavascriptInterface(
                PaywallNativeBridge(ownerWebView, ownerWebView.paywallBridgeNonce),
                "__glidePaywallNative",
            )

            onScrollDelta = { scrollY, deltaY ->
                latestOnScrollChanged(tabId, scrollY, deltaY)
            }

            onPullProgressChanged = { progress -> latestOnPullProgress(progress) }
            onPullRefreshTriggered = { latestOnPullRefresh() }
            this.onPlayingVideoLongPressed = { rawJson, userAgent ->
                latestOnPlayingVideoLongPressed(tabId, rawJson, userAgent)
            }

            setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
                val startDownload = {
                    enqueueDownload(
                        context = permissionContext,
                        url = url,
                        userAgent = userAgent ?: ownerWebView.settings.userAgentString,
                        referer = ownerWebView.topPageUrl ?: ownerWebView.url,
                        contentDisposition = contentDisposition,
                        mimeType = mimetype,
                    )
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startDownload()
                } else {
                    // Public Downloads needs the legacy storage permission before Android 10.
                    val storagePermission = Manifest.permission.WRITE_EXTERNAL_STORAGE
                    ensureRuntimePermissions(
                        permissions = listOf(storagePermission),
                        isAlreadySatisfied = {
                            ContextCompat.checkSelfPermission(permissionContext, storagePermission) ==
                                PackageManager.PERMISSION_GRANTED
                        },
                    ) {
                        val granted =
                            ContextCompat.checkSelfPermission(permissionContext, storagePermission) ==
                                PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            startDownload()
                        } else {
                            Toast.makeText(
                                    permissionContext,
                                    R.string.download_permission_denied,
                                    Toast.LENGTH_SHORT,
                                )
                                .show()
                        }
                    }
                }
            }

            webChromeClient =
                object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        latestOnProgressChanged(tabId, newProgress)
                    }

                    override fun onReceivedTitle(view: WebView?, title: String?) {
                        latestOnTitleChanged(tabId, title)
                    }

                    override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
                        latestOnFaviconReceived(tabId, icon)
                    }

                    override fun onPermissionRequest(request: PermissionRequest?) {
                        if (request == null) return
                        val origin =
                            UrlUtils.extractOrigin(request.origin?.toString())
                                ?: UrlUtils.extractOrigin(ownerWebView.url)
                        if (origin == null) {
                            runCatching { request.deny() }
                            return
                        }
                        val permissions =
                            latestSitePermissions.value[origin] ?: SitePermissions()
                        val requestedResources = request.resources?.toList().orEmpty()
                        val wantsVideo =
                            requestedResources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE) &&
                                permissions.camera
                        val wantsAudio =
                            requestedResources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE) &&
                                permissions.microphone
                        if (!wantsVideo && !wantsAudio) {
                            runCatching { request.deny() }
                            return
                        }
                        val androidPermissions =
                            buildList {
                                if (wantsVideo) add(Manifest.permission.CAMERA)
                                if (wantsAudio) add(Manifest.permission.RECORD_AUDIO)
                            }
                        ensureRuntimePermissions(
                            permissions = androidPermissions,
                            webRequest = request,
                            isAlreadySatisfied = {
                                androidPermissions.all {
                                    ContextCompat.checkSelfPermission(permissionContext, it) ==
                                        PackageManager.PERMISSION_GRANTED
                                }
                            },
                        ) {
                            val allowedResources =
                                buildList {
                                    if (
                                        wantsVideo &&
                                            ContextCompat.checkSelfPermission(
                                                permissionContext,
                                                Manifest.permission.CAMERA,
                                            ) == PackageManager.PERMISSION_GRANTED
                                    ) {
                                        add(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                                    }
                                    if (
                                        wantsAudio &&
                                            ContextCompat.checkSelfPermission(
                                                permissionContext,
                                                Manifest.permission.RECORD_AUDIO,
                                            ) == PackageManager.PERMISSION_GRANTED
                                    ) {
                                        add(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                                    }
                                }
                            if (allowedResources.isNotEmpty()) {
                                runCatching { request.grant(allowedResources.toTypedArray()) }
                            } else {
                                runCatching { request.deny() }
                            }
                        }
                    }

                    override fun onPermissionRequestCanceled(request: PermissionRequest?) {
                        if (request == null) return
                        runOnMain {
                            activeRuntimePermission.value?.let { active ->
                                if (active.webRequest === request) {
                                    active.cancelled = true
                                }
                            }
                            pendingPermissionQueue.removeAll { it.webRequest === request }
                        }
                    }

                    override fun onGeolocationPermissionsShowPrompt(
                        origin: String?,
                        callback: GeolocationPermissions.Callback?,
                    ) {
                        if (callback == null) return
                        val requestOrigin = origin ?: ownerWebView.url
                        val normalizedOrigin =
                            UrlUtils.extractOrigin(requestOrigin)
                                ?: UrlUtils.extractOrigin(ownerWebView.url)
                        if (normalizedOrigin == null) {
                            callback.invoke(requestOrigin, false, false)
                            return
                        }
                        val permissions =
                            latestSitePermissions.value[normalizedOrigin] ?: SitePermissions()
                        if (!permissions.location) {
                            callback.invoke(requestOrigin, false, false)
                            return
                        }
                        val locationPermissions =
                            listOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            )
                        val hasLocation = {
                            ContextCompat.checkSelfPermission(
                                permissionContext,
                                Manifest.permission.ACCESS_FINE_LOCATION,
                            ) == PackageManager.PERMISSION_GRANTED ||
                                ContextCompat.checkSelfPermission(
                                    permissionContext,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                ) == PackageManager.PERMISSION_GRANTED
                        }
                        ensureRuntimePermissions(
                            permissions = locationPermissions,
                            isAlreadySatisfied = hasLocation,
                        ) {
                            val granted = hasLocation()
                            runCatching { callback.invoke(requestOrigin, granted, granted) }
                        }
                    }

                    override fun onShowCustomView(
                        view: View?,
                        callback: WebChromeClient.CustomViewCallback?,
                    ) {
                        val controller = latestFullscreenController.value
                        if (view == null || controller == null) {
                            callback?.onCustomViewHidden()
                            return
                        }
                        controller.show(view, callback)
                    }

                    override fun onHideCustomView() {
                        latestFullscreenController.value?.hide()
                    }
                }

            webViewClient =
                object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val uri = request?.url ?: return true
                        val scheme = uri.scheme?.lowercase() ?: return true
                        if (scheme == "http" || scheme == "https") {
                            val targetUrl = uri.toString()
                            val isGet =
                                request.method.isNullOrEmpty() ||
                                    request.method.equals("GET", ignoreCase = true)
                            if (request.isForMainFrame && isGet && view != null) {
                                val targetHeaders = paywallHeadersForUrl(targetUrl)
                                val glide = view as? GlideWebView
                                val uaSpoofed =
                                    glide != null &&
                                        glide.defaultUserAgent.isNotEmpty() &&
                                        glide.settings.userAgentString != glide.defaultUserAgent
                                if ((targetHeaders.isNotEmpty() || uaSpoofed) &&
                                    view.url != targetUrl
                                ) {
                                    loadUrlWithPaywallHeaders(view, targetUrl)
                                    return true
                                }
                            }
                            return false
                        }
                        if (scheme == "mailto" || scheme == "tel") {
                            return try {
                                val intent = Intent(Intent.ACTION_VIEW, uri)
                                context.startActivity(intent)
                                true
                            } catch (_: Exception) {
                                true
                            }
                        }
                        return true
                    }

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val req = request ?: return null
                        val reqUrl = req.url?.toString() ?: return null
                        val snapshot = adBlocker.currentSnapshot()
                        if (req.isForMainFrame) {
                            val blocking =
                                effectiveAdBlockSettings(
                                    snapshot,
                                    latestSitePermissions.value,
                                    reqUrl,
                                )
                            if (blocking.paywallBypass) {
                                val headers =
                                    snapshot.paywallHeadersFor(reqUrl, paywallBypass = true)
                                val blockInline =
                                    snapshot.paywallShouldBlockInlineScripts(
                                        reqUrl,
                                        paywallBypass = true,
                                    )
                                if (headers.isNotEmpty() || blockInline) {
                                    val stripCookies =
                                        snapshot.paywallShouldStripCookies(
                                            reqUrl,
                                            paywallBypass = true,
                                        )
                                    paywallDocumentInterceptor
                                        .intercept(req, headers, stripCookies, blockInline)
                                        ?.let { return it }
                                }
                            }
                            return null
                        }
                        val pageUrl = ownerWebView.topPageUrl
                        val blocking =
                            effectiveAdBlockSettings(
                                snapshot,
                                latestSitePermissions.value,
                                pageUrl,
                            )
                        if (blocking.anyActive) {
                            if (blocking.paywallBypass) {
                                val headers =
                                    snapshot.paywallHeadersFor(reqUrl, paywallBypass = true)
                                val blockInline =
                                    snapshot.paywallShouldBlockInlineScripts(
                                        reqUrl,
                                        paywallBypass = true,
                                    )
                                if (headers.isNotEmpty() || blockInline) {
                                    val stripCookies =
                                        snapshot.paywallShouldStripCookies(
                                            reqUrl,
                                            paywallBypass = true,
                                        )
                                    paywallDocumentInterceptor
                                        .intercept(req, headers, stripCookies, blockInline)
                                        ?.let { return it }
                                }
                            }
                            val type = inferRequestType(reqUrl, req.requestHeaders)
                            if (
                                snapshot.shouldBlock(
                                    reqUrl,
                                    pageUrl,
                                    type,
                                    adBlock = blocking.adBlock,
                                    cookieAutoAccept = blocking.cookieAutoAccept,
                                    paywallBypass = blocking.paywallBypass,
                                )
                            ) {
                                return blockedResourceResponse()
                            }
                        }
                        // Remember HLS/DASH/progressive media requests from this tab (including
                        // cross-origin iframes) so a long-press on a video can play the stream natively.
                        val requestHeaders = req.requestHeaders
                        if (MediaStreamDetector.classifyRequest(reqUrl, requestHeaders) != null) {
                            latestOnMediaStreamDetected(tabId, reqUrl, requestHeaders)
                        }
                        return null
                    }

                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        if (url.isNullOrBlank()) return
                        ownerWebView.topPageUrl = url
                        if (url.startsWith("http", ignoreCase = true)) {
                            applyPaywallUserAgent(ownerWebView, paywallHeadersForUrl(url))
                        }
                        latestOnPageStarted(
                            tabId,
                            url,
                            view?.canGoBack() == true,
                            view?.canGoForward() == true,
                        )
                    }

                    override fun doUpdateVisitedHistory(
                        view: WebView?,
                        url: String?,
                        isReload: Boolean,
                    ) {
                        latestOnHistoryChanged(
                            tabId,
                            view?.canGoBack() == true,
                            view?.canGoForward() == true,
                        )
                        if (view != null && !url.isNullOrBlank()) {
                            ownerWebView.topPageUrl = url
                            mainHandler.postDelayed(
                                {
                                    if (view.url == url) {
                                        view.evaluateJavascript(WebPageScripts.DETECT_FIXED_HEIGHT_JS) { raw ->
                                            latestOnFixedHeightDetected(tabId, raw)
                                        }
                                    }
                                },
                                400L,
                            )
                        }
                    }

                    override fun onPageCommitVisible(view: WebView?, url: String?) {
                        if (view != null && !url.isNullOrBlank()) {
                            applyAdBlockToPage(
                                view,
                                url,
                                adBlocker,
                                latestSitePermissions.value,
                            )
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (view == null || url.isNullOrBlank()) return
                        latestOnPageFinished(
                            tabId,
                            url,
                            view.title,
                            view.canGoBack(),
                            view.canGoForward(),
                        )
                        applyAdBlockToPage(view, url, adBlocker, latestSitePermissions.value)
                        view.evaluateJavascript(WebPageScripts.EXTRACT_METADATA_AND_COLOR_JS) { raw ->
                            latestOnMetadataExtracted(tabId, url, raw)
                        }
                        mainHandler.postDelayed(
                            {
                                if (view.url == url) {
                                    view.evaluateJavascript(WebPageScripts.DETECT_FIXED_HEIGHT_JS) { raw ->
                                        latestOnFixedHeightDetected(tabId, raw)
                                    }
                                }
                            },
                            650L,
                        )
                        mainHandler.postDelayed(
                            {
                                if (view.url == url) {
                                    view.evaluateJavascript(WebPageScripts.DETECT_FIXED_HEIGHT_JS) { raw ->
                                        latestOnFixedHeightDetected(tabId, raw)
                                    }
                                }
                            },
                            1600L,
                        )
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?,
                    ) {
                        if (request?.isForMainFrame == true) {
                            latestOnPageError(tabId, error?.description?.toString())
                        }
                    }
                }
        }
    }

    // Handle queued imperative WebView commands.
    LaunchedEffect(commands) {
        val next = commands.firstOrNull() ?: return@LaunchedEffect
        when (next) {
            is WebCommand.LoadUrl -> {
                if (UrlUtils.isSafeHttpUrl(next.url)) {
                    val wv = webViewPool[next.tabId]
                    if (wv != null && lastRequestedUrls[next.tabId] != next.url && wv.url != next.url) {
                        lastRequestedUrls[next.tabId] = next.url
                        loadUrlWithPaywallHeaders(wv, next.url)
                    }
                }
                onConsumeCommand(next)
            }

            is WebCommand.GoBack -> {
                webViewPool[next.tabId]?.let { if (it.canGoBack()) it.goBack() }
                onConsumeCommand(next)
            }

            is WebCommand.GoForward -> {
                webViewPool[next.tabId]?.let { if (it.canGoForward()) it.goForward() }
                onConsumeCommand(next)
            }

            is WebCommand.Reload -> {
                webViewPool[next.tabId]?.reload()
                onConsumeCommand(next)
            }

            is WebCommand.ExtractArticle -> {
                val wv = webViewPool[next.tabId]
                val currentUrl = wv?.url.orEmpty()
                if (wv != null) {
                    wv.evaluateJavascript(WebPageScripts.EXTRACT_ARTICLE_JS) { raw ->
                        latestOnArticleExtracted(currentUrl, raw)
                    }
                } else {
                    latestOnArticleExtracted(currentUrl, null)
                }
                onConsumeCommand(next)
            }

            is WebCommand.DestroyTab -> {
                webViewPool.remove(next.tabId)?.let { wv ->
                    (wv.parent as? ViewGroup)?.removeView(wv)
                    wv.onPause()
                    wv.loadUrl("about:blank")
                    wv.stopLoading()
                    wv.destroy()
                }
                lastColorSampleTime.remove(next.tabId)
                lastRequestedUrls.remove(next.tabId)
                onConsumeCommand(next)
            }

            is WebCommand.ClearSiteData -> {
                clearSiteDataForOrigin(webViewPool[next.tabId], next.origin)
                onConsumeCommand(next)
            }

            is WebCommand.ClearAppCache -> {
                webViewPool.values.forEach { wv ->
                    runCatching { wv.clearCache(true) }
                }
                onConsumeCommand(next)
            }

            is WebCommand.ClearHistory -> {
                webViewPool.values.forEach { wv ->
                    runCatching { wv.clearHistory() }
                }
                onConsumeCommand(next)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            latestFullscreenController.value?.hide()
            mainHandler.removeCallbacksAndMessages(null)
            webViewPool.values.forEach { wv ->
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.onPause()
                wv.loadUrl("about:blank")
                wv.stopLoading()
                wv.destroy()
            }
            webViewPool.clear()
            lastRequestedUrls.clear()
        }
    }

    LaunchedEffect(activeTabId, pagerState.currentPage, suspendBackgroundWebViews, tabs) {
        val currentActiveId = activeTabId ?: tabs.getOrNull(pagerState.currentPage)?.id
        webViewPool.forEach { (tabId, wv) ->
            if (!suspendBackgroundWebViews && tabId == currentActiveId) {
                wv.onResume()
            } else {
                wv.onPause()
            }
        }
    }

    HorizontalPager(
        state = pagerState,
        userScrollEnabled = false,
        beyondViewportPageCount = 1,
        pageSpacing = 12.dp,
        key = { index -> tabs.getOrNull(index)?.id ?: "page_$index" },
        modifier = modifier.fillMaxSize().clipToBounds(),
    ) { pageIndex ->
        val tab = tabs.getOrNull(pageIndex) ?: return@HorizontalPager

        Column(modifier = Modifier.fillMaxSize().clipToBounds()) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        FrameLayout(context).apply { clipChildren = true }
                    },
                    update = { container ->
                        val webView =
                            webViewPool.getOrPut(tab.id) {
                                createConfiguredWebView(container.context, tab.id).also { created ->
                                    if (UrlUtils.isSafeHttpUrl(tab.url)) {
                                        lastRequestedUrls[tab.id] = tab.url
                                        loadUrlWithPaywallHeaders(created, tab.url)
                                    }
                                }
                            }

                        if (webView.parent !== container) {
                            (webView.parent as? ViewGroup)?.removeView(webView)
                            container.removeAllViews()
                            container.addView(webView)
                        }
                        val isCurrentVisiblePage =
                            !suspendBackgroundWebViews &&
                                (if (activeTabId != null) tab.id == activeTabId else pageIndex == pagerState.currentPage)
                        webView.isImeOpen = isCurrentVisiblePage && isImeOpen
                        if (isCurrentVisiblePage) {
                            webView.onResume()
                        } else {
                            webView.onPause()
                        }
                        webView.visibility = View.VISIBLE

                        if (
                            UrlUtils.isSafeHttpUrl(tab.url) &&
                                lastRequestedUrls[tab.id] != tab.url &&
                                webView.url.isNullOrBlank() &&
                                webView.progress == 0
                        ) {
                            lastRequestedUrls[tab.id] = tab.url
                            loadUrlWithPaywallHeaders(webView, tab.url)
                        }
                    },
                    onRelease = { container ->
                        // Pause and detach from recycled pager slot without destroying the pooled WebView.
                        (container.getChildAt(0) as? GlideWebView)?.onPause()
                        container.removeAllViews()
                    },
                )

                // Per-page error overlay slides cleanly with its tab.
                if (tab.errorMessage != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WifiOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(40.dp),
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = stringResource(R.string.error_page_title),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = tab.errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            FilledTonalButton(
                                onClick = { onRetryTab(tab.id) },
                                modifier = Modifier.testTag("error_retry_button"),
                            ) {
                                Text(text = stringResource(R.string.error_page_retry))
                            }
                        }
                    }
                }

                // Per-page hairline loading bar flush with the top edge.
                if (tab.isLoading && tab.progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { tab.progress / 100f },
                        modifier = Modifier.fillMaxWidth().height(2.5.dp).align(Alignment.TopCenter),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.Transparent,
                    )
                }
            }
        }
    }
}

/** Starts a system download that saves the file to the public Downloads folder. */
@Suppress("DEPRECATION")
private fun enqueueDownload(
    context: Context,
    url: String,
    userAgent: String?,
    referer: String?,
    contentDisposition: String?,
    mimeType: String?,
) {
    val uri = runCatching { Uri.parse(url) }.getOrNull()
    val scheme = uri?.scheme?.lowercase()
    if (uri == null || (scheme != "http" && scheme != "https")) {
        showDownloadToast(context, R.string.download_failed)
        return
    }
    val manager =
        context.applicationContext.getSystemService(Context.DOWNLOAD_SERVICE) as?
            DownloadManager
    if (manager == null) {
        showDownloadToast(context, R.string.download_failed)
        return
    }
    val fileName = resolveDownloadFileName(url, contentDisposition, mimeType)
    val request =
        DownloadManager.Request(uri)
            .setTitle(fileName)
            .setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
            )
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
    val normalizedMime = mimeType?.substringBefore(';')?.trim().orEmpty()
    if (normalizedMime.isNotEmpty() && normalizedMime != "application/octet-stream") {
        request.setMimeType(normalizedMime)
    }
    if (!userAgent.isNullOrBlank()) {
        request.addRequestHeader("User-Agent", userAgent)
    }
    if (!referer.isNullOrBlank() && referer != url) {
        request.addRequestHeader("Referer", referer)
    }
    val cookies = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
    if (!cookies.isNullOrBlank()) {
        request.addRequestHeader("Cookie", cookies)
    }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        request.allowScanningByMediaScanner()
    }
    val started =
        runCatching { manager.enqueue(request) }.isSuccess
    showDownloadToast(
        context,
        if (started) R.string.download_started else R.string.download_failed,
    )
}

private fun showDownloadToast(context: Context, messageRes: Int) {
    Toast.makeText(context.applicationContext, messageRes, Toast.LENGTH_SHORT).show()
}

private fun resolveDownloadFileName(
    url: String,
    contentDisposition: String?,
    mimeType: String?,
): String {
    val fromHeader = parseContentDispositionFileName(contentDisposition)
    val fromUrl = runCatching { Uri.parse(url).lastPathSegment }.getOrNull()
    val candidate = sanitizeDownloadFileName(fromHeader ?: fromUrl.orEmpty())
    if (!candidate.contains('.')) {
        val extension =
            mimeType
                ?.substringBefore(';')
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
        if (!extension.isNullOrBlank()) {
            return "$candidate.$extension"
        }
    }
    return candidate
}

private fun parseContentDispositionFileName(header: String?): String? {
    if (header.isNullOrBlank()) return null
    val encoded =
        Regex("""filename\*\s*=\s*[^']*'[^']*'([^;]+)""", RegexOption.IGNORE_CASE)
            .find(header)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.trim('"')
    if (!encoded.isNullOrBlank()) {
        val decoded = runCatching { Uri.decode(encoded) }.getOrDefault(encoded)
        if (decoded.isNotBlank()) return decoded
    }
    val quoted =
        Regex("""filename\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
            .find(header)
            ?.groupValues
            ?.getOrNull(1)
    if (!quoted.isNullOrBlank()) return quoted
    return Regex("""filename\s*=\s*([^;]+)""", RegexOption.IGNORE_CASE)
        .find(header)
        ?.groupValues
        ?.getOrNull(1)
        ?.trim()
        ?.trim('"')
        ?.takeIf { it.isNotBlank() }
}

private fun sanitizeDownloadFileName(raw: String): String {
    var name =
        raw.substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_")
            .trim()
            .trim('.')
    if (name.isEmpty()) name = "download"
    if (name.length > 120) {
        val dot = name.lastIndexOf('.')
        val extension = if (dot in 1..10) name.substring(dot) else ""
        name = name.take(120 - extension.length) + extension
    }
    return name
}

private fun blockedResourceResponse(): WebResourceResponse =
    WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

private data class EffectiveBlocking(
    val adBlock: Boolean,
    val cookieAutoAccept: Boolean,
    val paywallBypass: Boolean,
) {
    val anyActive: Boolean
        get() = adBlock || cookieAutoAccept || paywallBypass
}

/** Resolves global blocking settings with any per-site overrides for the page origin. */
private fun effectiveAdBlockSettings(
    snapshot: AdBlockSnapshot,
    sitePermissions: Map<String, SitePermissions>,
    pageUrl: String?,
): EffectiveBlocking {
    val origin = UrlUtils.extractOrigin(pageUrl)
    val site = origin?.let { sitePermissions[it] }
    return EffectiveBlocking(
        adBlock = site?.blockAds ?: snapshot.adBlockEnabled,
        cookieAutoAccept = site?.cookieAutoAccept ?: snapshot.cookieAutoAcceptEnabled,
        paywallBypass = site?.paywallBypass ?: snapshot.paywallBypassEnabled,
    )
}

/** Injects element-hiding CSS, paywall rules, and the cookie banner auto-accept script. */
private fun applyAdBlockToPage(
    view: WebView,
    url: String,
    adBlocker: AdBlocker,
    sitePermissions: Map<String, SitePermissions>,
) {
    val snapshot = adBlocker.currentSnapshot()
    val blocking = effectiveAdBlockSettings(snapshot, sitePermissions, url)
    if (!blocking.anyActive) return
    val css =
        snapshot.cosmeticCss(
            url,
            adBlock = blocking.adBlock,
            cookieAutoAccept = blocking.cookieAutoAccept,
            paywallBypass = blocking.paywallBypass,
        )
    if (css.isNotEmpty()) {
        val js =
            "(function(){try{var id='glide-adblock-style';var s=document.getElementById(id);" +
                "if(!s){var p=document.head||document.documentElement;if(!p)return;" +
                "s=document.createElement('style');s.id=id;p.appendChild(s);}" +
                "s.textContent=" +
                JSONObject.quote(css) +
                ";}catch(e){}})();"
        view.evaluateJavascript(js, null)
    }
    if (blocking.paywallBypass) {
        snapshot
            .paywallScriptFor(
                url,
                runtimeForLocale = { locale ->
                    BypassPaywallsScripts.runtime(view.context, locale)
                },
                bridgeNonce = (view as? GlideWebView)?.paywallBridgeNonce,
                paywallBypass = true,
            )
            ?.let { script -> view.evaluateJavascript(script, null) }
        snapshot.paywallCookiePolicyFor(url, paywallBypass = true)?.let { policy ->
            schedulePaywallCookieCleanup(url, policy)
        }
    }
    if (
        snapshot.shouldAutoAcceptCookies(
            url,
            adBlock = blocking.adBlock,
            cookieAutoAccept = blocking.cookieAutoAccept,
        )
    ) {
        view.evaluateJavascript(CookieBannerScript.AUTO_ACCEPT_JS, null)
    }
}

/** BPC removes metered cookies after page load; repeat briefly because pages can set new ones. */
private fun schedulePaywallCookieCleanup(url: String, policy: PaywallCookiePolicy) {
    val origin = UrlUtils.extractOrigin(url) ?: return
    val handler = Handler(Looper.getMainLooper())
    for (pass in 0 until 5) {
        handler.postDelayed({ clearPaywallCookiesForOrigin(origin, policy) }, pass * 200L)
    }
}

private fun clearPaywallCookiesForOrigin(origin: String, policy: PaywallCookiePolicy) {
    val cookieManager = CookieManager.getInstance()
    val visibleNames =
        cookieManager
            .getCookie(origin)
            .orEmpty()
            .split(';')
            .mapNotNull { part ->
                part.substringBefore('=').trim().takeIf { it.isNotEmpty() }
            }
            .distinct()
    val names =
        (visibleNames + policy.explicitDropNames()).distinct().filter { policy.removes(it) }
    if (names.isEmpty()) return
    val host = Uri.parse(origin).host.orEmpty()
    if (host.isBlank()) return
    val parentHost = host.removePrefix("www.")
    val domains = listOf(host, ".$host", parentHost, ".$parentHost").distinct()
    for (name in names) {
        val expired = "$name=; Max-Age=0; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/"
        runCatching { cookieManager.setCookie(origin, expired) }
        for (domain in domains) {
            runCatching { cookieManager.setCookie(origin, "$expired; domain=$domain") }
        }
    }
    cookieManager.flush()
}

/**
 * Clears cookies and local site data for one origin, clears WebView's cached files,
 * and reloads the page so the change is reflected immediately.
 */
private fun clearSiteDataForOrigin(webView: GlideWebView?, origin: String) {
    val cookieManager = CookieManager.getInstance()
    val cookieNames =
        cookieManager
            .getCookie(origin)
            .orEmpty()
            .split(';')
            .mapNotNull { part ->
                part.substringBefore('=').trim().takeIf { it.isNotEmpty() }
            }
            .distinct()
    val host = Uri.parse(origin).host.orEmpty()
    val parentHost = host.removePrefix("www.")
    val domains =
        if (host.isBlank()) {
            emptyList()
        } else {
            listOf(host, ".$host", parentHost, ".$parentHost").distinct()
        }

    for (name in cookieNames) {
        val expired =
            "$name=; Max-Age=0; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/"
        runCatching { cookieManager.setCookie(origin, expired) }
        for (domain in domains) {
            runCatching { cookieManager.setCookie(origin, "$expired; domain=$domain") }
        }
    }
    cookieManager.flush()

    val webStorage = WebStorage.getInstance()
    webStorage.deleteOrigin(origin)
    webStorage.deleteOrigin("$origin/")

    // WebView has no per-origin cache clear, so cached files are cleared globally.
    webView?.clearCache(true)
    webView?.clearFormData()
    webView?.reload()
}
