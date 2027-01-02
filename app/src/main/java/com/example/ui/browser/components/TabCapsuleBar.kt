package com.example.ui.browser.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBarDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.data.FavoriteEntity
import com.example.data.FavoriteFolderEntity
import com.example.ui.browser.BrowserTab
import com.example.ui.theme.GlideMotion
import com.example.web.UrlUtils
import kotlinx.coroutines.delay
import kotlin.math.abs

private const val FolderMoveDurationMillis = 240
private const val FolderItemsEnterDurationMillis = 220
private const val FolderItemsExitDurationMillis = 160
private const val FolderEntryFadeDurationMillis = 120
private val FolderItemsSlideDistance = 28.dp

private sealed interface FavoriteStripEntry {
    val key: String
    val position: Int

    data class Folder(val folder: FavoriteFolderEntity) : FavoriteStripEntry {
        override val key: String = "folder:${folder.id}"
        override val position: Int get() = folder.position
    }

    data class Favorite(val favorite: FavoriteEntity) : FavoriteStripEntry {
        override val key: String = "favorite:${favorite.id}"
        override val position: Int get() = favorite.position
    }
}

object GlideChromeMetrics {
    val CapsuleHeight = 56.dp
    val CapsuleInnerPadding = 4.dp
    val BottomMargin = 16.dp
    val HorizontalMargin = 16.dp
    val GapBetweenCapsuleAndPlus = 10.dp
    val SheetClearanceAboveCapsule = 12.dp
    val MinTabTouchWidth = 48.dp
    val PreferredInactiveTabWidth = 56.dp
    val MinActiveTabWidth = 128.dp
    val BottomAppBarReservedHeight = CapsuleHeight + BottomMargin + SheetClearanceAboveCapsule
}

/**
 * Bottom navigation dock containing the tab capsule and Plus/Close button.
 * When the new tab modal opens, the capsule morphs directly into the URL bar inside the
 * docked navigation bar, the favorites strip floats above it, and the whole dock rides
 * up together directly over the keyboard.
 */
@Composable
fun FloatingTabCapsuleDock(
    tabs: List<BrowserTab>,
    activeTabId: String,
    pagerProgress: Float,
    favorites: List<FavoriteEntity>,
    favoriteFolders: List<FavoriteFolderEntity>,
    favoriteIcons: Map<String, Bitmap>,
    isVisible: Boolean,
    showCapsule: Boolean,
    isUrlSheetOpen: Boolean,
    isSheetOpen: Boolean = false,
    isTabActionsOpen: Boolean = false,
    urlInitialText: String,
    onTabClick: (String) -> Unit,
    onTabLongPress: (String) -> Unit,
    onCapsuleDragDelta: (deltaPx: Float, slotWidthPx: Float) -> Unit,
    onCapsuleDragStopped: () -> Unit,
    onPlusButtonClick: () -> Unit,
    onPlusButtonLongClick: () -> Unit,
    onCloseActionTab: () -> Unit = {},
    onSubmitAddress: (String) -> Unit,
    onOpenFavorite: (FavoriteEntity) -> Unit,
    onRenameFavorite: (url: String, newTitle: String) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val alpha by animateFloatAsState(
        targetValue = if (isVisible) 1f else 0f,
        animationSpec = GlideMotion.effectsSpring(),
        label = "dockAlpha",
    )
    val translationY by animateFloatAsState(
        targetValue = if (isVisible) 0f else 48f,
        animationSpec = GlideMotion.spatialFastSpring(),
        label = "dockTranslationY",
    )

    val density = LocalDensity.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val isToolbarDocked = !isSheetOpen
    val hasNoTabs = tabs.isEmpty()
    val showUrlBar = isUrlSheetOpen || hasNoTabs
    val bottomPadding =
        animateDpAsState(
            targetValue =
                when {
                    showUrlBar && imeVisible -> 10.dp
                    isToolbarDocked -> 14.dp
                    else -> GlideChromeMetrics.BottomMargin
                },
            animationSpec = GlideMotion.effectsSpring(),
            label = "dockBottomPadding",
        ).value.coerceAtLeast(0.dp)
    val topPadding =
        animateDpAsState(
            targetValue = if (isToolbarDocked) 14.dp else 0.dp,
            animationSpec = GlideMotion.spatialFastSpring(),
            label = "dockTopPadding",
        ).value.coerceAtLeast(0.dp)
    val toolbarBgColor by animateColorAsState(
        targetValue =
            if (isToolbarDocked) BottomAppBarDefaults.containerColor
            else Color.Transparent,
        animationSpec = GlideMotion.effectsSpring(),
        label = "dockToolbarBgColor",
    )
    val dividerAlpha by animateFloatAsState(
        targetValue = if (isToolbarDocked && isVisible) 0.35f else 0f,
        animationSpec = GlideMotion.effectsSpring(),
        label = "dockDividerAlpha",
    )
    val chromeShadowElevation =
        animateDpAsState(
            targetValue = if (isToolbarDocked) 0.dp else 6.dp,
            animationSpec = GlideMotion.spatialFastSpring(),
            label = "dockShadowElevation",
        ).value.coerceAtLeast(0.dp)
    val chromeTonalElevation =
        animateDpAsState(
            targetValue = if (isToolbarDocked) 2.dp else 3.dp,
            animationSpec = GlideMotion.spatialFastSpring(),
            label = "dockTonalElevation",
        ).value.coerceAtLeast(0.dp)

    val keyboardController = LocalSoftwareKeyboardController.current
    val clipboard = LocalClipboardManager.current
    val focusRequester = remember { FocusRequester() }
    var urlFieldValue by remember(isUrlSheetOpen, urlInitialText) {
        mutableStateOf(
            TextFieldValue(
                text = urlInitialText,
                selection = TextRange(0, urlInitialText.length),
            )
        )
    }
    var favoriteToRename by remember { mutableStateOf<FavoriteEntity?>(null) }
    var activeFolderId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(isUrlSheetOpen) {
        if (!isUrlSheetOpen) {
            keyboardController?.hide()
            favoriteToRename = null
            activeFolderId = null
        }
    }
    LaunchedEffect(favoriteFolders, activeFolderId) {
        if (activeFolderId != null && favoriteFolders.none { it.id == activeFolderId }) {
            activeFolderId = null
        }
    }

    val capsuleColor by animateColorAsState(
        targetValue =
            if (showUrlBar) MaterialTheme.colorScheme.surfaceContainerHighest
            else MaterialTheme.colorScheme.surfaceContainerHigh,
        animationSpec = GlideMotion.spatialFastSpring(),
        label = "capsuleColor",
    )

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .graphicsLayer {
                    this.alpha = alpha
                    this.translationY = translationY
                }
                .testTag("bottom_navigation_toolbar"),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
        // Floating favorites strip transitions in sync with the URL bar and Close button.
        val validFolderIds =
            remember(favoriteFolders) { favoriteFolders.mapTo(hashSetOf()) { it.id } }
        val rootFavorites =
            remember(favorites, validFolderIds) {
                favorites.filter { it.folderId == null || it.folderId !in validFolderIds }
            }
        val favoritesByFolder =
            remember(favorites, validFolderIds) {
                favorites.filter { it.folderId in validFolderIds }.groupBy { it.folderId.orEmpty() }
            }
        // Folders and top-level favorites share one order, as in the favorites settings page.
        val topLevelEntries =
            remember(favoriteFolders, rootFavorites) {
                (
                    favoriteFolders.map { FavoriteStripEntry.Folder(it) } +
                        rootFavorites.map { FavoriteStripEntry.Favorite(it) }
                ).sortedWith(
                    compareBy<FavoriteStripEntry> { it.position }
                        .thenBy { if (it is FavoriteStripEntry.Folder) 0 else 1 }
                )
            }
        val showFavoritesStrip =
            showUrlBar && (favorites.isNotEmpty() || favoriteFolders.isNotEmpty())

        AnimatedVisibility(
            visible = showFavoritesStrip,
            enter =
                fadeIn(GlideMotion.spatialFastSpring()) +
                    slideInVertically(GlideMotion.spatialFastSpring()) { it / 2 },
            exit =
                fadeOut(GlideMotion.spatialFastSpring()) +
                    slideOutVertically(GlideMotion.spatialFastSpring()) { it / 2 },
        ) {
            FavoritesStrip(
                activeFolderId = activeFolderId,
                topLevelEntries = topLevelEntries,
                favoriteFolders = favoriteFolders,
                favoritesByFolder = favoritesByFolder,
                favoriteIcons = favoriteIcons,
                onFolderClick = { folderId ->
                    activeFolderId = if (activeFolderId == folderId) null else folderId
                },
                onOpenFavorite = onOpenFavorite,
                onRenameFavorite = { favoriteToRename = it },
                onRemoveFavorite = onRemoveFavorite,
            )
        }

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(toolbarBgColor)
                    .windowInsetsPadding(
                        if (showUrlBar) {
                            WindowInsets.navigationBars.union(WindowInsets.ime)
                        } else {
                            WindowInsets.navigationBars
                        }
                    )
        ) {
            if (dividerAlpha > 0.01f) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = dividerAlpha),
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            start = GlideChromeMetrics.HorizontalMargin,
                            end = GlideChromeMetrics.HorizontalMargin,
                            top = topPadding,
                            bottom = bottomPadding,
                        ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(GlideChromeMetrics.GapBetweenCapsuleAndPlus),
            ) {
                // Reserve flexible width so the Plus/Close button stays anchored bottom-right when capsule hides.
            Box(modifier = Modifier.weight(1f)) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = showCapsule || showUrlBar,
                    enter = fadeIn(GlideMotion.spatialFastSpring()),
                    exit = fadeOut(GlideMotion.spatialFastSpring()),
                ) {
                    // Single capsule surface morphing immediately in sync with the Plus/Close button.
                    Surface(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(GlideChromeMetrics.CapsuleHeight)
                                .testTag(
                                    if (showUrlBar) "url_entry_sheet"
                                    else "tab_capsule_surface"
                                ),
                        shape = CircleShape,
                        color = capsuleColor,
                        tonalElevation = chromeTonalElevation,
                        shadowElevation = chromeShadowElevation,
                    ) {
                        AnimatedContent(
                            targetState = showUrlBar,
                            transitionSpec = {
                                fadeIn(GlideMotion.spatialFastSpring())
                                    .togetherWith(fadeOut(GlideMotion.spatialFastSpring()))
                            },
                            label = "capsuleToUrlBarMorph",
                        ) { urlMode ->
                            if (urlMode) {
                                CapsuleUrlInput(
                                    fieldValue = urlFieldValue,
                                    onFieldValueChange = { urlFieldValue = it },
                                    focusRequester = focusRequester,
                                    onSubmit = onSubmitAddress,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                TabCapsuleStrip(
                                    tabs = tabs,
                                    activeTabId = activeTabId,
                                    pagerProgress = pagerProgress,
                                    interactive = isVisible && showCapsule,
                                    onTabClick = onTabClick,
                                    onTabLongPress = onTabLongPress,
                                    onDragDelta = onCapsuleDragDelta,
                                    onDragStopped = onCapsuleDragStopped,
                                    modifier =
                                        Modifier.fillMaxSize()
                                            .padding(GlideChromeMetrics.CapsuleInnerPadding),
                                )
                            }
                        }
                    }
                }
            }

            // Circular dock action button: plus in tab mode, destructive close while the tab
            // menu is open, and a contextual action while entering an address (paste when empty,
            // search for queries, globe for URLs).
            val trimmedUrlInput = urlFieldValue.text.trim()
            val isUrlInput = trimmedUrlInput.isNotEmpty() && UrlUtils.isUrlInput(trimmedUrlInput)
            val isDestructive = isTabActionsOpen && !isUrlSheetOpen
            val showSettingsAction = hasNoTabs && trimmedUrlInput.isEmpty()
            DockActionButton(
                isUrlMode = showUrlBar,
                destructive = isDestructive,
                icon =
                    when {
                        isDestructive -> Icons.Rounded.DeleteOutline
                        showSettingsAction -> Icons.Outlined.Settings
                        !showUrlBar -> Icons.Rounded.Add
                        trimmedUrlInput.isEmpty() -> Icons.Rounded.ContentPaste
                        isUrlInput -> Icons.Rounded.Public
                        else -> Icons.Rounded.Search
                    },
                contentDescription =
                    when {
                        isDestructive -> stringResource(R.string.action_close_tab)
                        showSettingsAction -> stringResource(R.string.action_open_settings)
                        !showUrlBar -> stringResource(R.string.action_new_tab)
                        trimmedUrlInput.isEmpty() ->
                            stringResource(R.string.action_paste_and_go)
                        isUrlInput -> stringResource(R.string.action_go)
                        else -> stringResource(R.string.action_search)
                    },
                interactive = isVisible,
                onClick = {
                    if (isDestructive) {
                        onCloseActionTab()
                    } else if (showSettingsAction) {
                        onPlusButtonLongClick()
                    } else if (!showUrlBar) {
                        onPlusButtonClick()
                    } else if (trimmedUrlInput.isEmpty()) {
                        val pasted = clipboard.getText()?.text?.trim().orEmpty()
                        if (pasted.isNotEmpty()) {
                            urlFieldValue =
                                TextFieldValue(
                                    text = pasted,
                                    selection = TextRange(pasted.length),
                                )
                        }
                    } else {
                        onSubmitAddress(urlFieldValue.text)
                    }
                },
                onLongClick = onPlusButtonLongClick,
                tonalElevation = chromeTonalElevation,
                shadowElevation = chromeShadowElevation,
            )
            }
        }
        }
    }

    val pendingRename = favoriteToRename
    if (pendingRename != null) {
        RenameFavoriteDialog(
            favorite = pendingRename,
            onDismiss = { favoriteToRename = null },
            onSave = { newTitle ->
                onRenameFavorite(pendingRename.url, newTitle)
                favoriteToRename = null
            },
        )
    }
}

@Composable
private fun FavoritesStrip(
    activeFolderId: String?,
    topLevelEntries: List<FavoriteStripEntry>,
    favoriteFolders: List<FavoriteFolderEntity>,
    favoritesByFolder: Map<String, List<FavoriteEntity>>,
    favoriteIcons: Map<String, Bitmap>,
    onFolderClick: (String) -> Unit,
    onOpenFavorite: (FavoriteEntity) -> Unit,
    onRenameFavorite: (FavoriteEntity) -> Unit,
    onRemoveFavorite: (String) -> Unit,
) {
    val rootListState = rememberLazyListState()
    val folderListState = rememberLazyListState()
    val density = LocalDensity.current
    val folderItemsSlidePx = with(density) { FolderItemsSlideDistance.roundToPx() }
    val leadingPaddingPx = with(density) { GlideChromeMetrics.HorizontalMargin.toPx() }
    val stripLeftX = remember { floatArrayOf(0f) }
    val folderRootX = remember { mutableMapOf<String, Float>() }
    var shownFolderId by remember { mutableStateOf<String?>(null) }
    var folderItemsShown by remember { mutableStateOf(false) }
    var returningFolderId by remember { mutableStateOf<String?>(null) }
    var savedRootFolderX by remember { mutableStateOf(0f) }
    var savedLeadingX by remember { mutableStateOf(0f) }
    // Drives the folder chip move: from its root slot to the leading slot on open, and back
    // to its root slot on close. Keeping this explicit avoids a jump when the list content
    // swaps between the root view and the folder view.
    val folderMove = remember { Animatable(0f) }
    val activeFolder = favoriteFolders.firstOrNull { it.id == shownFolderId }

    // Open in two stages: move the folder to the leading slot, then reveal its items.
    // Close in reverse: fade the items out, then move the folder back to its root slot.
    LaunchedEffect(activeFolderId, favoriteFolders) {
        val targetId = activeFolderId?.takeIf { id -> favoriteFolders.any { it.id == id } }
        if (targetId == null) {
            val closingId = shownFolderId
            if (closingId == null) {
                folderItemsShown = false
                return@LaunchedEffect
            }
            if (folderItemsShown) {
                folderItemsShown = false
                delay(FolderItemsExitDurationMillis.toLong())
            }
            returningFolderId = closingId
            folderMove.snapTo(savedLeadingX - savedRootFolderX)
            shownFolderId = null
            folderMove.animateTo(
                targetValue = 0f,
                animationSpec =
                    tween(
                        durationMillis = FolderMoveDurationMillis,
                        easing = FastOutSlowInEasing,
                    ),
            )
            returningFolderId = null
            return@LaunchedEffect
        }
        if (shownFolderId == targetId) {
            folderItemsShown = true
            return@LaunchedEffect
        }
        if (shownFolderId != null) {
            if (folderItemsShown) {
                folderItemsShown = false
                delay(FolderItemsExitDurationMillis.toLong())
            }
            folderMove.snapTo(0f)
            shownFolderId = targetId
            delay(FolderMoveDurationMillis.toLong())
            if (activeFolderId == targetId) {
                folderItemsShown = true
            }
            return@LaunchedEffect
        }
        savedLeadingX = stripLeftX[0] + leadingPaddingPx
        savedRootFolderX = folderRootX[targetId] ?: savedLeadingX
        folderMove.snapTo(savedRootFolderX - savedLeadingX)
        folderListState.requestScrollToItem(0)
        shownFolderId = targetId
        folderMove.animateTo(
            targetValue = 0f,
            animationSpec =
                tween(
                    durationMillis = FolderMoveDurationMillis,
                    easing = FastOutSlowInEasing,
                ),
        )
        if (activeFolderId == targetId) {
            folderItemsShown = true
        }
    }

    val listState = if (activeFolder == null) rootListState else folderListState

    LazyRow(
        modifier =
            Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coords -> stripLeftX[0] = coords.positionInRoot().x },
        state = listState,
        contentPadding = PaddingValues(horizontal = GlideChromeMetrics.HorizontalMargin),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (activeFolder == null) {
            items(topLevelEntries, key = { it.key }) { entry ->
                val folderId = (entry as? FavoriteStripEntry.Folder)?.folder?.id
                val isReturning = folderId != null && folderId == returningFolderId
                Box(
                    modifier =
                        Modifier
                            .animateItem(
                                fadeInSpec = tween(FolderEntryFadeDurationMillis),
                                placementSpec =
                                    tween(
                                        durationMillis = FolderMoveDurationMillis,
                                        easing = FastOutSlowInEasing,
                                    ),
                                fadeOutSpec = tween(FolderEntryFadeDurationMillis),
                            )
                            .zIndex(if (folderId != null) 1f else 0f)
                            .then(
                                if (folderId != null) {
                                    Modifier.onGloballyPositioned { coords ->
                                        folderRootX[folderId] = coords.positionInRoot().x
                                    }
                                } else {
                                    Modifier
                                }
                            )
                            .graphicsLayer {
                                translationX = if (isReturning) folderMove.value else 0f
                            }
                ) {
                    when (entry) {
                        is FavoriteStripEntry.Folder -> {
                            val folder = entry.folder
                            FolderChip(
                                folder = folder,
                                itemCount = favoritesByFolder[folder.id]?.size ?: 0,
                                isActive = false,
                                onClick = { onFolderClick(folder.id) },
                            )
                        }
                        is FavoriteStripEntry.Favorite -> {
                            val fav = entry.favorite
                            FavoriteChip(
                                favorite = fav,
                                iconBitmap = favoriteIcons[fav.url],
                                onClick = { onOpenFavorite(fav) },
                                onRename = { onRenameFavorite(fav) },
                                onRemove = { onRemoveFavorite(fav.url) },
                            )
                        }
                    }
                }
            }
        } else {
            item(key = "folder:${activeFolder.id}") {
                Box(
                    modifier =
                        Modifier
                            .zIndex(1f)
                            .graphicsLayer { translationX = folderMove.value }
                ) {
                    FolderChip(
                        folder = activeFolder,
                        itemCount = favoritesByFolder[activeFolder.id]?.size ?: 0,
                        isActive = true,
                        onClick = { onFolderClick(activeFolder.id) },
                    )
                }
            }
            item(key = "folder_items:${activeFolder.id}") {
                AnimatedVisibility(
                    visible = folderItemsShown,
                    enter =
                        fadeIn(
                            animationSpec =
                                tween(
                                    durationMillis = FolderItemsEnterDurationMillis,
                                    easing = FastOutSlowInEasing,
                                )
                        ) +
                            slideInHorizontally(
                                animationSpec =
                                    tween(
                                        durationMillis = FolderItemsEnterDurationMillis,
                                        easing = FastOutSlowInEasing,
                                    )
                            ) { width -> -minOf(width, folderItemsSlidePx) },
                    exit =
                        fadeOut(
                            animationSpec =
                                tween(
                                    durationMillis = FolderItemsExitDurationMillis,
                                    easing = FastOutSlowInEasing,
                                )
                        ) +
                            slideOutHorizontally(
                                animationSpec =
                                    tween(
                                        durationMillis = FolderItemsExitDurationMillis,
                                        easing = FastOutSlowInEasing,
                                    )
                            ) { width -> -minOf(width, folderItemsSlidePx) },
                    label = "favoritesFolderItems",
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        favoritesByFolder[activeFolder.id].orEmpty().forEach { fav ->
                            key(fav.url) {
                                FavoriteChip(
                                    favorite = fav,
                                    iconBitmap = favoriteIcons[fav.url],
                                    onClick = { onOpenFavorite(fav) },
                                    onRename = { onRenameFavorite(fav) },
                                    onRemove = { onRemoveFavorite(fav.url) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CapsuleUrlInput(
    fieldValue: TextFieldValue,
    onFieldValueChange: (TextFieldValue) -> Unit,
    focusRequester: FocusRequester,
    onSubmit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
        keyboardController?.show()
    }

    Row(
        modifier = modifier.padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )

        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (fieldValue.text.isEmpty()) {
                Text(
                    text = stringResource(R.string.url_bar_placeholder),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = fieldValue,
                onValueChange = onFieldValueChange,
                singleLine = true,
                textStyle =
                    MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                    ),
                keyboardActions =
                    KeyboardActions(
                        onGo = {
                            if (fieldValue.text.isNotBlank()) onSubmit(fieldValue.text)
                        }
                    ),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .testTag("url_bar_input"),
            )
        }

        if (fieldValue.text.isNotEmpty()) {
            IconButton(
                onClick = {
                    onFieldValueChange(TextFieldValue(""))
                    focusRequester.requestFocus()
                },
                modifier = Modifier.testTag("url_bar_clear_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.action_clear_url),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FavoriteChip(
    favorite: FavoriteEntity,
    iconBitmap: Bitmap?,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onRemove: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    var showMenu by remember { mutableStateOf(false) }

    Box {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 2.dp,
            shadowElevation = 4.dp,
            modifier =
                Modifier
                    .height(48.dp)
                    .clip(CircleShape)
                    .combinedClickable(
                        onClick = onClick,
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            showMenu = true
                        },
                    ),
        ) {
            Row(
                modifier = Modifier.padding(start = 8.dp, end = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.size(32.dp),
                ) {
                    SiteIconBadge(
                        bitmap = iconBitmap,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        size = 32.dp,
                        fallbackIconSize = 18.dp,
                    )
                }
                Text(
                    text = favorite.title.ifBlank { UrlUtils.extractDomain(favorite.url) },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 120.dp),
                )
            }
        }

        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_rename)) },
                leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                onClick = {
                    showMenu = false
                    onRename()
                },
                modifier = Modifier.testTag("favorite_menu_rename"),
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_remove)) },
                leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                onClick = {
                    showMenu = false
                    onRemove()
                },
                modifier = Modifier.testTag("favorite_menu_remove"),
            )
        }
    }
}

@Composable
private fun FolderChip(
    folder: FavoriteFolderEntity,
    itemCount: Int,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
        modifier = Modifier.height(48.dp).testTag("favorite_folder_chip_${folder.id}"),
    ) {
        Row(
            modifier = Modifier.padding(start = 8.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.size(32.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    AnimatedContent(
                        targetState = isActive,
                        transitionSpec = {
                            (
                                fadeIn(GlideMotion.spatialFastSpring()) +
                                    scaleIn(GlideMotion.spatialFastSpring(), initialScale = 0.6f)
                            ).togetherWith(
                                fadeOut(GlideMotion.effectsSpring()) +
                                    scaleOut(GlideMotion.effectsSpring(), targetScale = 0.6f)
                            )
                        },
                        label = "folderChipIcon",
                    ) { active ->
                        Icon(
                            imageVector =
                                if (active) Icons.AutoMirrored.Rounded.ArrowBack
                                else Icons.Rounded.Folder,
                            contentDescription =
                                if (active) {
                                    stringResource(R.string.favorites_back_to_root)
                                } else {
                                    null
                                },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            Text(
                text = folder.name,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 120.dp),
            )
            if (itemCount > 0) {
                Text(
                    text = itemCount.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                )
            }
        }
    }
}

@Composable
internal fun RenameFavoriteDialog(
    favorite: FavoriteEntity,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    val initialName = favorite.title.ifBlank { UrlUtils.extractDomain(favorite.url) }
    var textValue by remember(favorite.url, initialName) {
        mutableStateOf(
            TextFieldValue(
                text = initialName,
                selection = TextRange(0, initialName.length),
            )
        )
    }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val trimmed = textValue.text.trim()

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.rename_favorite_title)) },
        text = {
            OutlinedTextField(
                value = textValue,
                onValueChange = { textValue = it },
                label = { Text(stringResource(R.string.rename_favorite_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions =
                    KeyboardActions(
                        onDone = {
                            if (trimmed.isNotEmpty()) onSave(trimmed)
                        }
                    ),
                trailingIcon =
                    if (textValue.text.isNotEmpty()) {
                        {
                            IconButton(
                                onClick = { textValue = TextFieldValue("") },
                                modifier = Modifier.testTag("rename_favorite_clear_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.action_clear_name),
                                )
                            }
                        }
                    } else {
                        null
                    },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .testTag("rename_favorite_input"),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(trimmed) },
                enabled = trimmed.isNotEmpty(),
                modifier = Modifier.testTag("rename_favorite_save_button"),
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("rename_favorite_cancel_button"),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun TabCapsuleStrip(
    tabs: List<BrowserTab>,
    activeTabId: String,
    pagerProgress: Float,
    interactive: Boolean,
    onTabClick: (String) -> Unit,
    onTabLongPress: (String) -> Unit,
    onDragDelta: (deltaPx: Float, slotWidthPx: Float) -> Unit,
    onDragStopped: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        val totalWidth = maxWidth
        val itemSpacing = 4.dp
        val count = tabs.size.coerceAtLeast(1)
        val clampedProgress = pagerProgress.coerceIn(0f, (count - 1).coerceAtLeast(0).toFloat())
        val totalSpacing = itemSpacing * (count - 1).coerceAtLeast(0)
        val usableWidth = (totalWidth - totalSpacing).coerceAtLeast(0.dp)

        val minActive = GlideChromeMetrics.MinActiveTabWidth
        val minInactive = GlideChromeMetrics.MinTabTouchWidth
        val requiresScroll =
            count > 1 && (minActive + minInactive * (count - 1)) > usableWidth

        val scrollState = rememberScrollState()
        val density = LocalDensity.current

        val inactiveWidth: Dp =
            when {
                count <= 1 -> 0.dp
                requiresScroll -> minInactive
                else ->
                    ((usableWidth - minActive) / (count - 1))
                        .coerceIn(minInactive, GlideChromeMetrics.PreferredInactiveTabWidth)
            }
        val activeWidth: Dp =
            when {
                count <= 1 -> totalWidth
                requiresScroll -> minActive
                else -> (usableWidth - inactiveWidth * (count - 1)).coerceAtLeast(minActive)
            }

        // Keep the active tab centered inside the horizontal scroll capsule when overflowing.
        LaunchedEffect(activeTabId, count, requiresScroll, totalWidth) {
            if (requiresScroll) {
                val activeIndex = tabs.indexOfFirst { it.id == activeTabId }.coerceAtLeast(0)
                val targetPx =
                    with(density) {
                        val centerOffset = (totalWidth - activeWidth) / 2
                        (((inactiveWidth + itemSpacing) * activeIndex) - centerOffset)
                            .toPx()
                            .toInt()
                            .coerceAtLeast(0)
                    }
                scrollState.animateScrollTo(targetPx, GlideMotion.spatialFastSpring())
            }
        }

        val slotWidthPx = with(density) { (inactiveWidth + itemSpacing).toPx().coerceAtLeast(1f) }
        val scrubDraggableState = rememberDraggableState { delta ->
            if (!requiresScroll && count > 1 && interactive) {
                onDragDelta(delta, slotWidthPx)
            }
        }

        val stripModifier =
            if (requiresScroll) {
                Modifier.fillMaxSize().horizontalScroll(scrollState)
            } else {
                Modifier.fillMaxSize()
                    .draggable(
                        state = scrubDraggableState,
                        orientation = Orientation.Horizontal,
                        enabled = interactive && count > 1,
                        onDragStopped = { onDragStopped() },
                    )
            }

        val pillOffsetPx =
            if (count <= 1) 0f
            else with(density) { ((inactiveWidth + itemSpacing) * clampedProgress).toPx() }

        Box(modifier = stripModifier) {
            // Single continuous sliding pill indicator locked 1:1 with HorizontalPager progress.
            if (tabs.isNotEmpty()) {
                Box(
                    modifier =
                        Modifier
                            .graphicsLayer { translationX = pillOffsetPx }
                            .width(activeWidth)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                )
            }

            Row(
                modifier = Modifier.fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(itemSpacing),
            ) {
                tabs.forEachIndexed { index, tab ->
                    key(tab.id) {
                        val focus = (1f - abs(index - clampedProgress)).coerceIn(0f, 1f)
                        val itemWidth =
                            if (count <= 1) totalWidth else lerp(inactiveWidth, activeWidth, focus)
                        TabCapsuleItem(
                            tab = tab,
                            isActive = tab.id == activeTabId,
                            focusFraction = focus,
                            inactiveWidth = inactiveWidth,
                            interactive = interactive,
                            onClick = { onTabClick(tab.id) },
                            onLongPress = { onTabLongPress(tab.id) },
                            modifier = Modifier.width(itemWidth).fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TabCapsuleItem(
    tab: BrowserTab,
    isActive: Boolean,
    focusFraction: Float,
    inactiveWidth: Dp,
    interactive: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val newTabLabel = stringResource(R.string.new_tab_title)
    val displayTitle =
        when {
            tab.isNewTab -> newTabLabel
            tab.title.isNotBlank() -> tab.title
            else -> UrlUtils.extractDomain(tab.url).ifBlank { newTabLabel }
        }

    val contentColor =
        androidx.compose.ui.graphics.lerp(
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.onSecondaryContainer,
            focusFraction,
        )

    val accessibilityLabel =
        if (isActive) {
            stringResource(R.string.tab_content_desc_fmt, displayTitle)
        } else {
            stringResource(R.string.tab_inactive_content_desc_fmt, displayTitle)
        }

    val iconSize = 20.dp
    val activeIconStart = 14.dp
    val iconTitleGap = 10.dp
    val activeEndPadding = 14.dp
    val inactiveIconStart =
        if (inactiveWidth > iconSize) (inactiveWidth - iconSize) / 2 else activeIconStart
    val iconStartDp = lerp(inactiveIconStart, activeIconStart, focusFraction)
    val iconOffsetPx = with(density) { iconStartDp.toPx() }
    val titleShiftPx = with(density) { (iconStartDp - activeIconStart).toPx() }
    val titleAlpha = ((focusFraction - 0.25f) / 0.75f).coerceIn(0f, 1f)

    Box(
        modifier =
            modifier
                .clip(CircleShape)
                .testTag(if (isActive) "active_tab_pill" else "tab_pill_${tab.id}")
                .semantics { contentDescription = accessibilityLabel }
                .combinedClickable(
                    enabled = interactive,
                    onClick = onClick,
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongPress()
                    },
                ),
        contentAlignment = Alignment.CenterStart,
    ) {
        // Keep icon and title as independent siblings so title appearance never shifts the icon.
        SiteIconBadge(
            bitmap = tab.iconBitmap,
            isLoading = tab.isLoading && !tab.isNewTab,
            tint = contentColor,
            size = iconSize,
            modifier = Modifier.graphicsLayer { translationX = iconOffsetPx },
        )

        if (titleAlpha > 0f) {
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            start = activeIconStart + iconSize + iconTitleGap,
                            end = activeEndPadding,
                        )
                        .graphicsLayer {
                            translationX = titleShiftPx
                            alpha = titleAlpha
                        },
            )
        }
    }
}

@Composable
fun SiteIconBadge(
    bitmap: Bitmap?,
    isLoading: Boolean = false,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    size: Dp = 20.dp,
    fallbackIconSize: Dp = size,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val iconDesc = contentDescription ?: stringResource(R.string.tab_icon_content_desc)
    val imageBitmap = remember(bitmap) { bitmap?.asImageBitmap() }

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        when {
            isLoading -> {
                CircularProgressIndicator(
                    modifier = Modifier.size((fallbackIconSize - 2.dp).coerceAtLeast(14.dp)),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            }

            imageBitmap != null -> {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = iconDesc,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                )
            }

            else -> {
                Icon(
                    imageVector = Icons.Rounded.Public,
                    contentDescription = iconDesc,
                    tint = tint,
                    modifier = Modifier.size(fallbackIconSize),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DockActionButton(
    isUrlMode: Boolean,
    icon: ImageVector,
    contentDescription: String,
    interactive: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    destructive: Boolean = false,
    tonalElevation: Dp = 3.dp,
    shadowElevation: Dp = 6.dp,
) {
    val haptic = LocalHapticFeedback.current
    val containerColor by animateColorAsState(
        targetValue =
            when {
                destructive -> MaterialTheme.colorScheme.error
                isUrlMode -> MaterialTheme.colorScheme.secondaryContainer
                else -> MaterialTheme.colorScheme.primaryContainer
            },
        animationSpec = GlideMotion.effectsSpring(),
        label = "dockActionContainerColor",
    )
    val iconColor by animateColorAsState(
        targetValue =
            when {
                destructive -> MaterialTheme.colorScheme.onError
                isUrlMode -> MaterialTheme.colorScheme.onSecondaryContainer
                else -> MaterialTheme.colorScheme.onPrimaryContainer
            },
        animationSpec = GlideMotion.effectsSpring(),
        label = "dockActionIconColor",
    )
    val longClickLabel = stringResource(R.string.action_open_settings)

    Surface(
        shape = CircleShape,
        color = containerColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        modifier =
            Modifier
                .size(GlideChromeMetrics.CapsuleHeight)
                .clip(CircleShape)
                .combinedClickable(
                    enabled = interactive,
                    role = Role.Button,
                    onLongClickLabel = if (isUrlMode || destructive) null else longClickLabel,
                    onLongClick = {
                        if (!isUrlMode && !destructive) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onLongClick()
                        }
                    },
                    onClick = onClick,
                )
                .testTag(
                    when {
                        destructive -> "tab_actions_close_tab_button"
                        isUrlMode -> "url_bar_action_button"
                        else -> "new_tab_plus_button"
                    }
                ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            AnimatedContent(
                targetState = icon,
                transitionSpec = {
                    (fadeIn(GlideMotion.effectsSpring()) + scaleIn(GlideMotion.spatialFastSpring()))
                        .togetherWith(
                            fadeOut(GlideMotion.effectsSpring()) +
                                scaleOut(GlideMotion.spatialFastSpring())
                        )
                },
                label = "dockActionIcon",
            ) { currentIcon ->
                Icon(
                    imageVector = currentIcon,
                    contentDescription = contentDescription,
                    tint = iconColor,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}
