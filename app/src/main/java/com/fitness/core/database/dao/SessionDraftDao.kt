package com.fitness.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.fitness.core.database.entity.SessionDraftEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDraftDao {
    @Query("SELECT * FROM session_drafts WHERE draftKey = 'active' LIMIT 1")
    suspend fun getActiveDraft(): SessionDraftEntity?

    @Query("SELECT * FROM session_drafts WHERE draftKey = 'active' LIMIT 1")
    fun observeActiveDraft(): Flow<SessionDraftEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(draft: SessionDraftEntity)

    @Query("DELETE FROM session_drafts WHERE draftKey = 'active'")
    suspend fun clearActiveDraft()
}
