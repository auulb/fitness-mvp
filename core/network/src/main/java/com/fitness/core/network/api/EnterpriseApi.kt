package com.fitness.core.network.api

import com.fitness.core.network.dto.EnterpriseLeadRequest
import com.fitness.core.network.dto.EnterpriseLeadResponse
import retrofit2.http.Body
import retrofit2.http.POST

interface EnterpriseApi {
    @POST("api/v1/enterprise/leads")
    suspend fun submitLead(@Body body: EnterpriseLeadRequest): EnterpriseLeadResponse
}
