package com.example.data

import com.example.web.UrlUtils
import kotlinx.coroutines.flow.Flow

class FavoritesRepository(private val favoriteDao: FavoriteDao) {
    val favorites: Flow<List<FavoriteEntity>> = favoriteDao.observeAll()

    suspend fun toggleFavorite(url: String, title: String, iconUrl: String? = null): Boolean {
        val cleanUrl = url.trim()
        if (!UrlUtils.isSafeHttpUrl(cleanUrl)) return false
        val existing = favoriteDao.getByUrl(cleanUrl)
        return if (existing != null) {
            favoriteDao.deleteByUrl(cleanUrl)
            false
        } else {
            val safeTitle = title.trim().ifEmpty { UrlUtils.extractDomain(cleanUrl) }
            favoriteDao.insert(
                FavoriteEntity(
                    url = cleanUrl,
                    title = safeTitle,
                    iconUrl = iconUrl?.takeIf { UrlUtils.isSafeHttpUrl(it) },
                )
            )
            true
        }
    }

    suspend fun renameFavorite(url: String, newTitle: String) {
        val cleanUrl = url.trim()
        val cleanTitle = newTitle.trim()
        if (cleanUrl.isEmpty() || cleanTitle.isEmpty()) return
        favoriteDao.updateTitleByUrl(cleanUrl, cleanTitle)
    }

    suspend fun updateFavoriteIconUrl(url: String, iconUrl: String) {
        val cleanUrl = url.trim()
        val cleanIconUrl = iconUrl.trim()
        if (cleanUrl.isEmpty() || !UrlUtils.isSafeHttpUrl(cleanIconUrl)) return
        favoriteDao.updateIconUrlByUrl(cleanUrl, cleanIconUrl)
    }

    suspend fun removeFavorite(url: String) {
        favoriteDao.deleteByUrl(url)
    }
}
