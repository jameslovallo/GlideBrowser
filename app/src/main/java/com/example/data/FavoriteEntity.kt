package com.example.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "favorites",
    indices = [Index(value = ["url"], unique = true)],
)
data class FavoriteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    val iconUrl: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val folderId: String? = null,
    val position: Int = 0,
)
