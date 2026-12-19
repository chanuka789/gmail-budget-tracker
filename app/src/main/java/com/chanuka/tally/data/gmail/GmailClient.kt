package com.chanuka.tally.data.gmail

import com.chanuka.tally.domain.parse.EmailIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** Where emails come from. The real one reads Gmail; tests use a fake. */
interface MailSource {
    /** Ids of messages matching a Gmail search, newest first. */
    suspend fun search(query: String, max: Int): List<String>
    suspend fun fetch(id: String): EmailIn
    /** The bytes of a file attached to an email. */
    suspend fun attachment(messageId: String, attachmentId: String): ByteArray = throw IOException("No attachments here")
}

class AuthExpiredException : IOException("Gmail access needs a new sign-in")

/**
 * Gmail said no (HTTP 403). [kind] says why in a way the app can act on; [message] is plain words;
 * [fixUrl] is Google's own page to turn the Gmail API on, when Google gives one.
 */
class GmailRefusedException(val kind: Kind, message: String, val fixUrl: String? = null) : IOException(message) {
    enum class Kind { ApiOff, NoPermission, SlowDown, Other }

    companion object {
        /** Reads Google's error answer, like {"error":{"code":403,"errors":[{"reason":"accessNotConfigured"}],"details":[...]}}. */
        fun from(body: String): GmailRefusedException {
            val err = runCatching { Json.parseToJsonElement(body).jsonObject["error"]?.jsonObject }.getOrNull()
            val reasons = buildList {
                err?.get("errors")?.jsonArray?.forEach { e -> e.jsonObject["reason"]?.jsonPrimitive?.content?.let(::add) }
                err?.get("details")?.jsonArray?.forEach { d -> d.jsonObject["reason"]?.jsonPrimitive?.content?.let(::add) }
                err?.get("status")?.jsonPrimitive?.content?.let(::add)
            }
            val googleText = err?.get("message")?.jsonPrimitive?.content.orEmpty()
            val activation = err?.get("details")?.jsonArray
                ?.firstNotNullOfOrNull { d -> d.jsonObject["metadata"]?.jsonObject?.get("activationUrl")?.jsonPrimitive?.content }
                ?.takeIf { url ->
                    val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
                    url.startsWith("https://") && (host == "console.developers.google.com" || host == "console.cloud.google.com")
                }
            val project = Regex("""project (\d+)""").find(googleText)?.groupValues?.get(1)
            return when {
                // Too many calls too fast: "Quota exceeded for quota metric ... per minute per user", rateLimitExceeded, and the like.
                reasons.any { it in setOf("rateLimitExceeded", "userRateLimitExceeded", "RATE_LIMIT_EXCEEDED", "quotaExceeded", "RESOURCE_EXHAUSTED") } ||
                    googleText.contains("Quota exceeded", ignoreCase = true) || googleText.contains("rate limit", ignoreCase = true) ->
                    GmailRefusedException(Kind.SlowDown, "Gmail asked Tally to slow down. Tally will carry on in a few minutes.")
                reasons.any { it == "accessNotConfigured" || it == "SERVICE_DISABLED" } || googleText.contains("has not been used in project") || googleText.contains("is disabled") ->
                    GmailRefusedException(
                        Kind.ApiOff,
                        "The Gmail API is turned off in your Google Cloud project" + (project?.let { " ($it)" } ?: "") +
                            ". Turn it on there, wait a few minutes, then try again.",
                        activation,
                    )
                reasons.any { it == "insufficientPermissions" || it == "ACCESS_TOKEN_SCOPE_INSUFFICIENT" || it == "PERMISSION_DENIED" && googleText.contains("scope", true) } ->
                    GmailRefusedException(Kind.NoPermission, "Tally wasn't allowed to read your Gmail. Sign in again and tick the Gmail box on Google's screen.")
                else -> GmailRefusedException(Kind.Other, "Gmail refused the request" + if (googleText.isNotBlank()) ": $googleText" else ".")
            }
        }
    }
}

/** Read-only Gmail REST client. Only uses messages.list and messages.get. */
class GmailClient(
    private val accessToken: String,
    private val http: OkHttpClient = shared,
    private val pace: GmailPace = GmailPace.shared,
    private val allowed: () -> Boolean = { true },
    /** Called when Gmail asks Tally to wait, with how many seconds. */
    private val onWait: (Long) -> Unit = {},
    /** Called when the wait is over and reading carries on. */
    private val onResume: () -> Unit = {},
) : MailSource {

    override suspend fun search(query: String, max: Int): List<String> = withContext(Dispatchers.IO) {
        val ids = mutableListOf<String>()
        var page: String? = null
        do {
            val url = "$BASE/messages".toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("maxResults", minOf(500, max - ids.size).toString())
                .apply { page?.let { addQueryParameter("pageToken", it) } }
                .build()
            val json = get(url.toString())
            (json["messages"] as? JsonArray)?.forEach { ids += it.jsonObject["id"]!!.jsonPrimitive.content }
            page = json["nextPageToken"]?.jsonPrimitive?.content
        } while (page != null && ids.size < max)
        ids
    }

    /** The Gmail address this sign-in reads, to open an email in the Gmail app under the right account. */
    suspend fun address(): String? = withContext(Dispatchers.IO) {
        runCatching { get("$BASE/profile")["emailAddress"]?.jsonPrimitive?.content }.getOrNull()
    }

    override suspend fun fetch(id: String): EmailIn = withContext(Dispatchers.IO) {
        val json = get("$BASE/messages/$id?format=full")
        val payload = json["payload"]!!.jsonObject
        val headers = payload["headers"]?.jsonArray?.associate {
            it.jsonObject["name"]!!.jsonPrimitive.content.lowercase() to it.jsonObject["value"]!!.jsonPrimitive.content
        }.orEmpty()
        EmailIn(
            id = id,
            from = headers["from"].orEmpty(),
            subject = headers["subject"].orEmpty(),
            text = MimeText.extract(toPart(payload)),
            pdfs = MimeText.pdfs(toPart(payload)),
            receivedAtMillis = json["internalDate"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L,
        )
    }

    private fun toPart(o: JsonObject): MimeText.Part = MimeText.Part(
        mimeType = o["mimeType"]?.jsonPrimitive?.content.orEmpty(),
        data = o["body"]?.jsonObject?.get("data")?.jsonPrimitive?.content,
        parts = o["parts"]?.jsonArray?.map { toPart(it.jsonObject) }.orEmpty(),
        filename = o["filename"]?.jsonPrimitive?.content.orEmpty(),
        attachmentId = o["body"]?.jsonObject?.get("attachmentId")?.jsonPrimitive?.content,
        size = o["body"]?.jsonObject?.get("size")?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
    )

    override suspend fun attachment(messageId: String, attachmentId: String): ByteArray = withContext(Dispatchers.IO) {
        val json = get("$BASE/messages/$messageId/attachments/$attachmentId")
        val data = json["data"]?.jsonPrimitive?.content ?: throw IOException("Gmail sent an empty attachment")
        java.util.Base64.getUrlDecoder().decode(data.trim().replace("=", ""))
    }

    /** One Gmail call: paced, and repeated after a pause when Gmail asks Tally to slow down. */
    private suspend fun get(url: String): JsonObject =
        withGmailRetry(onWait = { pace.slowDown(); onWait(it) }, onResume = onResume) { pace.call { getOnce(url) } }

    private suspend fun getOnce(url: String): JsonObject = withContext(Dispatchers.IO) {
        if (!allowed()) throw kotlinx.coroutines.CancellationException("Email import paused")
        val req = Request.Builder().url(url).header("Authorization", "Bearer $accessToken").build()
        http.newCall(req).execute().use { res ->
            if (res.code == 401) throw AuthExpiredException()
            val retryAfter = res.header("Retry-After")?.trim()?.toLongOrNull()
            if (res.code == 429) throw GmailSlowDownException(retryAfter)
            if (res.code == 403) {
                val refused = GmailRefusedException.from(res.body?.string().orEmpty())
                if (refused.kind == GmailRefusedException.Kind.SlowDown) throw GmailSlowDownException(retryAfter)
                throw refused
            }
            if (!res.isSuccessful) throw IOException("Gmail answered ${res.code}")
            json.parseToJsonElement(res.body!!.string()).jsonObject
        }
    }

    companion object {
        private const val BASE = "https://gmail.googleapis.com/gmail/v1/users/me"
        private val json = Json { ignoreUnknownKeys = true }
        private val shared by lazy { com.chanuka.tally.data.net.Net.client(90) }
    }
}
