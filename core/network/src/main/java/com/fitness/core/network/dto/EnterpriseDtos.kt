package com.fitness.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class EnterpriseLeadRequest(
    @SerialName("company_name") val companyName: String,
    @SerialName("contact_name") val contactName: String,
    @SerialName("contact_info") val contactInfo: String,
    @SerialName("headcount_range") val headcountRange: String,
    @SerialName("notes") val notes: String? = null,
    @SerialName("captchaToken") val captchaToken: String? = null,
    @SerialName("captchaAnswer") val captchaAnswer: String? = null,
)

@Serializable
data class EnterpriseLeadResponse(
    @SerialName("lead_id") val leadId: Long,
    @SerialName("message") val message: String = "",
    @SerialName("captchaRequired") val captchaRequired: Boolean = false,
)

@Serializable
data class EnterpriseCaptchaDto(
    @SerialName("challengeToken") val challengeToken: String,
    @SerialName("question") val question: String,
)
