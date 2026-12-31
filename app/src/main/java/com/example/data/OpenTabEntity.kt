package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "open_tabs")
data class OpenTabEntity(
    @PrimaryKey val id: String,
    val url: String,
    val title: String,
    val iconUrl: String? = null,
    val navColorArgb: Int? = null,
    val position: Int,
    val isActive: Boolean,
)
