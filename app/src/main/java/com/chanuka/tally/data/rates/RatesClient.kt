package com.chanuka.tally.data.rates

import com.chanuka.tally.domain.Currency
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Daily exchange rates from ExchangeRate-API's free open endpoint (no key, updated once a day).
 * Returns how many QAR one unit of each supported currency is worth.
 */
object RatesClient {
    private val http = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    const val CREDIT = "Rates by Exchange Rate API"
    const val CREDIT_URL = "https://www.exchangerate-api.com"

    suspend fun fetch(): Map<String, Double> = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("https://open.er-api.com/v6/latest/QAR").build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw IOException("Rates error ${res.code}")
            parse(res.body?.string().orEmpty())
        }
    }

    /** [body] lists units of each currency per 1 QAR; Tally stores QAR per unit. */
    fun parse(body: String): Map<String, Double> {
        val o = Json.parseToJsonElement(body).jsonObject
        val rates = o["rates"]?.jsonObject ?: throw IOException("No rates in answer")
        return Currency.supported.associateWith { code ->
            if (code == "QAR") 1.0 else {
                val perQar = rates[code]?.jsonPrimitive?.doubleOrNull ?: throw IOException("No rate for $code")
                1.0 / perQar
            }
        }
    }
}
