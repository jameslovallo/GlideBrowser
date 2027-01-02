package com.example.ui.browser.components

import android.graphics.Bitmap
import android.text.format.Formatter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Cookie
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.adblock.AdBlockUiState
import com.example.adblock.DEFAULT_FILTER_SOURCES
import com.example.adblock.FilterGroup
import com.example.adblock.FilterListSource
import com.example.data.FavoriteEntity
import com.example.data.FavoriteFolderEntity
import com.example.data.TopLevelFavoriteItem
import com.example.ui.theme.GlideMotion
import java.text.DateFormat
import java.util.Date

/** Full-screen settings page opened by tapping and holding the new tab button. */
@Composable
internal fun SettingsPage(
    state: AdBlockUiState,
    favorites: List<FavoriteEntity>,
    favoriteFolders: List<FavoriteFolderEntity>,
    favoriteIcons: Map<String, Bitmap>,
    onBack: () -> Unit,
    onAdBlockEnabledChange: (Boolean) -> Unit,
    onCookieAutoAcceptChange: (Boolean) -> Unit,
    onAutoUpdateChange: (Boolean) -> Unit,
    onUpdateIntervalChange: (Int) -> Unit,
    onUpdateNow: () -> Unit,
    onFilterListEnabledChange: (String, Boolean) -> Unit,
    cacheSizeBytes: Long,
    onClearCache: () -> Unit,
    onClearHistory: () -> Unit,
    onRenameFavorite: (url: String, newTitle: String) -> Unit,
    onRemoveFavorite: (url: String) -> Unit,
    onReorderFavorites: (orderedIds: List<Long>) -> Unit,
    onCreateFavoriteFolder: (name: String) -> Unit,
    onRenameFavoriteFolder: (folderId: String, newName: String) -> Unit,
    onDeleteFavoriteFolder: (folderId: String) -> Unit,
    onReorderTopLevel: (items: List<TopLevelFavoriteItem>) -> Unit,
    onMoveFavoriteToFolder: (favoriteId: Long, folderId: String?) -> Unit,
    onCreateFolderAndMoveFavorite: (folderName: String, favoriteId: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showFavoritesManager by remember { mutableStateOf(false) }

    AnimatedContent(
        targetState = showFavoritesManager,
        transitionSpec = {
            if (targetState) {
                (slideInHorizontally(GlideMotion.spatialFastSpring()) { it / 3 } +
                        fadeIn(GlideMotion.effectsSpring()))
                    .togetherWith(
                        slideOutHorizontally(GlideMotion.spatialFastSpring()) { -it / 5 } +
                            fadeOut(GlideMotion.effectsSpring())
                    )
            } else {
                (slideInHorizontally(GlideMotion.spatialFastSpring()) { -it / 5 } +
                        fadeIn(GlideMotion.effectsSpring()))
                    .togetherWith(
                        slideOutHorizontally(GlideMotion.spatialFastSpring()) { it / 3 } +
                            fadeOut(GlideMotion.effectsSpring())
                    )
            }
        },
        label = "settingsSubPage",
        modifier = modifier.fillMaxSize(),
    ) { managingFavorites ->
        if (managingFavorites) {
            FavoritesSettingsScreen(
                favorites = favorites,
                folders = favoriteFolders,
                favoriteIcons = favoriteIcons,
                onBack = { showFavoritesManager = false },
                onRenameFavorite = onRenameFavorite,
                onRemoveFavorite = onRemoveFavorite,
                onReorderFavorites = onReorderFavorites,
                onCreateFolder = onCreateFavoriteFolder,
                onRenameFolder = onRenameFavoriteFolder,
                onDeleteFolder = onDeleteFavoriteFolder,
                onReorderTopLevel = onReorderTopLevel,
                onMoveFavoriteToFolder = onMoveFavoriteToFolder,
                onCreateFolderAndMoveFavorite = onCreateFolderAndMoveFavorite,
            )
        } else {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxSize().testTag("settings_page"),
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(
                                WindowInsets.statusBars.union(WindowInsets.navigationBars)
                            )
                ) {
                    Row(
                        modifier =
                            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("settings_back_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.settings_back),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text = stringResource(R.string.settings_title),
                            style =
                                MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.SemiBold
                                ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    Column(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(
                                    start = 20.dp,
                                    end = 20.dp,
                                    top = 8.dp,
                                    bottom = 32.dp,
                                ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SettingsSectionTitle(stringResource(R.string.settings_section_favorites))
                        FavoritesSummaryCard(
                            favoriteCount = favorites.size,
                            folderCount = favoriteFolders.size,
                            onClick = { showFavoritesManager = true },
                        )

                        SettingsSectionTitle(stringResource(R.string.settings_section_privacy))
                        PrivacyCard(
                            state = state,
                            cacheSizeBytes = cacheSizeBytes,
                            onAdBlockEnabledChange = onAdBlockEnabledChange,
                            onCookieAutoAcceptChange = onCookieAutoAcceptChange,
                            onClearCache = onClearCache,
                            onClearHistory = onClearHistory,
                        )

                        SettingsSectionTitle(stringResource(R.string.settings_section_filter_lists))
                        FilterListsCard(
                            state = state,
                            onAutoUpdateChange = onAutoUpdateChange,
                            onUpdateIntervalChange = onUpdateIntervalChange,
                            onUpdateNow = onUpdateNow,
                            onFilterListEnabledChange = onFilterListEnabledChange,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyCard(
    state: AdBlockUiState,
    cacheSizeBytes: Long,
    onAdBlockEnabledChange: (Boolean) -> Unit,
    onCookieAutoAcceptChange: (Boolean) -> Unit,
    onClearCache: () -> Unit,
    onClearHistory: () -> Unit,
) {
    val context = LocalContext.current
    val cacheSizeText =
        remember(cacheSizeBytes, context) {
            Formatter.formatShortFileSize(context, cacheSizeBytes.coerceAtLeast(0L))
        }

    SettingsCard {
        SettingsToggleRow(
            icon = Icons.Outlined.Block,
            title = stringResource(R.string.settings_block_ads),
            description = stringResource(R.string.settings_block_ads_desc),
            checked = state.adBlockEnabled,
            onCheckedChange = onAdBlockEnabledChange,
            testTag = "settings_adblock_toggle",
        )
        SettingsDivider()
        SettingsToggleRow(
            icon = Icons.Outlined.Cookie,
            title = stringResource(R.string.settings_cookie_auto_accept),
            description = stringResource(R.string.settings_cookie_auto_accept_desc),
            checked = state.cookieAutoAccept,
            onCheckedChange = onCookieAutoAcceptChange,
            testTag = "settings_cookie_toggle",
        )
        SettingsDivider()
        SettingsActionRow(
            icon = Icons.Outlined.DeleteOutline,
            title = stringResource(R.string.settings_clear_cache),
            description = stringResource(R.string.settings_clear_cache_desc_fmt, cacheSizeText),
            actionLabel = stringResource(R.string.settings_clear_cache_action),
            onClick = onClearCache,
            testTag = "settings_clear_cache_button",
        )
        SettingsDivider()
        SettingsActionRow(
            icon = Icons.Outlined.History,
            title = stringResource(R.string.settings_clear_history),
            description = stringResource(R.string.settings_clear_history_desc),
            actionLabel = stringResource(R.string.settings_clear_cache_action),
            onClick = onClearHistory,
            testTag = "settings_clear_history_button",
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    description: String,
    actionLabel: String,
    onClick: () -> Unit,
    testTag: String,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(
            onClick = onClick,
            modifier = Modifier.testTag(testTag),
        ) {
            Text(text = actionLabel)
        }
    }
}

@Composable
private fun FavoritesSummaryCard(
    favoriteCount: Int,
    folderCount: Int,
    onClick: () -> Unit,
) {
    val summary =
        when {
            favoriteCount == 0 && folderCount == 0 ->
                stringResource(R.string.settings_manage_favorites_empty)
            folderCount > 0 ->
                stringResource(
                    R.string.settings_manage_favorites_summary_with_folders,
                    favoriteCount,
                    folderCount,
                )
            else -> stringResource(R.string.settings_manage_favorites_summary, favoriteCount)
        }

    SettingsCard {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onClick)
                    .testTag("settings_manage_favorites_row")
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Bookmarks,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_manage_favorites),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun FilterListsCard(
    state: AdBlockUiState,
    onAutoUpdateChange: (Boolean) -> Unit,
    onUpdateIntervalChange: (Int) -> Unit,
    onUpdateNow: () -> Unit,
    onFilterListEnabledChange: (String, Boolean) -> Unit,
) {
    var listsExpanded by remember { mutableStateOf(false) }
    val enabledCount =
        remember(state.enabledFilterListIds) {
            DEFAULT_FILTER_SOURCES.count { it.id in state.enabledFilterListIds }
        }
    val neverText = stringResource(R.string.settings_last_updated_never)
    val lastUpdatedText =
        remember(state.lastUpdatedMillis, neverText) {
            if (state.lastUpdatedMillis <= 0L) {
                neverText
            } else {
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    .format(Date(state.lastUpdatedMillis))
            }
        }
    SettingsCard {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Update,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_last_updated),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = lastUpdatedText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalButton(
                onClick = onUpdateNow,
                enabled = !state.isUpdating,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 14.dp),
                modifier =
                    Modifier
                        .height(40.dp)
                        .testTag("settings_update_now_button"),
            ) {
                if (state.isUpdating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.settings_updating))
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.settings_update_now))
                }
            }
        }
        if (state.lastUpdateHadErrors) {
            Text(
                text = stringResource(R.string.settings_update_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            )
        }
        SettingsDivider()
        SettingsToggleRow(
            icon = Icons.Outlined.Schedule,
            title = stringResource(R.string.settings_auto_update),
            checked = state.autoUpdateEnabled,
            onCheckedChange = onAutoUpdateChange,
            testTag = "settings_auto_update_toggle",
        )
        if (state.autoUpdateEnabled) {
            SettingsDivider()
            UpdateIntervalRow(
                intervalHours = state.updateIntervalHours,
                onUpdateIntervalChange = onUpdateIntervalChange,
            )
        }
        SettingsDivider()
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable { listsExpanded = !listsExpanded }
                    .testTag("settings_filter_lists_accordion")
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.FilterList,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_section_filter_lists),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text =
                        stringResource(
                            R.string.settings_filter_lists_accordion_summary,
                            enabledCount,
                            DEFAULT_FILTER_SOURCES.size,
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector =
                    if (listsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
        AnimatedVisibility(
            visible = listsExpanded,
            enter = expandVertically(GlideMotion.spatialFastSpring()) + fadeIn(GlideMotion.effectsSpring()),
            exit = shrinkVertically(GlideMotion.spatialFastSpring()) + fadeOut(GlideMotion.effectsSpring()),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                for (source in DEFAULT_FILTER_SOURCES) {
                    SettingsDivider()
                    FilterListToggleRow(
                        icon = filterListIcon(source),
                        title = source.title,
                        checked = source.id in state.enabledFilterListIds,
                        onCheckedChange = { enabled ->
                            onFilterListEnabledChange(source.id, enabled)
                        },
                        testTag = "settings_filter_list_${source.id}",
                    )
                }
            }
        }
    }
}

private fun filterListIcon(source: FilterListSource): ImageVector =
    when {
        source.group == FilterGroup.COOKIE -> Icons.Outlined.Cookie
        source.id == "ublock-privacy" -> Icons.Outlined.Lock
        source.id == "peter-lowe" -> Icons.Outlined.Public
        else -> Icons.Outlined.FilterList
    }

@Composable
private fun FilterListToggleRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .toggleable(
                    value = checked,
                    role = Role.Switch,
                    onValueChange = onCheckedChange,
                )
                .testTag(testTag)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun UpdateIntervalRow(
    intervalHours: Int,
    onUpdateIntervalChange: (Int) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable { menuOpen = true }
                    .testTag("settings_update_interval")
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Timer,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = stringResource(R.string.settings_update_schedule),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(intervalLabelRes(intervalHours)),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Icon(
                imageVector = Icons.Outlined.ArrowDropDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            for (hours in listOf(6, 12, 24, 168)) {
                DropdownMenuItem(
                    text = { Text(stringResource(intervalLabelRes(hours))) },
                    leadingIcon = {
                        Icon(
                            imageVector =
                                if (hours == intervalHours) Icons.Outlined.Check
                                else Icons.Outlined.Timer,
                            contentDescription = null,
                        )
                    },
                    onClick = {
                        menuOpen = false
                        onUpdateIntervalChange(hours)
                    },
                    modifier = Modifier.testTag("settings_interval_$hours"),
                )
            }
        }
    }
}

private fun intervalLabelRes(hours: Int): Int =
    when (hours) {
        6 -> R.string.settings_interval_6h
        12 -> R.string.settings_interval_12h
        168 -> R.string.settings_interval_168h
        else -> R.string.settings_interval_24h
    }

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp),
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(vertical = 2.dp)) { content() }
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
    )
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    description: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .toggleable(
                    value = checked,
                    role = Role.Switch,
                    onValueChange = onCheckedChange,
                )
                .testTag(testTag)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (description != null) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
