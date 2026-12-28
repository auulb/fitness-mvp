package com.fitness.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.fitness.core.database.entity.SupersetGroupEntity
import com.fitness.core.database.entity.SupersetGroupItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SupersetDao {
    @Query("SELECT * FROM superset_groups ORDER BY updated_at DESC, id DESC")
    fun observeAllGroups(): Flow<List<SupersetGroupEntity>>

    @Query("SELECT * FROM superset_groups ORDER BY updated_at DESC, id DESC")
    suspend fun getAllGroups(): List<SupersetGroupEntity>

    @Query("SELECT * FROM superset_groups WHERE uuid = :uuid LIMIT 1")
    suspend fun findGroupByUuid(uuid: String): SupersetGroupEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroup(group: SupersetGroupEntity): Long

    @Update
    suspend fun updateGroup(group: SupersetGroupEntity)

    @Query("DELETE FROM superset_groups WHERE id = :id")
    suspend fun deleteGroupById(id: Long)

    @Query("DELETE FROM superset_groups WHERE uuid = :uuid")
    suspend fun deleteGroupByUuid(uuid: String)

    @Query("DELETE FROM superset_groups")
    suspend fun deleteAllGroups()

    @Query("SELECT * FROM superset_group_items WHERE group_id = :groupId ORDER BY order_index ASC")
    suspend fun getItemsForGroup(groupId: Long): List<SupersetGroupItemEntity>

    @Query("SELECT * FROM superset_group_items WHERE group_id = :groupId ORDER BY order_index ASC")
    fun observeItemsForGroup(groupId: Long): Flow<List<SupersetGroupItemEntity>>

    @Query("SELECT * FROM superset_group_items ORDER BY group_id ASC, order_index ASC")
    suspend fun getAllItems(): List<SupersetGroupItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<SupersetGroupItemEntity>)

    @Query("DELETE FROM superset_group_items WHERE group_id = :groupId")
    suspend fun deleteItemsForGroup(groupId: Long)

    @Query("UPDATE superset_group_items SET exercise_uuid = :targetUuid WHERE exercise_uuid = :sourceUuid")
    suspend fun redirectExerciseUuid(sourceUuid: String, targetUuid: String)
}
