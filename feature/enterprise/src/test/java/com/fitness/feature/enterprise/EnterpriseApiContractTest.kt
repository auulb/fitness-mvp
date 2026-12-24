package com.fitness.feature.enterprise

import com.fitness.core.network.api.EnterpriseApi
import com.fitness.core.network.dto.EnterpriseLeadRequest
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** 网络契约与规格 11.2 响应小于 300ms 指标接缝（本地 ServerSocket 与 127.0.0.1:1 不可达地址）。 */
class EnterpriseApiContractTest {

    private fun buildApi(baseUrl: String, okHttp: OkHttpClient): EnterpriseApi =
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(okHttp)
            .addConverterFactory(
                Json { ignoreUnknownKeys = true }
                    .asConverterFactory("application/json".toMediaType()),
            )
            .build()
            .create(EnterpriseApi::class.java)

    private fun serveOnce(server: ServerSocket, onRequest: (path: String, body: String) -> Unit): Thread =
        Thread {
            server.accept().use { socket: Socket ->
                val input = socket.getInputStream()
                val headerBytes = StringBuilder()
                while (true) {
                    val b = input.read()
                    if (b == -1) break
                    headerBytes.append(b.toChar())
                    if (headerBytes.endsWith("\r\n\r\n")) break
                }
                val headerText = headerBytes.toString()
                val firstLine = headerText.lineSequence().firstOrNull().orEmpty()
                val path = firstLine.split(" ").getOrElse(1) { "" }
                val contentLength = headerText.lineSequence()
                    .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                    ?.substringAfter(":")?.trim()?.toIntOrNull() ?: 0
                val bodyBytes = ByteArray(contentLength)
                var readTotal = 0
                while (readTotal < contentLength) {
                    val n = input.read(bodyBytes, readTotal, contentLength - readTotal)
                    if (n < 0) break
                    readTotal += n
                }
                onRequest(path, bodyBytes.decodeToString())

                val payload =
                    """{"lead_id":77,"message":"提交成功，顾问将在 1 个工作日内联系您","captchaRequired":false}"""
                        .toByteArray(Charsets.UTF_8)
                val response = buildString {
                    append("HTTP/1.1 201 Created\r\n")
                    append("Content-Type: application/json\r\n")
                    append("Content-Length: ${payload.size}\r\n")
                    append("Connection: close\r\n\r\n")
                }.toByteArray(Charsets.US_ASCII) + payload
                socket.getOutputStream().apply {
                    write(response)
                    flush()
                }
            }
        }

    @Test
    fun `Retrofit 接口路径与下划线字段契约正确且本地响应耗时小于 300ms`() = runTest {
        var seenPath: String? = null
        var seenBody: String = ""
        val server = ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))
        val worker = serveOnce(server) { path, body ->
            seenPath = path
            seenBody = body
        }
        worker.start()
        try {
            val port = server.localPort
            val okHttp = OkHttpClient.Builder()
                .connectTimeout(1, TimeUnit.SECONDS)
                .readTimeout(1, TimeUnit.SECONDS)
                .build()
            val api = buildApi("http://127.0.0.1:$port/", okHttp)

            val start = System.nanoTime()
            val response = api.submitLead(
                EnterpriseLeadRequest(
                    companyName = "星河科技",
                    contactName = "王经理",
                    contactInfo = "wx_fitness01",
                    headcountRange = "20-50",
                    notes = null,
                ),
            )
            val elapsedMs = (System.nanoTime() - start) / 1_000_000.0

            println("[Android 11.2] 本地 HTTP 提交耗时: ${String.format(Locale.US, "%.1f", elapsedMs)}ms (<300ms)")
            assertEquals(77L, response.leadId)
            assertTrue(response.message.contains("1 个工作日"))
            worker.join(2000)
            assertEquals("/api/v1/enterprise/leads", seenPath)
            assertTrue(elapsedMs < 300.0)

            val json = Json.parseToJsonElement(seenBody).jsonObject
            assertEquals("星河科技", json["company_name"]?.jsonPrimitive?.content)
            assertEquals("王经理", json["contact_name"]?.jsonPrimitive?.content)
            assertEquals("wx_fitness01", json["contact_info"]?.jsonPrimitive?.content)
            assertEquals("20-50", json["headcount_range"]?.jsonPrimitive?.content)
        } finally {
            server.close()
        }
    }

    @Test
    fun `后端不可达本地回环端口 1 快速失败小于 300ms`() = runTest {
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(1, TimeUnit.SECONDS)
            .readTimeout(1, TimeUnit.SECONDS)
            .build()
        val api = buildApi("http://127.0.0.1:1/unreachable/", okHttp)

        val start = System.nanoTime()
        try {
            api.submitLead(
                EnterpriseLeadRequest("星河科技", "王经理", "wx_fitness01", "20-50"),
            )
            fail("不可达地址应抛出异常")
        } catch (e: IOException) {
            val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
            println("[Android 11.2] 不可达地址失败耗时: ${String.format(Locale.US, "%.1f", elapsedMs)}ms (<300ms)")
            assertTrue("不可达地址失败应快速返回: ${elapsedMs}ms", elapsedMs < 300.0)
        }
    }
}
