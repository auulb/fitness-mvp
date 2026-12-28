package com.fitness.feature.home.plan

import androidx.room.withTransaction
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.entity.PlanDay
import com.fitness.core.database.entity.PlanExerciseItem
import com.fitness.core.database.entity.TemplateFolderEntity
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.plan.PlanFilter
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private val templateDaysJson = Json { ignoreUnknownKeys = true }

/**
 * 个人模板文件夹、颜色标签与「一键存为模板」仓储。
 */
@Singleton
class PersonalTemplateRepository @Inject constructor(
    private val databaseHolder: DatabaseHolder,
) {
    fun observeFolders(): Flow<List<TemplateFolderEntity>> =
        databaseHolder.get().periodizationDao().observeFolders()

    fun observePlans(): Flow<List<TrainingPlanEntity>> =
        databaseHolder.get().planDao().observeAll()

    suspend fun createFolder(
        name: String,
        colorHex: String = TemplateColors.DEFAULT_HEX,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): TemplateFolderEntity? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val dao = databaseHolder.get().periodizationDao()
        val existing = dao.getAllFolders()
        val entity = TemplateFolderEntity(
            uuid = UUID.randomUUID().toString(),
            name = trimmed,
            colorHex = colorHex.trim().ifBlank { TemplateColors.DEFAULT_HEX },
            sortOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1,
            updatedAtEpochMs = nowEpochMs,
        )
        val id = dao.upsertFolder(entity)
        return entity.copy(id = id)
    }

    suspend fun renameFolder(
        folderId: Long,
        newName: String,
        newColorHex: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return false
        val dao = databaseHolder.get().periodizationDao()
        val target = dao.getAllFolders().firstOrNull { it.id == folderId } ?: return false
        dao.upsertFolder(
            target.copy(
                name = trimmed,
                colorHex = newColorHex.trim().ifBlank { target.colorHex },
                updatedAtEpochMs = nowEpochMs,
            ),
        )
        return true
    }

    suspend fun deleteFolder(
        folderId: Long,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        val database = databaseHolder.get()
        database.withTransaction {
            database.planDao().clearFolderFromPlans(folderId, nowEpochMs)
            database.periodizationDao().deleteFolderById(folderId)
        }
    }

    suspend fun assignPlanOrganization(
        planId: Int,
        folderId: Long?,
        colorHex: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        databaseHolder.get().planDao().updateOrganization(
            planId = planId,
            folderId = folderId,
            colorHex = colorHex.trim(),
            updatedAt = nowEpochMs,
        )
    }

    suspend fun deleteCustomPlan(planId: Int) {
        databaseHolder.get().planDao().deleteCustomById(planId)
    }

    /**
     * 将一场历史/完训会话一键存为个人模板，完整保留全部动作顺序、组数、平均次数与组间休息秒数。
     */
    suspend fun saveSessionAsTemplate(
        sessionUuid: String,
        templateName: String,
        folderId: Long? = null,
        colorHex: String = TemplateColors.DEFAULT_HEX,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): TrainingPlanEntity? {
        val database = databaseHolder.get()
        return database.withTransaction {
            val sessionDao = database.workoutSessionDao()
            val planDao = database.planDao()
            val exerciseDao = database.exerciseDao()

        val session = sessionDao.findSessionByUuid(sessionUuid) ?: return@withTransaction null
        val workoutExercises = sessionDao.getExercisesForSession(session.id)
        val exerciseMap = exerciseDao.getAll().associateBy { it.id }

        val planItems = workoutExercises.map { we ->
            val sets = sessionDao.getSetsForExercise(we.id)
            val fallbackReps = exerciseMap[we.exerciseId]?.defaultReps ?: 10
            val avgReps = sets.mapNotNull { it.reps }.takeIf { it.isNotEmpty() }
                ?.average()
                ?.roundToInt()
                ?.coerceAtLeast(1)
                ?: fallbackReps
            PlanExerciseItem(
                exerciseId = we.exerciseId,
                sets = if (sets.isNotEmpty()) sets.size else (exerciseMap[we.exerciseId]?.defaultSets ?: 1).coerceAtLeast(1),
                reps = avgReps,
                restSeconds = we.restSec.coerceAtLeast(15),
            )
        }

        val resolvedName = templateName.trim().ifBlank { session.title.ifBlank { "我的训练模板" } }
        val day = PlanDay(
            dayIndex = 1,
            title = "Day 1 · $resolvedName",
            exercises = planItems,
        )
        val equipmentSet = workoutExercises.mapNotNull { exerciseMap[it.exerciseId]?.equipment }.toSet()
        val location = when {
            "器械" in equipmentSet -> "健身房"
            "哑铃" in equipmentSet -> "居家哑铃"
            else -> "居家无器械"
        }
        val nextId = maxOf(planDao.maxId(), 1000) + 1
        val uuid = UUID.randomUUID().toString()
        val entity = TrainingPlanEntity(
            id = nextId,
            slug = "template-${uuid.take(8)}",
            name = resolvedName,
            goal = "增肌",
            location = location,
            difficulty = "进阶",
            durationWeeks = 4,
            sessionsPerWeek = 1,
            estimatedMinutes = (session.durationSec / 60).coerceIn(20, 120),
            targetAudience = "由历史训练保存的个人模板",
            requiredTier = "FREE",
            daysJson = templateDaysJson.encodeToString(ListSerializer(PlanDay.serializer()), listOf(day)),
            uuid = uuid,
            isCustom = true,
            updatedAtEpochMs = nowEpochMs,
            folderId = folderId,
            colorHex = colorHex.trim().ifBlank { TemplateColors.DEFAULT_HEX },
            source = PlanFilter.SOURCE_TEMPLATE,
        )
            planDao.upsert(entity)
            entity
        }
    }
}
