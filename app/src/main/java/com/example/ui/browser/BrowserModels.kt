package com.example.ui.browser

import android.graphics.Bitmap
import com.example.adblock.AdBlockUiState
import com.example.data.FavoriteEntity
import com.example.data.FavoriteFolderEntity
import com.example.data.SitePermissions
import com.example.web.MediaStreamKind
import com.example.web.UrlUtils

data class BrowserTab(
    val id: String,
    val url: String = "",
    val title: String = "",
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val iconBitmap: Bitmap? = null,
    val iconUrl: String? = null,
    val isManifestIcon: Boolean = false,
    val navColorArgb: Int? = null,
    val errorMessage: String? = null,
    val scrollY: Int = 0,
    val hasExtractedManifestOrFavicon: Boolean = false,
    val isFixedHeight: Boolean = false,
) {
    val isNewTab: Boolean get() = url.isBlank()
}

enum class ArticleBlockType {
    HEADING,
    PARAGRAPH,
    QUOTE,
    LIST_ITEM,
}

data class ArticleBlock(
    val type: ArticleBlockType,
    val text: String,
)

data class ReadingArticle(
    val title: String,
    val byline: String,
    val siteName: String,
    val readMinutes: Int,
    val sourceUrl: String,
    val blocks: List<ArticleBlock>,
)

sealed interface ReadingModeState {
    data object Hidden : ReadingModeState
    data object Loading : ReadingModeState
    data class Ready(val article: ReadingArticle) : ReadingModeState
    data class Unavailable(val sourceUrl: String) : ReadingModeState
}

sealed interface ActiveSheet {
    data object None : ActiveSheet
    data object Settings : ActiveSheet
    data class TabActions(val tabId: String) : ActiveSheet
    data class SiteSettings(val tabId: String) : ActiveSheet
    data class NewTabUrl(
        val replaceTabId: String? = null,
        val initialText: String = "",
    ) : ActiveSheet
}

data class DockedVideo(
    val id: String,
    val sourceTabId: String,
    val pageUrl: String,
    val title: String,
    val aspectRatio: Float,
    val startPositionMs: Long,
    val isLive: Boolean = false,
    val userAgent: String? = null,
    /** Direct HLS/DASH/progressive URL played by the native player. */
    val streamUrl: String,
    val streamKind: MediaStreamKind? = null,
    val streamHeaders: Map<String, String> = emptyMap(),
    /** Token for the local proxy session owned by this video, if playback uses one. */
    val proxySessionToken: String? = null,
) {
    /** Clamped strictly inside Android PictureInPictureParams bounds [1:2.39, 2.39:1]. */
    val safePipAspectRatio: Float
        get() = aspectRatio.takeIf { it.isFinite() && it > 0f }?.coerceIn(0.42f, 2.39f) ?: (16f / 9f)
}

data class BrowserUiState(
    val tabs: List<BrowserTab> = emptyList(),
    val activeTabId: String? = null,
    val isInitialized: Boolean = false,
    val activeSheet: ActiveSheet = ActiveSheet.None,
    val isBottomChromeVisible: Boolean = true,
    val favorites: List<FavoriteEntity> = emptyList(),
    val favoriteFolders: List<FavoriteFolderEntity> = emptyList(),
    val favoriteIcons: Map<String, Bitmap> = emptyMap(),
    val readingMode: ReadingModeState = ReadingModeState.Hidden,
    val readingFontScale: Float = 1.0f,
    val pullProgress: Float = 0f,
    val isRefreshing: Boolean = false,
    val statusMessage: String? = null,
    val dockedVideo: DockedVideo? = null,
    val sitePermissions: Map<String, SitePermissions> = emptyMap(),
    val adBlock: AdBlockUiState = AdBlockUiState(),
    val cacheSizeBytes: Long = 0L,
) {
    fun permissionsForOrigin(origin: String?): SitePermissions {
        val normalized = UrlUtils.extractOrigin(origin) ?: return SitePermissions()
        return sitePermissions[normalized] ?: SitePermissions()
    }

    val activeTab: BrowserTab?
        get() = tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull()

    val favoriteUrls: Set<String>
        get() = favorites.mapTo(hashSetOf()) { it.url }
}
