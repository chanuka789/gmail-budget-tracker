package com.chanuka.tally.data.ai

import com.chanuka.tally.domain.ai.AiText
import com.chanuka.tally.domain.parse.EmailIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One question and its answer. A fake in tests, DeepSeek in the app. */
fun interface ChatApi {
    suspend fun ask(system: String, user: String): String
}

class BadKeyException : IOException("DeepSeek didn't accept the key")

/** Talks to DeepSeek's chat API with the user's own key. Nothing else is sent anywhere. */
class DeepSeekApi(private val key: String, private val http: OkHttpClient = shared) : ChatApi {
    override suspend fun ask(system: String, user: String): String = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("model", "deepseek-chat")
            put("temperature", 0.1)
            putJsonObject("response_format") { put("type", "json_object") }
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", system) })
                add(buildJsonObject { put("role", "user"); put("content", user) })
            })
        }.toString()
        val req = Request.Builder().url(URL)
            .header("Authorization", "Bearer $key")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { res ->
            if (res.code == 401 || res.code == 403) throw BadKeyException()
            if (res.code == 402) throw IOException("Your DeepSeek balance is empty")
            if (!res.isSuccessful) throw IOException("DeepSeek error ${res.code}")
            val o = Json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
            o["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
                ?.get("content")?.jsonPrimitive?.contentOrNull ?: throw IOException("Empty answer from DeepSeek")
        }
    }

    companion object {
        private const val URL = "https://api.deepseek.com/chat/completions"
        private val shared = com.chanuka.tally.data.net.Net.client(45)
    }
}

/** The three jobs DeepSeek does for Tally. */
class Assistant(private val api: ChatApi) {
    suspend fun readReceipt(email: EmailIn): AiText.AiReceipt? = read(email).receipt

    /** DeepSeek's reading, and whether it clearly said the email isn't money spent. */
    data class Verdict(val receipt: AiText.AiReceipt?, val notSpending: Boolean)

    suspend fun read(email: EmailIn): Verdict {
        val answer = api.ask(AiText.receiptSystem, AiText.receiptUser(email.from, email.subject, email.text))
        return Verdict(AiText.readReceipt(answer), AiText.saysNotSpending(answer))
    }

    suspend fun samePayment(a: String, amountA: Double, b: String, amountB: Double, hoursApart: Double): Boolean? =
        AiText.readMatch(api.ask(AiText.matchSystem, AiText.matchUser(a, amountA, b, amountB, hoursApart)))

    suspend fun monthlySummary(month: String, total: Double, lastMonth: Double, byCategory: List<Pair<String, Double>>): String? =
        AiText.readSummary(api.ask(AiText.summarySystem, AiText.summaryUser(month, total, lastMonth, byCategory)))

    /** A tiny request to check the key works. */
    suspend fun check(): Boolean = api.ask("Reply with JSON only.", "{\"ping\":true} -> reply {\"ok\":true}").contains("ok")
}
