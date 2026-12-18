package com.chanuka.tally.data.net

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * One network setup for the whole app. If the phone's own name lookup fails
 * (some Private DNS, VPN or network setups), names are looked up again over
 * HTTPS from Cloudflare and Google, reached by their fixed addresses.
 * Works the same with a VPN on or off.
 */
object Net {
    private val json = Json { ignoreUnknownKeys = true }
    private val cache = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()

    private val resolverClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(Dns.SYSTEM)
            .callTimeout(8, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val resolvers = listOf(
        "https://1.1.1.1/dns-query?type=A&name=",
        "https://8.8.8.8/resolve?type=A&name=",
        "https://1.0.0.1/dns-query?type=A&name=",
    )

    val dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val first = try {
                Dns.SYSTEM.lookup(hostname).takeIf { it.isNotEmpty() }
            } catch (_: UnknownHostException) { null }
            if (first != null) return first
            cache[hostname]?.let { (until, list) -> if (until > System.currentTimeMillis()) return list }
            for (base in resolvers) {
                val found = runCatching { overHttps(base, hostname) }.getOrNull()
                if (!found.isNullOrEmpty()) {
                    cache[hostname] = System.currentTimeMillis() + 10 * 60_000L to found
                    return found
                }
            }
            throw UnknownHostException("Couldn't look up $hostname")
        }
    }

    /** The backup lookup on its own, for the emulator test. */
    fun lookupOverHttps(host: String): List<InetAddress> =
        resolvers.firstNotNullOfOrNull { base -> runCatching { overHttps(base, host) }.getOrNull()?.takeIf { it.isNotEmpty() } }.orEmpty()

    private fun overHttps(base: String, host: String): List<InetAddress> {
        val req = Request.Builder().url(base + host).header("Accept", "application/dns-json").build()
        resolverClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
            val body = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
            val answers = body["Answer"]?.jsonArray ?: return emptyList()
            return answers.mapNotNull { a ->
                val o = a.jsonObject
                if (o["type"]?.jsonPrimitive?.int != 1) return@mapNotNull null
                val ip = o["data"]?.jsonPrimitive?.content ?: return@mapNotNull null
                runCatching { InetAddress.getByName(ip) }.getOrNull()
            }
        }
    }

    /** The shared client: everything in the app uses this, with its own time limit. */
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(dns)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun client(callTimeoutSeconds: Long): OkHttpClient =
        client.newBuilder().callTimeout(callTimeoutSeconds, TimeUnit.SECONDS).build()

    /** Plain words for network problems, so the app never shows a raw error. */
    fun friendly(e: Throwable, what: String): String = when (e) {
        is UnknownHostException ->
            "Tally couldn't reach $what. Check that Tally is allowed to use Wi-Fi and mobile data in your phone's app settings, and that Private DNS is set to Automatic, then try again."
        is java.net.SocketTimeoutException, is java.io.InterruptedIOException ->
            "$what took too long to answer, even after a few tries. If a VPN is on, try another server or turn it off for a minute, then tap Try again."
        is javax.net.ssl.SSLException ->
            "A secure connection to $what failed. If a VPN or firewall app checks traffic, allow Tally in it, then try again."
        is java.net.ConnectException, is java.net.NoRouteToHostException ->
            "Tally couldn't connect to $what. Check your connection and try again."
        // Tally's own plain messages pass through; anything technical becomes a plain sentence.
        else -> e.message?.takeIf { it.startsWith("Your ") || it.startsWith("Tally ") || it.startsWith("Gmail ") || it.startsWith("DeepSeek ") }
            ?: "$what didn't answer properly just now. Tally tries again on its own, or you can try again in a minute."
    }
}
