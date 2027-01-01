package com.example.data

import com.example.web.UrlUtils
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class FavoritesRepository(private val favoriteDao: FavoriteDao) {
    val favorites: Flow<List<FavoriteEntity>> = favoriteDao.observeAll()
    val favoriteFolders: Flow<List<FavoriteFolderEntity>> = favoriteDao.observeAllFolders()

    suspend fun toggleFavorite(url: String, title: String, iconUrl: String? = null): Boolean {
        val cleanUrl = url.trim()
        if (!UrlUtils.isSafeHttpUrl(cleanUrl)) return false
        val existing = favoriteDao.getByUrl(cleanUrl)
        return if (existing != null) {
            favoriteDao.deleteByUrl(cleanUrl)
            false
        } else {
            val safeTitle = title.trim().ifEmpty { UrlUtils.extractDomain(cleanUrl) }
            val nextPosition = (favoriteDao.getMinRootPosition() ?: 1) - 1
            favoriteDao.insert(
                FavoriteEntity(
                    url = cleanUrl,
                    title = safeTitle,
                    iconUrl = iconUrl?.takeIf { UrlUtils.isSafeHttpUrl(it) },
                    position = nextPosition,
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

    suspend fun reorderFavorites(orderedIds: List<Long>) {
        if (orderedIds.isEmpty()) return
        favoriteDao.reorderFavorites(orderedIds)
    }

    suspend fun createFolder(name: String): String? {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return null
        val id = "folder_${UUID.randomUUID()}"
        val nextPos = (favoriteDao.getMaxFolderPosition() ?: -1) + 1
        favoriteDao.insertFolder(
            FavoriteFolderEntity(
                id = id,
                name = cleanName,
                position = nextPos,
            )
        )
        return id
    }

    suspend fun renameFolder(folderId: String, newName: String) {
        val cleanName = newName.trim()
        if (folderId.isBlank() || cleanName.isEmpty()) return
        favoriteDao.updateFolderName(folderId, cleanName)
    }

    suspend fun deleteFolder(folderId: String) {
        if (folderId.isBlank()) return
        favoriteDao.deleteFolderAndKeepFavorites(folderId)
    }

    suspend fun reorderFolders(orderedIds: List<String>) {
        if (orderedIds.isEmpty()) return
        favoriteDao.reorderFolders(orderedIds)
    }

    suspend fun moveFavoriteToFolder(favoriteId: Long, folderId: String?) {
        val nextPos = (favoriteDao.getMaxFavoritePositionInFolder(folderId) ?: -1) + 1
        favoriteDao.moveFavorite(favoriteId, folderId, nextPos)
    }

    suspend fun createFolderAndMoveFavorite(folderName: String, favoriteId: Long): String? {
        val folderId = createFolder(folderName) ?: return null
        moveFavoriteToFolder(favoriteId, folderId)
        return folderId
    }
}
