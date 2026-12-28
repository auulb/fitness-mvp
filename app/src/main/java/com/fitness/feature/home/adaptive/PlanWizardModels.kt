package com.fitness.feature.home.adaptive

import com.fitness.app.backup.InjuryTag
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.ExercisePresetPackEntity
import com.fitness.core.engine.AdaptiveGoal
import com.fitness.core.engine.EquipmentOption
import com.fitness.core.engine.ExerciseSummary
import com.fitness.core.engine.InjuryContraindication
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val packUuidJson = Json { ignoreUnknownKeys = true }

enum class WizardStep(val stepNumber: Int, val title: String, val subtitle: String) {
    INJURY(1, "伤痛避坑", "选择需要保护的关节，全局联动动作筛选与替换提醒"),
    SCENE(2, "训练场景", "根据场地与器械筛选候选动作"),
    PRESET_PACK(3, "预设动作包", "选用内置动作包或维护自定义动作包"),
    EXERCISES_AND_WARMUP(4, "动作与热身池", "编辑主动作并独立配置 2–3 个安全热身动作"),
    GOAL_AND_SCHEDULE(5, "目标与频率", "选择目标 × 每周天数 × 重点部位，零联网不限次生成"),
    ;

    fun previous(): WizardStep? = entries.firstOrNull { it.stepNumber == stepNumber - 1 }
    fun next(): WizardStep? = entries.firstOrNull { it.stepNumber == stepNumber + 1 }
}

enum class TrainingScene(val label: String, val description: String, val equipment: List<String>) {
    GYM("健身房", "杠铃 / 龙门架 / 固定器械 / 哑铃全覆盖", listOf(EquipmentOption.MACHINE, EquipmentOption.DUMBBELL, EquipmentOption.BARBELL, EquipmentOption.BODYWEIGHT)),
    HOME("家庭", "哑铃 + 徒手组合，适合居家长期进阶", listOf(EquipmentOption.DUMBBELL, EquipmentOption.BODYWEIGHT)),
    BODYWEIGHT("自重", "无需任何器械，随地开练", listOf(EquipmentOption.BODYWEIGHT)),
    BAND("弹力带", "低冲击关节友好，优先徒手与轻负荷替代", listOf(EquipmentOption.BODYWEIGHT, EquipmentOption.DUMBBELL)),
}

object PresetPackUuidsCodec {
    fun encode(uuids: List<String>): String =
        packUuidJson.encodeToString(ListSerializer(String.serializer()), uuids.distinct())

    fun decode(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            packUuidJson.decodeFromString(ListSerializer(String.serializer()), raw)
        }.getOrDefault(emptyList())
    }
}

object WizardGoalOptions {
    val GOALS: List<AdaptiveGoal> = listOf(
        AdaptiveGoal.MUSCLE_GAIN,
        AdaptiveGoal.STRENGTH,
        AdaptiveGoal.FAT_LOSS,
    )

    val BODY_PARTS: List<String> = listOf("胸", "背", "肩", "腿臀", "手臂", "核心")

    val INJURY_OPTIONS: List<InjuryTag> = listOf(
        InjuryTag.SHOULDER,
        InjuryTag.LOWER_BACK,
        InjuryTag.KNEE,
    )
}

/** 将 Room 实体转换为纯 JVM 引擎摘要，保留伤痛标签与热身候选信息。 */
fun ExerciseEntity.toEngineSummary(): ExerciseSummary = ExerciseSummary(
    id = id,
    nameZh = nameZh,
    bodyPart = bodyPart,
    equipment = equipment,
    difficulty = difficulty,
    defaultSets = defaultSets,
    defaultReps = defaultReps,
    restSeconds = restSeconds,
    injuryTags = injuryTags,
    isWarmup = InjuryContraindication.isWarmupCandidate(
        ExerciseSummary(id, nameZh, bodyPart, equipment, difficulty, defaultSets, defaultReps, restSeconds, injuryTags),
    ),
)

/** 内置默认动作预设包（首次进入 5 步向导且数据库为空时自动写入，供用户直接选用或复制）。 */
object BuiltinPresetPacks {
    fun buildDefaults(exercises: List<ExerciseEntity>, nowEpochMs: Long): List<ExercisePresetPackEntity> {
        val active = exercises.filter { !it.isArchived }
        if (active.isEmpty()) return emptyList()

        val warmupUuids = active
            .filter { InjuryContraindication.isWarmupCandidate(it.toEngineSummary()) }
            .take(8)
            .map { it.uuid }
            .ifEmpty { active.take(4).map { it.uuid } }

        val fullGymUuids = active
            .filter { it.equipment in setOf("器械", "哑铃", "杠铃", "徒手") }
            .sortedBy { it.id }
            .take(18)
            .map { it.uuid }

        val homeDumbbellUuids = active
            .filter { it.equipment in setOf("哑铃", "徒手") }
            .sortedBy { it.id }
            .take(14)
            .map { it.uuid }

        val bodyweightUuids = active
            .filter { it.equipment == "徒手" }
            .sortedBy { it.id }
            .take(12)
            .map { it.uuid }

        return listOf(
            ExercisePresetPackEntity(
                uuid = "builtin-pack-gym-ppl",
                name = "健身房经典全身包",
                bodyPartFocus = "全身",
                exerciseUuidsJson = PresetPackUuidsCodec.encode(fullGymUuids),
                isWarmupPool = false,
                isBuiltin = true,
                updatedAtEpochMs = nowEpochMs,
            ),
            ExercisePresetPackEntity(
                uuid = "builtin-pack-home-db",
                name = "居家哑铃综合包",
                bodyPartFocus = "胸/背/腿臀",
                exerciseUuidsJson = PresetPackUuidsCodec.encode(homeDumbbellUuids),
                isWarmupPool = false,
                isBuiltin = true,
                updatedAtEpochMs = nowEpochMs,
            ),
            ExercisePresetPackEntity(
                uuid = "builtin-pack-bw",
                name = "纯自重核心激活包",
                bodyPartFocus = "核心/腿臀/胸",
                exerciseUuidsJson = PresetPackUuidsCodec.encode(bodyweightUuids),
                isWarmupPool = false,
                isBuiltin = true,
                updatedAtEpochMs = nowEpochMs,
            ),
            ExercisePresetPackEntity(
                uuid = "builtin-pack-warmup",
                name = "关节友好独立热身池",
                bodyPartFocus = "热身激活",
                exerciseUuidsJson = PresetPackUuidsCodec.encode(warmupUuids),
                isWarmupPool = true,
                isBuiltin = true,
                updatedAtEpochMs = nowEpochMs,
            ),
        )
    }
}
