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
}

class AuthExpiredException : IOException("Gmail access needs a new sign-in")

/** Read-only Gmail REST client. Only uses messages.list and messages.get. */
class GmailClient(private val accessToken: String, private val http: OkHttpClient = shared) : MailSource {

    override suspend fun search(query: String, max: Int): List<String> = withContext(Dispatchers.IO) {
        val ids = mutableListOf<String>()
        var page: String? = null
        do {
            val url = "$BASE/messages".toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("maxResults", minOf(100, max - ids.size).toString())
                .apply { page?.let { addQueryParameter("pageToken", it) } }
                .build()
            val json = get(url.toString())
            (json["messages"] as? JsonArray)?.forEach { ids += it.jsonObject["id"]!!.jsonPrimitive.content }
            page = json["nextPageToken"]?.jsonPrimitive?.content
        } while (page != null && ids.size < max)
        ids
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
            receivedAtMillis = json["internalDate"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L,
        )
    }

    private fun toPart(o: JsonObject): MimeText.Part = MimeText.Part(
        mimeType = o["mimeType"]?.jsonPrimitive?.content.orEmpty(),
        data = o["body"]?.jsonObject?.get("data")?.jsonPrimitive?.content,
        parts = o["parts"]?.jsonArray?.map { toPart(it.jsonObject) }.orEmpty(),
    )

    private fun get(url: String): JsonObject {
        val req = Request.Builder().url(url).header("Authorization", "Bearer $accessToken").build()
        http.newCall(req).execute().use { res ->
            if (res.code == 401) throw AuthExpiredException()
            if (!res.isSuccessful) throw IOException("Gmail answered ${res.code}")
            return json.parseToJsonElement(res.body!!.string()).jsonObject
        }
    }

    companion object {
        private const val BASE = "https://gmail.googleapis.com/gmail/v1/users/me"
        private val json = Json { ignoreUnknownKeys = true }
        private val shared by lazy { com.chanuka.tally.data.net.Net.client(60) }
    }
}
