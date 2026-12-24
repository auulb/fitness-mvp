package com.fitness.feature.billing.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * T04 统一登录弹层（T05 购买前未登录可直接复用）：
 * 微信一键登录（未安装微信隐藏）+ 手机号 6 位验证码登录，登录成功自动同步本地未上传打卡记录。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginSheet(
    onDismiss: () -> Unit,
    onSuccess: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LoginViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(state.loginSucceeded) {
        if (state.loginSucceeded) {
            onSuccess()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
    ) {
        LoginSheetContent(
            state = state,
            onPhoneChange = viewModel::onPhoneChange,
            onCodeChange = viewModel::onCodeChange,
            onSendCode = viewModel::sendSmsCode,
            onSmsLogin = viewModel::loginWithSms,
            onWechatLogin = viewModel::loginWithWechat,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
    }
}

@Composable
fun LoginSheetContent(
    state: LoginUiState,
    onPhoneChange: (String) -> Unit,
    onCodeChange: (String) -> Unit,
    onSendCode: () -> Unit,
    onSmsLogin: () -> Unit,
    onWechatLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "登录健身账号",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "登录后可云端备份跟练记录、同步订阅权益；未登录数据仅保存在本机。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (state.isWechatAvailable) {
            Button(
                onClick = onWechatLogin,
                enabled = !state.isSubmitting,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wechat_login_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                ),
            ) {
                Text("微信一键登录")
            }
            Text(
                text = "或使用手机号验证码登录",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }

        OutlinedTextField(
            value = state.phone,
            onValueChange = onPhoneChange,
            label = { Text("手机号") },
            placeholder = { Text("请输入 11 位大陆手机号") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("login_phone_input"),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.code,
                onValueChange = onCodeChange,
                label = { Text("验证码") },
                placeholder = { Text("6 位数字") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier
                    .weight(1f)
                    .testTag("login_code_input"),
            )
            OutlinedButton(
                onClick = onSendCode,
                enabled = state.countdownSeconds == 0 && !state.isSendingCode,
                modifier = Modifier.testTag("send_sms_code_button"),
            ) {
                Text(
                    when {
                        state.countdownSeconds > 0 -> "${state.countdownSeconds}s 后重发"
                        state.isSendingCode -> "发送中…"
                        else -> "获取验证码"
                    },
                )
            }
        }

        state.errorMessage?.let { error ->
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("login_error_text"),
            )
        }

        Button(
            onClick = onSmsLogin,
            enabled = !state.isSubmitting,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sms_login_button"),
        ) {
            Text(if (state.isSubmitting) "登录中…" else "登录 / 注册")
        }

        androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(bottom = 12.dp))
    }
}
