package com.example.ui.browser

import android.app.Activity
import android.content.Intent
import android.graphics.Rect
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.browser.components.BrowserBottomSheetOverlay
import com.example.ui.browser.components.DockedVideoPane
import com.example.ui.browser.components.FloatingTabCapsuleDock
import com.example.ui.browser.components.GlideChromeMetrics
import com.example.ui.browser.components.ReadingModeOverlay
import com.example.ui.browser.components.SettingsPage
import com.example.ui.theme.GlideMotion
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun BrowserScreen(
    viewModel: BrowserViewModel,
    isInPictureInPicture: Boolean = false,
    onVideoBoundsChanged: (Rect) -> Unit = {},
    onCastVideo: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val commands by viewModel.commands.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val tabs = uiState.tabs
    val activeTab = uiState.activeTab
    val dockedVideo = uiState.dockedVideo
    val activeIndex =
        tabs.indexOfFirst { it.id == uiState.activeTabId }.coerceAtLeast(0)

    // Keep the last video object alive during shrink/fade exit animation.
    var lastRenderedVideo by remember { mutableStateOf<DockedVideo?>(null) }
    if (dockedVideo != null) {
        lastRenderedVideo = dockedVideo
    }

    val pagerState =
        rememberPagerState(
            initialPage = activeIndex,
            pageCount = { tabs.size },
        )

    val hasSnappedInitialPage = remember { mutableStateOf(false) }

    // Smoothly animate HorizontalPager whenever the active tab changes from UI actions.
    LaunchedEffect(activeIndex, tabs.size) {
        if (tabs.isEmpty()) return@LaunchedEffect
        val clamped = activeIndex.coerceIn(0, tabs.lastIndex)
        if (!hasSnappedInitialPage.value) {
            hasSnappedInitialPage.value = true
            pagerState.scrollToPage(clamped)
        } else if (pagerState.currentPage != clamped || pagerState.currentPageOffsetFraction != 0f) {
            pagerState.animateScrollToPage(
                page = clamped,
                animationSpec = GlideMotion.spatialFastSpring(),
            )
        }
    }

    val pagerProgress by remember(tabs.size) {
        derivedStateOf {
            if (tabs.isEmpty()) 0f
            else (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, tabs.lastIndex.toFloat())
        }
    }

    val surfaceColor = MaterialTheme.colorScheme.surface

    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = surfaceColor.luminance() > 0.5f
    }

    // Back navigation order: close sheet -> exit reading mode -> WebView history back.
    BackHandler(
        enabled =
            uiState.activeSheet !is ActiveSheet.None ||
                uiState.readingMode !is ReadingModeState.Hidden ||
                activeTab?.canGoBack == true
    ) {
        when {
            uiState.activeSheet !is ActiveSheet.None -> viewModel.dismissSheet()
            uiState.readingMode !is ReadingModeState.Hidden -> viewModel.exitReadingMode()
            activeTab?.canGoBack == true -> viewModel.goBack(activeTab.id)
        }
    }

    val blockedSchemeText = stringResource(R.string.error_blocked_scheme)
    val castUnavailableText = stringResource(R.string.cast_unavailable)
    val shareChooserTitle = stringResource(R.string.share_chooser_title)
    val siteDataClearedText = stringResource(R.string.site_settings_site_data_cleared)

    LaunchedEffect(uiState.statusMessage) {
        val message =
            when (uiState.statusMessage) {
                "BLOCKED_SCHEME" -> blockedSchemeText
                "CAST_UNAVAILABLE" -> castUnavailableText
                "SITE_DATA_CLEARED" -> siteDataClearedText
                else -> null
            }
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearStatusMessage()
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(if (isInPictureInPicture && dockedVideo != null) Color.Black else surfaceColor)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Keep content clear of the system status bar without a dynamic color backdrop.
            if (!isInPictureInPicture) {
                Spacer(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBars)
                )
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
                val maxContentHeight = maxHeight

                Column(modifier = Modifier.fillMaxSize()) {
                    // Persistent video pane above ALL tabs, pushing the entire tab pager down.
                    AnimatedVisibility(
                        visible = dockedVideo != null,
                        enter =
                            expandVertically(
                                animationSpec = GlideMotion.spatialFastSpring(),
                                expandFrom = Alignment.Top,
                            ) + fadeIn(GlideMotion.effectsSpring()),
                        exit =
                            shrinkVertically(
                                animationSpec = GlideMotion.spatialFastSpring(),
                                shrinkTowards = Alignment.Top,
                            ) + fadeOut(GlideMotion.effectsSpring()),
                    ) {
                        val renderedVideo = dockedVideo ?: lastRenderedVideo
                        if (renderedVideo != null) {
                            Box(
                                modifier =
                                    if (isInPictureInPicture) {
                                        Modifier.fillMaxSize().background(Color.Black)
                                    } else {
                                        Modifier.fillMaxWidth().background(Color.Black)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                DockedVideoPane(
                                    video = renderedVideo,
                                    isInPictureInPicture = isInPictureInPicture,
                                    onAspectRatioChanged = viewModel::updateDockedVideoAspectRatio,
                                    onFallbackToWebView = viewModel::fallbackDockedVideoToWebView,
                                    onVideoBoundsChanged = onVideoBoundsChanged,
                                    onCastClick = onCastVideo,
                                    onCloseClick = viewModel::closeDockedVideo,
                                    modifier =
                                        if (isInPictureInPicture) {
                                            Modifier.fillMaxSize()
                                        } else {
                                            Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = (maxContentHeight * 0.62f).coerceAtLeast(180.dp))
                                                .aspectRatio(
                                                    ratio = renderedVideo.safePipAspectRatio,
                                                    matchHeightConstraintsFirst = true,
                                                )
                                        },
                                )
                            }
                        }
                    }

                    // Main full-bleed viewport area hosting the linked tab pager (kept alive in PiP).
                    Box(
                        modifier =
                            if (isInPictureInPicture) {
                                Modifier.size(0.dp)
                            } else {
                                Modifier.fillMaxWidth().weight(1f)
                            }
                    ) {
                        if (tabs.isNotEmpty()) {
                            GlideWebViewPager(
                                tabs = tabs,
                                pagerState = pagerState,
                                commands = commands,
                                onConsumeCommand = viewModel::consumeCommand,
                                onRetryTab = viewModel::reload,
                                onPageStarted = viewModel::onPageStarted,
                                onPageFinished = viewModel::onPageFinished,
                                onProgressChanged = viewModel::onProgressChanged,
                                onTitleChanged = viewModel::onTitleChanged,
                                onHistoryChanged = viewModel::onHistoryChanged,
                                onFaviconReceived = viewModel::onChromeFaviconReceived,
                                onMetadataExtracted = viewModel::onMetadataExtracted,
                                onNavColorExtracted = viewModel::onNavColorExtracted,
                                onFixedHeightDetected = viewModel::onFixedHeightDetected,
                                onArticleExtracted = viewModel::onArticleExtracted,
                                onPageError = viewModel::onPageError,
                                onScrollChanged = viewModel::onWebScrollChanged,
                                onPullProgress = viewModel::onPullProgress,
                                onPullRefresh = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.triggerPullToRefresh()
                                },
                                sitePermissions = uiState.sitePermissions,
                                onPlayingVideoLongPressed = { tabId, rawJson, cookieHeader, userAgent, interceptedM3u8Urls ->
                                    val metrics = context.resources.displayMetrics
                                    viewModel.onPlayingVideoLongPressed(
                                        tabId = tabId,
                                        rawJsResult = rawJson,
                                        cookieHeader = cookieHeader,
                                        userAgent = userAgent,
                                        interceptedM3u8Urls = interceptedM3u8Urls,
                                        targetWidthPx = metrics.widthPixels,
                                        targetHeightPx = metrics.heightPixels,
                                    )
                                },
                                suspendBackgroundWebViews = isInPictureInPicture,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        if (!isInPictureInPicture) {
                            // Pull-to-refresh circular M3 indicator driven by top-edge overscroll pull.
                            PullToRefreshBadge(
                                pullProgress = uiState.pullProgress,
                                isRefreshing = uiState.isRefreshing,
                                modifier = Modifier.align(Alignment.TopCenter),
                            )

                            // Reading mode distraction-free overlay.
                            ReadingModeOverlay(
                                state = uiState.readingMode,
                                fontScale = uiState.readingFontScale,
                                onExit = viewModel::exitReadingMode,
                                onDecreaseFont = { viewModel.adjustReadingFontScale(-0.1f) },
                                onIncreaseFont = { viewModel.adjustReadingFontScale(0.1f) },
                            )
                        }
                    }
                }
            }
        }

        if (!isInPictureInPicture) {
            // Scrim & behind-the-capsule Tab Actions sheet.
            BrowserBottomSheetOverlay(
                activeSheet = uiState.activeSheet,
                tabs = tabs,
                favoriteUrls = uiState.favoriteUrls,
                sitePermissions = uiState.sitePermissions,
                onDismiss = viewModel::dismissSheet,
                onBack = viewModel::goBack,
                onForward = viewModel::goForward,
                onToggleFavorite = viewModel::toggleFavorite,
                onShare = { tab ->
                    viewModel.dismissSheet()
                    val sendIntent =
                        Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, tab.title)
                            putExtra(Intent.EXTRA_TEXT, tab.url)
                        }
                    context.startActivity(Intent.createChooser(sendIntent, shareChooserTitle))
                },
                onOpenReadingMode = viewModel::requestReadingMode,
                onCloseTab = viewModel::closeTab,
                onOpenSiteSettings = viewModel::openSiteSettings,
                onBackToTabActions = viewModel::openTabActions,
                onSetSitePermission = viewModel::setSitePermission,
                onClearSiteData = viewModel::clearSiteData,
            )

            // Snackbar positioned cleanly above the floating capsule dock.
            SnackbarHost(
                hostState = snackbarHostState,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(
                            bottom =
                                GlideChromeMetrics.BottomMargin +
                                    GlideChromeMetrics.CapsuleHeight +
                                    16.dp
                        ),
            )

            // Floating Tab Capsule / URL Bar + Plus/Close Button rendered ABOVE the scrim and tab sheet.
            if (uiState.isInitialized) {
                val urlSheet = uiState.activeSheet as? ActiveSheet.NewTabUrl
                FloatingTabCapsuleDock(
                    tabs = tabs,
                    activeTabId = uiState.activeTabId.orEmpty(),
                    pagerProgress = pagerProgress,
                    favorites = uiState.favorites,
                    favoriteIcons = uiState.favoriteIcons,
                    isVisible =
                        uiState.isBottomChromeVisible ||
                            uiState.activeSheet !is ActiveSheet.None ||
                            activeTab == null ||
                            activeTab.isFixedHeight,
                    showCapsule = activeTab != null,
                    isUrlSheetOpen = urlSheet != null,
                    urlInitialText = urlSheet?.initialText.orEmpty(),
                    onTabClick = viewModel::selectTab,
                    onTabLongPress = viewModel::openUrlForTab,
                    onCapsuleDragDelta = { deltaPx, slotWidthPx ->
                        // Scrub the webpage HorizontalPager in 1:1 lockstep with the capsule slot width.
                        if (tabs.size > 1) {
                            val pageStridePx =
                                (pagerState.layoutInfo.pageSize + pagerState.layoutInfo.pageSpacing)
                                    .toFloat()
                                    .coerceAtLeast(1f)
                            val ratio = pageStridePx / slotWidthPx.coerceAtLeast(1f)
                            pagerState.dispatchRawDelta(deltaPx * ratio)
                        }
                    },
                    onCapsuleDragStopped = {
                        if (tabs.size > 1) {
                            val target =
                                (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                                    .roundToInt()
                                    .coerceIn(0, tabs.lastIndex)
                            val targetTabId = tabs[target].id
                            if (targetTabId != uiState.activeTabId) {
                                viewModel.selectTab(targetTabId)
                            } else {
                                coroutineScope.launch {
                                    pagerState.animateScrollToPage(
                                        page = target,
                                        animationSpec = GlideMotion.spatialFastSpring(),
                                    )
                                }
                            }
                        }
                    },
                    onPlusButtonClick = viewModel::toggleUrlSheet,
                    onPlusButtonLongClick = viewModel::openSettings,
                    onSubmitAddress = { raw -> viewModel.submitAddress(raw) },
                    onOpenFavorite = { fav -> viewModel.openFavorite(fav.url, fav.title) },
                    onRenameFavorite = viewModel::renameFavorite,
                    onRemoveFavorite = viewModel::removeFavorite,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )

                // Full-screen Settings page opened by tapping and holding the new tab button.
                AnimatedVisibility(
                    visible = uiState.activeSheet is ActiveSheet.Settings,
                    enter =
                        slideInVertically(
                            animationSpec = GlideMotion.offsetSpring(),
                            initialOffsetY = { it },
                        ) + fadeIn(GlideMotion.effectsSpring()),
                    exit =
                        slideOutVertically(
                            animationSpec = GlideMotion.offsetSpring(),
                            targetOffsetY = { it },
                        ) + fadeOut(GlideMotion.effectsSpring()),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    SettingsPage(
                        state = uiState.adBlock,
                        onBack = viewModel::dismissSheet,
                        onAdBlockEnabledChange = viewModel::setAdBlockEnabled,
                        onCookieAutoAcceptChange = viewModel::setCookieAutoAccept,
                        onAutoUpdateChange = viewModel::setAdAutoUpdate,
                        onUpdateIntervalChange = viewModel::setAdUpdateIntervalHours,
                        onUpdateNow = viewModel::updateAdFiltersNow,
                    )
                }
            }
        }
    }
}

@Composable
private fun PullToRefreshBadge(
    pullProgress: Float,
    isRefreshing: Boolean,
    modifier: Modifier = Modifier,
) {
    val visible = pullProgress > 0.05f || isRefreshing
    val animatedOffset by animateFloatAsState(
        targetValue =
            when {
                isRefreshing -> 64f
                pullProgress > 0f -> (pullProgress.coerceAtMost(1.3f) * 68f) - 20f
                else -> -64f
            },
        animationSpec = GlideMotion.spatialFastSpring(),
        label = "pullOffset",
    )
    val animatedAlpha by animateFloatAsState(
        targetValue = if (visible) (if (isRefreshing) 1f else pullProgress.coerceIn(0f, 1f)) else 0f,
        animationSpec = GlideMotion.effectsSpring(),
        label = "pullAlpha",
    )

    if (visible || animatedAlpha > 0.01f) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 4.dp,
            shadowElevation = 6.dp,
            modifier =
                modifier
                    .graphicsLayer {
                        translationY = animatedOffset * density
                        alpha = animatedAlpha
                        val scale =
                            if (isRefreshing) 1f
                            else (0.72f + 0.28f * pullProgress.coerceIn(0f, 1f))
                        scaleX = scale
                        scaleY = scale
                    }
                    .size(44.dp)
                    .testTag("pull_to_refresh_indicator"),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (isRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.pull_to_refresh_desc),
                        tint =
                            if (pullProgress >= 1f) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp).rotate(pullProgress * 240f),
                    )
                }
            }
        }
    }
}
