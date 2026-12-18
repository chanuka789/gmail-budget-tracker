package com.chanuka.tally.data.ai

import com.chanuka.tally.domain.ai.AiText
import com.chanuka.tally.domain.parse.EmailIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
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

/** Questions about pictures, like the pages of a PDF receipt. A fake in tests, DeepSeek in the app. */
fun interface VisionApi {
    suspend fun askWithImages(system: String, user: String, jpegs: List<ByteArray>): String
}

class BadKeyException : IOException("DeepSeek didn't accept the key")

/**
 * Which DeepSeek model Tally uses: always the newest Flash model.
 * DeepSeek's own name "deepseek-flash" points to its latest Flash model, so that is the default.
 * At start-up Tally also reads DeepSeek's model list, and if that name is ever gone it picks the
 * newest model with "flash" in its name.
 */
object DeepSeekModels {
    const val FALLBACK = "deepseek-flash"

    @Volatile var current: String = FALLBACK
        private set

    /** The newest Flash model in DeepSeek's list, or the default when the list has none. */
    fun pick(ids: List<String>): String {
        val lower = ids.map { it.trim() }.filter { it.isNotEmpty() }
        if (FALLBACK in lower) return FALLBACK
        val flash = lower.filter { it.lowercase().contains("flash") && !it.lowercase().contains("exp") }
        if (flash.isEmpty()) return FALLBACK
        // Compare the numbers in the names, so v4.1 beats v4 and 1214 beats 1017.
        fun version(id: String) = Regex("""\d+""").findAll(id).map { it.value.toLong() }.toList()
        return flash.sortedWith { x, y ->
            val a = version(x); val b = version(y)
            (0 until maxOf(a.size, b.size)).map { (a.getOrElse(it) { -1 }).compareTo(b.getOrElse(it) { -1 }) }.firstOrNull { it != 0 } ?: 0
        }.last()
    }

    /** Reads DeepSeek's model list with the user's key. Keeps the default when the list can't be read. */
    suspend fun refresh(key: String, http: OkHttpClient = DeepSeekHttp.shared) {
        val ids = runCatching { DeepSeekHttp(key, http).models() }.getOrNull() ?: return
        current = pick(ids)
    }

    /** For tests. */
    fun reset() { current = FALLBACK }
}

/** DeepSeek's API with the user's own key: tries again when DeepSeek is slow or busy, and says what went wrong in plain words. */
class DeepSeekHttp(private val key: String, private val http: OkHttpClient = shared, private val waits: List<Long> = listOf(2_000L, 6_000L)) {
    suspend fun chat(body: JsonObject): JsonObject = withRetries {
        val req = Request.Builder().url("$BASE/chat/completions")
            .header("Authorization", "Bearer $key")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { res -> Json.parseToJsonElement(check(res.code, res.body?.string().orEmpty())).jsonObject }
    }

    suspend fun models(): List<String> = withRetries {
        val req = Request.Builder().url("$BASE/models").header("Authorization", "Bearer $key").build()
        http.newCall(req).execute().use { res ->
            val o = Json.parseToJsonElement(check(res.code, res.body?.string().orEmpty())).jsonObject
            o["data"]?.jsonArray?.mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull }.orEmpty()
        }
    }

    private fun check(code: Int, body: String): String = when {
        code == 401 || code == 403 -> throw BadKeyException()
        code == 402 -> throw IOException("Your DeepSeek balance is empty. Top it up on DeepSeek's site, then try again.")
        code == 429 -> throw Busy("DeepSeek is busy right now")
        code >= 500 -> throw Busy("DeepSeek is having trouble right now")
        code == 400 || code == 422 -> throw IOException("DeepSeek couldn't use Tally's request (error $code). Try again, and if it keeps happening, update Tally.")
        code !in 200..299 -> throw IOException("DeepSeek didn't answer properly (error $code)")
        else -> body
    }

    /** DeepSeek was slow or busy: worth another try. */
    class Busy(message: String) : IOException(message)

    private suspend fun <T> withRetries(block: () -> T): T = withContext(Dispatchers.IO) {
        var attempt = 0
        while (true) {
            try { return@withContext block() } catch (e: IOException) {
                val again = e is Busy || e is java.net.SocketTimeoutException || e is java.io.InterruptedIOException ||
                    e is java.net.ConnectException || e is java.net.SocketException
                if (!again || attempt >= waits.size) {
                    if (e is java.net.SocketTimeoutException || e is java.io.InterruptedIOException) throw IOException("DeepSeek took too long to answer, even after a few tries")
                    if (e is Busy) throw IOException("${e.message}, even after a few tries. Try again in a minute.")
                    throw e
                }
                kotlinx.coroutines.delay(waits[attempt++])
            }
        }
        @Suppress("UNREACHABLE_CODE") error("unreachable")
    }

    companion object {
        const val BASE = "https://api.deepseek.com"
        val shared: OkHttpClient by lazy { com.chanuka.tally.data.net.Net.client(60) }
    }
}

/** A tool DeepSeek asked Tally to run during a chat. */
data class ToolCall(val id: String, val name: String, val arguments: String)

/** One answer in a chat: words, tool calls, or both. [message] goes back into the history as it came. */
data class ChatTurn(val content: String?, val toolCalls: List<ToolCall>, val message: JsonObject)

/** The chat's side of DeepSeek: a fake in tests. */
fun interface ToolChatApi {
    suspend fun turn(messages: JsonArray, tools: JsonArray): ChatTurn
}

/** Talks to DeepSeek's chat API with the user's own key. Nothing else is sent anywhere. */
class DeepSeekApi(private val key: String, private val http: OkHttpClient = DeepSeekHttp.shared) : ChatApi, ToolChatApi, VisionApi {
    private val api = DeepSeekHttp(key, http)

    override suspend fun ask(system: String, user: String): String {
        val body = buildJsonObject {
            put("model", DeepSeekModels.current)
            put("temperature", 0.1)
            putJsonObject("thinking") { put("type", "disabled") }
            putJsonObject("response_format") { put("type", "json_object") }
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", system) })
                add(buildJsonObject { put("role", "user"); put("content", user) })
            })
        }
        return firstMessage(api.chat(body))["content"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: throw IOException("DeepSeek gave an empty answer")
    }

    /** Reads pictures (a receipt photo, PDF pages) with a question, and answers in JSON. */
    override suspend fun askWithImages(system: String, user: String, jpegs: List<ByteArray>): String {
        val body = buildJsonObject {
            put("model", DeepSeekModels.current)
            put("temperature", 0.1)
            putJsonObject("thinking") { put("type", "disabled") }
            putJsonObject("response_format") { put("type", "json_object") }
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", system) })
                add(buildJsonObject { put("role", "user"); put("content", imageContent(user, jpegs)) })
            })
        }
        return firstMessage(api.chat(body))["content"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: throw IOException("DeepSeek gave an empty answer")
    }

    override suspend fun turn(messages: JsonArray, tools: JsonArray): ChatTurn {
        val body = buildJsonObject {
            put("model", DeepSeekModels.current)
            put("temperature", 0.3)
            putJsonObject("thinking") { put("type", "disabled") }
            put("messages", messages)
            put("tools", tools)
        }
        return readTurn(firstMessage(api.chat(body)))
    }

    companion object {
        fun firstMessage(o: JsonObject): JsonObject =
            o["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
                ?: throw IOException("DeepSeek gave an empty answer")

        fun readTurn(m: JsonObject): ChatTurn {
            val calls = (m["tool_calls"] as? JsonArray).orEmpty().mapNotNull { c ->
                val o = c.jsonObject
                val f = o["function"]?.jsonObject ?: return@mapNotNull null
                ToolCall(
                    o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                    f["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                    f["arguments"]?.jsonPrimitive?.contentOrNull ?: "{}",
                )
            }
            // Only what goes back to DeepSeek: role, words and tool calls.
            val clean = buildJsonObject {
                put("role", "assistant")
                put("content", m["content"]?.jsonPrimitive?.contentOrNull ?: "")
                m["tool_calls"]?.let { put("tool_calls", it) }
            }
            return ChatTurn(m["content"]?.jsonPrimitive?.contentOrNull, calls, clean)
        }

        /** A user message with words and pictures, as DeepSeek's vision input takes them. */
        fun imageContent(text: String, jpegs: List<ByteArray>): JsonArray = buildJsonArray {
            add(buildJsonObject { put("type", "text"); put("text", text) })
            jpegs.forEach { bytes ->
                add(buildJsonObject {
                    put("type", "image_url")
                    putJsonObject("image_url") { put("url", "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(bytes)) }
                })
            }
        }
    }
}

/** The jobs DeepSeek does for Tally besides the chat. */
class Assistant(private val api: ChatApi) {
    /** Reads pictures; DeepSeek's own client does both. */
    private var vision: VisionApi? = api as? VisionApi

    constructor(api: ChatApi, vision: VisionApi?) : this(api) { this.vision = vision }

    suspend fun readReceipt(email: EmailIn): AiText.AiReceipt? = read(email).receipt

    /** DeepSeek's reading, and whether it clearly said the email isn't money spent. */
    data class Verdict(val receipt: AiText.AiReceipt?, val notSpending: Boolean)

    suspend fun read(email: EmailIn, learned: List<String> = emptyList()): Verdict {
        val answer = api.ask(AiText.receiptSystem, AiText.receiptUser(email.from, email.subject, email.text, learned))
        return Verdict(AiText.readReceipt(answer), AiText.saysNotSpending(answer))
    }

    /** Reads a receipt that is only in a PDF attached to the email, from pictures of its pages. */
    suspend fun readPages(email: EmailIn, pages: List<ByteArray>): Verdict? {
        val v = vision ?: return null
        if (pages.isEmpty()) return null
        val answer = v.askWithImages(
            AiText.receiptSystem,
            AiText.receiptUser(email.from, email.subject, email.text.take(1500)) + "\nThe receipt itself is in the attached PDF, shown as pictures of its pages.",
            pages,
        )
        return Verdict(AiText.readReceipt(answer), AiText.saysNotSpending(answer))
    }

    suspend fun samePayment(a: String, amountA: Double, b: String, amountB: Double, hoursApart: Double): Boolean? =
        AiText.readMatch(api.ask(AiText.matchSystem, AiText.matchUser(a, amountA, b, amountB, hoursApart)))

    suspend fun monthlySummary(month: String, total: Double, lastMonth: Double, byCategory: List<Pair<String, Double>>): String? =
        AiText.readSummary(api.ask(AiText.summarySystem, AiText.summaryUser(month, total, lastMonth, byCategory)))

    /** A tiny request to check the key works. */
    suspend fun check(): Boolean = api.ask("Reply with JSON only.", "{\"ping\":true} -> reply {\"ok\":true}").contains("ok")
}
