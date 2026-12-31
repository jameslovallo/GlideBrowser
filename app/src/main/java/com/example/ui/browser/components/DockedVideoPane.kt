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
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toRect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.ui.browser.DockedVideo
import com.example.ui.theme.GlideMotion
import com.example.web.UrlUtils
import com.example.web.WebPageScripts
import kotlinx.coroutines.delay

/**
 * Floating-docked video player placed above all tabs.
 * Uses Media3 ExoPlayer for direct progressive/HLS/DASH streams and falls back cleanly
 * to an isolated popout WebView for blob:/MSE/YouTube streams.
 */
@Composable
fun DockedVideoPane(
    video: DockedVideo,
    isInPictureInPicture: Boolean,
    onAspectRatioChanged: (videoId: String, width: Int, height: Int) -> Unit,
    onFallbackToWebView: (videoId: String) -> Unit,
    onVideoBoundsChanged: (Rect) -> Unit,
    onCastClick: () -> Unit,
    onCloseClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var showControls by remember(video.id) { mutableStateOf(false) }
    val isWirelessCastConnected = rememberWirelessCastConnected(context)

    LaunchedEffect(showControls, isInPictureInPicture) {
        if (showControls && !isInPictureInPicture) {
            delay(3500L)
            showControls = false
        }
    }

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
        if (!video.forceWebViewFallback && UrlUtils.isSafeHttpUrl(video.mediaUrl)) {
            ExoDockedVideoSurface(
                video = video,
                onAspectRatioChanged = onAspectRatioChanged,
                onPlaybackError = { onFallbackToWebView(video.id) },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            PopoutWebViewVideoSurface(
                video = video,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Tap surface toggles bottom overlay buttons without interfering with browser tabs below.
        if (!isInPictureInPicture) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .pointerInput(video.id) {
                            detectTapGestures { showControls = !showControls }
                        },
            )
        }

        // Tap-revealed overlay buttons: bottom-left Cast, bottom-right Close.
        AnimatedVisibility(
            visible = showControls && !isInPictureInPicture,
            enter = fadeIn(GlideMotion.effectsSpring()),
            exit = fadeOut(GlideMotion.effectsSpring()),
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f))
                            )
                        )
                        .padding(horizontal = 10.dp, vertical = 10.dp),
            ) {
                Surface(
                    onClick = {
                        showControls = true
                        onCastClick()
                    },
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.56f),
                    modifier =
                        Modifier
                            .align(Alignment.BottomStart)
                            .size(48.dp)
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
                            .align(Alignment.BottomEnd)
                            .size(48.dp)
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

@OptIn(UnstableApi::class)
@Composable
private fun ExoDockedVideoSurface(
    video: DockedVideo,
    onAspectRatioChanged: (videoId: String, width: Int, height: Int) -> Unit,
    onPlaybackError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val latestOnAspectRatioChanged by rememberUpdatedState(onAspectRatioChanged)
    val latestOnPlaybackError by rememberUpdatedState(onPlaybackError)

    val player =
        remember(video.id, video.mediaUrl) {
            val headers = buildMap {
                if (UrlUtils.isSafeHttpUrl(video.pageUrl)) {
                    put("Referer", video.pageUrl)
                }
                if (!video.cookieHeader.isNullOrBlank()) {
                    put("Cookie", video.cookieHeader)
                }
            }
            val dataSourceFactory =
                DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true)
                    .setUserAgent(video.userAgent ?: "GlideBrowser/1.0")
                    .setDefaultRequestProperties(headers)

            val audioAttributes =
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build()

            val metrics = context.resources.displayMetrics
            val screenLongEdge = maxOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(360)
            val maxW = if (video.maxVideoWidthPx > 0) video.maxVideoWidthPx else screenLongEdge
            val maxH = if (video.maxVideoHeightPx > 0) video.maxVideoHeightPx else screenLongEdge
            val isHlsStream = video.isHls || UrlUtils.isM3u8Url(video.mediaUrl)

            val mediaItemBuilder = MediaItem.Builder().setUri(video.mediaUrl)
            if (isHlsStream) {
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            }

            ExoPlayer.Builder(context)
                .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
                .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
                .build()
                .apply {
                    trackSelectionParameters =
                        trackSelectionParameters
                            .buildUpon()
                            .setViewportSize(metrics.widthPixels, metrics.heightPixels, true)
                            .setMaxVideoSize(maxW, maxH)
                            .build()
                    setMediaItem(mediaItemBuilder.build())
                    if (video.startPositionMs > 0L) {
                        seekTo(video.startPositionMs)
                    }
                    playWhenReady = true
                    prepare()
                }
        }

    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        latestOnAspectRatioChanged(video.id, videoSize.width, videoSize.height)
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    latestOnPlaybackError()
                }
            }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.stop()
            player.release()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PlayerView(ctx).apply {
                layoutParams =
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(AndroidColor.BLACK)
                keepScreenOn = true
                this.player = player
            }
        },
        update = { playerView ->
            if (playerView.player !== player) {
                playerView.player = player
            }
        },
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PopoutWebViewVideoSurface(
    video: DockedVideo,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val targetUrl = video.youtubeEmbedUrl ?: video.pageUrl
    val isYouTubeEmbed = video.youtubeEmbedUrl != null
    val startSeconds = (video.startPositionMs / 1000.0).coerceAtLeast(0.0)

    val popoutWebView =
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
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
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
                            if (view == null || isYouTubeEmbed) return
                            val isolate = WebPageScripts.isolateVideoJs(startSeconds)
                            view.evaluateJavascript(isolate, null)
                            mainHandler.postDelayed({ view.evaluateJavascript(isolate, null) }, 700L)
                            mainHandler.postDelayed({ view.evaluateJavascript(isolate, null) }, 1800L)
                        }
                    }
                if (UrlUtils.isSafeHttpUrl(targetUrl)) {
                    val headers =
                        if (isYouTubeEmbed) mapOf("Referer" to "https://www.youtube.com/")
                        else emptyMap()
                    loadUrl(targetUrl, headers)
                }
            }
        }

    DisposableEffect(popoutWebView) {
        onDispose {
            mainHandler.removeCallbacksAndMessages(null)
            (popoutWebView.parent as? ViewGroup)?.removeView(popoutWebView)
            popoutWebView.onPause()
            popoutWebView.loadUrl("about:blank")
            popoutWebView.stopLoading()
            popoutWebView.destroy()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { popoutWebView },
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
