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
import kotlinx.serialization.encodeToString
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
    // Added in 1.5: without these, payments you deleted or joined came back after a restore, and your own categories,
    // company details and goal were lost.
    val setAside: List<com.chanuka.tally.data.db.SetAsideEntity> = emptyList(),
    val blocks: List<com.chanuka.tally.data.db.EmailBlockEntity> = emptyList(),
    val lessons: List<com.chanuka.tally.data.db.LessonEntity> = emptyList(),
    /** Your settings, and Tally's own notes like custom categories and company details, as typed text. */
    val settings: Map<String, String> = emptyMap(),
    val tallyNotes: Map<String, String> = emptyMap(),
    val madeAtMillis: Long = 0,
)

/** One backup in your Drive. */
data class BackupFile(val id: String, val name: String, val madeAtMillis: Long, val sizeBytes: Long)

/** What a backup holds, shown before you restore it. */
data class BackupPreview(val madeAtMillis: Long, val payments: Int, val accounts: Int, val subscriptions: Int, val categories: Int, val budgets: Int)

class WrongPhraseException : IOException("That phrase doesn't open this backup. Use the phrase you had when it was made.")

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
        return try { c.doFinal(sealed, 34, sealed.size - 34) } catch (_: Exception) { throw WrongPhraseException() }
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

    /** Tally's own notes that belong in a backup. Gmail's sign-in, scan progress and the DeepSeek key never do. */
    private val NOTE_KEYS = setOf(
        "vacations_v1",
        "book", "company_name", "company_currency", "company_registration", "company_merchants", "custom_categories",
        "kept_apart_pairs", "ignored_subscriptions", "sent_alerts", "goal_name", "goal_target", "goal_start", "goal_by", "goal_saved",
        "cash_places_kept", "ai_duplicate_views", "duplicates_cleaned_1_5", "bank_amounts_fixed_1_5", "uber_from_cbq_1_5", "moves_reconciled_id",
        "remit_from_cbq_1_6", "kind_kept_by_you", "monthly_saving_goal_Personal", "monthly_saving_goal_Company",
    )

    private suspend fun token(context: Context): String = when (val r = GoogleAuth.authorize(context)) {
        is GoogleAuth.Result.Token -> r.accessToken
        is GoogleAuth.Result.NeedsApproval -> throw IOException("Open Tally and sign in to Google again")
        is GoogleAuth.Result.Failed -> throw IOException(r.message)
    }

    /** Shared settings as text: "s:" text, "b:" yes/no, "l:" whole number, "i:" small number, "f:" decimal, "S:" a set. */
    private fun export(sp: android.content.SharedPreferences, keep: (String) -> Boolean): Map<String, String> =
        sp.all.filterKeys(keep).mapNotNull { (k, v) ->
            when (v) {
                is String -> k to "s:$v"
                is Boolean -> k to "b:$v"
                is Long -> k to "l:$v"
                is Int -> k to "i:$v"
                is Float -> k to "f:$v"
                is Set<*> -> k to "S:" + v.joinToString("\u0001")
                else -> null
            }
        }.toMap()

    private fun import(sp: android.content.SharedPreferences, values: Map<String, String>) {
        val e = sp.edit()
        values.forEach { (k, raw) ->
            val v = raw.drop(2)
            when (raw.take(2)) {
                "s:" -> e.putString(k, v)
                "b:" -> e.putBoolean(k, v.toBoolean())
                "l:" -> v.toLongOrNull()?.let { e.putLong(k, it) }
                "i:" -> v.toIntOrNull()?.let { e.putInt(k, it) }
                "f:" -> v.toFloatOrNull()?.let { e.putFloat(k, it) }
                "S:" -> e.putStringSet(k, if (v.isEmpty()) emptySet() else v.split("\u0001").toSet())
            }
        }
        e.commit()
    }

    internal suspend fun snapshot(context: Context): BackupData {
        val db = TallyDatabase.get(context); val m = db.money(); val p = db.purchases()
        return BackupData(
            version = 2,
            purchases = p.all(), rules = m.allRules(), budgets = m.budgets(), accounts = m.accounts(),
            deposits = m.deposits(), incomes = m.incomes(), subscriptions = m.subscriptions(), summaries = m.summaries(), bills = m.bills(),
            setAside = p.allSetAside(), blocks = p.blocks(), lessons = p.lessons(),
            settings = export(context.getSharedPreferences("tally_prefs", Context.MODE_PRIVATE)) { true },
            tallyNotes = export(context.getSharedPreferences("tally", Context.MODE_PRIVATE)) { it in NOTE_KEYS },
            madeAtMillis = System.currentTimeMillis(),
        )
    }

    /** Puts a backup in place of what's on this phone: payments, accounts, rules and settings. */
    internal suspend fun apply(context: Context, data: BackupData) {
        val db = TallyDatabase.get(context); val m = db.money(); val p = db.purchases()
        db.withTransaction {
            db.clearAllTables()
            p.insertAll(data.purchases)
            m.putRules(data.rules); m.putBudgets(data.budgets); m.putAccounts(data.accounts); m.putDeposits(data.deposits)
            m.putIncomes(data.incomes); m.putSubscriptions(data.subscriptions); m.putSummaries(data.summaries); m.putBills(data.bills)
            p.putSetAside(data.setAside); p.putBlocks(data.blocks); p.putLessons(data.lessons)
            TallyDatabase.mergeFood(db.openHelper.writableDatabase)
        }
        if (data.settings.isNotEmpty()) import(context.getSharedPreferences("tally_prefs", Context.MODE_PRIVATE), data.settings)
        // Older backups have no trip links. Never attach local links to restored payment IDs.
        if ("vacations_v1" !in data.tallyNotes) {
            val prefs = context.getSharedPreferences("tally", Context.MODE_PRIVATE)
            prefs.getString("vacations_v1", null)?.let { raw ->
                val trips = json.decodeFromString<List<com.chanuka.tally.domain.Vacation>>(raw)
                prefs.edit().putString("vacations_v1", json.encodeToString(trips.map { it.copy(payments = emptySet()) })).commit()
            }
        }
        if (data.tallyNotes.isNotEmpty()) import(context.getSharedPreferences("tally", Context.MODE_PRIVATE), data.tallyNotes.filterKeys { it in NOTE_KEYS })
    }

    internal fun seal(data: BackupData, phrase: String): ByteArray = BackupCrypto.seal(json.encodeToString(BackupData.serializer(), data).toByteArray(), phrase)

    internal fun open(bytes: ByteArray, phrase: String): BackupData {
        val plain = try { BackupCrypto.open(bytes, phrase) } catch (_: javax.crypto.AEADBadTagException) { throw WrongPhraseException() }
            catch (_: java.security.GeneralSecurityException) { throw WrongPhraseException() }
        return json.decodeFromString(BackupData.serializer(), String(plain))
    }

    fun preview(d: BackupData, made: Long) = BackupPreview(
        d.madeAtMillis.takeIf { it > 0 } ?: made, d.purchases.count { it.kind == "spend" }, d.accounts.size, d.subscriptions.size,
        d.tallyNotes["custom_categories"]?.let { Regex("\"name\"").findAll(it).count() } ?: 0, d.budgets.size,
    )

    /** Once a day on Wi-Fi; on mobile data too once three days have gone by without one. */
    suspend fun runDaily(context: Context) {
        val prefs = context.getSharedPreferences("tally", Context.MODE_PRIVATE)
        val since = System.currentTimeMillis() - prefs.getLong("backup_last", 0L)
        if (since < 20 * 3600_000L) return
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        val wifi = cm?.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
        if (!wifi && since < 3 * 24 * 3600_000L) return
        backupNow(context)
    }

    /** Returns null on success, or what went wrong in plain words. */
    suspend fun backupNow(context: Context): String? = withContext(Dispatchers.IO) {
        try {
            val phrase = SecretBox(context).get(SecretBox.BACKUP_PHRASE) ?: return@withContext "Set a backup phrase first"
            val bytes = seal(snapshot(context), phrase)
            val t = token(context)
            val meta = """{"name":"tally-backup-${LocalDate.now()}-${System.currentTimeMillis() / 1000}.bin","parents":["appDataFolder"]}"""
            val body = MultipartBody.Builder().setType("multipart/related".toMediaType())
                .addPart(meta.toRequestBody("application/json; charset=UTF-8".toMediaType()))
                .addPart(bytes.toRequestBody("application/octet-stream".toMediaType()))
                .build()
            call(Request.Builder().url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart").header("Authorization", "Bearer $t").post(body).build())
            // The newest 10 are kept.
            list(t).drop(10).forEach { f ->
                runCatching { call(Request.Builder().url("$API/${f.id}").header("Authorization", "Bearer $t").delete().build()) }
            }
            context.getSharedPreferences("tally", Context.MODE_PRIVATE).edit()
                .putLong("backup_last", System.currentTimeMillis()).putLong("backup_last_size", bytes.size.toLong()).apply()
            null
        } catch (e: Exception) {
            friendly(e)
        }
    }

    /** Your backups in Drive, newest first. */
    suspend fun backups(context: Context): Result<List<BackupFile>> = withContext(Dispatchers.IO) {
        runCatching { list(token(context)) }.recoverCatching { throw IOException(friendly(it)) }
    }

    private suspend fun download(context: Context, id: String): ByteArray {
        val t = token(context)
        val res = http.newCall(Request.Builder().url("$API/$id?alt=media").header("Authorization", "Bearer $t").build()).execute()
        return res.use { if (it.code == 401) throw IOException("Open Tally and sign in to Google again"); if (!it.isSuccessful) throw IOException("Google Drive error ${it.code}"); it.body?.bytes() ?: ByteArray(0) }
    }

    /** Opens a backup with your phrase and says what it holds, without changing anything. */
    suspend fun peek(context: Context, file: BackupFile, phrase: String): Result<BackupPreview> = withContext(Dispatchers.IO) {
        runCatching { preview(open(download(context, file.id), phrase), file.madeAtMillis) }.recoverCatching { throw IOException(friendly(it)) }
    }

    /** Replaces what's on this phone with [file]. Returns null on success. */
    suspend fun restore(context: Context, file: BackupFile, phrase: String): String? = withContext(Dispatchers.IO) {
        try {
            apply(context, open(download(context, file.id), phrase))
            SecretBox(context).put(SecretBox.BACKUP_PHRASE, phrase)
            null
        } catch (e: Exception) {
            friendly(e)
        }
    }

    private fun friendly(e: Throwable): String = when (e) {
        is WrongPhraseException -> e.message!!
        is kotlinx.serialization.SerializationException -> "This backup couldn't be read. Try an older one."
        is IOException -> e.message?.takeIf { it.startsWith("Open Tally") || it.startsWith("That phrase") } ?: com.chanuka.tally.data.net.Net.friendly(e, "Google Drive")
        else -> com.chanuka.tally.data.net.Net.friendly(e as? Exception ?: Exception(e), "Google Drive")
    }

    fun lastBackupMillis(context: Context): Long? =
        context.getSharedPreferences("tally", Context.MODE_PRIVATE).getLong("backup_last", 0L).takeIf { it > 0 }

    fun lastBackupSize(context: Context): Long? =
        context.getSharedPreferences("tally", Context.MODE_PRIVATE).getLong("backup_last_size", 0L).takeIf { it > 0 }

    /** Backup files, newest first. */
    private fun list(token: String): List<BackupFile> {
        val url = "$API?spaces=appDataFolder&orderBy=createdTime%20desc&pageSize=50&fields=files(id,name,createdTime,size)"
        val body = call(Request.Builder().url(url).header("Authorization", "Bearer $token").build())
        return json.parseToJsonElement(body).jsonObject["files"]?.jsonArray.orEmpty().mapNotNull { f ->
            val o = f.jsonObject
            val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            BackupFile(
                id, o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                o["createdTime"]?.jsonPrimitive?.contentOrNull?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L,
                o["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
            )
        }
    }

    private fun call(req: Request): String = http.newCall(req).execute().use { res ->
        if (res.code == 401) throw IOException("Open Tally and sign in to Google again")
        if (res.code == 403) throw IOException("Open Tally and sign in to Google again, and allow Google Drive")
        if (!res.isSuccessful) throw IOException("Google Drive error ${res.code}")
        res.body?.string().orEmpty()
    }
}
