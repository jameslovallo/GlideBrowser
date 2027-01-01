package com.example.data

import com.example.web.UrlUtils
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/** One entry in the shared top-level ordering of folders and ungrouped favorites. */
sealed interface TopLevelFavoriteItem {
    data class Folder(val id: String) : TopLevelFavoriteItem

    data class Favorite(val id: Long) : TopLevelFavoriteItem
}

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
            val nextPosition = (minTopLevelPosition() ?: 1) - 1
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
        val nextPos = (maxTopLevelPosition() ?: -1) + 1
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

    suspend fun reorderTopLevel(items: List<TopLevelFavoriteItem>) {
        if (items.isEmpty()) return
        val folderPositions = mutableListOf<Pair<String, Int>>()
        val favoritePositions = mutableListOf<Pair<Long, Int>>()
        items.forEachIndexed { index, item ->
            when (item) {
                is TopLevelFavoriteItem.Folder -> folderPositions.add(item.id to index)
                is TopLevelFavoriteItem.Favorite -> favoritePositions.add(item.id to index)
            }
        }
        favoriteDao.reorderTopLevel(folderPositions, favoritePositions)
    }

    suspend fun moveFavoriteToFolder(favoriteId: Long, folderId: String?) {
        val nextPos =
            if (folderId == null) {
                (maxTopLevelPosition() ?: -1) + 1
            } else {
                (favoriteDao.getMaxFavoritePositionInFolder(folderId) ?: -1) + 1
            }
        favoriteDao.moveFavorite(favoriteId, folderId, nextPos)
    }

    private suspend fun minTopLevelPosition(): Int? =
        listOfNotNull(
            favoriteDao.getMinFolderPosition(),
            favoriteDao.getMinRootPosition(),
        ).minOrNull()

    private suspend fun maxTopLevelPosition(): Int? =
        listOfNotNull(
            favoriteDao.getMaxFolderPosition(),
            favoriteDao.getMaxFavoritePositionInFolder(null),
        ).maxOrNull()

    suspend fun createFolderAndMoveFavorite(folderName: String, favoriteId: Long): String? {
        val folderId = createFolder(folderName) ?: return null
        moveFavoriteToFolder(favoriteId, folderId)
        return folderId
    }
}
