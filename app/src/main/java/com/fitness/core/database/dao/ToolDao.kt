package com.fitness.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.fitness.core.database.entity.HiitTemplateEntity
import com.fitness.core.database.entity.TrainingMemoEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ToolDao {
    // HIIT 模板
    @Query("SELECT * FROM hiit_templates ORDER BY updated_at DESC, id DESC")
    fun observeHiitTemplates(): Flow<List<HiitTemplateEntity>>

    @Query("SELECT * FROM hiit_templates ORDER BY updated_at DESC, id DESC")
    suspend fun getAllHiitTemplates(): List<HiitTemplateEntity>

    @Query("SELECT * FROM hiit_templates WHERE uuid = :uuid LIMIT 1")
    suspend fun findHiitTemplateByUuid(uuid: String): HiitTemplateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHiitTemplate(template: HiitTemplateEntity): Long

    @Query("DELETE FROM hiit_templates WHERE id = :id")
    suspend fun deleteHiitTemplateById(id: Long)

    @Query("DELETE FROM hiit_templates")
    suspend fun deleteAllHiitTemplates()

    // 训练备忘录
    @Query("SELECT * FROM training_memos ORDER BY is_pinned DESC, updated_at DESC, id DESC")
    fun observeMemos(): Flow<List<TrainingMemoEntity>>

    @Query("SELECT * FROM training_memos ORDER BY is_pinned DESC, updated_at DESC, id DESC")
    suspend fun getAllMemos(): List<TrainingMemoEntity>

    @Query("SELECT * FROM training_memos WHERE uuid = :uuid LIMIT 1")
    suspend fun findMemoByUuid(uuid: String): TrainingMemoEntity?

    @Query(
        """
        SELECT * FROM training_memos
        WHERE title LIKE '%' || :query || '%' OR content LIKE '%' || :query || '%' OR tags LIKE '%' || :query || '%'
        ORDER BY is_pinned DESC, updated_at DESC, id DESC
        """,
    )
    fun searchMemos(query: String): Flow<List<TrainingMemoEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemo(memo: TrainingMemoEntity): Long

    @Query("DELETE FROM training_memos WHERE id = :id")
    suspend fun deleteMemoById(id: Long)

    @Query("DELETE FROM training_memos")
    suspend fun deleteAllMemos()

    // 最近有氧项目（供有氧工具常用/最近置顶）
    @Query(
        """
        SELECT cardio_activity FROM workout_sessions
        WHERE is_draft = 0 AND session_type = 'CARDIO'
          AND cardio_activity IS NOT NULL AND cardio_activity != ''
        ORDER BY COALESCE(finished_at, started_at) DESC, id DESC
        LIMIT :limit
        """,
    )
    fun observeRecentCardioActivities(limit: Int = 50): Flow<List<String>>

    @Query(
        """
        SELECT cardio_activity FROM workout_sessions
        WHERE is_draft = 0 AND session_type = 'CARDIO'
          AND cardio_activity IS NOT NULL AND cardio_activity != ''
        ORDER BY COALESCE(finished_at, started_at) DESC, id DESC
        LIMIT :limit
        """,
    )
    suspend fun getRecentCardioActivities(limit: Int = 50): List<String>
}
