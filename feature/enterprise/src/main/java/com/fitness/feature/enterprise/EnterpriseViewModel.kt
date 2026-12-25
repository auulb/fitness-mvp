package com.fitness.feature.enterprise

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.network.api.EnterpriseApi
import com.fitness.core.network.dto.EnterpriseLeadRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import retrofit2.HttpException

val HEAD_COUNT_OPTIONS: List<Pair<String, String>> = listOf(
    "20-50" to "20 – 50 人",
    "50-200" to "50 – 200 人",
    "200-500" to "200 – 500 人",
    "500+" to "500 人以上",
)

data class EnterpriseFormState(
    val companyName: String = "",
    val contactName: String = "",
    val contactInfo: String = "",
    val headcountRange: String = "",
    val notes: String = "",
)

data class EnterpriseUiState(
    val form: EnterpriseFormState = EnterpriseFormState(),
    val fieldErrors: Map<String, String> = emptyMap(),
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val leadId: Long? = null,
    val successMessage: String? = null,
    val captchaQuestion: String? = null,
    val captchaToken: String? = null,
    val captchaAnswer: String = "",
)

private val MOBILE_11_DIGITS_PREFIX = Regex("^\\d{11}")
private val MAINLAND_MOBILE_REGEX = Regex("^1[3-9]\\d{9}$")

/** 与后端规格 6.2 完全一致的纯前端校验，返回字段名 → 中文错误提示。 */
fun validateEnterpriseForm(form: EnterpriseFormState): Map<String, String> {
    val errors = linkedMapOf<String, String>()

    val company = form.companyName.trim()
    if (company.length !in 2..60) {
        errors["company_name"] = "请填写公司名称（2–60 个字）"
    }

    val contact = form.contactName.trim()
    if (contact.length !in 1..30) {
        errors["contact_name"] = "请填写联系人称呼（1–30 个字）"
    }

    val info = form.contactInfo.trim()
    if (info.length !in 5..40) {
        errors["contact_info"] = "请填写电话或微信号（5–40 个字）"
    } else if (MOBILE_11_DIGITS_PREFIX.containsMatchIn(info) && !MAINLAND_MOBILE_REGEX.matches(info)) {
        errors["contact_info"] = "手机号格式不正确，请填写有效的 11 位大陆手机号"
    }

    if (HEAD_COUNT_OPTIONS.none { it.first == form.headcountRange }) {
        errors["headcount_range"] = "请选择预计覆盖人数范围"
    }

    if (form.notes.trim().length > 500) {
        errors["notes"] = "需求备注不能超过 500 个字"
    }

    return errors
}

@HiltViewModel
class EnterpriseViewModel @Inject constructor(
    private val api: EnterpriseApi,
) : ViewModel() {

    private val _uiState = MutableStateFlow(EnterpriseUiState())
    val uiState: StateFlow<EnterpriseUiState> = _uiState.asStateFlow()

    fun onCompanyNameChange(value: String) = updateForm { copy(companyName = value) }

    fun onContactNameChange(value: String) = updateForm { copy(contactName = value) }

    fun onContactInfoChange(value: String) = updateForm { copy(contactInfo = value) }

    fun onHeadcountChange(value: String) = updateForm { copy(headcountRange = value) }

    fun onNotesChange(value: String) = updateForm { copy(notes = value) }

    fun onCaptchaAnswerChange(value: String) {
        _uiState.value = _uiState.value.copy(captchaAnswer = value)
    }

    fun clearSuccessReceipt() {
        _uiState.value = _uiState.value.copy(leadId = null, successMessage = null)
    }

    private fun updateForm(transform: EnterpriseFormState.() -> EnterpriseFormState) {
        val current = _uiState.value
        _uiState.value = current.copy(form = current.form.transform())
    }

    fun submit() {
        val current = _uiState.value
        if (current.isSubmitting) return

        val errors = validateEnterpriseForm(current.form)
        if (errors.isNotEmpty()) {
            _uiState.value = current.copy(
                fieldErrors = errors,
                errorMessage = "请检查表单中标记的内容后再提交",
                leadId = null,
                successMessage = null,
            )
            return
        }

        _uiState.value = current.copy(
            fieldErrors = emptyMap(),
            isSubmitting = true,
            errorMessage = null,
            leadId = null,
            successMessage = null,
        )
        val form = current.form
        viewModelScope.launch {
            try {
                val response = api.submitLead(
                    EnterpriseLeadRequest(
                        companyName = form.companyName.trim(),
                        contactName = form.contactName.trim(),
                        contactInfo = form.contactInfo.trim(),
                        headcountRange = form.headcountRange,
                        notes = form.notes.trim().ifBlank { null },
                        captchaToken = current.captchaToken,
                        captchaAnswer = current.captchaAnswer.trim().ifBlank { null },
                    ),
                )
                _uiState.value = _uiState.value.copy(
                    form = EnterpriseFormState(),
                    fieldErrors = emptyMap(),
                    isSubmitting = false,
                    errorMessage = null,
                    leadId = response.leadId,
                    successMessage = response.message.ifBlank {
                        "提交成功，顾问将在 1 个工作日内联系您"
                    },
                    captchaQuestion = null,
                    captchaToken = null,
                    captchaAnswer = "",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                val rawBody = runCatching { e.response()?.errorBody()?.string() }.getOrNull()
                val parsed = parseErrorBody(rawBody)
                if (e.code() == 400 && parsed?.first == true) {
                    // 服务端要求人机验证：拉取无状态算术题展示，保留已填表单供答对后重交
                    val captcha = runCatching { api.getCaptcha() }.getOrNull()
                    _uiState.value = _uiState.value.copy(
                        isSubmitting = false,
                        errorMessage = parsed.second ?: "请先完成人机验证后再提交",
                        captchaQuestion = captcha?.question ?: "人机验证加载失败，请点重试",
                        captchaToken = captcha?.challengeToken,
                        captchaAnswer = "",
                    )
                    return@launch
                }
                val message = if (e.code() == 429) {
                    "已收到提交，请勿重复操作"
                } else if (!parsed?.second.isNullOrBlank() && e.code() == 400) {
                    parsed!!.second
                } else {
                    "提交未成功（HTTP ${e.code()}），请稍后重试"
                }
                _uiState.value = _uiState.value.copy(
                    isSubmitting = false,
                    errorMessage = message,
                )
            } catch (e: IOException) {
                _uiState.value = _uiState.value.copy(
                    isSubmitting = false,
                    errorMessage = "网络连接异常，已保留您填写的内容，请点击重试",
                )
            } catch (e: Throwable) {
                _uiState.value = _uiState.value.copy(
                    isSubmitting = false,
                    errorMessage = "提交失败，请稍后重试",
                )
            }
        }
    }

    private fun parseErrorBody(rawBody: String?): Pair<Boolean, String?>? {
        if (rawBody.isNullOrBlank()) return null
        return runCatching {
            val obj = Json { ignoreUnknownKeys = true }.parseToJsonElement(rawBody).jsonObject
            val required = obj["captchaRequired"]?.jsonPrimitive?.booleanOrNull ?: false
            val errorMsg = obj["error"]?.jsonPrimitive?.content
            Pair(required, errorMsg)
        }.getOrNull()
    }
}
