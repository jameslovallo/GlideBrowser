package com.example.ui.browser.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.Rect
import android.media.MediaRouter
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toRect
import com.example.R
import com.example.ui.browser.DockedVideo
import com.example.web.UrlUtils
import com.example.web.WebPageScripts

/**
 * Full-screen video surface opened by pressing and holding a playing video.
 * Loads the full page in its own WebView, then styles the page's HTML5 video element
 * as a fixed, top z-indexed element with native controls for regular videos only.
 */
@Composable
fun DockedVideoPane(
    video: DockedVideo,
    isInPictureInPicture: Boolean,
    fillScreen: Boolean = false,
    onVideoBoundsChanged: (Rect) -> Unit,
    onCastClick: () -> Unit,
    onCloseClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isWirelessCastConnected = rememberWirelessCastConnected(context)
    val latestOnBoundsChanged by rememberUpdatedState(onVideoBoundsChanged)

    Box(
        modifier =
            modifier
                .background(Color.Black)
                .onGloballyPositioned { coords ->
                    val rect = coords.boundsInWindow().toAndroidRectF().toRect()
                    if (rect.width() > 0 && rect.height() > 0) {
                        latestOnBoundsChanged(rect)
                    }
                }
                .testTag("docked_video_pane"),
    ) {
        FullPageVideoWebView(
            video = video,
            useCover = fillScreen,
            modifier = Modifier.fillMaxSize(),
        )

        // Overlay buttons stay above the video; touches outside them go straight to the
        // page WebView so native video controls remain usable.
        if (!isInPictureInPicture) {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)
                            )
                        )
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Surface(
                    onClick = onCastClick,
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.56f),
                    modifier =
                        Modifier
                            .align(Alignment.TopStart)
                            .size(44.dp)
                            .testTag("video_cast_button"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector =
                                if (isWirelessCastConnected) Icons.Rounded.CastConnected
                                else Icons.Rounded.Cast,
                            contentDescription = stringResource(R.string.action_cast_video),
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                Surface(
                    onClick = onCloseClick,
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.56f),
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .size(44.dp)
                            .testTag("video_close_button"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_close_video),
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun FullPageVideoWebView(
    video: DockedVideo,
    useCover: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val targetUrl = video.pageUrl
    val startSeconds = if (video.isLive) 0.0 else (video.startPositionMs / 1000.0).coerceAtLeast(0.0)
    val useCoverState = rememberUpdatedState(useCover)

    val videoWebView =
        remember(video.id, targetUrl) {
            WebView(context).apply {
                layoutParams =
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                setBackgroundColor(AndroidColor.BLACK)
                overScrollMode = View.OVER_SCROLL_NEVER
                keepScreenOn = true
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    mediaPlaybackRequiresUserGesture = false
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(false)
                    setSupportZoom(false)
                    builtInZoomControls = false
                    displayZoomControls = false
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    cacheMode = WebSettings.LOAD_DEFAULT
                    if (!video.userAgent.isNullOrBlank()) {
                        userAgentString = video.userAgent
                    }
                }
                webChromeClient = WebChromeClient()
                webViewClient =
                    object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val scheme = request?.url?.scheme?.lowercase() ?: return true
                            return scheme != "http" && scheme != "https"
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (view == null) return
                            val script =
                                WebPageScripts.presentVideoFullscreenJs(
                                    startSeconds = startSeconds,
                                    isLive = video.isLive,
                                    useCover = useCoverState.value,
                                )
                            view.evaluateJavascript(script, null)
                            mainHandler.postDelayed(
                                {
                                    view.evaluateJavascript(
                                        WebPageScripts.presentVideoFullscreenJs(
                                            startSeconds = startSeconds,
                                            isLive = video.isLive,
                                            useCover = useCoverState.value,
                                        ),
                                        null,
                                    )
                                },
                                900L,
                            )
                            mainHandler.postDelayed(
                                {
                                    view.evaluateJavascript(
                                        WebPageScripts.presentVideoFullscreenJs(
                                            startSeconds = startSeconds,
                                            isLive = video.isLive,
                                            useCover = useCoverState.value,
                                        ),
                                        null,
                                    )
                                },
                                2200L,
                            )
                        }
                    }
                if (UrlUtils.isSafeHttpUrl(targetUrl)) {
                    loadUrl(targetUrl)
                }
            }
        }

    DisposableEffect(videoWebView) {
        onDispose {
            mainHandler.removeCallbacksAndMessages(null)
            (videoWebView.parent as? ViewGroup)?.removeView(videoWebView)
            videoWebView.onPause()
            videoWebView.loadUrl("about:blank")
            videoWebView.stopLoading()
            videoWebView.destroy()
        }
    }

    LaunchedEffect(videoWebView, useCover) {
        videoWebView.evaluateJavascript(WebPageScripts.setVideoObjectFitJs(useCover), null)
    }

    AndroidView(
        modifier = modifier,
        factory = { videoWebView },
        update = { },
    )
}

@Composable
private fun rememberWirelessCastConnected(context: Context): Boolean {
    var connected by remember { mutableStateOf(false) }

    DisposableEffect(context) {
        val router =
            try {
                context.getSystemService(Context.MEDIA_ROUTER_SERVICE) as? MediaRouter
            } catch (_: Exception) {
                null
            }

        fun checkConnected(): Boolean {
            if (router == null) return false
            return try {
                val route = router.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_VIDEO)
                route != null && route != router.defaultRoute
            } catch (_: Exception) {
                false
            }
        }

        connected = checkConnected()
        val callback =
            object : MediaRouter.SimpleCallback() {
                override fun onRouteSelected(router: MediaRouter?, type: Int, info: MediaRouter.RouteInfo?) {
                    connected = checkConnected()
                }

                override fun onRouteUnselected(router: MediaRouter?, type: Int, info: MediaRouter.RouteInfo?) {
                    connected = checkConnected()
                }

                override fun onRouteChanged(router: MediaRouter?, info: MediaRouter.RouteInfo?) {
                    connected = checkConnected()
                }
            }
        try {
            router?.addCallback(MediaRouter.ROUTE_TYPE_LIVE_VIDEO, callback)
        } catch (_: Exception) {
            // Ignore on devices restricting live video routing callback.
        }
        onDispose {
            try {
                router?.removeCallback(callback)
            } catch (_: Exception) {
            }
        }
    }

    return connected
}
