package com.fitness.app.privacy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.fitness.core.ui.privacy.PrivacyConsentGate
import com.fitness.core.ui.privacy.PrivacyPolicyContent

/**
 * 首启隐私弹窗宿主：未同意时不渲染主内容、不触发任何第三方 SDK 初始化，且弹窗不可返回/点外部 dismiss。
 */
@Composable
fun PrivacyConsentHost(
    gate: PrivacyConsentGate,
    onExit: () -> Unit,
    onConsented: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    var consented by rememberSaveable { mutableStateOf(gate.isConsented()) }

    if (consented) {
        content()
        return
    }

    var showExitConfirm by rememberSaveable { mutableStateOf(false) }
    var showFullText by rememberSaveable { mutableStateOf(false) }

    // 未同意时背后只放空 Surface，避免首页 VM 提前跑网络/同步任务
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {}

    AlertDialog(
        onDismissRequest = { /* 强制用户明确选择 */ },
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        modifier = Modifier.testTag("privacy_consent_dialog"),
        title = { Text("隐私政策与用户协议", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "欢迎使用健身计划！请您阅读并了解我们如何保护您的个人信息。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                PrivacyPolicyContent.SUMMARY_POINTS.forEach { point ->
                    Text(point, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { showFullText = !showFullText }) {
                    Text(if (showFullText) "收起全文" else "查看全文")
                }
                if (showFullText) {
                    Text(
                        PrivacyPolicyContent.fullText(com.fitness.app.BuildConfig.SUPPORT_EMAIL),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("privacy_full_text"),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    gate.onUserConsentGranted()
                    consented = true
                    onConsented()
                },
                modifier = Modifier.testTag("privacy_agree_button"),
            ) {
                Text("同意并继续")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = { showExitConfirm = true },
                modifier = Modifier.testTag("privacy_disagree_button"),
            ) {
                Text("不同意")
            }
        },
    )

    if (showExitConfirm) {
        AlertDialog(
            onDismissRequest = { showExitConfirm = false },
            title = { Text("暂不使用") },
            text = { Text("暂不使用将退出应用。未同意隐私政策前，应用不会初始化第三方 SDK 或收集个人信息。") },
            confirmButton = {
                Button(onClick = onExit, modifier = Modifier.testTag("privacy_exit_confirm_button")) {
                    Text("退出应用")
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirm = false }) {
                    Text("再想想")
                }
            },
        )
    }
}
