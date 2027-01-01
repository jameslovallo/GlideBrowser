package com.example.ui.browser.components

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.data.FavoriteEntity
import com.example.data.FavoriteFolderEntity
import com.example.web.UrlUtils

/**
 * Full-screen organizer inside Settings for rearranging favorites, renaming them,
 * and grouping them into folders.
 */
@Composable
internal fun FavoritesSettingsScreen(
    favorites: List<FavoriteEntity>,
    folders: List<FavoriteFolderEntity>,
    favoriteIcons: Map<String, Bitmap>,
    onBack: () -> Unit,
    onRenameFavorite: (url: String, newTitle: String) -> Unit,
    onRemoveFavorite: (url: String) -> Unit,
    onReorderFavorites: (orderedIds: List<Long>) -> Unit,
    onCreateFolder: (name: String) -> Unit,
    onRenameFolder: (folderId: String, newName: String) -> Unit,
    onDeleteFolder: (folderId: String) -> Unit,
    onReorderFolders: (orderedIds: List<String>) -> Unit,
    onMoveFavoriteToFolder: (favoriteId: Long, folderId: String?) -> Unit,
    onCreateFolderAndMoveFavorite: (folderName: String, favoriteId: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val expandedFolders = remember { mutableStateMapOf<String, Boolean>() }
    var favoriteToRename by remember { mutableStateOf<FavoriteEntity?>(null) }
    var favoriteToMove by remember { mutableStateOf<FavoriteEntity?>(null) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var pendingMoveFavoriteIdOnCreate by remember { mutableStateOf<Long?>(null) }
    var folderToRename by remember { mutableStateOf<FavoriteFolderEntity?>(null) }
    var folderToDelete by remember { mutableStateOf<FavoriteFolderEntity?>(null) }

    val validFolderIds = remember(folders) { folders.mapTo(hashSetOf()) { it.id } }
    val rootFavorites =
        remember(favorites, validFolderIds) {
            favorites.filter { it.folderId == null || it.folderId !in validFolderIds }
        }
    val favoritesByFolder =
        remember(favorites, validFolderIds) {
            favorites.filter { it.folderId in validFolderIds }.groupBy { it.folderId.orEmpty() }
        }

    // Track folder drag state across the folder cards list.
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val defaultFolderRowPx = with(density) { 80.dp.toPx() }
    var orderedFolderIds by remember(folders) { mutableStateOf(folders.map { it.id }) }
    var draggingFolderId by remember { mutableStateOf<String?>(null) }
    var draggingFolderOffsetY by remember { mutableFloatStateOf(0f) }
    val folderHeights = remember { mutableStateMapOf<String, Int>() }
    val foldersById = remember(folders) { folders.associateBy { it.id } }
    val latestOrderedFolderIds by rememberUpdatedState(orderedFolderIds)
    val latestOnReorderFolders by rememberUpdatedState(onReorderFolders)

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxSize().testTag("favorites_settings_page"),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.navigationBars))
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("favorites_settings_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.settings_back),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    text = stringResource(R.string.favorites_heading),
                    style =
                        MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        pendingMoveFavoriteIdOnCreate = null
                        showCreateFolderDialog = true
                    },
                    modifier = Modifier.testTag("favorites_new_folder_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CreateNewFolder,
                        contentDescription = stringResource(R.string.favorites_new_folder),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            if (favorites.isEmpty() && folders.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.size(64.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.FavoriteBorder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.favorites_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.favorites_empty_manage_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    FilledTonalButton(
                        onClick = {
                            pendingMoveFavoriteIdOnCreate = null
                            showCreateFolderDialog = true
                        },
                        shape = CircleShape,
                        modifier = Modifier.height(48.dp).testTag("favorites_empty_new_folder_btn"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CreateNewFolder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = stringResource(R.string.favorites_new_folder))
                    }
                }
            } else {
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (orderedFolderIds.isNotEmpty()) {
                        FavoritesSectionHeader(stringResource(R.string.favorites_section_folders))
                        orderedFolderIds.forEachIndexed { folderIndex, folderId ->
                            val folder = foldersById[folderId] ?: return@forEachIndexed
                            val folderItems = favoritesByFolder[folder.id].orEmpty()
                            val isExpanded = expandedFolders[folder.id] ?: true
                            val isDraggingThisFolder = draggingFolderId == folder.id

                            key(folder.id) {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color =
                                        if (isDraggingThisFolder) {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                    tonalElevation = if (isDraggingThisFolder) 6.dp else 0.dp,
                                    shadowElevation = if (isDraggingThisFolder) 8.dp else 0.dp,
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .zIndex(if (isDraggingThisFolder) 1f else 0f)
                                            .graphicsLayer {
                                                translationY =
                                                    if (isDraggingThisFolder) draggingFolderOffsetY
                                                    else 0f
                                            }
                                            .onSizeChanged { folderHeights[folder.id] = it.height },
                                ) {
                                    Column(modifier = Modifier.padding(vertical = 2.dp)) {
                                        FolderHeaderRow(
                                            folder = folder,
                                            itemCount = folderItems.size,
                                            isExpanded = isExpanded,
                                            canMoveUp = folderIndex > 0,
                                            canMoveDown = folderIndex < orderedFolderIds.lastIndex,
                                            showDragHandle = orderedFolderIds.size > 1,
                                            onToggleExpand = {
                                                expandedFolders[folder.id] = !isExpanded
                                            },
                                            onRename = { folderToRename = folder },
                                            onMoveUp = {
                                                if (folderIndex > 0) {
                                                    val next = orderedFolderIds.toMutableList()
                                                    val tmp = next[folderIndex - 1]
                                                    next[folderIndex - 1] = next[folderIndex]
                                                    next[folderIndex] = tmp
                                                    orderedFolderIds = next
                                                    onReorderFolders(next)
                                                }
                                            },
                                            onMoveDown = {
                                                if (folderIndex < orderedFolderIds.lastIndex) {
                                                    val next = orderedFolderIds.toMutableList()
                                                    val tmp = next[folderIndex + 1]
                                                    next[folderIndex + 1] = next[folderIndex]
                                                    next[folderIndex] = tmp
                                                    orderedFolderIds = next
                                                    onReorderFolders(next)
                                                }
                                            },
                                            onDelete = {
                                                if (folderItems.isEmpty()) {
                                                    onDeleteFolder(folder.id)
                                                } else {
                                                    folderToDelete = folder
                                                }
                                            },
                                            dragModifier =
                                                Modifier.pointerInput(folder.id) {
                                                    detectDragGestures(
                                                        onDragStart = {
                                                            haptic.performHapticFeedback(
                                                                HapticFeedbackType.LongPress
                                                            )
                                                            draggingFolderId = folder.id
                                                            draggingFolderOffsetY = 0f
                                                        },
                                                        onDrag = { change, dragAmount ->
                                                            change.consume()
                                                            draggingFolderOffsetY += dragAmount.y
                                                            val list =
                                                                latestOrderedFolderIds.toMutableList()
                                                            var idx = list.indexOf(folder.id)
                                                            while (idx in 0 until list.lastIndex) {
                                                                val neighborId = list[idx + 1]
                                                                val step =
                                                                    (folderHeights[neighborId]
                                                                            ?.toFloat()
                                                                            ?: defaultFolderRowPx)
                                                                        .coerceAtLeast(1f)
                                                                if (draggingFolderOffsetY > step * 0.55f) {
                                                                    list[idx] = neighborId
                                                                    list[idx + 1] = folder.id
                                                                    orderedFolderIds = list.toList()
                                                                    draggingFolderOffsetY -= step
                                                                    idx++
                                                                    haptic.performHapticFeedback(
                                                                        HapticFeedbackType.TextHandleMove
                                                                    )
                                                                } else {
                                                                    break
                                                                }
                                                            }
                                                            while (idx > 0) {
                                                                val neighborId = list[idx - 1]
                                                                val step =
                                                                    (folderHeights[neighborId]
                                                                            ?.toFloat()
                                                                            ?: defaultFolderRowPx)
                                                                        .coerceAtLeast(1f)
                                                                if (draggingFolderOffsetY < -step * 0.55f) {
                                                                    list[idx] = neighborId
                                                                    list[idx - 1] = folder.id
                                                                    orderedFolderIds = list.toList()
                                                                    draggingFolderOffsetY += step
                                                                    idx--
                                                                    haptic.performHapticFeedback(
                                                                        HapticFeedbackType.TextHandleMove
                                                                    )
                                                                } else {
                                                                    break
                                                                }
                                                            }
                                                        },
                                                        onDragEnd = {
                                                            val finalOrder = latestOrderedFolderIds
                                                            draggingFolderId = null
                                                            draggingFolderOffsetY = 0f
                                                            latestOnReorderFolders(finalOrder)
                                                        },
                                                        onDragCancel = {
                                                            val finalOrder = latestOrderedFolderIds
                                                            draggingFolderId = null
                                                            draggingFolderOffsetY = 0f
                                                            latestOnReorderFolders(finalOrder)
                                                        },
                                                    )
                                                },
                                        )

                                        AnimatedVisibility(
                                            visible = isExpanded,
                                            enter = expandVertically() + fadeIn(),
                                            exit = shrinkVertically() + fadeOut(),
                                        ) {
                                            if (folderItems.isEmpty()) {
                                                Column {
                                                    HorizontalDivider(
                                                        modifier =
                                                            Modifier.padding(horizontal = 16.dp),
                                                        color =
                                                            MaterialTheme.colorScheme.outlineVariant
                                                                .copy(alpha = 0.35f),
                                                    )
                                                    Text(
                                                        text =
                                                            stringResource(
                                                                R.string.favorites_folder_empty
                                                            ),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color =
                                                            MaterialTheme.colorScheme
                                                                .onSurfaceVariant,
                                                        modifier =
                                                            Modifier.padding(
                                                                start = 56.dp,
                                                                end = 16.dp,
                                                                top = 12.dp,
                                                                bottom = 14.dp,
                                                            ),
                                                    )
                                                }
                                            } else {
                                                Column {
                                                    HorizontalDivider(
                                                        modifier =
                                                            Modifier.padding(horizontal = 16.dp),
                                                        color =
                                                            MaterialTheme.colorScheme.outlineVariant
                                                                .copy(alpha = 0.35f),
                                                    )
                                                    ReorderableFavoritesList(
                                                        items = folderItems,
                                                        favoriteIcons = favoriteIcons,
                                                        indented = true,
                                                        onRename = { favoriteToRename = it },
                                                        onMoveToFolder = { favoriteToMove = it },
                                                        onRemove = { onRemoveFavorite(it.url) },
                                                        onReorder = onReorderFavorites,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (rootFavorites.isNotEmpty()) {
                        if (orderedFolderIds.isNotEmpty()) {
                            FavoritesSectionHeader(
                                stringResource(R.string.favorites_section_ungrouped)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            ReorderableFavoritesList(
                                items = rootFavorites,
                                favoriteIcons = favoriteIcons,
                                indented = false,
                                onRename = { favoriteToRename = it },
                                onMoveToFolder = { favoriteToMove = it },
                                onRemove = { onRemoveFavorite(it.url) },
                                onReorder = onReorderFavorites,
                            )
                        }
                    }
                }
            }
        }
    }

    val pendingRenameFav = favoriteToRename
    if (pendingRenameFav != null) {
        RenameFavoriteDialog(
            favorite = pendingRenameFav,
            onDismiss = { favoriteToRename = null },
            onSave = { newTitle ->
                onRenameFavorite(pendingRenameFav.url, newTitle)
                favoriteToRename = null
            },
        )
    }

    val pendingMoveFav = favoriteToMove
    if (pendingMoveFav != null) {
        MoveFavoriteToFolderDialog(
            favorite = pendingMoveFav,
            folders = folders,
            onDismiss = { favoriteToMove = null },
            onSelectFolder = { targetFolderId ->
                onMoveFavoriteToFolder(pendingMoveFav.id, targetFolderId)
                favoriteToMove = null
            },
            onCreateNewFolder = {
                pendingMoveFavoriteIdOnCreate = pendingMoveFav.id
                favoriteToMove = null
                showCreateFolderDialog = true
            },
        )
    }

    if (showCreateFolderDialog) {
        FolderNameDialog(
            title = stringResource(R.string.favorites_new_folder),
            confirmLabel = stringResource(R.string.favorites_create_action),
            initialName = "",
            onDismiss = {
                showCreateFolderDialog = false
                pendingMoveFavoriteIdOnCreate = null
            },
            onConfirm = { name ->
                val moveFavId = pendingMoveFavoriteIdOnCreate
                showCreateFolderDialog = false
                pendingMoveFavoriteIdOnCreate = null
                if (moveFavId != null) {
                    onCreateFolderAndMoveFavorite(name, moveFavId)
                } else {
                    onCreateFolder(name)
                }
            },
        )
    }

    val pendingRenameFolder = folderToRename
    if (pendingRenameFolder != null) {
        FolderNameDialog(
            title = stringResource(R.string.favorites_rename_folder),
            confirmLabel = stringResource(R.string.action_save),
            initialName = pendingRenameFolder.name,
            onDismiss = { folderToRename = null },
            onConfirm = { newName ->
                onRenameFolder(pendingRenameFolder.id, newName)
                folderToRename = null
            },
        )
    }

    val pendingDeleteFolder = folderToDelete
    if (pendingDeleteFolder != null) {
        AlertDialog(
            onDismissRequest = { folderToDelete = null },
            title = { Text(stringResource(R.string.favorites_delete_folder)) },
            text = {
                Text(
                    stringResource(
                        R.string.favorites_delete_folder_body,
                        pendingDeleteFolder.name,
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteFolder(pendingDeleteFolder.id)
                        folderToDelete = null
                    },
                    modifier = Modifier.testTag("favorites_delete_folder_confirm"),
                ) {
                    Text(
                        text = stringResource(R.string.favorites_delete_action),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { folderToDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun FavoritesSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
    )
}

@Composable
private fun FolderHeaderRow(
    folder: FavoriteFolderEntity,
    itemCount: Int,
    isExpanded: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    showDragHandle: Boolean,
    onToggleExpand: () -> Unit,
    onRename: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
    dragModifier: Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val dragDesc = stringResource(R.string.favorites_drag_handle)

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(onClick = onToggleExpand)
                .padding(start = if (showDragHandle) 4.dp else 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showDragHandle) {
            Box(
                modifier =
                    Modifier
                        .size(48.dp)
                        .semantics { contentDescription = dragDesc }
                        .then(dragModifier),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.DragHandle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.size(34.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector =
                        if (isExpanded) Icons.Rounded.FolderOpen else Icons.Rounded.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = folder.name,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(R.string.favorites_folder_count_fmt, itemCount),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Icon(
            imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.testTag("folder_menu_${folder.id}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.favorites_more_options),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.favorites_rename_folder)) },
                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onRename()
                    },
                )
                if (canMoveUp) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.favorites_move_up)) },
                        leadingIcon = {
                            Icon(Icons.Rounded.ArrowUpward, contentDescription = null)
                        },
                        onClick = {
                            menuExpanded = false
                            onMoveUp()
                        },
                    )
                }
                if (canMoveDown) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.favorites_move_down)) },
                        leadingIcon = {
                            Icon(Icons.Rounded.ArrowDownward, contentDescription = null)
                        },
                        onClick = {
                            menuExpanded = false
                            onMoveDown()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.favorites_delete_folder)) },
                    leadingIcon = {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null)
                    },
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    },
                )
            }
        }
    }
}

@Composable
private fun ReorderableFavoritesList(
    items: List<FavoriteEntity>,
    favoriteIcons: Map<String, Bitmap>,
    indented: Boolean,
    onRename: (FavoriteEntity) -> Unit,
    onMoveToFolder: (FavoriteEntity) -> Unit,
    onRemove: (FavoriteEntity) -> Unit,
    onReorder: (List<Long>) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val defaultRowPx = with(density) { 64.dp.toPx() }
    var orderedIds by remember(items) { mutableStateOf(items.map { it.id }) }
    var draggingId by remember { mutableStateOf<Long?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var rowHeightPx by remember { mutableIntStateOf(defaultRowPx.toInt()) }

    val itemsById = remember(items) { items.associateBy { it.id } }
    val latestOrderedIds by rememberUpdatedState(orderedIds)
    val latestOnReorder by rememberUpdatedState(onReorder)

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        orderedIds.forEachIndexed { index, id ->
            val fav = itemsById[id] ?: return@forEachIndexed
            val isDraggingThis = draggingId == id

            key(id) {
                if (index > 0 && !isDraggingThis && draggingId != orderedIds[index - 1]) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    )
                }
                FavoriteOrganizerRow(
                    favorite = fav,
                    iconBitmap = favoriteIcons[fav.url],
                    indented = indented,
                    isDragging = isDraggingThis,
                    dragOffsetY = if (isDraggingThis) dragOffsetY else 0f,
                    showDragHandle = orderedIds.size > 1,
                    canMoveUp = index > 0,
                    canMoveDown = index < orderedIds.lastIndex,
                    onRename = { onRename(fav) },
                    onMoveToFolder = { onMoveToFolder(fav) },
                    onMoveUp = {
                        if (index > 0) {
                            val next = orderedIds.toMutableList()
                            val tmp = next[index - 1]
                            next[index - 1] = next[index]
                            next[index] = tmp
                            orderedIds = next
                            onReorder(next)
                        }
                    },
                    onMoveDown = {
                        if (index < orderedIds.lastIndex) {
                            val next = orderedIds.toMutableList()
                            val tmp = next[index + 1]
                            next[index + 1] = next[index]
                            next[index] = tmp
                            orderedIds = next
                            onReorder(next)
                        }
                    },
                    onRemove = { onRemove(fav) },
                    dragModifier =
                        Modifier.pointerInput(id) {
                            detectDragGestures(
                                onDragStart = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    draggingId = id
                                    dragOffsetY = 0f
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    dragOffsetY += dragAmount.y
                                    val step = rowHeightPx.toFloat().coerceAtLeast(1f)
                                    val list = latestOrderedIds.toMutableList()
                                    var idx = list.indexOf(id)
                                    while (dragOffsetY > step * 0.5f && idx in 0 until list.lastIndex) {
                                        val tmp = list[idx + 1]
                                        list[idx + 1] = id
                                        list[idx] = tmp
                                        orderedIds = list.toList()
                                        dragOffsetY -= step
                                        idx++
                                        haptic.performHapticFeedback(
                                            HapticFeedbackType.TextHandleMove
                                        )
                                    }
                                    while (dragOffsetY < -step * 0.5f && idx > 0) {
                                        val tmp = list[idx - 1]
                                        list[idx - 1] = id
                                        list[idx] = tmp
                                        orderedIds = list.toList()
                                        dragOffsetY += step
                                        idx--
                                        haptic.performHapticFeedback(
                                            HapticFeedbackType.TextHandleMove
                                        )
                                    }
                                },
                                onDragEnd = {
                                    val finalOrder = latestOrderedIds
                                    draggingId = null
                                    dragOffsetY = 0f
                                    latestOnReorder(finalOrder)
                                },
                                onDragCancel = {
                                    val finalOrder = latestOrderedIds
                                    draggingId = null
                                    dragOffsetY = 0f
                                    latestOnReorder(finalOrder)
                                },
                            )
                        },
                    modifier = Modifier.onSizeChanged { rowHeightPx = it.height },
                )
            }
        }
    }
}

@Composable
private fun FavoriteOrganizerRow(
    favorite: FavoriteEntity,
    iconBitmap: Bitmap?,
    indented: Boolean,
    isDragging: Boolean,
    dragOffsetY: Float,
    showDragHandle: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onRename: () -> Unit,
    onMoveToFolder: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    dragModifier: Modifier,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val dragDesc = stringResource(R.string.favorites_drag_handle)
    val domain = UrlUtils.extractDomain(favorite.url)
    val title = favorite.title.ifBlank { domain }

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .zIndex(if (isDragging) 1f else 0f)
                .graphicsLayer { translationY = dragOffsetY }
                .background(
                    if (isDragging) MaterialTheme.colorScheme.surfaceContainerHighest
                    else MaterialTheme.colorScheme.surfaceContainerHigh
                )
                .padding(
                    start =
                        when {
                            showDragHandle && indented -> 16.dp
                            showDragHandle -> 4.dp
                            indented -> 24.dp
                            else -> 16.dp
                        },
                    end = 4.dp,
                    top = 4.dp,
                    bottom = 4.dp,
                ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showDragHandle) {
            Box(
                modifier =
                    Modifier
                        .size(48.dp)
                        .semantics { contentDescription = dragDesc }
                        .then(dragModifier),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.DragHandle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.size(34.dp),
        ) {
            SiteIconBadge(
                bitmap = iconBitmap,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                size = 34.dp,
                fallbackIconSize = 18.dp,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (domain.isNotBlank()) {
                Text(
                    text = domain,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.testTag("favorite_manage_menu_${favorite.id}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.favorites_more_options),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_rename)) },
                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onRename()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.favorites_move_to_folder)) },
                    leadingIcon = {
                        Icon(
                            Icons.AutoMirrored.Rounded.DriveFileMove,
                            contentDescription = null,
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onMoveToFolder()
                    },
                )
                if (canMoveUp) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.favorites_move_up)) },
                        leadingIcon = {
                            Icon(Icons.Rounded.ArrowUpward, contentDescription = null)
                        },
                        onClick = {
                            menuExpanded = false
                            onMoveUp()
                        },
                    )
                }
                if (canMoveDown) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.favorites_move_down)) },
                        leadingIcon = {
                            Icon(Icons.Rounded.ArrowDownward, contentDescription = null)
                        },
                        onClick = {
                            menuExpanded = false
                            onMoveDown()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_remove)) },
                    leadingIcon = {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null)
                    },
                    onClick = {
                        menuExpanded = false
                        onRemove()
                    },
                )
            }
        }
    }
}

@Composable
private fun MoveFavoriteToFolderDialog(
    favorite: FavoriteEntity,
    folders: List<FavoriteFolderEntity>,
    onDismiss: () -> Unit,
    onSelectFolder: (String?) -> Unit,
    onCreateNewFolder: () -> Unit,
) {
    val currentFolderId =
        favorite.folderId?.takeIf { id -> folders.any { it.id == id } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.favorites_move_to_folder)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                FolderPickerOptionRow(
                    label = stringResource(R.string.favorites_top_level_option),
                    selected = currentFolderId == null,
                    isFolder = false,
                    onClick = { onSelectFolder(null) },
                )
                folders.forEach { folder ->
                    FolderPickerOptionRow(
                        label = folder.name,
                        selected = currentFolderId == folder.id,
                        isFolder = true,
                        onClick = { onSelectFolder(folder.id) },
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 6.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                )
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onCreateNewFolder)
                            .padding(horizontal = 8.dp, vertical = 10.dp)
                            .testTag("move_dialog_new_folder"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CreateNewFolder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = stringResource(R.string.favorites_new_folder),
                        style =
                            MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.Medium
                            ),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun FolderPickerOptionRow(
    label: String,
    selected: Boolean,
    isFolder: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = if (isFolder) Icons.Rounded.Folder else Icons.Rounded.FavoriteBorder,
            contentDescription = null,
            tint =
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            style =
                MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                ),
            color =
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun FolderNameDialog(
    title: String,
    confirmLabel: String,
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var textValue by remember(initialName) {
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
        title = { Text(text = title) },
        text = {
            OutlinedTextField(
                value = textValue,
                onValueChange = { textValue = it },
                label = { Text(stringResource(R.string.favorites_folder_name_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions =
                    KeyboardActions(
                        onDone = {
                            if (trimmed.isNotEmpty()) onConfirm(trimmed)
                        }
                    ),
                trailingIcon =
                    if (textValue.text.isNotEmpty()) {
                        {
                            IconButton(
                                onClick = { textValue = TextFieldValue("") },
                                modifier = Modifier.testTag("folder_name_clear_button"),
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
                        .testTag("folder_name_input"),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(trimmed) },
                enabled = trimmed.isNotEmpty(),
                modifier = Modifier.testTag("folder_name_confirm_button"),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("folder_name_cancel_button"),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
