package com.example.ui.browser.components

import android.graphics.Color as AndroidColor
import android.graphics.Rect
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toRect
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.MediaRouteButton
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.ui.browser.DockedVideo
import com.example.web.MediaStreamKind
import java.util.Locale

/**
 * Native video surface opened by pressing and holding a playing video. The detected stream
 * (HLS, DASH, or a progressive file) plays in a Media3 ExoPlayer with native controls, Cast
 * support, and no page UI.
 */
@Composable
fun DockedVideoPane(
    video: DockedVideo,
    isInPictureInPicture: Boolean,
    fillScreen: Boolean = false,
    onVideoBoundsChanged: (Rect) -> Unit,
    onVideoAspectRatioChanged: (Float) -> Unit,
    onCloseClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
        NativeVideoPlayer(
            video = video,
            streamUrl = video.streamUrl,
            isInPictureInPicture = isInPictureInPicture,
            fillScreen = fillScreen,
            onAspectRatioChanged = onVideoAspectRatioChanged,
            modifier = Modifier.fillMaxSize(),
        )

        // Overlay buttons stay above the video; touches outside them go straight to the
        // native player controls.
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
                // Media3 Cast button: opens the device picker and transfers playback to a
                // Cast receiver; it stays hidden when no Cast routes are available.
                Box(modifier = Modifier.align(Alignment.TopStart)) {
                    CompositionLocalProvider(LocalContentColor provides Color.White) {
                        MediaRouteButton(
                            modifier =
                                Modifier
                                    .size(44.dp)
                                    .background(Color.Black.copy(alpha = 0.56f), CircleShape)
                                    .testTag("video_cast_button"),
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

/**
 * Native playback for a detected stream. Uses Media3's CastPlayer (wrapping ExoPlayer as the
 * local player) so the same controls work locally and on a Cast receiver.
 */
@Composable
private fun NativeVideoPlayer(
    video: DockedVideo,
    streamUrl: String,
    isInPictureInPicture: Boolean,
    fillScreen: Boolean,
    onAspectRatioChanged: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val latestOnAspectRatioChanged by rememberUpdatedState(onAspectRatioChanged)
    var playbackFailed by remember(video.id) { mutableStateOf(false) }

    val activePlayer: Player =
        remember(video.id, streamUrl) {
            val headers = video.streamHeaders
            val userAgent =
                headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
            val extraHeaders = headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
            val httpDataSourceFactory =
                DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(15_000)
                    .setReadTimeoutMs(15_000)
                    .setDefaultRequestProperties(extraHeaders)
            if (!userAgent.isNullOrBlank()) {
                httpDataSourceFactory.setUserAgent(userAgent)
            }
            val audioAttributes =
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build()
            val exoPlayer =
                ExoPlayer.Builder(context)
                    .setAudioAttributes(audioAttributes, true)
                    .setMediaSourceFactory(
                        DefaultMediaSourceFactory(context)
                            .setDataSourceFactory(httpDataSourceFactory)
                    )
                    .build()
            // CastPlayer routes playback locally through ExoPlayer and transfers it to a Cast
            // receiver when a session is active. Fall back to plain ExoPlayer if Cast setup
            // is unavailable on this device.
            val player: Player =
                runCatching { CastPlayer.Builder(context).setLocalPlayer(exoPlayer).build() }
                    .getOrNull() ?: exoPlayer

            val itemBuilder =
                MediaItem.Builder()
                    .setUri(streamUrl)
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(video.title).build())
            when (video.streamKind) {
                MediaStreamKind.HLS -> itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
                MediaStreamKind.DASH -> itemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
                MediaStreamKind.PROGRESSIVE ->
                    progressiveMimeType(streamUrl)?.let { itemBuilder.setMimeType(it) }
                null -> Unit
            }
            player.setMediaItem(itemBuilder.build())
            if (!video.isLive && video.startPositionMs > 0L) {
                player.seekTo(video.startPositionMs)
            }
            player.playWhenReady = true
            player.prepare()
            player
        }

    DisposableEffect(activePlayer) {
        val listener =
            object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    playbackFailed = true
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        playbackFailed = false
                    }
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    val width = videoSize.width
                    val height = videoSize.height
                    if (width <= 0 || height <= 0) return
                    val pixelRatio = videoSize.pixelWidthHeightRatio.takeIf { it > 0f } ?: 1f
                    latestOnAspectRatioChanged((width * pixelRatio) / height.toFloat())
                }
            }
        activePlayer.addListener(listener)
        onDispose {
            activePlayer.removeListener(listener)
            activePlayer.release()
        }
    }

    Box(modifier = modifier.background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams =
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                    useController = true
                    controllerShowTimeoutMs = 3000
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(AndroidColor.BLACK)
                    setKeepContentOnPlayerReset(true)
                    keepScreenOn = true
                    player = activePlayer
                }
            },
            update = { view ->
                view.player = activePlayer
                view.useController = !isInPictureInPicture
                // In landscape full-screen, landscape videos zoom to cover the whole screen,
                // matching the previous cover behavior. Portrait videos keep fit and pillarbox.
                view.resizeMode =
                    if (fillScreen && video.aspectRatio > 1f) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
            },
        )

        if (playbackFailed) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                Text(
                    text = stringResource(R.string.video_playback_failed),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("video_playback_error"),
                )
            }
        }
    }
}

private fun progressiveMimeType(streamUrl: String): String? {
    val path = streamUrl.substringBefore('#').substringBefore('?').lowercase(Locale.ROOT)
    return when {
        path.endsWith(".mp4") || path.endsWith(".m4v") -> MimeTypes.VIDEO_MP4
        path.endsWith(".webm") -> MimeTypes.VIDEO_WEBM
        path.endsWith(".mkv") -> MimeTypes.VIDEO_MATROSKA
        path.endsWith(".mov") -> "video/quicktime"
        else -> null
    }
}
