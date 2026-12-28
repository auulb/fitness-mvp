package com.fitness.feature.diet

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.fitness.core.database.entity.CarbCycleTemplateEntity
import com.fitness.core.database.entity.CustomFoodEntity
import com.fitness.core.database.entity.DietEntryEntity

@Composable
internal fun QuickEntryDialog(
    initialMealType: MealType,
    existing: DietEntryEntity?,
    onDismiss: () -> Unit,
    onSave: (MealType, String, String, String, String, String) -> Unit,
) {
    var mealType by remember { mutableStateOf(initialMealType) }
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var protein by remember { mutableStateOf(existing?.proteinG?.takeIf { it > 0.0 }?.let { DietCalculator.formatMacroGrams(it) }.orEmpty()) }
    var carbs by remember { mutableStateOf(existing?.carbsG?.takeIf { it > 0.0 }?.let { DietCalculator.formatMacroGrams(it) }.orEmpty()) }
    var fat by remember { mutableStateOf(existing?.fatG?.takeIf { it > 0.0 }?.let { DietCalculator.formatMacroGrams(it) }.orEmpty()) }
    var note by remember { mutableStateOf(existing?.note.orEmpty()) }

    val previewKcal = DietCalculator.computeCaloriesKcal(
        proteinG = protein.toDoubleOrNull() ?: 0.0,
        carbsG = carbs.toDoubleOrNull() ?: 0.0,
        fatG = fat.toDoubleOrNull() ?: 0.0,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "快速录入" else "编辑饮食记录") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MealType.entries.forEach { slot ->
                        FilterChip(
                            selected = mealType == slot,
                            onClick = { mealType = slot },
                            label = { Text(slot.label) },
                        )
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MacroInputField("蛋白(g)", protein, { protein = it }, Modifier.weight(1f))
                    MacroInputField("碳水(g)", carbs, { carbs = it }, Modifier.weight(1f))
                    MacroInputField("脂肪(g)", fat, { fat = it }, Modifier.weight(1f))
                }
                Text(
                    text = "自动换算热量：$previewKcal kcal（P×4 + C×4 + F×9）",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(mealType, name, protein, carbs, fat, note) }) {
                Text("计入${mealType.label}")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
internal fun CustomFoodDialog(
    existing: CustomFoodEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String, Boolean) -> Unit,
) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var serving by remember { mutableStateOf(existing?.servingDesc ?: "1 份") }
    var protein by remember { mutableStateOf(existing?.proteinG?.let { DietCalculator.formatMacroGrams(it) }.orEmpty()) }
    var carbs by remember { mutableStateOf(existing?.carbsG?.let { DietCalculator.formatMacroGrams(it) }.orEmpty()) }
    var fat by remember { mutableStateOf(existing?.fatG?.let { DietCalculator.formatMacroGrams(it) }.orEmpty()) }
    var isFavorite by remember { mutableStateOf(existing?.isFavorite ?: false) }

    val previewKcal = DietCalculator.computeCaloriesKcal(
        proteinG = protein.toDoubleOrNull() ?: 0.0,
        carbsG = carbs.toDoubleOrNull() ?: 0.0,
        fatG = fat.toDoubleOrNull() ?: 0.0,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "新建常用食物" else "编辑常用食物") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("食物名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = serving,
                    onValueChange = { serving = it },
                    label = { Text("每份描述（如 100g / 1勺）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MacroInputField("蛋白(g)", protein, { protein = it }, Modifier.weight(1f))
                    MacroInputField("碳水(g)", carbs, { carbs = it }, Modifier.weight(1f))
                    MacroInputField("脂肪(g)", fat, { fat = it }, Modifier.weight(1f))
                }
                Text(
                    text = "每份热量：$previewKcal kcal",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("设为收藏常用（置顶显示）", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = isFavorite, onCheckedChange = { isFavorite = it })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, serving, protein, carbs, fat, isFavorite) }) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
internal fun LogCustomFoodDialog(
    food: CustomFoodEntity,
    onDismiss: () -> Unit,
    onConfirm: (MealType, String) -> Unit,
) {
    var mealType by remember { mutableStateOf(MealType.LUNCH) }
    var multiplier by remember { mutableStateOf("1") }
    val scaled = DietCalculator.scaleCustomFood(food, multiplier.toDoubleOrNull() ?: 0.0)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("记一餐 · ${food.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MealType.entries.forEach { slot ->
                        FilterChip(
                            selected = mealType == slot,
                            onClick = { mealType = slot },
                            label = { Text(slot.label) },
                        )
                    }
                }
                OutlinedTextField(
                    value = multiplier,
                    onValueChange = { multiplier = it },
                    label = { Text("份数倍率（基准：${food.servingDesc}）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "预计计入：${scaled.caloriesKcal} kcal（P${DietCalculator.formatMacroGrams(scaled.proteinG)}g · " +
                        "C${DietCalculator.formatMacroGrams(scaled.carbsG)}g · F${DietCalculator.formatMacroGrams(scaled.fatG)}g）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(mealType, multiplier) }) {
                Text("计入${mealType.label}")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
internal fun EditCarbCycleTemplateDialog(
    template: CarbCycleTemplateEntity,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String) -> Unit,
) {
    var name by remember { mutableStateOf(template.name) }
    var protein by remember { mutableStateOf(DietCalculator.formatMacroGrams(template.proteinG)) }
    var carbs by remember { mutableStateOf(DietCalculator.formatMacroGrams(template.carbsG)) }
    var fat by remember { mutableStateOf(DietCalculator.formatMacroGrams(template.fatG)) }
    val previewKcal = DietCalculator.computeCaloriesKcal(
        proteinG = protein.toDoubleOrNull() ?: 0.0,
        carbsG = carbs.toDoubleOrNull() ?: 0.0,
        fatG = fat.toDoubleOrNull() ?: 0.0,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑${CarbCycleTier.fromToken(template.tier).label}模板") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("模板名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MacroInputField("蛋白(g)", protein, { protein = it }, Modifier.weight(1f))
                    MacroInputField("碳水(g)", carbs, { carbs = it }, Modifier.weight(1f))
                    MacroInputField("脂肪(g)", fat, { fat = it }, Modifier.weight(1f))
                }
                Text(
                    text = "目标总热量：$previewKcal kcal（P×4 + C×4 + F×9）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, protein, carbs, fat) }) {
                Text("保存模板")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
internal fun SingleNumberDialog(
    title: String,
    label: String,
    initialValue: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value) }) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun MacroInputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, maxLines = 1) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = modifier,
    )
}
