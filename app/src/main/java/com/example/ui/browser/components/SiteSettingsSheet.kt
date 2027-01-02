package com.example.ui.browser.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Cookie
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.adblock.AdBlockUiState
import com.example.data.RuntimePermissionTracker
import com.example.data.SitePermission
import com.example.data.SitePermissions
import com.example.ui.browser.BrowserTab
import com.example.web.UrlUtils

/** Full-screen site settings page opened from the tab actions sheet. */
@Composable
internal fun SiteSettingsPage(
    tab: BrowserTab,
    origin: String,
    permissions: SitePermissions,
    adBlock: AdBlockUiState,
    onBackToTabActions: () -> Unit,
    onBlockAdsChanged: (Boolean) -> Unit,
    onCookieAutoAcceptChanged: (Boolean) -> Unit,
    onPaywallBypassChanged: (Boolean) -> Unit,
    onPermissionChanged: (SitePermission, Boolean) -> Unit,
    onClearSiteData: () -> Unit,
) {
    val domain = UrlUtils.extractDomain(origin).ifBlank { UrlUtils.extractDomain(tab.url) }
    val scrollState = rememberScrollState()

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize().testTag("site_settings_page"),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(
                        WindowInsets.statusBars.union(WindowInsets.navigationBars)
                    )
        ) {
            SiteSettingsHeader(
                tab = tab,
                domain = domain,
                onBack = onBackToTabActions,
            )

            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(
                            start = 20.dp,
                            end = 20.dp,
                            top = 8.dp,
                            bottom = 32.dp,
                        ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SiteSettingsSectionTitle(stringResource(R.string.settings_section_blocking))
                SiteAdBlockingCard(
                    blockAds = permissions.blockAds ?: adBlock.adBlockEnabled,
                    cookieAutoAccept = permissions.cookieAutoAccept ?: adBlock.cookieAutoAccept,
                    paywallBypass = permissions.paywallBypass ?: adBlock.paywallBypassEnabled,
                    onBlockAdsChange = onBlockAdsChanged,
                    onCookieAutoAcceptChange = onCookieAutoAcceptChanged,
                    onPaywallBypassChange = onPaywallBypassChanged,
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
}

@Composable
private fun SiteSettingsHeader(
    tab: BrowserTab,
    domain: String,
    onBack: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.testTag("site_settings_back"),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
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
    paywallBypass: Boolean,
    onBlockAdsChange: (Boolean) -> Unit,
    onCookieAutoAcceptChange: (Boolean) -> Unit,
    onPaywallBypassChange: (Boolean) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(vertical = 2.dp)) {
            SiteAdBlockToggleRow(
                icon = Icons.Outlined.Block,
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
                icon = Icons.Outlined.Cookie,
                title = stringResource(R.string.settings_cookie_auto_accept),
                description = stringResource(R.string.settings_cookie_auto_accept_desc),
                checked = cookieAutoAccept,
                onCheckedChange = onCookieAutoAcceptChange,
                testTag = "site_setting_cookie_auto_accept",
            )
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
            )
            SiteAdBlockToggleRow(
                icon = Icons.Outlined.LockOpen,
                title = stringResource(R.string.settings_bypass_paywalls),
                description = stringResource(R.string.settings_bypass_paywalls_desc),
                checked = paywallBypass,
                onCheckedChange = onPaywallBypassChange,
                testTag = "site_setting_paywall_bypass",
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
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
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
    val context = LocalContext.current
    val activity = remember(context) { context.findOwnerActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    var permissionRefreshTick by remember { mutableIntStateOf(0) }
    var pendingPermission by remember { mutableStateOf<SitePermission?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionRefreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val runtimePermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            val requested = pendingPermission
            pendingPermission = null
            permissionRefreshTick++
            if (requested != null && requested.isAndroidPermissionGranted(context)) {
                onPermissionChanged(requested, true)
            }
        }

    fun openAppPermissionSettings() {
        val intent =
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            )
        runCatching { context.startActivity(intent) }
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(vertical = 2.dp)) {
            SitePermission.entries.forEachIndexed { index, permission ->
                val isSupported = permission.isSupportedInWebView
                val siteAllowed = permissions.isAllowed(permission)
                val osGranted =
                    remember(permission, permissionRefreshTick, context) {
                        isSupported && permission.isAndroidPermissionGranted(context)
                    }
                val isBlockedInSystemSettings =
                    remember(permission, permissionRefreshTick, osGranted, context, activity) {
                        if (!isSupported || osGranted) {
                            false
                        } else {
                            val androidPerms = permission.androidPermissions()
                            val wasRequested =
                                RuntimePermissionTracker.wasRequested(context, androidPerms)
                            val canShowRationale =
                                activity != null &&
                                    androidPerms.any {
                                        ActivityCompat.shouldShowRequestPermissionRationale(
                                            activity,
                                            it,
                                        )
                                    }
                            wasRequested && !canShowRationale
                        }
                    }

                val statusText =
                    when {
                        permission == SitePermission.NOTIFICATIONS ->
                            stringResource(R.string.site_settings_permission_unsupported)
                        permission == SitePermission.CLIPBOARD ->
                            stringResource(R.string.site_settings_permission_managed_android)
                        osGranted && siteAllowed ->
                            stringResource(R.string.site_settings_permission_allowed)
                        osGranted && !siteAllowed ->
                            stringResource(R.string.site_settings_permission_blocked_site)
                        isBlockedInSystemSettings ->
                            stringResource(R.string.site_settings_permission_blocked_android)
                        else -> stringResource(R.string.site_settings_permission_needs_android)
                    }

                SitePermissionRow(
                    permission = permission,
                    statusText = statusText,
                    showToggle = isSupported,
                    checked = isSupported && osGranted && siteAllowed,
                    statusIsWarning = isSupported && !osGranted,
                    onCheckedChange = { wantEnabled ->
                        if (!wantEnabled) {
                            onPermissionChanged(permission, false)
                        } else if (osGranted) {
                            onPermissionChanged(permission, true)
                        } else if (activity == null || isBlockedInSystemSettings) {
                            openAppPermissionSettings()
                        } else {
                            val androidPerms = permission.androidPermissions()
                            pendingPermission = permission
                            RuntimePermissionTracker.markRequested(context, androidPerms)
                            val launched =
                                runCatching {
                                        runtimePermissionLauncher.launch(androidPerms.toTypedArray())
                                    }
                                    .isSuccess
                            if (!launched) {
                                pendingPermission = null
                                openAppPermissionSettings()
                            }
                        }
                    },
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
    statusText: String,
    showToggle: Boolean,
    checked: Boolean,
    statusIsWarning: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val rowModifier =
        if (showToggle) {
            Modifier.fillMaxWidth()
                .heightIn(min = 56.dp)
                .toggleable(
                    value = checked,
                    role = Role.Switch,
                    onValueChange = onCheckedChange,
                )
                .testTag("site_permission_${permission.name.lowercase()}")
                .padding(horizontal = 16.dp, vertical = 10.dp)
        } else {
            Modifier.fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag("site_permission_${permission.name.lowercase()}")
                .padding(horizontal = 16.dp, vertical = 10.dp)
        }

    Row(
        modifier = rowModifier,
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
                tint =
                    if (showToggle) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(20.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(permission.labelRes()),
                style = MaterialTheme.typography.bodyLarge,
                color =
                    if (showToggle) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color =
                    if (statusIsWarning) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (showToggle) {
            Switch(
                checked = checked,
                onCheckedChange = null,
            )
        }
    }
}

private fun Context.findOwnerActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private fun SitePermission.icon(): ImageVector =
    when (this) {
        SitePermission.NOTIFICATIONS -> Icons.Outlined.Notifications
        SitePermission.LOCATION -> Icons.Outlined.LocationOn
        SitePermission.CAMERA -> Icons.Outlined.Videocam
        SitePermission.MICROPHONE -> Icons.Outlined.Mic
        SitePermission.CLIPBOARD -> Icons.Outlined.ContentPaste
    }

private fun SitePermission.labelRes(): Int =
    when (this) {
        SitePermission.NOTIFICATIONS -> R.string.site_settings_permission_notifications
        SitePermission.LOCATION -> R.string.site_settings_permission_location
        SitePermission.CAMERA -> R.string.site_settings_permission_camera
        SitePermission.MICROPHONE -> R.string.site_settings_permission_microphone
        SitePermission.CLIPBOARD -> R.string.site_settings_permission_clipboard
    }
