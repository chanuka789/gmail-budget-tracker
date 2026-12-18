package com.chanuka.tally.data.backup

import android.content.Context
import androidx.room.withTransaction
import com.chanuka.tally.data.auth.GoogleAuth
import com.chanuka.tally.data.db.AccountEntity
import com.chanuka.tally.data.db.BudgetEntity
import com.chanuka.tally.data.db.DepositEntity
import com.chanuka.tally.data.db.IncomeEntity
import com.chanuka.tally.data.db.MerchantRuleEntity
import com.chanuka.tally.data.db.PurchaseEntity
import com.chanuka.tally.data.db.SubscriptionEntity
import com.chanuka.tally.data.db.SummaryEntity
import com.chanuka.tally.data.db.TallyDatabase
import com.chanuka.tally.data.secure.SecretBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.SecureRandom
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Everything Tally keeps, except the DeepSeek key, which never leaves the phone. */
@Serializable
data class BackupData(
    val version: Int = 1,
    val purchases: List<PurchaseEntity>,
    val rules: List<MerchantRuleEntity>,
    val budgets: List<BudgetEntity>,
    val accounts: List<AccountEntity>,
    val deposits: List<DepositEntity>,
    val incomes: List<IncomeEntity>,
    val subscriptions: List<SubscriptionEntity>,
    val summaries: List<SummaryEntity>,
    val bills: List<com.chanuka.tally.data.db.BillEntity> = emptyList(),
)

/** Turns backup data into bytes only your backup phrase can open (AES-256-GCM, key from PBKDF2). */
object BackupCrypto {
    private val MAGIC = "TALLY1".toByteArray()
    private const val ROUNDS = 120_000

    private fun key(phrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(phrase.toCharArray(), salt, ROUNDS, 256)
        return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
    }

    fun seal(plain: ByteArray, phrase: String): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(phrase, salt), GCMParameterSpec(128, iv)) }
        return MAGIC + salt + iv + c.doFinal(plain)
    }

    /** Throws when the phrase is wrong or the file isn't a Tally backup. */
    fun open(sealed: ByteArray, phrase: String): ByteArray {
        if (sealed.size < 34 || !sealed.copyOfRange(0, 6).contentEquals(MAGIC)) throw IOException("This isn't a Tally backup")
        val salt = sealed.copyOfRange(6, 22); val iv = sealed.copyOfRange(22, 34)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(phrase, salt), GCMParameterSpec(128, iv)) }
        return try { c.doFinal(sealed, 34, sealed.size - 34) } catch (_: Exception) { throw IOException("That backup phrase doesn't open this backup") }
    }
}

/**
 * Daily encrypted backup to the hidden app folder in your own Google Drive.
 * Only Tally can see that folder. The last 7 backups are kept.
 */
object DriveBackup {
    private val http = com.chanuka.tally.data.net.Net.client(60)
    private val json = Json { ignoreUnknownKeys = true }
    private const val API = "https://www.googleapis.com/drive/v3/files"

    private suspend fun token(context: Context): String = when (val r = GoogleAuth.authorize(context)) {
        is GoogleAuth.Result.Token -> r.accessToken
        is GoogleAuth.Result.NeedsApproval -> throw IOException("Open Tally and sign in to Google again")
        is GoogleAuth.Result.Failed -> throw IOException(r.message)
    }

    private suspend fun snapshot(context: Context): BackupData {
        val db = TallyDatabase.get(context); val m = db.money()
        return BackupData(
            purchases = db.purchases().all(), rules = m.allRules(), budgets = m.budgets(), accounts = m.accounts(),
            deposits = m.deposits(), incomes = m.incomes(), subscriptions = m.subscriptions(), summaries = m.summaries(), bills = m.bills(),
        )
    }

    suspend fun runDaily(context: Context) {
        val prefs = context.getSharedPreferences("tally", Context.MODE_PRIVATE)
        val last = prefs.getLong("backup_last", 0L)
        if (System.currentTimeMillis() - last < 20 * 3600_000L) return
        backupNow(context)
    }

    /** Returns null on success, or what went wrong. */
    suspend fun backupNow(context: Context): String? = withContext(Dispatchers.IO) {
        try {
            val phrase = SecretBox(context).get(SecretBox.BACKUP_PHRASE) ?: return@withContext "Set a backup phrase first"
            val bytes = BackupCrypto.seal(json.encodeToString(BackupData.serializer(), snapshot(context)).toByteArray(), phrase)
            val t = token(context)
            val meta = """{"name":"tally-backup-${LocalDate.now()}-${System.currentTimeMillis() / 1000}.bin","parents":["appDataFolder"]}"""
            val body = MultipartBody.Builder().setType("multipart/related".toMediaType())
                .addPart(meta.toRequestBody("application/json; charset=UTF-8".toMediaType()))
                .addPart(bytes.toRequestBody("application/octet-stream".toMediaType()))
                .build()
            call(Request.Builder().url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart").header("Authorization", "Bearer $t").post(body).build())
            list(t).drop(7).forEach { id ->
                runCatching { call(Request.Builder().url("$API/$id").header("Authorization", "Bearer $t").delete().build()) }
            }
            context.getSharedPreferences("tally", Context.MODE_PRIVATE).edit().putLong("backup_last", System.currentTimeMillis()).apply()
            null
        } catch (e: Exception) {
            com.chanuka.tally.data.net.Net.friendly(e, "Google Drive")
        }
    }

    /** Replaces what's on this phone with the newest backup. Returns null on success. */
    suspend fun restoreLatest(context: Context, phrase: String): String? = withContext(Dispatchers.IO) {
        try {
            val t = token(context)
            val id = list(t).firstOrNull() ?: return@withContext "No backup found in your Google Drive"
            val res = http.newCall(Request.Builder().url("$API/$id?alt=media").header("Authorization", "Bearer $t").build()).execute()
            val bytes = res.use { if (!it.isSuccessful) throw IOException("Drive error ${it.code}"); it.body?.bytes() ?: ByteArray(0) }
            val data = json.decodeFromString(BackupData.serializer(), String(BackupCrypto.open(bytes, phrase)))
            val db = TallyDatabase.get(context); val m = db.money()
            db.withTransaction {
                db.clearAllTables()
                db.purchases().insertAll(data.purchases)
                m.putRules(data.rules); m.putBudgets(data.budgets); m.putAccounts(data.accounts); m.putDeposits(data.deposits)
                m.putIncomes(data.incomes); m.putSubscriptions(data.subscriptions); m.putSummaries(data.summaries); m.putBills(data.bills)
            }
            SecretBox(context).put(SecretBox.BACKUP_PHRASE, phrase)
            null
        } catch (e: Exception) {
            com.chanuka.tally.data.net.Net.friendly(e, "Google Drive")
        }
    }

    fun lastBackupMillis(context: Context): Long? =
        context.getSharedPreferences("tally", Context.MODE_PRIVATE).getLong("backup_last", 0L).takeIf { it > 0 }

    /** Backup file ids, newest first. */
    private fun list(token: String): List<String> {
        val url = "$API?spaces=appDataFolder&orderBy=createdTime%20desc&pageSize=50&fields=files(id,name,createdTime)"
        val body = call(Request.Builder().url(url).header("Authorization", "Bearer $token").build())
        return json.parseToJsonElement(body).jsonObject["files"]?.jsonArray.orEmpty()
            .mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull }
    }

    private fun call(req: Request): String = http.newCall(req).execute().use { res ->
        if (res.code == 401) throw IOException("Open Tally and sign in to Google again")
        if (!res.isSuccessful) throw IOException("Google Drive error ${res.code}")
        res.body?.string().orEmpty()
    }
}
