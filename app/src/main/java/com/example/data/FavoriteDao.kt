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

    @Query("UPDATE favorites SET folderId = NULL WHERE folderId = :folderId")
    suspend fun detachFavoritesFromFolder(folderId: String)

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

    @Transaction
    suspend fun reorderFolders(orderedIds: List<String>) {
        orderedIds.forEachIndexed { index, id ->
            updateFolderPosition(id, index)
        }
    }

    @Transaction
    suspend fun deleteFolderAndKeepFavorites(folderId: String) {
        detachFavoritesFromFolder(folderId)
        deleteFolderById(folderId)
    }
}
