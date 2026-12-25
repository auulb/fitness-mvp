package com.fitness.feature.enterprise

import com.fitness.core.network.api.EnterpriseApi
import com.fitness.core.network.dto.EnterpriseLeadRequest
import com.fitness.core.network.dto.EnterpriseLeadResponse
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

/** 预先确认的公开接缝：EnterpriseViewModel（Fake EnterpriseApi，不访问真实网络）。 */
@OptIn(ExperimentalCoroutinesApi::class)
class EnterpriseViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeEnterpriseApi(
        var handler: suspend (EnterpriseLeadRequest) -> EnterpriseLeadResponse = {
            EnterpriseLeadResponse(leadId = 42L, message = "提交成功，顾问将在 1 个工作日内联系您")
        },
    ) : EnterpriseApi {
        val requests = mutableListOf<EnterpriseLeadRequest>()

        var captchaHandler: suspend () -> com.fitness.core.network.dto.EnterpriseCaptchaDto = {
            com.fitness.core.network.dto.EnterpriseCaptchaDto(challengeToken = "tok-default", question = "2 + 3 = ?")
        }

        override suspend fun getCaptcha(): com.fitness.core.network.dto.EnterpriseCaptchaDto = captchaHandler()

        override suspend fun submitLead(body: EnterpriseLeadRequest): EnterpriseLeadResponse {
            requests.add(body)
            return handler(body)
        }
    }

    private fun fillValidForm(viewModel: EnterpriseViewModel) {
        viewModel.onCompanyNameChange(" 星河科技有限公司 ")
        viewModel.onContactNameChange("王经理")
        viewModel.onContactInfoChange("13812345678")
        viewModel.onHeadcountChange("50-200")
        viewModel.onNotesChange("周五下午做活动")
    }

    @Test
    fun `空表单或非法手机号提交触发字段错误且不发起网络请求`() = runTest {
        val api = FakeEnterpriseApi()
        val viewModel = EnterpriseViewModel(api)

        viewModel.submit()
        advanceUntilIdle()

        val emptyState = viewModel.uiState.value
        assertTrue(api.requests.isEmpty())
        assertTrue(emptyState.fieldErrors.containsKey("company_name"))
        assertTrue(emptyState.fieldErrors.containsKey("contact_name"))
        assertTrue(emptyState.fieldErrors.containsKey("contact_info"))
        assertTrue(emptyState.fieldErrors.containsKey("headcount_range"))

        viewModel.onCompanyNameChange("星河科技")
        viewModel.onContactNameChange("王经理")
        viewModel.onContactInfoChange("12345678901")
        viewModel.onHeadcountChange("50-200")
        viewModel.submit()
        advanceUntilIdle()

        assertTrue(api.requests.isEmpty())
        assertNotNull(viewModel.uiState.value.fieldErrors["contact_info"])

        // 微信号 wx_fitness01 非 11 位纯数字开头，长度合规即可通过前端校验
        viewModel.onContactInfoChange("wx_fitness01")
        viewModel.submit()
        advanceUntilIdle()
        assertEquals(1, api.requests.size)
    }

    @Test
    fun `接口返回 500 后表单字段原样保留且可重试成功`() = runTest {
        val api = FakeEnterpriseApi(
            handler = {
                throw HttpException(
                    Response.error<Any>(
                        500,
                        "Internal Server Error".toResponseBody("text/plain".toMediaType()),
                    ),
                )
            },
        )
        val viewModel = EnterpriseViewModel(api)
        fillValidForm(viewModel)

        viewModel.submit()
        advanceUntilIdle()

        val failed = viewModel.uiState.value
        assertEquals(" 星河科技有限公司 ", failed.form.companyName)
        assertEquals("王经理", failed.form.contactName)
        assertEquals("13812345678", failed.form.contactInfo)
        assertEquals("50-200", failed.form.headcountRange)
        assertEquals("周五下午做活动", failed.form.notes)
        assertNotNull(failed.errorMessage)
        assertFalse(failed.isSubmitting)
        assertNull(failed.leadId)

        // 改为可成功响应后重试（使用原表单内容，无需重填）
        api.handler = { EnterpriseLeadResponse(leadId = 88L, message = "提交成功") }
        viewModel.submit()
        advanceUntilIdle()

        val retried = viewModel.uiState.value
        assertEquals(88L, retried.leadId)
        assertNull(retried.errorMessage)
        assertEquals("", retried.form.companyName)
        assertEquals("", retried.form.contactInfo)
    }

    @Test
    fun `抛出 IOException 时表单保留并展示网络错误提示`() = runTest {
        val api = FakeEnterpriseApi(handler = { throw IOException("timeout") })
        val viewModel = EnterpriseViewModel(api)
        fillValidForm(viewModel)
        viewModel.onNotesChange("")

        viewModel.submit()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(" 星河科技有限公司 ", state.form.companyName)
        assertEquals("王经理", state.form.contactName)
        assertEquals("13812345678", state.form.contactInfo)
        assertEquals("50-200", state.form.headcountRange)
        assertEquals("", state.form.notes)
        assertNotNull(state.errorMessage)
        assertTrue(api.requests.single().companyName == "星河科技有限公司")
    }

    @Test
    fun `服务端返回 captchaRequired 时拉取算术题保留表单并在下次带答案重交成功后清空`() = runTest {
        var captchaCalls = 0
        val api = FakeEnterpriseApi(
            handler = { req ->
                if (req.captchaAnswer != "5") {
                    throw HttpException(
                        Response.error<Any>(
                            400,
                            """{"error":"请先完成人机验证后再提交","captchaRequired":true}"""
                                .toResponseBody("application/json".toMediaType()),
                        ),
                    )
                }
                EnterpriseLeadResponse(leadId = 99L, message = "提交成功")
            },
        ).apply {
            captchaHandler = {
                captchaCalls += 1
                com.fitness.core.network.dto.EnterpriseCaptchaDto(challengeToken = "tok-$captchaCalls", question = "2 + 3 = ?")
            }
        }
        val viewModel = EnterpriseViewModel(api)
        fillValidForm(viewModel)

        viewModel.submit()
        advanceUntilIdle()

        val challenged = viewModel.uiState.value
        assertEquals(1, captchaCalls)
        assertEquals("2 + 3 = ?", challenged.captchaQuestion)
        assertEquals("tok-1", challenged.captchaToken)
        assertEquals(" 星河科技有限公司 ", challenged.form.companyName)
        assertNull(challenged.leadId)

        viewModel.onCaptchaAnswerChange("5")
        viewModel.submit()
        advanceUntilIdle()

        val done = viewModel.uiState.value
        assertEquals(99L, done.leadId)
        assertEquals("5", api.requests.last().captchaAnswer)
        assertEquals("tok-1", api.requests.last().captchaToken)
        assertNull(done.captchaQuestion)
        assertEquals("", done.form.companyName)

        viewModel.clearSuccessReceipt()
        assertNull(viewModel.uiState.value.leadId)
    }

    @Test
    fun `提交成功后字段清空并展示 leadId 回执，提交中重复点击被忽略`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val api = FakeEnterpriseApi(
            handler = { req ->
                gate.await()
                EnterpriseLeadResponse(
                    leadId = 1024L,
                    message = "提交成功，顾问将在 1 个工作日内联系您",
                )
            },
        )
        val viewModel = EnterpriseViewModel(api)
        fillValidForm(viewModel)

        viewModel.submit()
        viewModel.submit()
        assertTrue(viewModel.uiState.value.isSubmitting)
        assertEquals(1, api.requests.size)

        gate.complete(Unit)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isSubmitting)
        assertEquals(1024L, state.leadId)
        assertNotNull(state.successMessage)
        assertEquals("", state.form.companyName)
        assertEquals("", state.form.contactName)
        assertEquals("", state.form.contactInfo)
        assertEquals("", state.form.headcountRange)
        assertEquals("", state.form.notes)
        assertTrue(api.requests.single().companyName == "星河科技有限公司")
    }
}
