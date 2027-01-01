package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY position ASC, createdAt DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorite_folders ORDER BY position ASC, createdAt ASC")
    fun observeAllFolders(): Flow<List<FavoriteFolderEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE url = :url)")
    fun observeIsFavorite(url: String): Flow<Boolean>

    @Query("SELECT * FROM favorites WHERE url = :url LIMIT 1")
    suspend fun getByUrl(url: String): FavoriteEntity?

    @Query("SELECT MIN(position) FROM favorites WHERE folderId IS NULL")
    suspend fun getMinRootPosition(): Int?

    @Query("SELECT MIN(position) FROM favorite_folders")
    suspend fun getMinFolderPosition(): Int?

    @Query("SELECT id FROM favorites WHERE folderId = :folderId ORDER BY position ASC, createdAt DESC")
    suspend fun getFavoriteIdsInFolder(folderId: String): List<Long>

    @Query("SELECT MAX(position) FROM favorites WHERE folderId IS :folderId")
    suspend fun getMaxFavoritePositionInFolder(folderId: String?): Int?

    @Query("SELECT MAX(position) FROM favorite_folders")
    suspend fun getMaxFolderPosition(): Int?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(favorite: FavoriteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFolder(folder: FavoriteFolderEntity)

    @Query("UPDATE favorites SET title = :title WHERE url = :url")
    suspend fun updateTitleByUrl(url: String, title: String)

    @Query("UPDATE favorites SET iconUrl = :iconUrl WHERE url = :url")
    suspend fun updateIconUrlByUrl(url: String, iconUrl: String)

    @Query("UPDATE favorites SET position = :position WHERE id = :id")
    suspend fun updateFavoritePosition(id: Long, position: Int)

    @Query("UPDATE favorites SET folderId = :folderId, position = :position WHERE id = :id")
    suspend fun moveFavorite(id: Long, folderId: String?, position: Int)

    @Query("UPDATE favorite_folders SET name = :name WHERE id = :id")
    suspend fun updateFolderName(id: String, name: String)

    @Query("UPDATE favorite_folders SET position = :position WHERE id = :id")
    suspend fun updateFolderPosition(id: String, position: Int)

    @Query("DELETE FROM favorite_folders WHERE id = :id")
    suspend fun deleteFolderById(id: String)

    @Query("DELETE FROM favorites WHERE url = :url")
    suspend fun deleteByUrl(url: String)

    @Transaction
    suspend fun reorderFavorites(orderedIds: List<Long>) {
        orderedIds.forEachIndexed { index, id ->
            updateFavoritePosition(id, index)
        }
    }

    /**
     * Persists one shared ordering across folders and top-level favorites, so both lists can
     * be rearranged together. Positions are the combined index of each item.
     */
    @Transaction
    suspend fun reorderTopLevel(
        folderPositions: List<Pair<String, Int>>,
        favoritePositions: List<Pair<Long, Int>>,
    ) {
        folderPositions.forEach { (id, position) -> updateFolderPosition(id, position) }
        favoritePositions.forEach { (id, position) -> updateFavoritePosition(id, position) }
    }

    @Transaction
    suspend fun deleteFolderAndKeepFavorites(folderId: String) {
        // Detached favorites join the end of the shared top-level order.
        val nextStart =
            maxOf(
                getMaxFolderPosition() ?: -1,
                getMaxFavoritePositionInFolder(null) ?: -1,
            ) + 1
        getFavoriteIdsInFolder(folderId).forEachIndexed { index, id ->
            moveFavorite(id, null, nextStart + index)
        }
        deleteFolderById(folderId)
    }
}
