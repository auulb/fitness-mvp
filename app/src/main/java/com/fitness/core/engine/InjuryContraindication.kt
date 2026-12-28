package com.fitness.core.engine

/**
 * 全局伤痛避坑部位（纯 JVM，与 AppPreferences.injuryTags 的英文码 SHOULDER / LOWER_BACK / KNEE 对齐）。
 * 供 AdaptiveEngine 5 步本地向导 与 训练中「替换动作 / 备选动作」弹窗共用同一套判定规则。
 */
enum class InjuryRegion(val code: String, val displayName: String) {
    SHOULDER("SHOULDER", "肩"),
    LOWER_BACK("LOWER_BACK", "腰"),
    KNEE("KNEE", "膝"),
    ;

    companion object {
        fun fromToken(raw: String): InjuryRegion? {
            val token = raw.trim().uppercase()
            return when (token) {
                "SHOULDER", "肩", "肩部" -> SHOULDER
                "LOWER_BACK", "LOWERBACK", "BACK", "腰", "腰部", "下背" -> LOWER_BACK
                "KNEE", "膝", "膝盖", "膝关节" -> KNEE
                else -> null
            }
        }
    }
}

object InjuryContraindication {

    private val shoulderKeywords = listOf(
        "推举", "倒立撑", "派克俯卧撑", "前平举", "侧平举", "推肩", "飞鸟", "夹胸",
        "卧推", "下斜俯卧撑", "凳上臂屈伸", "引体向上",
    )

    private val lowerBackKeywords = listOf(
        "硬拉", "早安式", "杠铃深蹲", "俯身划船", "俯身哑铃", "直腿硬拉",
        "罗马尼亚硬拉", "健腹轮", "罗马椅", "超人伸展", "反向卷腹", "举腿", "俄罗斯转体",
    )

    private val kneeKeywords = listOf(
        "深蹲", "弓步", "箭步", "腿屈伸", "腿举", "静蹲", "保加利亚分腿蹲", "登山跑",
    )

    private val warmupSafeKeywords = listOf(
        "臀桥", "死虫", "鸟狗", "肩胛引体", "平板支撑", "侧平板", "空心支撑",
        "跪姿俯卧撑", "面拉", "毛巾侧平举等长", "单腿臀桥", "早安式体前屈",
    )

    /** 解析逗号分隔的伤痛标签（兼容英文码与中文名）。 */
    fun parseInjuryTags(raw: String): Set<InjuryRegion> {
        if (raw.isBlank()) return emptySet()
        return raw.split(',', '，', ';', '；', ' ')
            .mapNotNull { InjuryRegion.fromToken(it) }
            .toSet()
    }

    /** 将字符串集合（来自 AdaptivePlanRequest / AppPreferences）转换为 [InjuryRegion] 集合。 */
    fun parseInjuryCodes(tokens: Collection<String>): Set<InjuryRegion> =
        tokens.mapNotNull { InjuryRegion.fromToken(it) }.toSet()

    /**
     * 推断动作涉及的伤痛禁忌：
     * - 始终包含数据库/自定义动作显式填写的 `injuryTags`；
     * - 若动作名命中内置高风险关节模式（如过顶推举伤肩、硬拉伤腰、深蹲/弓步伤膝），一并标注。
     */
    fun inferContraindications(
        exerciseName: String,
        bodyPart: String = "",
        equipment: String = "",
        explicitTags: String = "",
    ): Set<InjuryRegion> {
        val result = linkedSetOf<InjuryRegion>()
        result.addAll(parseInjuryTags(explicitTags))

        val name = exerciseName.trim()
        if (name.isEmpty()) return result

        // 明确的关节友好激活/康复动作不做关键字误伤
        if (name.contains("臀桥") || name.contains("死虫") || name.contains("鸟狗") ||
            name.contains("肩胛引体") || name.contains("面拉")
        ) {
            return result
        }

        if (shoulderKeywords.any { name.contains(it) }) {
            result.add(InjuryRegion.SHOULDER)
        }
        if (lowerBackKeywords.any { name.contains(it) }) {
            result.add(InjuryRegion.LOWER_BACK)
        }
        if (kneeKeywords.any { name.contains(it) }) {
            result.add(InjuryRegion.KNEE)
        }
        return result
    }

    /** 返回该动作与用户伤痛档案实际命中的冲突部位集合。 */
    fun conflictsWith(
        activeInjuries: Set<InjuryRegion>,
        exerciseName: String,
        bodyPart: String = "",
        equipment: String = "",
        explicitTags: String = "",
    ): Set<InjuryRegion> {
        if (activeInjuries.isEmpty()) return emptySet()
        return inferContraindications(exerciseName, bodyPart, equipment, explicitTags)
            .intersect(activeInjuries)
    }

    /** 生成简明中文警示文案，例如 `"肩/腰慎练"`。 */
    fun formatWarning(conflicts: Set<InjuryRegion>): String {
        if (conflicts.isEmpty()) return ""
        return "涉及${conflicts.joinToString("/") { it.displayName }}，慎练"
    }

    /** 判断某动作是否适合放入独立热身池。 */
    fun isWarmupCandidate(exercise: ExerciseSummary): Boolean {
        if (exercise.isWarmup) return true
        val name = exercise.nameZh
        if (warmupSafeKeywords.any { name.contains(it) }) return true
        return exercise.difficulty <= 1 && exercise.equipment == EquipmentOption.BODYWEIGHT
    }
}
