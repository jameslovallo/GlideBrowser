package com.example.ui.browser.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.adblock.AdBlockUiState
import com.example.data.SitePermission
import com.example.data.SitePermissions
import com.example.ui.browser.BrowserTab
import com.example.web.UrlUtils

/**
 * Site settings shown on top of the tab actions sheet. Uses the same scrim and
 * behind-the-capsule layout, with no explicit close button.
 */
@Composable
internal fun SiteSettingsSheet(
    tab: BrowserTab,
    origin: String,
    permissions: SitePermissions,
    adBlock: AdBlockUiState,
    maxHeight: Dp,
    onBackToTabActions: () -> Unit,
    onBlockAdsChanged: (Boolean) -> Unit,
    onCookieAutoAcceptChanged: (Boolean) -> Unit,
    onPermissionChanged: (SitePermission, Boolean) -> Unit,
    onClearSiteData: () -> Unit,
) {
    val capsuleClearanceBottom =
        GlideChromeMetrics.BottomMargin +
            GlideChromeMetrics.CapsuleHeight +
            GlideChromeMetrics.SheetClearanceAboveCapsule
    val domain = UrlUtils.extractDomain(origin).ifBlank { UrlUtils.extractDomain(tab.url) }
    val scrollState = rememberScrollState()

    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp,
        shadowElevation = 8.dp,
        modifier =
            Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .heightIn(max = maxHeight)
                .testTag("site_settings_sheet"),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .verticalScroll(scrollState)
                    .padding(
                        start = 20.dp,
                        end = 20.dp,
                        top = 12.dp,
                        bottom = capsuleClearanceBottom,
                    ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SiteSettingsHeader(
                tab = tab,
                domain = domain,
                onBack = onBackToTabActions,
            )

            SiteSettingsSectionTitle(stringResource(R.string.settings_section_blocking))
            SiteAdBlockingCard(
                blockAds = permissions.blockAds ?: adBlock.adBlockEnabled,
                cookieAutoAccept = permissions.cookieAutoAccept ?: adBlock.cookieAutoAccept,
                onBlockAdsChange = onBlockAdsChanged,
                onCookieAutoAcceptChange = onCookieAutoAcceptChanged,
            )

            SiteSettingsSectionTitle(stringResource(R.string.site_settings_section_storage))
            StorageCard(onClear = onClearSiteData)

            SiteSettingsSectionTitle(stringResource(R.string.site_settings_section_permissions))
            PermissionsCard(
                permissions = permissions,
                onPermissionChanged = onPermissionChanged,
            )
        }
    }
}

@Composable
private fun SiteSettingsHeader(
    tab: BrowserTab,
    domain: String,
    onBack: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.testTag("site_settings_back"),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.site_settings_back),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }

        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.size(36.dp),
        ) {
            SiteIconBadge(
                bitmap = tab.iconBitmap,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                size = 36.dp,
                fallbackIconSize = 20.dp,
            )
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.site_settings_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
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
    }
}

@Composable
private fun SiteSettingsSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
    )
}

@Composable
private fun SiteAdBlockingCard(
    blockAds: Boolean,
    cookieAutoAccept: Boolean,
    onBlockAdsChange: (Boolean) -> Unit,
    onCookieAutoAcceptChange: (Boolean) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(vertical = 2.dp)) {
            SiteAdBlockToggleRow(
                icon = Icons.Rounded.Block,
                title = stringResource(R.string.settings_block_ads),
                description = stringResource(R.string.settings_block_ads_desc),
                checked = blockAds,
                onCheckedChange = onBlockAdsChange,
                testTag = "site_setting_block_ads",
            )
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
            )
            SiteAdBlockToggleRow(
                icon = Icons.Rounded.Cookie,
                title = stringResource(R.string.settings_cookie_auto_accept),
                description = stringResource(R.string.settings_cookie_auto_accept_desc),
                checked = cookieAutoAccept,
                onCheckedChange = onCookieAutoAcceptChange,
                testTag = "site_setting_cookie_auto_accept",
            )
        }
    }
}

@Composable
private fun SiteAdBlockToggleRow(
    icon: ImageVector,
    title: String,
    description: String,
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
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun StorageCard(onClear: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.site_settings_clear_storage),
                    style =
                        MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = FontWeight.Medium
                        ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.site_settings_clear_storage_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(
                onClick = onClear,
                modifier = Modifier.testTag("site_clear_storage_button"),
            ) {
                Text(text = stringResource(R.string.site_settings_clear_action))
            }
        }
    }
}

@Composable
private fun PermissionsCard(
    permissions: SitePermissions,
    onPermissionChanged: (SitePermission, Boolean) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(vertical = 2.dp)) {
            SitePermission.entries.forEachIndexed { index, permission ->
                SitePermissionRow(
                    permission = permission,
                    checked = permissions.isAllowed(permission),
                    onCheckedChange = { allowed -> onPermissionChanged(permission, allowed) },
                )
                if (index != SitePermission.entries.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SitePermissionRow(
    permission: SitePermission,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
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
                .testTag("site_permission_${permission.name.lowercase()}")
                .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier.size(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = permission.icon(),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            text = stringResource(permission.labelRes()),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = null,
        )
    }
}

private fun SitePermission.icon(): ImageVector =
    when (this) {
        SitePermission.NOTIFICATIONS -> Icons.Rounded.Notifications
        SitePermission.LOCATION -> Icons.Rounded.LocationOn
        SitePermission.CAMERA -> Icons.Rounded.Videocam
        SitePermission.MICROPHONE -> Icons.Rounded.Mic
        SitePermission.CLIPBOARD -> Icons.Rounded.ContentPaste
    }

private fun SitePermission.labelRes(): Int =
    when (this) {
        SitePermission.NOTIFICATIONS -> R.string.site_settings_permission_notifications
        SitePermission.LOCATION -> R.string.site_settings_permission_location
        SitePermission.CAMERA -> R.string.site_settings_permission_camera
        SitePermission.MICROPHONE -> R.string.site_settings_permission_microphone
        SitePermission.CLIPBOARD -> R.string.site_settings_permission_clipboard
    }
