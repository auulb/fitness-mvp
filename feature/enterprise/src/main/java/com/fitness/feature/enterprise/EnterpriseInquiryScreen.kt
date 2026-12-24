package com.fitness.feature.enterprise

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.ui.theme.FitnessAccent

private data class ValuePoint(
    val index: String,
    val title: String,
    val description: String,
)

private val valuePoints = listOf(
    ValuePoint(
        "1",
        "按企业预算与员工画像定制训练计划",
        "根据员工运动基础、办公久坐痛点与企业预算定制训练方案。",
    ),
    ValuePoint(
        "2",
        "团队挑战赛与打卡活动支持",
        "提供线下运营方案咨询与活动支持建议（非 App 内自动功能）。",
    ),
    ValuePoint(
        "3",
        "阶梯团体报价与专属顾问对接",
        "20 人起即可定制阶梯报价，专属顾问全程跟进对接。",
    ),
)

private val cooperationSteps = listOf(
    "STEP 1" to "提交需求",
    "STEP 2" to "顾问1个工作日内联系",
    "STEP 3" to "出定制方案与报价",
)

@Composable
fun EnterpriseInquiryScreen(
    onBack: () -> Unit = {},
    viewModel: EnterpriseViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val form = state.form

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        TextButton(onClick = onBack) {
            Text("← 返回", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        // 标题区（规格 6.1）
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Enterprise · 企业健康福利",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "让企业一起动起来",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "企业团体健身定制方案 · 面向 HR / 行政 / 工会",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 三个价值点卡片
        valuePoints.forEach { point ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            text = point.index,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = point.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = point.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // 合作流程 3 步
        Text(
            text = "合作流程",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            cooperationSteps.forEach { (stepNo, stepTitle) ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stepNo,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stepTitle,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        // 留资表单：提交成功展示回执后替换表单；点击「继续填写新需求」清空回执再恢复表单
        if (state.leadId != null) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "提交成功",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = FitnessAccent,
                    )
                    Text(
                        text = "线索编号（lead_id）：${state.leadId}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = state.successMessage?.takeIf { it.isNotBlank() } ?: "顾问将在 1 个工作日内联系您",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = viewModel::clearSuccessReceipt) {
                        Text("继续填写新需求", color = FitnessAccent)
                    }
                }
            }
        } else {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "获取企业定制方案",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                OutlinedTextField(
                    value = form.companyName,
                    onValueChange = viewModel::onCompanyNameChange,
                    label = { Text("公司名称 *") },
                    placeholder = { Text("例如：某某科技有限公司") },
                    singleLine = true,
                    isError = state.fieldErrors.containsKey("company_name"),
                    supportingText = state.fieldErrors["company_name"]?.let { msg ->
                        { Text(msg) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = form.contactName,
                    onValueChange = viewModel::onContactNameChange,
                    label = { Text("联系人称呼 *") },
                    placeholder = { Text("例如：王经理（HR）") },
                    singleLine = true,
                    isError = state.fieldErrors.containsKey("contact_name"),
                    supportingText = state.fieldErrors["contact_name"]?.let { msg ->
                        { Text(msg) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = form.contactInfo,
                    onValueChange = viewModel::onContactInfoChange,
                    label = { Text("联系电话或微信号 *") },
                    placeholder = { Text("手机号或微信号，方便顾问联系") },
                    singleLine = true,
                    isError = state.fieldErrors.containsKey("contact_info"),
                    supportingText = state.fieldErrors["contact_info"]?.let { msg ->
                        { Text(msg) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "预计覆盖人数 *",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val rows = HEAD_COUNT_OPTIONS.chunked(2)
                    rows.forEach { pair ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            pair.forEach { (value, label) ->
                                FilterChip(
                                    selected = form.headcountRange == value,
                                    onClick = { viewModel.onHeadcountChange(value) },
                                    label = { Text(label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) {
                                Surface(modifier = Modifier.weight(1f)) {}
                            }
                        }
                    }
                    state.fieldErrors["headcount_range"]?.let { msg ->
                        Text(
                            text = msg,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                OutlinedTextField(
                    value = form.notes,
                    onValueChange = viewModel::onNotesChange,
                    label = { Text("需求备注（选填）") },
                    placeholder = { Text("如预算范围、想做的活动形式、期望上线时间等") },
                    minLines = 3,
                    isError = state.fieldErrors.containsKey("notes"),
                    supportingText = state.fieldErrors["notes"]?.let { msg ->
                        { Text(msg) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                if (state.captchaQuestion != null) {
                    OutlinedTextField(
                        value = state.captchaAnswer,
                        onValueChange = viewModel::onCaptchaAnswerChange,
                        label = { Text("人机验证：${state.captchaQuestion}") },
                        placeholder = { Text("请输入计算结果") },
                        singleLine = true,
                        supportingText = { Text("为防恶意刷量，请完成算术验证后重试提交") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (state.errorMessage != null) {
                    Text(
                        text = state.errorMessage!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = viewModel::submit,
                        enabled = !state.isSubmitting,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (state.isSubmitting) "提交中…" else "获取企业定制方案",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    if (state.errorMessage != null && !state.isSubmitting) {
                        OutlinedButton(onClick = viewModel::submit) {
                            Text("重试")
                        }
                    }
                }
            }
        }

        }
    }
}
