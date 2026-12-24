package com.fitness.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class DeactivateResponseDto(
    val ok: Boolean,
    val message: String = "",
)
