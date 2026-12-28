package com.fitness.app.governance

import androidx.room.withTransaction
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.database.entity.PlanDay
import com.fitness.core.database.entity.SupersetGroupItemEntity
import com.fitness.core.pr.PrSnapshotService
import com.fitness.feature.tools.hiit.HiitExerciseListStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

data class ExerciseMergeResult(
    val sourceUuid: String,
    val targetUuid: String,
    val sourceId: Int,
    val targetId: Int,
    val workoutExercisesMigrated: Int,
    val alternativesUpdated: Int,
    val substitutionsUpdated: Int,
    val supersetItemsUpdated: Int,
    val plansUpdated: Int,
    val presetPacksUpdated: Int,
    val hiitTemplatesUpdated: Int,
    val targetPrSnapshot: ExercisePrSnapshotEntity?,
)

/**
 * 重复动作无损合并服务：
 * - 单事务将源动作 UUID/ID 在全部引用表重定向至目标动作 UUID/ID：
 *   1. `workout_exercises` (`exercise_id`)
 *   2. `exercises.alternative_exercise_uuids`（替换 + 去重 + 防止自引用）
 *   3. `exercises.substitution_ids_json`（替换 + 去重 + 防止自引用）
 *   4. `superset_group_items`（替换 + 组内去重并重排 `order_index`）
 *   5. `training_plans.days_json`（替换 `exercise_id`）
 *   6. `exercise_preset_packs.exercise_uuids_json`（替换 + 去重）
 *   7. `hiit_templates` 关联的 [HiitExerciseListStore] 列表（替换匹配 UUID/名称）
 * - 软归档源动作 (`is_archived = true`)，删除源动作 PR 快照，重算目标动作 PR 快照。
 */
@Singleton
class ExerciseMergeService @Inject constructor(
    private val databaseHolder: DatabaseHolder,
    private val prSnapshotService: PrSnapshotService,
    private val hiitExerciseListStore: HiitExerciseListStore,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun merge(
        sourceUuid: String,
        targetUuid: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Result<ExerciseMergeResult> = runCatching {
        if (sourceUuid.isBlank() || targetUuid.isBlank()) {
            throw IllegalArgumentException("源动作与目标动作 UUID 不能为空")
        }
        if (sourceUuid == targetUuid) {
            throw IllegalArgumentException("不能将动作合并到它自身")
        }

        var sourceId = 0
        var targetId = 0
        var workoutExercisesMigrated = 0
        var alternativesUpdated = 0
        var substitutionsUpdated = 0
        var supersetItemsUpdated = 0
        var plansUpdated = 0
        var presetPacksUpdated = 0
        var hiitTemplatesUpdated = 0

        val database = databaseHolder.get()
        database.withTransaction {
            val exerciseDao = database.exerciseDao()
            val source = exerciseDao.findByUuid(sourceUuid)
                ?: throw IllegalArgumentException("源动作不存在：uuid=$sourceUuid")
            val target = exerciseDao.findByUuid(targetUuid)
                ?: throw IllegalArgumentException("目标动作不存在：uuid=$targetUuid")
            if (source.id == target.id) {
                throw IllegalArgumentException("不能将动作合并到它自身")
            }

            sourceId = source.id
            targetId = target.id
            val writableDb = database.openHelper.writableDatabase

            // 1. 统计并重定向 workout_exercises.exercise_id
            writableDb.query(
                "SELECT COUNT(*) FROM workout_exercises WHERE exercise_id = ?",
                arrayOf(source.id),
            ).use { cursor ->
                if (cursor.moveToFirst()) {
                    workoutExercisesMigrated = cursor.getInt(0)
                }
            }
            if (workoutExercisesMigrated > 0) {
                writableDb.execSQL(
                    "UPDATE workout_exercises SET exercise_id = ?, updated_at = ? WHERE exercise_id = ?",
                    arrayOf<Any>(target.id, nowEpochMs, source.id),
                )
            }

            // 2 & 3. 更新所有动作的 alternative_exercise_uuids 与 substitution_ids_json
            val allExercises = exerciseDao.getAll()
            for (ex in allExercises) {
                val origAlts = parseCommaUuids(ex.alternativeExerciseUuids)
                val newAlts = if (origAlts.contains(source.uuid)) {
                    origAlts
                        .map { if (it == source.uuid) target.uuid else it }
                        .filter { it != ex.uuid }
                        .distinct()
                } else {
                    origAlts
                }

                val origSubs = runCatching {
                    json.decodeFromString(ListSerializer(Int.serializer()), ex.substitutionIdsJson)
                }.getOrDefault(emptyList())
                val newSubs = if (origSubs.contains(source.id)) {
                    origSubs
                        .map { if (it == source.id) target.id else it }
                        .filter { it != ex.id }
                        .distinct()
                } else {
                    origSubs
                }

                val altChanged = newAlts != origAlts
                val subChanged = newSubs != origSubs
                if (altChanged || subChanged) {
                    if (altChanged) alternativesUpdated++
                    if (subChanged) substitutionsUpdated++
                    writableDb.execSQL(
                        "UPDATE exercises SET alternative_exercise_uuids = ?, substitution_ids_json = ?, updated_at = ? WHERE id = ?",
                        arrayOf<Any>(
                            newAlts.joinToString(","),
                            json.encodeToString(ListSerializer(Int.serializer()), newSubs),
                            nowEpochMs,
                            ex.id,
                        ),
                    )
                }
            }

            // 4. 重定向并组内去重 superset_group_items
            val supersetDao = database.supersetDao()
            val allGroups = supersetDao.getAllGroups()
            for (group in allGroups) {
                val items = supersetDao.getItemsForGroup(group.id)
                if (items.none { it.exerciseUuid == source.uuid }) continue
                val deduped = mutableListOf<SupersetGroupItemEntity>()
                val seenUuids = mutableSetOf<String>()
                for (item in items.sortedBy { it.orderIndex }) {
                    val mappedUuid = if (item.exerciseUuid == source.uuid) target.uuid else item.exerciseUuid
                    if (seenUuids.add(mappedUuid)) {
                        deduped.add(item.copy(id = 0, groupId = group.id, exerciseUuid = mappedUuid, orderIndex = deduped.size))
                    }
                    if (item.exerciseUuid == source.uuid) {
                        supersetItemsUpdated++
                    }
                }
                supersetDao.deleteItemsForGroup(group.id)
                if (deduped.isNotEmpty()) {
                    supersetDao.insertItems(deduped)
                }
                writableDb.execSQL(
                    "UPDATE superset_groups SET updated_at = ? WHERE id = ?",
                    arrayOf<Any>(nowEpochMs, group.id),
                )
            }

            // 5. 更新 training_plans.days_json
            val planDao = database.planDao()
            val allPlans = planDao.getAll()
            for (plan in allPlans) {
                val days = runCatching {
                    json.decodeFromString(ListSerializer(PlanDay.serializer()), plan.daysJson)
                }.getOrNull() ?: continue
                var changed = false
                val updatedDays = days.map { day ->
                    val updatedExercises = day.exercises.map { item ->
                        if (item.exerciseId == source.id) {
                            changed = true
                            item.copy(exerciseId = target.id)
                        } else {
                            item
                        }
                    }
                    day.copy(exercises = updatedExercises)
                }
                if (changed) {
                    plansUpdated++
                    val encoded = json.encodeToString(ListSerializer(PlanDay.serializer()), updatedDays)
                    writableDb.execSQL(
                        "UPDATE training_plans SET days_json = ?, updated_at = ? WHERE id = ?",
                        arrayOf<Any>(encoded, nowEpochMs, plan.id),
                    )
                }
            }

            // 6. 更新 exercise_preset_packs.exercise_uuids_json
            val periodizationDao = database.periodizationDao()
            val allPacks = periodizationDao.getAllPresetPacks()
            for (pack in allPacks) {
                val uuids = runCatching {
                    json.decodeFromString(ListSerializer(String.serializer()), pack.exerciseUuidsJson)
                }.getOrNull() ?: continue
                if (!uuids.contains(source.uuid)) continue
                val replaced = uuids
                    .map { if (it == source.uuid) target.uuid else it }
                    .distinct()
                presetPacksUpdated++
                val encoded = json.encodeToString(ListSerializer(String.serializer()), replaced)
                writableDb.execSQL(
                    "UPDATE exercise_preset_packs SET exercise_uuids_json = ?, updated_at = ? WHERE id = ?",
                    arrayOf<Any>(encoded, nowEpochMs, pack.id),
                )
            }

            // 7. 更新 HIIT 模板动作列表
            val hiitTemplates = database.toolDao().getAllHiitTemplates()
            for (tpl in hiitTemplates) {
                val existingNames = hiitExerciseListStore.loadExercises(tpl.uuid, tpl.rounds)
                var changed = false
                val replaced = existingNames.map { entry ->
                    when (entry) {
                        source.uuid -> {
                            changed = true
                            target.uuid
                        }
                        source.nameZh -> {
                            changed = true
                            target.nameZh
                        }
                        else -> entry
                    }
                }
                if (changed) {
                    hiitExerciseListStore.saveExercises(tpl.uuid, replaced)
                    hiitTemplatesUpdated++
                }
            }

            // 8. 软归档源动作并删除源动作 PR 快照
            exerciseDao.setArchivedById(source.id, isArchived = true, updatedAt = nowEpochMs)
            database.exercisePrDao().deleteByExerciseUuid(source.uuid)
        }

        // 重算目标动作 PR 快照
        val targetSnapshot = prSnapshotService.recomputeForExercise(targetUuid, nowEpochMs)

        ExerciseMergeResult(
            sourceUuid = sourceUuid,
            targetUuid = targetUuid,
            sourceId = sourceId,
            targetId = targetId,
            workoutExercisesMigrated = workoutExercisesMigrated,
            alternativesUpdated = alternativesUpdated,
            substitutionsUpdated = substitutionsUpdated,
            supersetItemsUpdated = supersetItemsUpdated,
            plansUpdated = plansUpdated,
            presetPacksUpdated = presetPacksUpdated,
            hiitTemplatesUpdated = hiitTemplatesUpdated,
            targetPrSnapshot = targetSnapshot,
        )
    }

    private fun parseCommaUuids(raw: String): List<String> =
        raw.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
}
