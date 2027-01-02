package com.example.ui.browser

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.SitePermissions
import com.example.ui.browser.components.BrowserBottomSheetOverlay
import com.example.ui.browser.components.DockedVideoPane
import com.example.ui.browser.components.FloatingTabCapsuleDock
import com.example.ui.browser.components.GlideChromeMetrics
import com.example.ui.browser.components.ReadingModeOverlay
import com.example.ui.browser.components.SettingsPage
import com.example.ui.browser.components.SiteSettingsPage
import com.example.ui.theme.GlideMotion
import com.example.web.UrlUtils
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun BrowserScreen(
    viewModel: BrowserViewModel,
    isInPictureInPicture: Boolean = false,
    onVideoBoundsChanged: (Rect) -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val commands by viewModel.commands.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val fullscreenController = remember(context) { WebFullscreenController(context) }
    val isWebFullscreen = fullscreenController.isFullscreen

    val tabs = uiState.tabs
    val activeTab = uiState.activeTab
    val activeSheet = uiState.activeSheet
    val dockedVideo = uiState.dockedVideo
    val activeIndex =
        tabs.indexOfFirst { it.id == uiState.activeTabId }.coerceAtLeast(0)
    val isLandscapeScreen =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    // Any docked video fills the whole screen once the device is turned to landscape.
    val isFullscreenVideo =
        dockedVideo != null && !isInPictureInPicture && isLandscapeScreen

    // Keep the last video object alive during shrink/fade exit animation.
    var lastRenderedVideo by remember { mutableStateOf<DockedVideo?>(null) }
    if (dockedVideo != null) {
        lastRenderedVideo = dockedVideo
    }
    // Keep the site settings page populated while it slides out.
    var lastSiteSettingsTabId by remember { mutableStateOf<String?>(null) }

    val pagerState =
        rememberPagerState(
            initialPage = activeIndex,
            pageCount = { tabs.size },
        )

    val hasSnappedInitialPage = remember { mutableStateOf(false) }
    val previousTabCount = remember { mutableIntStateOf(tabs.size) }
    val previousActiveTabId = remember { mutableStateOf(uiState.activeTabId) }
    val tabSettleSpring = remember {
        spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 550f,
        )
    }

    // Snap immediately when tabs are closed/removed so no inactive tab flashes past,
    // and settle without overshoot when switching between tabs.
    LaunchedEffect(activeIndex, tabs.size, uiState.activeTabId) {
        if (tabs.isEmpty()) {
            previousTabCount.intValue = 0
            previousActiveTabId.value = uiState.activeTabId
            return@LaunchedEffect
        }
        val clamped = activeIndex.coerceIn(0, tabs.lastIndex)
        val tabWasClosed = tabs.size < previousTabCount.intValue
        val sameTabShifted =
            uiState.activeTabId != null &&
                uiState.activeTabId == previousActiveTabId.value &&
                tabs.size != previousTabCount.intValue

        if (!hasSnappedInitialPage.value || tabWasClosed || sameTabShifted || tabs.size == 1) {
            hasSnappedInitialPage.value = true
            pagerState.scrollToPage(clamped)
        } else if (pagerState.currentPage != clamped || pagerState.currentPageOffsetFraction != 0f) {
            pagerState.animateScrollToPage(
                page = clamped,
                animationSpec = tabSettleSpring,
            )
        }
        previousTabCount.intValue = tabs.size
        previousActiveTabId.value = uiState.activeTabId
    }

    val pagerProgress by remember(tabs.size, activeIndex) {
        derivedStateOf {
            when {
                tabs.isEmpty() -> 0f
                tabs.size == 1 -> 0f
                tabs.size < previousTabCount.intValue -> activeIndex.toFloat()
                else ->
                    (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                        .coerceIn(0f, tabs.lastIndex.toFloat())
            }
        }
    }

    val surfaceColor = MaterialTheme.colorScheme.surface

    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = surfaceColor.luminance() > 0.5f
    }

    // Full-screen docked video hides both system bars until the user leaves it (or swipes).
    DisposableEffect(isFullscreenVideo) {
        val window = (view.context as? Activity)?.window
        if (window == null || !isFullscreenVideo) {
            onDispose {}
        } else {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
        }
    }

    // Back navigation order: close video -> close sheet -> exit reading mode -> WebView history back.
    BackHandler(
        enabled =
            isWebFullscreen ||
                dockedVideo != null ||
                activeSheet !is ActiveSheet.None ||
                uiState.readingMode !is ReadingModeState.Hidden ||
                activeTab?.canGoBack == true
    ) {
        when {
            isWebFullscreen -> fullscreenController.hide()
            dockedVideo != null -> viewModel.closeDockedVideo()
            activeSheet is ActiveSheet.SiteSettings ->
                viewModel.openTabActions(activeSheet.tabId)
            activeSheet !is ActiveSheet.None -> viewModel.dismissSheet()
            uiState.readingMode !is ReadingModeState.Hidden -> viewModel.exitReadingMode()
            activeTab?.canGoBack == true -> viewModel.goBack(activeTab.id)
        }
    }

    val blockedSchemeText = stringResource(R.string.error_blocked_scheme)
    val noStreamText = stringResource(R.string.video_stream_not_found)
    val shareChooserTitle = stringResource(R.string.share_chooser_title)

    LaunchedEffect(uiState.statusMessage) {
        val message =
            when (uiState.statusMessage) {
                "BLOCKED_SCHEME" -> blockedSchemeText
                "NO_VIDEO_STREAM" -> noStreamText
                else -> null
            }
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearStatusMessage()
        }
    }

    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxSize()
                .background(if (isInPictureInPicture && dockedVideo != null) Color.Black else surfaceColor)
    ) {
        val renderedVideo = dockedVideo ?: lastRenderedVideo
        val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        // In portrait the pane keeps the video's aspect ratio: full width for landscape
        // videos, or a narrower centered pane for tall portrait videos.
        val portraitAspect =
            (dockedVideo?.aspectRatio ?: renderedVideo?.aspectRatio ?: (16f / 9f))
                .takeIf { it.isFinite() && it > 0f } ?: (16f / 9f)
        val portraitVideoHeight =
            dockedVideo?.let { (maxWidth / portraitAspect).coerceAtMost(maxHeight / 3f) } ?: 0.dp
        val portraitVideoWidth = (portraitVideoHeight * portraitAspect).coerceAtMost(maxWidth)
        val videoWidthTarget =
            when {
                isInPictureInPicture -> maxWidth
                dockedVideo == null -> 0.dp
                isFullscreenVideo -> maxWidth
                else -> portraitVideoWidth
            }
        val videoHeightTarget =
            when {
                isInPictureInPicture -> maxHeight
                dockedVideo == null -> 0.dp
                isFullscreenVideo -> maxHeight
                else -> portraitVideoHeight
            }
        val videoTopInsetTarget =
            if (dockedVideo != null && !isInPictureInPicture && !isFullscreenVideo) {
                statusBarTop
            } else {
                0.dp
            }
        val animatedVideoWidth =
            animateDpAsState(
                targetValue = videoWidthTarget,
                animationSpec = GlideMotion.spatialFastSpring(),
                label = "videoPaneWidth",
            ).value.coerceAtLeast(0.dp)
        val animatedVideoHeight =
            animateDpAsState(
                targetValue = videoHeightTarget,
                animationSpec = GlideMotion.spatialFastSpring(),
                label = "videoPaneHeight",
            ).value.coerceAtLeast(0.dp)
        val animatedVideoTopInset =
            animateDpAsState(
                targetValue = videoTopInsetTarget,
                animationSpec = GlideMotion.spatialFastSpring(),
                label = "videoPaneTopInset",
            ).value.coerceAtLeast(0.dp)

        val density = LocalDensity.current
        val imeInsets = WindowInsets.ime
        val navBarBottom =
            WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val isWebImeActive = !isInPictureInPicture && activeSheet is ActiveSheet.None
        val isPageKeyboardVisible by
            remember(isWebImeActive, density, imeInsets) {
                derivedStateOf { isWebImeActive && imeInsets.getBottom(density) > 0 }
            }
        val bottomBarInset =
            if (!isInPictureInPicture) {
                GlideChromeMetrics.BottomAppBarReservedHeight + navBarBottom
            } else {
                0.dp
            }
        val bottomBarWindowInsets = WindowInsets(bottom = bottomBarInset)
        val viewportBottomInsets =
            if (isWebImeActive) {
                imeInsets.union(bottomBarWindowInsets)
            } else {
                bottomBarWindowInsets
            }

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(viewportBottomInsets)
        ) {
            // Keep content clear of the system status bar without a dynamic color backdrop.
            if (!isInPictureInPicture) {
                Spacer(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBars)
                )
                // Reserve the split-out video pane's height so tabs sit below it.
                Spacer(modifier = Modifier.height(animatedVideoHeight))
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
                        activeTabId = uiState.activeTabId,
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
                        fullscreenController = fullscreenController,
                        onPlayingVideoLongPressed = { tabId, rawJson, userAgent ->
                            viewModel.onPlayingVideoLongPressed(
                                tabId = tabId,
                                rawJsResult = rawJson,
                                userAgent = userAgent,
                            )
                        },
                        onMediaStreamDetected = viewModel::onMediaStreamDetected,
                        suspendBackgroundWebViews = isInPictureInPicture,
                        isImeOpen = isPageKeyboardVisible,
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

        if (!isInPictureInPicture) {
            // Scrim & behind-the-capsule Tab Actions sheet.
            BrowserBottomSheetOverlay(
                activeSheet = activeSheet,
                tabs = tabs,
                favoriteUrls = uiState.favoriteUrls,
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
                onOpenSiteSettings = viewModel::openSiteSettings,
            )

            // Snackbar positioned cleanly above the floating capsule dock.
            SnackbarHost(
                hostState = snackbarHostState,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(
                            bottom = GlideChromeMetrics.BottomAppBarReservedHeight + 12.dp
                        ),
            )

            // Floating Tab Capsule / URL Bar + Plus/Close Button rendered ABOVE the scrim and tab sheet.
            if (uiState.isInitialized) {
                val urlSheet = activeSheet as? ActiveSheet.NewTabUrl
                val tabActionsTabId = (activeSheet as? ActiveSheet.TabActions)?.tabId
                val siteSettingsTabId = (activeSheet as? ActiveSheet.SiteSettings)?.tabId
                if (siteSettingsTabId != null) lastSiteSettingsTabId = siteSettingsTabId
                FloatingTabCapsuleDock(
                    tabs = tabs,
                    activeTabId = uiState.activeTabId.orEmpty(),
                    pagerProgress = pagerProgress,
                    favorites = uiState.favorites,
                    favoriteFolders = uiState.favoriteFolders,
                    favoriteIcons = uiState.favoriteIcons,
                    isVisible = true,
                    showCapsule = activeTab != null,
                    isUrlSheetOpen = urlSheet != null,
                    isSheetOpen = activeSheet is ActiveSheet.TabActions,
                    isTabActionsOpen = tabActionsTabId != null,
                    urlInitialText = urlSheet?.initialText.orEmpty(),
                    onTabClick = viewModel::selectTab,
                    onTabLongPress = viewModel::openUrlForTab,
                    onCapsuleDragDelta = { deltaPx, slotWidthPx ->
                        // Scrub the webpage HorizontalPager in 1:1 lockstep with the capsule slot width.
                        if (tabs.size > 1 && !isPageKeyboardVisible) {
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
                                        animationSpec = tabSettleSpring,
                                    )
                                }
                            }
                        }
                    },
                    onPlusButtonClick = viewModel::toggleUrlSheet,
                    onPlusButtonLongClick = viewModel::openSettings,
                    onCloseActionTab = { tabActionsTabId?.let(viewModel::closeTab) },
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
                        favorites = uiState.favorites,
                        favoriteFolders = uiState.favoriteFolders,
                        favoriteIcons = uiState.favoriteIcons,
                        onBack = viewModel::dismissSheet,
                        onAdBlockEnabledChange = viewModel::setAdBlockEnabled,
                        onCookieAutoAcceptChange = viewModel::setCookieAutoAccept,
                        onPaywallBypassChange = viewModel::setPaywallBypass,
                        onAutoUpdateChange = viewModel::setAdAutoUpdate,
                        onUpdateIntervalChange = viewModel::setAdUpdateIntervalHours,
                        onUpdateNow = viewModel::updateAdFiltersNow,
                        onFilterListEnabledChange = viewModel::setFilterListEnabled,
                        cacheSizeBytes = uiState.cacheSizeBytes,
                        onClearCache = viewModel::clearAppCache,
                        onClearHistory = viewModel::clearHistory,
                        onRenameFavorite = viewModel::renameFavorite,
                        onRemoveFavorite = viewModel::removeFavorite,
                        onReorderFavorites = viewModel::reorderFavorites,
                        onCreateFavoriteFolder = viewModel::createFavoriteFolder,
                        onRenameFavoriteFolder = viewModel::renameFavoriteFolder,
                        onDeleteFavoriteFolder = viewModel::deleteFavoriteFolder,
                        onReorderTopLevel = viewModel::reorderTopLevelFavorites,
                        onMoveFavoriteToFolder = viewModel::moveFavoriteToFolder,
                        onCreateFolderAndMoveFavorite = viewModel::createFolderAndMoveFavorite,
                    )
                }

                // Full-screen site settings page opened from the tab actions sheet.
                AnimatedVisibility(
                    visible = siteSettingsTabId != null,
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
                    val settingsTab =
                        tabs.firstOrNull { it.id == (siteSettingsTabId ?: lastSiteSettingsTabId) }
                    val origin = settingsTab?.let { UrlUtils.extractOrigin(it.url) }
                    if (settingsTab != null && origin != null) {
                        SiteSettingsPage(
                            tab = settingsTab,
                            origin = origin,
                            permissions = uiState.sitePermissions[origin] ?: SitePermissions(),
                            adBlock = uiState.adBlock,
                            onBackToTabActions = { viewModel.openTabActions(settingsTab.id) },
                            onBlockAdsChanged = { enabled ->
                                viewModel.setSiteBlockAds(origin, enabled)
                            },
                            onCookieAutoAcceptChanged = { enabled ->
                                viewModel.setSiteCookieAutoAccept(origin, enabled)
                            },
                            onPaywallBypassChanged = { enabled ->
                                viewModel.setSitePaywallBypass(origin, enabled)
                            },
                            onPermissionChanged = { permission, allowed ->
                                viewModel.setSitePermission(origin, permission, allowed)
                            },
                            onClearSiteData = { viewModel.clearSiteData(settingsTab.id) },
                        )
                    }
                }

            }
        }

        // Split-out video pane: sized to the video aspect ratio in portrait, and full-screen
        // edge-to-edge in landscape.
        if (
            renderedVideo != null &&
                (isInPictureInPicture || dockedVideo != null || animatedVideoHeight > 0.dp)
        ) {
            DockedVideoPane(
                video = renderedVideo,
                isInPictureInPicture = isInPictureInPicture,
                fillScreen = isFullscreenVideo,
                onVideoBoundsChanged = onVideoBoundsChanged,
                onVideoAspectRatioChanged = { ratio ->
                    viewModel.onDockedVideoAspectRatioChanged(renderedVideo.id, ratio)
                },
                onCloseClick = viewModel::closeDockedVideo,
                modifier =
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = animatedVideoTopInset)
                        .width(animatedVideoWidth)
                        .height(animatedVideoHeight),
            )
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
