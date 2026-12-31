package com.example.ui.browser.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.adblock.AdBlockUiState
import com.example.data.SitePermission
import com.example.data.SitePermissions
import com.example.ui.browser.ActiveSheet
import com.example.ui.browser.BrowserTab
import com.example.ui.theme.GlideMotion
import com.example.web.UrlUtils

/**
 * Overlay container hosting the modal scrim and the Tab Actions bottom sheet
 * rising smoothly from behind the floating tab capsule.
 */
@Composable
fun BrowserBottomSheetOverlay(
    activeSheet: ActiveSheet,
    tabs: List<BrowserTab>,
    favoriteUrls: Set<String>,
    sitePermissions: Map<String, SitePermissions>,
    adBlock: AdBlockUiState,
    onDismiss: () -> Unit,
    onBack: (String) -> Unit,
    onForward: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onShare: (BrowserTab) -> Unit,
    onOpenReadingMode: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onOpenSiteSettings: (String) -> Unit,
    onBackToTabActions: (String) -> Unit,
    onSetSitePermission: (String, SitePermission, Boolean) -> Unit,
    onSetSiteBlockAds: (String, Boolean) -> Unit,
    onSetSiteCookieAutoAccept: (String, Boolean) -> Unit,
    onClearSiteData: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isAnyOpen = activeSheet !is ActiveSheet.None && activeSheet !is ActiveSheet.Settings
    val capsuleClearanceBottom =
        GlideChromeMetrics.BottomMargin +
            GlideChromeMetrics.CapsuleHeight +
            GlideChromeMetrics.SheetClearanceAboveCapsule

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxSheetHeight = maxHeight * 0.84f

        // Animated scrim: tapping closes whichever modal is open cleanly.
        AnimatedVisibility(
            visible = isAnyOpen,
            enter = fadeIn(GlideMotion.effectsSpring()),
            exit = fadeOut(GlideMotion.effectsSpring()),
        ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
                        .testTag("sheet_scrim")
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss,
                        )
            )
        }

        // Tab Actions Sheet (triggered by long-pressing a tab; NO explicit close button).
        val actionsTab =
            (activeSheet as? ActiveSheet.TabActions)?.let { sheet ->
                tabs.firstOrNull { it.id == sheet.tabId }
            }
        AnimatedVisibility(
            visible = actionsTab != null,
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
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            if (actionsTab != null) {
                Surface(
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 2.dp,
                    shadowElevation = 8.dp,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                            .testTag("tab_actions_sheet"),
                ) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .windowInsetsPadding(WindowInsets.navigationBars)
                                .padding(
                                    top = 20.dp,
                                    bottom = capsuleClearanceBottom,
                                ),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        TabActionsHeader(
                            tab = actionsTab,
                            onSiteClick = { onOpenSiteSettings(actionsTab.id) },
                            siteClickEnabled = !actionsTab.isNewTab,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )

                        // Flat icon button toolbar: Back, Forward, Favorite, Reading Mode, Share, Close Tab.
                        val isSaved = favoriteUrls.contains(actionsTab.url)
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FlatToolbarIconButton(
                                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                                enabled = actionsTab.canGoBack,
                                onClick = { onBack(actionsTab.id) },
                                testTag = "sheet_action_back",
                                modifier = Modifier.weight(1f),
                            )
                            FlatToolbarIconButton(
                                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = stringResource(R.string.action_forward),
                                enabled = actionsTab.canGoForward,
                                onClick = { onForward(actionsTab.id) },
                                testTag = "sheet_action_forward",
                                modifier = Modifier.weight(1f),
                            )
                            FlatToolbarIconButton(
                                icon =
                                    if (isSaved) Icons.Rounded.Favorite
                                    else Icons.Rounded.FavoriteBorder,
                                contentDescription =
                                    stringResource(
                                        if (isSaved) R.string.action_remove_favorite
                                        else R.string.action_add_favorite
                                    ),
                                enabled = !actionsTab.isNewTab,
                                highlighted = isSaved,
                                onClick = { onToggleFavorite(actionsTab.id) },
                                testTag = "sheet_action_favorite",
                                modifier = Modifier.weight(1f),
                            )
                            FlatToolbarIconButton(
                                icon = Icons.AutoMirrored.Rounded.MenuBook,
                                contentDescription = stringResource(R.string.action_reading_mode),
                                enabled = !actionsTab.isNewTab,
                                onClick = { onOpenReadingMode(actionsTab.id) },
                                testTag = "sheet_action_reading_mode",
                                modifier = Modifier.weight(1f),
                            )
                            FlatToolbarIconButton(
                                icon = Icons.Rounded.Share,
                                contentDescription = stringResource(R.string.action_share),
                                enabled = !actionsTab.isNewTab,
                                onClick = { onShare(actionsTab) },
                                testTag = "sheet_action_share",
                                modifier = Modifier.weight(1f),
                            )
                            FlatToolbarIconButton(
                                icon = Icons.Rounded.DeleteOutline,
                                contentDescription = stringResource(R.string.action_close_tab),
                                enabled = true,
                                onClick = { onCloseTab(actionsTab.id) },
                                testTag = "sheet_close_tab_button",
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        // Site settings sheet opened by tapping the site icon in the tab actions header.
        val settingsTab =
            (activeSheet as? ActiveSheet.SiteSettings)?.let { sheet ->
                tabs.firstOrNull { it.id == sheet.tabId }
            }
        AnimatedVisibility(
            visible = settingsTab != null,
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
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            if (settingsTab != null) {
                val origin = UrlUtils.extractOrigin(settingsTab.url)
                if (origin != null) {
                    SiteSettingsSheet(
                        tab = settingsTab,
                        origin = origin,
                        permissions = sitePermissions[origin] ?: SitePermissions(),
                        adBlock = adBlock,
                        maxHeight = maxSheetHeight,
                        onBackToTabActions = { onBackToTabActions(settingsTab.id) },
                        onBlockAdsChanged = { enabled -> onSetSiteBlockAds(origin, enabled) },
                        onCookieAutoAcceptChanged = { enabled ->
                            onSetSiteCookieAutoAccept(origin, enabled)
                        },
                        onPermissionChanged = { permission, allowed ->
                            onSetSitePermission(origin, permission, allowed)
                        },
                        onClearSiteData = { onClearSiteData(settingsTab.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TabActionsHeader(
    tab: BrowserTab,
    onSiteClick: () -> Unit,
    siteClickEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val domain = UrlUtils.extractDomain(tab.url)
    val title = tab.title.ifBlank { domain }
    val siteSettingsLabel = stringResource(R.string.site_settings_title)
    val fullUrl = tab.url.trim()
    val displayUrl =
        if (fullUrl.startsWith("https://", ignoreCase = true)) fullUrl.substring(8) else fullUrl
    val clipboard = LocalClipboardManager.current

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            onClick = onSiteClick,
            enabled = siteClickEnabled,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier =
                Modifier
                    .size(40.dp)
                    .testTag("site_settings_button"),
        ) {
            SiteIconBadge(
                bitmap = tab.iconBitmap,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                size = 40.dp,
                fallbackIconSize = 22.dp,
                contentDescription = siteSettingsLabel,
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (displayUrl.isNotBlank()) {
                Text(
                    text = displayUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { clipboard.setText(AnnotatedString(fullUrl)) }
                            .testTag("tab_actions_url"),
                )
            }
        }
    }
}

@Composable
private fun FlatToolbarIconButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    val tint =
        when {
            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            highlighted -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurface
        }

    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.testTag(testTag),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
    }
}
