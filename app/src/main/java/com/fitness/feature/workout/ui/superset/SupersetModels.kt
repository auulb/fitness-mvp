package com.fitness.feature.workout.ui.superset

import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.SupersetGroupEntity
import com.fitness.core.database.entity.SupersetGroupItemEntity

const val MIN_SUPERSET_SIZE = 2
const val MAX_SUPERSET_SIZE = 3

/** 固定超级组表单成员项。 */
data class SupersetItemInput(
    val exerciseUuid: String,
    val defaultSets: Int = 3,
    val defaultReps: Int = 10,
    val restSec: Int = 0,
)

/** 超级组列表展示成员项（关联动作实体，含已归档动作解析）。 */
data class SupersetItemDisplay(
    val item: SupersetGroupItemEntity,
    val exercise: ExerciseEntity?,
)

/** 超级组与有序成员列表聚合展示模型。 */
data class SupersetGroupWithItems(
    val group: SupersetGroupEntity,
    val items: List<SupersetItemDisplay>,
)

/** 校验固定超级组输入（2–3 个不重复动作、非空名称、非负休息秒数）。 */
fun validateSupersetDraft(
    name: String,
    exerciseUuids: List<String>,
    restSec: Int,
): String? {
    if (name.trim().isEmpty()) {
        return "请输入超级组名称"
    }
    if (exerciseUuids.size !in MIN_SUPERSET_SIZE..MAX_SUPERSET_SIZE) {
        return "固定超级组需包含 $MIN_SUPERSET_SIZE–$MAX_SUPERSET_SIZE 个动作"
    }
    if (exerciseUuids.toSet().size != exerciseUuids.size) {
        return "超级组内不能包含重复动作"
    }
    if (restSec < 0) {
        return "组间休息秒数不能为负数"
    }
    return null
}
