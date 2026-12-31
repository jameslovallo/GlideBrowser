package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface OpenTabDao {
    @Query("SELECT * FROM open_tabs ORDER BY position ASC")
    suspend fun getAllOrdered(): List<OpenTabEntity>

    @Query("DELETE FROM open_tabs")
    suspend fun clearAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tabs: List<OpenTabEntity>)

    @Transaction
    suspend fun replaceAll(tabs: List<OpenTabEntity>) {
        clearAll()
        if (tabs.isNotEmpty()) {
            insertAll(tabs)
        }
    }
}
