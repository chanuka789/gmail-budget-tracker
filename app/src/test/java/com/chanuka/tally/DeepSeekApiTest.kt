package com.chanuka.tally

import com.chanuka.tally.data.ai.BadKeyException
import com.chanuka.tally.data.ai.DeepSeekApi
import com.chanuka.tally.data.ai.DeepSeekModels
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** DeepSeek's real answer formats, played back without the internet. */
class DeepSeekApiTest {
    private class Fake(vararg answers: Pair<Int, String>) : Interceptor {
        val queue = ArrayDeque(answers.toList())
        val sent = mutableListOf<Pair<String, String>>()
        override fun intercept(chain: Interceptor.Chain): Response {
            val req = chain.request()
            val body = req.body?.let { b -> Buffer().also { b.writeTo(it) }.readUtf8() }.orEmpty()
            sent += req.url.encodedPath to body
            val (code, text) = queue.removeFirst()
            return Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .body(text.toResponseBody("application/json".toMediaType())).build()
        }
    }

    private fun client(f: Fake) = OkHttpClient.Builder().addInterceptor(f).build()

    private val answer = """{"id":"x","object":"chat.completion","created":1,"model":"deepseek-flash",
        "choices":[{"index":0,"message":{"role":"assistant","content":"{\"ok\":true}"},"finish_reason":"stop"}],
        "usage":{"prompt_tokens":10,"completion_tokens":3,"total_tokens":13}}"""

    @Test fun alwaysAsksForTheLatestFlashModelWithThinkingOff() = runTest {
        DeepSeekModels.reset()
        val f = Fake(200 to answer)
        val text = DeepSeekApi("k", client(f)).ask("Reply with JSON only.", "ping")
        assertEquals("""{"ok":true}""", text)
        val body = Json.parseToJsonElement(f.sent.single().second).jsonObject
        assertEquals("/chat/completions", f.sent.single().first)
        assertEquals("deepseek-flash", body["model"]!!.jsonPrimitive.content)
        assertEquals("disabled", body["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test fun picksTheNewestFlashModelFromDeepSeeksList() {
        assertEquals("deepseek-flash", DeepSeekModels.pick(listOf("deepseek-v4-pro", "deepseek-flash")))
        assertEquals("deepseek-v5.1-flash", DeepSeekModels.pick(listOf("deepseek-v4-pro", "deepseek-v4.1-flash", "deepseek-v5.1-flash", "deepseek-v5-flash")))
        assertEquals("deepseek-flash", DeepSeekModels.pick(listOf("deepseek-v4-pro")))
        assertEquals("deepseek-flash", DeepSeekModels.pick(emptyList()))
    }

    @Test fun readsTheModelListAtStartUp() = runTest {
        DeepSeekModels.reset()
        val f = Fake(200 to """{"object":"list","data":[{"id":"deepseek-v6-flash","object":"model","owned_by":"deepseek"},{"id":"deepseek-v6-pro","object":"model","owned_by":"deepseek"}]}""")
        DeepSeekModels.refresh("k", client(f))
        assertEquals("deepseek-v6-flash", DeepSeekModels.current)
        assertEquals("/models", f.sent.single().first)
        DeepSeekModels.reset()
    }

    @Test fun triesAgainWhenDeepSeekIsBusy() = runTest {
        DeepSeekModels.reset()
        val f = Fake(503 to "{}", 429 to "{}", 200 to answer)
        val api = DeepSeekApi("k", client(f))
        // The waits are real but short in this test client's retries (2 s and 6 s); run them.
        assertEquals("""{"ok":true}""", api.ask("Reply with JSON only.", "ping"))
        assertEquals(3, f.sent.size)
    }

    @Test fun plainWordsForEveryProblem() = runTest {
        val wrong = Fake(401 to """{"error":{"message":"Authentication Fails","type":"authentication_error"}}""")
        try { DeepSeekApi("k", client(wrong)).ask("s", "u"); fail() } catch (_: BadKeyException) {}
        val empty = Fake(402 to """{"error":{"message":"Insufficient Balance"}}""")
        try { DeepSeekApi("k", client(empty)).ask("s", "u"); fail() } catch (e: java.io.IOException) {
            assertTrue(e.message!!.startsWith("Your DeepSeek balance is empty"))
        }
        val bad = Fake(400 to """{"error":{"message":"Model Not Exist"}}""")
        try { DeepSeekApi("k", client(bad)).ask("s", "u"); fail() } catch (e: java.io.IOException) {
            assertTrue(e.message!!.startsWith("DeepSeek couldn't use Tally's request"))
        }
    }

    @Test fun readsToolCallsInDeepSeeksFormat() = runTest {
        val f = Fake(200 to """{"id":"c","object":"chat.completion","model":"deepseek-flash","choices":[{"index":0,"message":{"role":"assistant","content":"",
            "tool_calls":[{"index":0,"id":"call_0_abc","type":"function","function":{"name":"get_overview","arguments":"{\"period\":\"2026-12\"}"}}]},"finish_reason":"tool_calls"}]}""")
        val turn = DeepSeekApi("k", client(f)).turn(buildJsonArray { }, buildJsonArray { })
        assertEquals(1, turn.toolCalls.size)
        assertEquals("call_0_abc", turn.toolCalls[0].id)
        assertEquals("get_overview", turn.toolCalls[0].name)
        assertEquals("""{"period":"2026-12"}""", turn.toolCalls[0].arguments)
        assertEquals("assistant", turn.message["role"]!!.jsonPrimitive.content)
    }

    @Test fun sendsPicturesAsDeepSeekVisionTakesThem() {
        val parts = DeepSeekApi.imageContent("Read this receipt", listOf(byteArrayOf(1, 2, 3)))
        assertEquals("text", parts[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("image_url", parts[1].jsonObject["type"]!!.jsonPrimitive.content)
        assertTrue(parts[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content.startsWith("data:image/jpeg;base64,AQID"))
    }
}
