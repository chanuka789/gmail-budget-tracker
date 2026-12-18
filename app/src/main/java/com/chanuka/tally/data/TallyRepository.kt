package com.chanuka.tally.data

import android.content.Context
import com.chanuka.tally.data.ai.Assistant
import com.chanuka.tally.data.ai.BadKeyException
import com.chanuka.tally.data.ai.ChatApi
import com.chanuka.tally.data.ai.DeepSeekApi
import com.chanuka.tally.data.auth.GoogleAuth
import com.chanuka.tally.data.db.AccountEntity
import com.chanuka.tally.data.db.BudgetEntity
import com.chanuka.tally.data.db.MerchantRuleEntity
import com.chanuka.tally.data.db.PurchaseEntity
import com.chanuka.tally.data.db.RateEntity
import com.chanuka.tally.data.db.SummaryEntity
import com.chanuka.tally.data.db.TallyDatabase
import com.chanuka.tally.data.gmail.AuthExpiredException
import com.chanuka.tally.data.gmail.GmailClient
import com.chanuka.tally.data.rates.RatesClient
import com.chanuka.tally.data.secure.SecretBox
import com.chanuka.tally.data.sync.GmailSync
import com.chanuka.tally.data.sync.PurchaseStore
import com.chanuka.tally.domain.Account
import com.chanuka.tally.domain.AccountKind
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Currency
import com.chanuka.tally.domain.Deposit
import com.chanuka.tally.domain.Income
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.Subscription
import com.chanuka.tally.domain.SubscriptionFinder
import com.chanuka.tally.domain.merchantKey
import com.chanuka.tally.domain.summarize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

/** Where Gmail stands, for banners and Settings. */
sealed interface GmailState {
    data object NotConnected : GmailState
    /** Reading Gmail: [done] of [total] emails looked at so far, [added] new payments saved. */
    data class Checking(val done: Int = 0, val total: Int = 0, val added: Int = 0) : GmailState
    /** Gmail asked Tally to go slower; Tally is pausing [seconds] and then carrying on. */
    data class Slowing(val seconds: Long, val done: Int = 0, val total: Int = 0, val added: Int = 0) : GmailState
    /** Gmail asked Tally to stop for now; Tally tries again by itself in a few minutes. */
    data object Paused : GmailState
    data class Connected(val lastSyncMillis: Long?, val lastAdded: Int, val aiProblem: String? = null) : GmailState
    data class NeedsSignIn(val approval: android.app.PendingIntent?) : GmailState
    /** [fixUrl]: Google's page that fixes it; [signInAgain]: asking for Gmail access again fixes it. */
    data class Error(val message: String, val fixUrl: String? = null, val signInAgain: Boolean = false) : GmailState
}

/** Whether a DeepSeek key is set, and whether it worked last time. */
sealed interface AiState {
    data object NoKey : AiState
    data object Ready : AiState
    data class Problem(val message: String) : AiState
}

class TallyRepository private constructor(private val context: Context) {
    private val db = TallyDatabase.get(context)
    private val money = db.money()
    private val prefsSp = context.getSharedPreferences("tally", Context.MODE_PRIVATE)
    val secrets = SecretBox(context)
    val prefsStore = PrefsStore(context)
    val prefs: StateFlow<Prefs> = prefsStore.prefs
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _gmail = MutableStateFlow<GmailState>(
        if (prefsSp.getBoolean(KEY_CONNECTED, false)) GmailState.Connected(lastSync(), 0) else GmailState.NotConnected,
    )
    val gmail: StateFlow<GmailState> = _gmail.asStateFlow()

    private val _ai = MutableStateFlow<AiState>(if (secrets.has(SecretBox.DEEPSEEK_KEY)) AiState.Ready else AiState.NoKey)
    val ai: StateFlow<AiState> = _ai.asStateFlow()

    val rates: StateFlow<Map<String, Double>> = money.observeRates()
        .map { list -> list.associate { it.code to it.toQar } }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    // Turning database rows into what the screens show happens off the screen's thread.
    val purchases: Flow<List<Purchase>> = db.purchases().observeAll().map { list -> list.map { it.toDomain() } }.flowOn(Dispatchers.Default)
    val budgets: Flow<Map<Category, Double>> = money.observeBudgets().map { l -> l.associate { category(it.category) to it.monthlyLimit } }.flowOn(Dispatchers.Default)
    val accounts: Flow<List<Account>> = money.observeAccounts().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.Default)
    val deposits: Flow<List<Deposit>> = money.observeDeposits().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.Default)
    val incomes: Flow<List<Income>> = money.observeIncomes().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.Default)
    val subscriptions: Flow<List<Subscription>> = combine(money.observeSubscriptions(), rates) { l, r -> l.map { it.toDomain(r) } }.flowOn(Dispatchers.Default)
    fun summary(month: YearMonth): Flow<String?> = money.observeSummary(month.toString()).map { it?.text }

    // Your own categories are loaded first, so every payment that uses one reads it back correctly.
    private val _categories = MutableStateFlow(loadCategories())
    /** Your own categories, after the eight built-in ones. */
    val customCategories: StateFlow<List<Category>> = _categories.asStateFlow()

    private fun loadCategories(): List<Category> {
        val list = prefsSp.getString(KEY_CATEGORIES, null)?.let { raw ->
            runCatching {
                kotlinx.serialization.json.Json.parseToJsonElement(raw).let { it as kotlinx.serialization.json.JsonArray }.map { e ->
                    val o = e as kotlinx.serialization.json.JsonObject
                    Triple(
                        (o["name"] as kotlinx.serialization.json.JsonPrimitive).content,
                        (o["label"] as kotlinx.serialization.json.JsonPrimitive).content,
                        (o["color"] as kotlinx.serialization.json.JsonPrimitive).content.toLong(),
                    )
                }
            }.getOrNull()
        }.orEmpty()
        Category.setCustom(list)
        return Category.entries.filter { it.custom }
    }

    private fun saveCategories(list: List<Triple<String, String, Long>>) {
        val raw = kotlinx.serialization.json.buildJsonArray {
            list.forEach { (n, l, c) -> add(kotlinx.serialization.json.buildJsonObject { put("name", n); put("label", l); put("color", c.toString()) }) }
        }.toString()
        prefsSp.edit().putString(KEY_CATEGORIES, raw).apply()
        Category.setCustom(list)
        _categories.value = Category.entries.filter { it.custom }
    }

    /** Adds your own category. Returns null when a category already has that name. */
    fun addCategory(label: String, argb: Long): Category? {
        val l = label.trim().take(24)
        if (l.isEmpty() || Category.find(l) != null) return null
        val name = "c${System.currentTimeMillis()}"
        saveCategories(_categories.value.map { Triple(it.name, it.label, it.argb) } + Triple(name, l, argb))
        return Category.valueOf(name)
    }

    /** Renames or recolours one of your categories. Payments keep it. Returns false when the name is taken. */
    fun editCategory(c: Category, label: String, argb: Long): Boolean {
        val l = label.trim().take(24)
        if (!c.custom || l.isEmpty()) return false
        val clash = Category.find(l)
        if (clash != null && clash != c) return false
        saveCategories(_categories.value.map { if (it == c) Triple(it.name, l, argb) else Triple(it.name, it.label, it.argb) })
        return true
    }

    /** Removes one of your categories. Its payments and subscriptions move to Other, and its budget goes. */
    suspend fun removeCategory(c: Category) = withContext(Dispatchers.Default) {
        if (!c.custom) return@withContext
        db.purchases().moveCategory(c.name, Category.Other.name)
        money.moveSubscriptions(c.name, Category.Other.name)
        money.deleteBudget(c.name)
        money.deleteRulesFor(c.name)
        saveCategories(_categories.value.filter { it != c }.map { Triple(it.name, it.label, it.argb) })
    }

    init {
        scope.launch { ensureCashWallet() }
        // Every amount is shown in the currency chosen in Settings, with today's rates.
        scope.launch { combine(prefs, rates) { p, r -> p.mainCurrency to r }.collect { (c, r) -> com.chanuka.tally.domain.Display.set(c, r) } }
        // DeepSeek's newest Flash model, read from its model list once the key is there.
        scope.launch { secrets.get(SecretBox.DEEPSEEK_KEY)?.let { com.chanuka.tally.data.ai.DeepSeekModels.refresh(it) } }
    }

    /** Receipts that only come as a PDF are read from pictures of their first pages. */
    private val pdfPages: suspend (ByteArray) -> List<ByteArray> = { com.chanuka.tally.data.pdf.PdfPages.render(context, it) }

    private fun lastSync(): Long? = prefsSp.getLong(KEY_LAST_SYNC, 0L).takeIf { it > 0 }
    fun isConnected() = prefsSp.getBoolean(KEY_CONNECTED, false)

    private fun assistant(): Assistant? = secrets.get(SecretBox.DEEPSEEK_KEY)?.let { Assistant(DeepSeekApi(it)) }

    /** Only one Gmail job at a time (check or scan), so they never add up past Gmail's speed limit. */
    private val gmailJob = kotlinx.coroutines.sync.Mutex()

    /**
     * Starts a Gmail check that belongs to the app, not to a screen: leaving the screen, locking the
     * phone or opening another app doesn't stop it.
     */
    fun syncSoon(token: String? = null) { syncJob = scope.launch { sync(token) } }

    private var syncJob: kotlinx.coroutines.Job? = null

    /**
     * Settings > Disconnect Google: stops any Gmail check, tells Google to remove Tally's access,
     * and forgets the sign-in on this phone. Saved spending, accounts and settings stay.
     * Connect Gmail afterwards shows Google's account picker again.
     */
    suspend fun disconnectGoogle() = withContext(Dispatchers.IO) {
        syncJob?.cancel()
        val token = (runCatching { GoogleAuth.authorize(context) }.getOrNull() as? GoogleAuth.Result.Token)?.accessToken
        if (token != null) {
            runCatching {
                val req = okhttp3.Request.Builder().url("https://oauth2.googleapis.com/revoke")
                    .post(okhttp3.FormBody.Builder().add("token", token).build()).build()
                com.chanuka.tally.data.net.Net.client(30).newCall(req).execute().close()
            }
            GoogleAuth.forget(context, token)
        }
        prefsSp.edit().putBoolean(KEY_CONNECTED, false).remove(KEY_LAST_SYNC).apply()
        _gmail.value = GmailState.NotConnected
    }

    /** Called after the user approves on Google's screen, or on start when already connected. */
    suspend fun sync(token: String? = null) {
        // A check or scan is already reading Gmail: this one isn't needed.
        if (!gmailJob.tryLock()) return
        // Reading and parsing emails never runs on the screen's thread.
        try { withContext(Dispatchers.Default) { syncLocked(token) } } finally {
            gmailJob.unlock()
            // If the check was stopped part-way (the app was closed), don't leave "checking" on screen.
            val g = _gmail.value
            if (g is GmailState.Checking || g is GmailState.Slowing) {
                _gmail.value = if (isConnected()) GmailState.Connected(lastSync(), 0) else GmailState.NotConnected
            }
        }
    }

    private suspend fun syncLocked(token: String?) {
        _gmail.value = GmailState.Checking()
        val pace = com.chanuka.tally.data.gmail.GmailPace.shared
        pace.start(prefsSp.getLong(KEY_PACE, 0L))
        val started = System.currentTimeMillis()
        val access = token ?: when (val r = GoogleAuth.authorize(context)) {
            is GoogleAuth.Result.Token -> r.accessToken
            is GoogleAuth.Result.NeedsApproval -> { _gmail.value = GmailState.NeedsSignIn(r.intent); return }
            is GoogleAuth.Result.Failed -> { _gmail.value = GmailState.Error(r.message, signInAgain = true); return }
        }
        var done = 0; var total = 0; var added = 0
        try {
            refreshRatesIfOld()
            val rules = money.rules().associate { it.merchantKey to category(it.category) }
            val store = PurchaseStore { items -> db.purchases().insertAll(items).count { it != -1L }.also { added += it } }
            val client = GmailClient(
                access,
                onWait = { secs -> _gmail.value = GmailState.Slowing(secs, done, total, added) },
                onResume = { _gmail.value = GmailState.Checking(done, total, added) },
            )
            val result = GmailSync(client, store, assistant = assistant(), rules = rules, rates = rates.value, pdfPages = pdfPages)
                .run(lastSync(), isKnown = { db.purchases().isKnown(it) }, progress = { d, t ->
                    done = d; total = t
                    if (_gmail.value !is GmailState.Slowing) _gmail.value = GmailState.Checking(d, t, added)
                })
            val now = System.currentTimeMillis()
            prefsSp.edit().putBoolean(KEY_CONNECTED, true).putLong(KEY_LAST_SYNC, now).apply()
            rememberPace(pace, started, result.checked)
            if (result.aiProblem != null) _ai.value = AiState.Problem(result.aiProblem)
            else if (result.askedAi > 0) _ai.value = AiState.Ready
            afterNewPurchases()
            _gmail.value = GmailState.Connected(now, result.added, result.aiProblem)
            listeners.forEach { it(result.added) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Stopped on purpose (the app closed): not a problem to show. What was read is saved.
            throw e
        } catch (_: AuthExpiredException) {
            _gmail.value = GmailState.NeedsSignIn(null)
        } catch (_: com.chanuka.tally.data.gmail.GmailSlowDownException) {
            // Everything read so far is saved. Try again quietly in five minutes, more slowly.
            rememberPace(pace, started, done)
            _gmail.value = GmailState.Paused
            scope.launch { kotlinx.coroutines.delay(5 * 60_000L); if (_gmail.value == GmailState.Paused) sync() }
        } catch (e: com.chanuka.tally.data.gmail.GmailRefusedException) {
            if (e.kind == com.chanuka.tally.data.gmail.GmailRefusedException.Kind.NoPermission) GoogleAuth.forget(context, access)
            _gmail.value = GmailState.Error(e.message ?: "Gmail refused the request", e.fixUrl,
                signInAgain = e.kind == com.chanuka.tally.data.gmail.GmailRefusedException.Kind.NoPermission)
        } catch (e: Exception) {
            _gmail.value = GmailState.Error(com.chanuka.tally.data.net.Net.friendly(e, "Gmail"))
        }
    }

    /** Keeps the speed that worked for the next check, and a short note of how this one went. */
    private fun rememberPace(pace: com.chanuka.tally.data.gmail.GmailPace, started: Long, emails: Int) {
        val minutes = ((System.currentTimeMillis() - started) / 60_000.0).coerceAtLeast(1.0 / 60)
        val perMin = (pace.calls / minutes).toInt()
        prefsSp.edit().putLong(KEY_PACE, pace.nextStart())
            .putString(KEY_PACE_NOTE, "Last check: $emails emails, ${pace.calls} Gmail requests (about $perMin a minute)" +
                if (pace.slowDowns > 0) ", Gmail asked to slow down ${pace.slowDowns} ${if (pace.slowDowns == 1) "time" else "times"}." else ".")
            .apply()
    }

    /** How the last Gmail check went, for the Gmail sheet. */
    fun gmailNote(): String? = prefsSp.getString(KEY_PACE_NOTE, null)

    /** The manual scan of older emails: how far it got, and what it found. */
    data class ScanState(val running: Boolean, val done: Int, val total: Int, val added: Int = 0, val message: String? = null, val alreadyRead: Int = 0)

    private val _scan = MutableStateFlow<ScanState?>(null)
    val scan: StateFlow<ScanState?> = _scan.asStateFlow()

    /**
     * Reads Gmail between two dates. With a DeepSeek key, DeepSeek reads every receipt-like email;
     * without one, the built-in readers do. Runs on its own, so the sheet can be closed.
     */
    fun scanRange(from: LocalDate, to: LocalDate) {
        if (_scan.value?.running == true) return
        // Remembered until it finishes, so a scan stopped by Android carries on by itself later.
        prefsSp.edit().putLong(KEY_SCAN_FROM, from.toEpochDay()).putLong(KEY_SCAN_TO, to.toEpochDay()).apply()
        _scan.value = ScanState(true, 0, 0)
        scanJob = scope.launch { gmailJob.withLock { scanLocked(from, to) } }
    }

    private var scanJob: kotlinx.coroutines.Job? = null

    /** The dates of a scan that hasn't finished yet, if there is one. */
    fun pendingScan(): Pair<LocalDate, LocalDate>? {
        if (!prefsSp.contains(KEY_SCAN_FROM)) return null
        return LocalDate.ofEpochDay(prefsSp.getLong(KEY_SCAN_FROM, 0)) to LocalDate.ofEpochDay(prefsSp.getLong(KEY_SCAN_TO, 0))
    }

    /** Carries on a scan that stopped (the app was closed or Gmail asked for a pause). */
    fun resumeScan(): Boolean {
        val (from, to) = pendingScan() ?: return false
        if (_scan.value?.running == true || !isConnected()) return false
        scanRange(from, to)
        return true
    }

    /** Waits for a running scan, for the background check. */
    suspend fun awaitScan() { scanJob?.join() }

    private suspend fun scanLocked(from: LocalDate, to: LocalDate) {
        run {
            val access = when (val r = GoogleAuth.authorize(context)) {
                is GoogleAuth.Result.Token -> r.accessToken
                is GoogleAuth.Result.NeedsApproval -> { _scan.value = ScanState(false, 0, 0, message = "Connect Gmail first"); return }
                is GoogleAuth.Result.Failed -> { _scan.value = ScanState(false, 0, 0, message = r.message); return }
            }
            try {
                refreshRatesIfOld()
                val rules = money.rules().associate { it.merchantKey to category(it.category) }
                val store = PurchaseStore { items -> db.purchases().insertAll(items).count { it != -1L } }
                val client = GmailClient(access, onWait = { _ ->
                    val now = _scan.value
                    _scan.value = ScanState(true, now?.done ?: 0, now?.total ?: 0, message = "Going slower to stay inside Gmail's limit. Still scanning.")
                }, onResume = {
                    val now = _scan.value
                    _scan.value = ScanState(true, now?.done ?: 0, now?.total ?: 0)
                })
                var already = 0
                val result = GmailSync(client, store, assistant = assistant(), rules = rules, rates = rates.value, maxAiCalls = 1500, pdfPages = pdfPages)
                    .runRange(from, to, isKnown = { db.purchases().isKnown(it).also { k -> if (k) already++ } }, progress = { done, total -> _scan.value = ScanState(true, done, total, alreadyRead = already) })
                prefsSp.edit().remove(KEY_SCAN_FROM).remove(KEY_SCAN_TO).apply()
                afterNewPurchases()
                listeners.forEach { it(result.added) }
                _scan.value = ScanState(
                    false, result.checked, result.checked, result.added,
                    result.aiProblem ?: when {
                        result.checked == 0 && result.alreadyRead > 0 -> "All ${result.alreadyRead} payment emails in those dates were already in Tally"
                        result.checked == 0 -> "No payment emails in those dates"
                        result.added == 0 -> "Checked ${result.checked} emails; nothing new to add"
                        else -> "Added ${result.added} ${if (result.added == 1) "purchase" else "purchases"} from ${result.checked} emails"
                    },
                    alreadyRead = result.alreadyRead,
                )
                if (!isConnected()) prefsSp.edit().putBoolean(KEY_CONNECTED, true).apply()
            } catch (e: kotlinx.coroutines.CancellationException) {
                _scan.value = ScanState(false, 0, 0, message = "The scan stopped when Tally closed. What was found is saved, and Tally carries on by itself the next time it checks Gmail.")
                throw e
            } catch (_: AuthExpiredException) {
                _scan.value = ScanState(false, 0, 0, message = "Sign in to Gmail again, then try once more")
            } catch (_: com.chanuka.tally.data.gmail.GmailSlowDownException) {
                _scan.value = ScanState(false, 0, 0, message = "Gmail asked Tally to pause. What was found is saved, and Tally carries on by itself in a few minutes.")
                scope.launch { kotlinx.coroutines.delay(5 * 60_000L); if (_scan.value?.running != true) resumeScan() }
            } catch (e: Exception) {
                _scan.value = ScanState(false, 0, 0, message = com.chanuka.tally.data.net.Net.friendly(e, "Gmail"))
            }
        }
    }

    fun clearScan() { if (_scan.value?.running != true) _scan.value = null }

    /** Things that run after purchases arrive: duplicates joined, subscriptions found and last month's summary. */
    suspend fun afterNewPurchases(): Unit = withContext(Dispatchers.Default) {
        dedupe()
        detectSubscriptions()
        if (prefs.value.monthlySummary) writeSummary(YearMonth.now().minusMonths(1), onlyIfMissing = true)
    }

    /** Hooks for notifications and widgets, set up by the app. */
    val listeners = mutableListOf<suspend (added: Int) -> Unit>()

    // ---- DeepSeek ----

    /** Saves the key only if DeepSeek accepts it. Returns null on success, or what went wrong. */
    suspend fun setDeepSeekKey(key: String, api: ChatApi = DeepSeekApi(key.trim())): String? {
        val k = key.trim()
        if (k.isEmpty()) { secrets.put(SecretBox.DEEPSEEK_KEY, null); _ai.value = AiState.NoKey; return null }
        return try {
            if (!Assistant(api).check()) "DeepSeek gave an odd answer. Try again."
            else {
                secrets.put(SecretBox.DEEPSEEK_KEY, k); _ai.value = AiState.Ready
                scope.launch { com.chanuka.tally.data.ai.DeepSeekModels.refresh(k) }
                null
            }
        } catch (_: BadKeyException) {
            "DeepSeek didn't accept this key"
        } catch (e: Exception) {
            e.message ?: "Couldn't reach DeepSeek"
        }
    }

    /** One sample email's result in Settings > Test DeepSeek. */
    data class AiTestResult(val sample: com.chanuka.tally.domain.ai.SampleReceipts.Sample, val problems: List<String>, val read: String?)

    /**
     * Sends Tally's made-up sample emails (never your own) through your DeepSeek key, the same way a real
     * receipt is read, and reports what DeepSeek got right. Null when no key is set.
     */
    suspend fun testDeepSeek(api: ChatApi? = null, onResult: (AiTestResult) -> Unit): Boolean = withContext(Dispatchers.IO) {
        // Only reads: nothing from the test is ever saved.
        val a = api?.let { Assistant(it) } ?: assistant() ?: return@withContext false
        for (s in com.chanuka.tally.domain.ai.SampleReceipts.all) {
            val result = try {
                val got = a.readReceipt(s.email)
                val read = got?.let { g ->
                    "${g.receipt.merchant} · ${g.receipt.currency} ${"%,.2f".format(g.receipt.amount)} · ${g.receipt.category.label}" +
                        (if (g.isSubscription) " · renews" else "") + (if (g.receipt.isWithdrawal) " · ATM cash" else "") + (g.domain?.let { " · $it" } ?: "")
                } ?: "Not spending"
                AiTestResult(s, com.chanuka.tally.domain.ai.SampleReceipts.differences(s, got), read)
            } catch (_: BadKeyException) {
                _ai.value = AiState.Problem("DeepSeek didn't accept your key")
                onResult(AiTestResult(s, listOf("DeepSeek didn't accept your key"), null)); return@withContext true
            } catch (e: Exception) {
                AiTestResult(s, listOf(com.chanuka.tally.data.net.Net.friendly(e, "DeepSeek")), null)
            }
            onResult(result)
        }
        true
    }

    fun removeDeepSeekKey() { secrets.put(SecretBox.DEEPSEEK_KEY, null); _ai.value = AiState.NoKey }

    /** Writes a short plain-words summary of [month]. Only totals per category are sent. Returns null on success. */
    suspend fun writeSummary(month: YearMonth, onlyIfMissing: Boolean = false): String? {
        if (onlyIfMissing && money.summaryOf(month.toString()) != null) return null
        val a = assistant() ?: return "Add your DeepSeek key in Settings first"
        val all = db.purchases().all().map { it.toDomain() }
        val s = summarize(all, month)
        if (s.total <= 0) return "No spending in that month yet"
        return try {
            val last = summarize(all, month.minusMonths(1)).total
            val text = a.monthlySummary(month.toString(), s.total, last, s.byCategory.map { it.category.label to it.amount })
                ?: return "DeepSeek gave an empty answer"
            money.saveSummary(SummaryEntity(month.toString(), text, System.currentTimeMillis()))
            null
        } catch (e: Exception) {
            e.message ?: "Couldn't reach DeepSeek"
        }
    }

    // ---- Purchases ----

    /** Moves a purchase to another category. With [rememberMerchant], every purchase from that merchant moves too, now and later. */
    suspend fun setCategory(p: Purchase, to: Category, rememberMerchant: Boolean) {
        val e = db.purchases().byId(p.id) ?: return
        db.purchases().update(e.copy(category = to.name, needsCheck = false))
        if (rememberMerchant) {
            money.saveRule(MerchantRuleEntity(merchantKey(p.merchant), to.name, p.domain))
            db.purchases().recategorize(p.merchant, to.name)
        }
    }

    suspend fun markChecked(p: Purchase): Unit = withContext(Dispatchers.Default) { db.purchases().byId(p.id)?.let { db.purchases().update(it.copy(needsCheck = false)) } }

    suspend fun deletePurchase(p: Purchase): Unit = withContext(Dispatchers.Default) { db.purchases().byId(p.id)?.let { db.purchases().delete(it) } }

    /** Cash or any manual spend. Cash comes out of the cash wallet. */
    suspend fun addManual(
        merchant: String, amount: Double, currency: String, category: Category, date: LocalDate,
        note: String?, accountId: Long?,
    ): Unit = withContext(Dispatchers.Default) {
        val now = LocalTime.now()
        db.purchases().insert(
            PurchaseEntity(
                sourceKey = "manual:${System.nanoTime()}", merchant = merchant.trim().ifBlank { category.label },
                category = category.name, amount = amount, currency = currency,
                amountQar = Currency.toQar(amount, currency, rates.value), epochDay = date.toEpochDay(),
                minuteOfDay = now.hour * 60 + now.minute, sources = "Manual", sender = "Added by you",
                summary = note.orEmpty(), cardLast4 = null, isWithdrawal = false, needsCheck = false,
                accountId = accountId ?: cashWalletId(), note = note,
            ),
        )
        afterNewPurchases()
    }

    /** Changes a payment's details, for the chat. The amount is in [currency] and kept in QAR too. */
    suspend fun updatePurchase(p: Purchase, merchant: String, amount: Double, currency: String, category: Category, date: LocalDate): Unit = withContext(Dispatchers.Default) {
        val e = db.purchases().byId(p.id) ?: throw java.io.IOException("That payment isn't in Tally any more")
        db.purchases().update(e.copy(
            merchant = merchant, amount = amount, currency = currency, amountQar = Currency.toQar(amount, currency, rates.value),
            category = category.name, epochDay = date.toEpochDay(), needsCheck = false,
        ))
        afterNewPurchases()
    }

    /**
     * Splits one payment into parts in different categories, like a supermarket bill that was partly
     * shopping. The parts are in the payment's own currency and replace it. An ATM withdrawal is
     * split into cash spends instead.
     */
    suspend fun splitPurchase(p: Purchase, parts: List<Pair<Category, Double>>): Unit = withContext(Dispatchers.Default) {
        if (p.isWithdrawal) { splitWithdrawal(p, parts.map { (c, v) -> c to Currency.toQar(v, p.currency, rates.value) }); return@withContext }
        val e = db.purchases().byId(p.id) ?: throw java.io.IOException("That payment isn't in Tally any more")
        val kept = parts.filter { it.second > 0 }
        if (kept.isEmpty()) return@withContext
        // The first part keeps the payment itself (and its email), so the next Gmail check doesn't add it again.
        fun part(c: Category, amount: Double) = e.copy(
            category = c.name, amount = amount, amountQar = Currency.toQar(amount, e.currency, rates.value), needsCheck = false,
            note = listOfNotNull(e.note?.takeIf { it.isNotBlank() }, "Part of a split payment").joinToString(" · "),
        )
        db.purchases().update(part(kept[0].first, kept[0].second))
        kept.drop(1).forEachIndexed { i, (c, amount) ->
            db.purchases().insert(part(c, amount).copy(id = 0, sourceKey = "split:${e.id}:$i:${System.nanoTime()}", linkedKeys = null))
        }
        afterNewPurchases()
    }

    /** Splits an ATM withdrawal into what the cash was spent on. Each part becomes a cash spend. */
    suspend fun splitWithdrawal(w: Purchase, parts: List<Pair<Category, Double>>): Unit = withContext(Dispatchers.Default) {
        val cash = cashWalletId()
        parts.filter { it.second > 0 }.forEachIndexed { i, (c, amount) ->
            db.purchases().insert(
                PurchaseEntity(
                    sourceKey = "split:${w.id}:$i:${System.nanoTime()}", merchant = c.label, category = c.name,
                    amount = amount, currency = "QAR", amountQar = amount, epochDay = w.date.toEpochDay(),
                    minuteOfDay = w.time.hour * 60 + w.time.minute, sources = "Manual", sender = "From ATM cash",
                    summary = "Part of the ${w.merchant} withdrawal", cardLast4 = null, isWithdrawal = false,
                    needsCheck = false, accountId = cash, note = "From ATM withdrawal",
                ),
            )
        }
    }

    /** Joins two records of the same payment, e.g. a Wallet notification and the email that came later. */
    suspend fun merge(keep: Purchase, other: Purchase) {
        val a = db.purchases().byId(keep.id) ?: return
        val b = db.purchases().byId(other.id) ?: return
        val sources = (a.sources.split(",") + b.sources.split(",")).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        // The email has the final total (tips included), so its amount wins.
        val email = if (b.sources.contains("Email")) b else a
        db.purchases().update(
            a.copy(
                amount = email.amount, amountQar = email.amountQar, currency = email.currency,
                merchant = if (a.sources.contains("Email")) a.merchant else b.merchant,
                sources = sources.joinToString(","), summary = email.summary.ifBlank { a.summary },
                cardLast4 = a.cardLast4 ?: b.cardLast4, domain = a.domain ?: b.domain,
                linkedKeys = listOfNotNull(a.linkedKeys, b.sourceKey).joinToString(","), needsCheck = false,
            ),
        )
        db.purchases().delete(b)
    }

    // ---- Payment notifications and duplicates ----

    private val _ignoredPairs = MutableStateFlow(prefsSp.getStringSet(KEY_PAIRS, emptySet()).orEmpty())
    /** Pairs the user said are two different payments. */
    val ignoredPairs: StateFlow<Set<String>> = _ignoredPairs.asStateFlow()

    fun keepBoth(a: Purchase, b: Purchase) {
        val set = _ignoredPairs.value + com.chanuka.tally.domain.Matcher.pairKey(a, b)
        prefsSp.edit().putStringSet(KEY_PAIRS, set).apply()
        _ignoredPairs.value = set
    }

    /** Saves a Google Wallet or CBQ payment notification. Returns true when it was new. */
    suspend fun addFromNotification(n: com.chanuka.tally.domain.parse.PaymentNote): Boolean {
        if (!prefs.value.readNotifications) return false
        val r = com.chanuka.tally.domain.parse.NotificationParser.parse(n) ?: return false
        val at = java.time.Instant.ofEpochMilli(n.postedAtMillis).atZone(java.time.ZoneId.systemDefault())
        val rules = money.rules().associate { it.merchantKey to category(it.category) }
        val c = rules[merchantKey(r.merchant)]
        val id = db.purchases().insert(
            PurchaseEntity(
                sourceKey = "notif:${n.app}:${n.postedAtMillis}:${r.amount}", merchant = r.merchant,
                category = (c ?: r.category).name, amount = r.amount, currency = r.currency,
                amountQar = Currency.toQar(r.amount, r.currency, rates.value), epochDay = at.toLocalDate().toEpochDay(),
                minuteOfDay = at.hour * 60 + at.minute, sources = "Notification",
                sender = if (n.app == com.chanuka.tally.domain.parse.NotificationParser.WALLET) "Google Wallet" else "CBQ",
                summary = n.text.take(140), cardLast4 = r.cardLast4, isWithdrawal = r.isWithdrawal,
                needsCheck = c == null && !r.isWithdrawal,
            ),
        )
        if (id == -1L) return false
        afterNewPurchases()
        listeners.forEach { it(1) }
        return true
    }

    /**
     * Joins a notification and an email that are one payment. Clear matches are joined at once.
     * Unsure ones are asked to DeepSeek when "Help with unsure matches" is on; otherwise they wait for you.
     */
    suspend fun dedupe(): Unit = withContext(Dispatchers.Default) {
        val recent = db.purchases().between(LocalDate.now().minusDays(10).toEpochDay(), LocalDate.now().plusDays(1).toEpochDay()).map { it.toDomain() }
        val pairs = com.chanuka.tally.domain.Matcher.pairs(recent, _ignoredPairs.value)
        val a = if (prefs.value.smartMatch) assistant() else null
        for ((n, e, m) in pairs) {
            when (m) {
                com.chanuka.tally.domain.Match.Same -> merge(e, n)
                com.chanuka.tally.domain.Match.Maybe -> if (a != null) {
                    val hours = kotlin.math.abs(java.time.Duration.between(n.date.atTime(n.time), e.date.atTime(e.time)).toMinutes()) / 60.0
                    when (runCatching { a.samePayment(n.merchant, n.amount, e.merchant, e.amount, hours) }.getOrNull()) {
                        true -> merge(e, n)
                        false -> keepBoth(n, e)
                        null -> Unit
                    }
                }
                else -> Unit
            }
        }
    }

    // ---- Daily check ----

    private fun sentAlerts(): Set<String> = prefsSp.getStringSet(KEY_SENT, emptySet()).orEmpty()

    /** Budget, renewal and deposit alerts not sent yet. Marks them as sent. */
    suspend fun newAlerts(): List<com.chanuka.tally.domain.Alert> {
        val purchases = db.purchases().all().map { it.toDomain() }
        val budgets = money.observeBudgets().first().associate { category(it.category) to it.monthlyLimit }
        val subs = money.subscriptions().map { it.toDomain(rates.value) }
        val deposits = money.deposits().map { it.toDomain() }
        val today = LocalDate.now()
        val all = com.chanuka.tally.domain.Alerts.budgets(purchases, budgets, YearMonth.now()) +
            com.chanuka.tally.domain.Alerts.renewals(subs, today) +
            com.chanuka.tally.domain.Alerts.deposits(deposits, today)
        val sent = sentAlerts()
        val fresh = all.filter { it.key !in sent }
        // Keep the list short: only keys that could still come up.
        val keep = (sent.filter { k -> all.any { it.key == k } } + fresh.map { it.key }).toSet()
        prefsSp.edit().putStringSet(KEY_SENT, keep).apply()
        return fresh
    }

    suspend fun summaryText(month: YearMonth): String? = money.summaryOf(month.toString())?.text

    /** True the first time it's called for [key]. */
    fun markOnce(key: String): Boolean {
        val sent = sentAlerts()
        if (key in sent) return false
        prefsSp.edit().putStringSet(KEY_SENT, sent + key).apply()
        return true
    }

    /** Hooks run at the end of the daily check (backup, widgets), set up by the app. */
    val dailyHooks = mutableListOf<suspend (Context) -> Unit>()
    suspend fun afterDailyCheck(context: Context) { dailyHooks.forEach { runCatching { it(context) } } }

    // ---- Savings goal and shown currency ----

    private val _goal = MutableStateFlow(loadGoal())
    val goal: StateFlow<com.chanuka.tally.domain.SavingsGoal?> = _goal.asStateFlow()

    private fun loadGoal(): com.chanuka.tally.domain.SavingsGoal? {
        if (!prefsSp.contains(KEY_GOAL_TARGET)) return null
        return com.chanuka.tally.domain.SavingsGoal(
            name = prefsSp.getString(KEY_GOAL_NAME, "Savings") ?: "Savings",
            target = Double.fromBits(prefsSp.getLong(KEY_GOAL_TARGET, 0)),
            start = LocalDate.ofEpochDay(prefsSp.getLong(KEY_GOAL_START, LocalDate.now().toEpochDay())),
            by = LocalDate.ofEpochDay(prefsSp.getLong(KEY_GOAL_BY, LocalDate.now().plusYears(1).toEpochDay())),
            startSaved = Double.fromBits(prefsSp.getLong(KEY_GOAL_SAVED, 0)),
        )
    }

    fun setGoal(g: com.chanuka.tally.domain.SavingsGoal?) {
        val e = prefsSp.edit()
        if (g == null) e.remove(KEY_GOAL_NAME).remove(KEY_GOAL_TARGET).remove(KEY_GOAL_START).remove(KEY_GOAL_BY).remove(KEY_GOAL_SAVED)
        else e.putString(KEY_GOAL_NAME, g.name).putLong(KEY_GOAL_TARGET, g.target.toRawBits()).putLong(KEY_GOAL_START, g.start.toEpochDay())
            .putLong(KEY_GOAL_BY, g.by.toEpochDay()).putLong(KEY_GOAL_SAVED, g.startSaved.toRawBits())
        e.apply()
        _goal.value = g
    }

    fun setMainCurrency(code: String) {
        prefsStore.update { it.copy(mainCurrency = code.trim().uppercase()) }
        com.chanuka.tally.domain.Display.set(code, rates.value)
    }

    // ---- The chat ----

    /** The DeepSeek chat. It belongs to the app, so leaving the screen doesn't lose it. */
    val chat: com.chanuka.tally.data.chat.ChatEngine by lazy {
        com.chanuka.tally.data.chat.ChatEngine({ chatApiForTests ?: secrets.get(SecretBox.DEEPSEEK_KEY)?.let { DeepSeekApi(it) } }, ChatSource())
    }

    /** Emulator tests answer the chat with DeepSeek's real answer format, without the internet. */
    @Volatile internal var chatApiForTests: com.chanuka.tally.data.ai.ToolChatApi? = null
    internal fun aiReadyForTests() { _ai.value = AiState.Ready }

    /** Runs a chat message in the app's own scope, so it finishes even if the screen closes. */
    fun chatSend(text: String, jpegs: List<ByteArray> = emptyList(), files: List<String> = emptyList()) { scope.launch { chat.send(text, jpegs, files) } }
    fun chatRetry() { scope.launch { chat.retry() } }

    private inner class ChatSource : com.chanuka.tally.data.chat.ChatData {
        override fun today(): LocalDate = LocalDate.now()
        override val mainCurrency: String get() = prefs.value.mainCurrency
        override fun qarPer(currency: String): Double = Currency.toQar(1.0, currency, rates.value)
        override suspend fun purchases() = db.purchases().all().map { it.toDomain() }
        override suspend fun budgets() = money.budgets().associate { category(it.category) to it.monthlyLimit }
        override suspend fun subscriptions() = money.subscriptions().map { it.toDomain(rates.value) }
        override suspend fun accounts(): List<Pair<Account, Double>> {
            val all = purchases(); val inc = incomes()
            return money.accounts().map { it.toDomain() }.map { it to com.chanuka.tally.domain.Money.balance(it, all, inc, rates.value) }
        }
        override suspend fun incomes() = money.incomes().map { it.toDomain() }
        override suspend fun goal() = _goal.value
        override suspend fun addPayment(merchant: String, amount: Double, currency: String, category: Category, date: LocalDate, note: String?) =
            addManual(merchant, amount, currency, category, date, note, null)
        override suspend fun updatePayment(p: Purchase, merchant: String, amount: Double, currency: String, category: Category, date: LocalDate) =
            updatePurchase(p, merchant, amount, currency, category, date)
        override suspend fun deletePayment(p: Purchase) = deletePurchase(p)
        override suspend fun splitPayment(p: Purchase, parts: List<Pair<Category, Double>>) = splitPurchase(p, parts)
        override suspend fun setBudget(category: Category, limitQar: Double?) { this@TallyRepository.setBudget(category, limitQar) }
        override suspend fun setGoal(goal: com.chanuka.tally.domain.SavingsGoal?) = this@TallyRepository.setGoal(goal)
        override suspend fun setMainCurrency(code: String) = this@TallyRepository.setMainCurrency(code)
        override suspend fun checkEmail(): String {
            if (!isConnected()) return "Gmail isn't connected yet. The user can connect it in Settings."
            sync()
            return when (val g = _gmail.value) {
                is GmailState.Connected -> g.aiProblem?.let { "Checked Gmail. ${g.lastAdded} new payments. DeepSeek problem: $it" }
                    ?: "Checked Gmail: ${g.lastAdded} new ${if (g.lastAdded == 1) "payment" else "payments"} added"
                is GmailState.NeedsSignIn -> "Gmail needs the user to sign in again in Settings"
                is GmailState.Paused -> "Gmail asked Tally to pause; Tally carries on by itself in a few minutes"
                is GmailState.Error -> "Gmail problem: ${g.message}"
                else -> "Tally is already checking Gmail"
            }
        }
        override suspend fun scanOlder(from: LocalDate, to: LocalDate): String {
            if (!isConnected()) return "Gmail isn't connected yet. The user can connect it in Settings."
            if (_scan.value?.running == true) return "A scan of older emails is already running"
            scanRange(from, to)
            return "Started reading payment emails from $from to $to. It runs in the background; the payments show up as they are found."
        }
    }

    // ---- Budgets, accounts, deposits, income, subscriptions ----

    suspend fun setBudget(c: Category, limit: Double?) =
        if (limit == null || limit <= 0) money.deleteBudget(c.name) else money.saveBudget(BudgetEntity(c.name, limit))

    suspend fun saveAccount(a: Account) { money.saveAccount(a.toEntity()) }
    suspend fun deleteAccount(a: Account) { if (a.kind != AccountKind.Cash) money.deleteAccount(a.toEntity()) }
    suspend fun saveDeposit(d: Deposit) { money.saveDeposit(d.toEntity()) }
    suspend fun deleteDeposit(d: Deposit) { money.deleteDeposit(d.toEntity()) }
    suspend fun saveIncome(i: Income) { money.saveIncome(i.toEntity()) }
    suspend fun deleteIncome(i: Income) { money.deleteIncome(i.toEntity()) }
    suspend fun saveSubscription(s: Subscription) { money.saveSubscription(s.toEntity()) }
    suspend fun deleteSubscription(s: Subscription) { money.deleteSubscription(s.toEntity()) }

    suspend fun cashWalletId(): Long = ensureCashWallet()

    private suspend fun ensureCashWallet(): Long {
        money.accounts().firstOrNull { it.kind == "Cash" }?.let { return it.id }
        return money.saveAccount(AccountEntity(name = "Cash wallet", kind = "Cash", currency = "QAR", openingBalance = 0.0, openingEpochDay = LocalDate.now().toEpochDay()))
    }

    /** Adds repeating payments found in the purchases, unless the user already has them or removed them. */
    private suspend fun detectSubscriptions() {
        val saved = money.subscriptions()
        val known = saved.map { merchantKey(it.name) }.toSet() + ignoredSubs()
        val all = db.purchases().all().map { it.toDomain() }
        // The newest website seen for each merchant, from DeepSeek or the sender, so subscriptions get real logos.
        val sites = all.sortedByDescending { it.date }.filter { it.domain != null }.groupBy { merchantKey(it.merchant) }.mapValues { it.value.first().domain }
        val found = SubscriptionFinder.find(all)
        found.filter { merchantKey(it.merchant) !in known }.forEach { f ->
            money.saveSubscription(
                com.chanuka.tally.data.db.SubscriptionEntity(
                    name = f.merchant, domain = sites[merchantKey(f.merchant)], category = f.category.name, amount = f.amount, currency = "QAR",
                    cycle = f.cycle, nextRenewalEpochDay = f.nextRenewal.toEpochDay(), active = true, autoDetected = true,
                ),
            )
        }
        // Keep renewal dates moving forward, and give subscriptions without a website the one their payments show.
        val today = LocalDate.now()
        saved.forEach { s ->
            var d = LocalDate.ofEpochDay(s.nextRenewalEpochDay)
            if (s.active) while (d.isBefore(today)) d = when (s.cycle) { "Weekly" -> d.plusWeeks(1); "Yearly" -> d.plusYears(1); else -> d.plusMonths(1) }
            val site = s.domain?.takeIf { it.isNotBlank() } ?: sites[merchantKey(s.name)]
            if (d.toEpochDay() != s.nextRenewalEpochDay || site != s.domain) money.saveSubscription(s.copy(nextRenewalEpochDay = d.toEpochDay(), domain = site))
        }
    }

    /** Subscriptions the user deleted are not found again. */
    fun ignoreSubscription(name: String) {
        val set = ignoredSubs() + merchantKey(name)
        prefsSp.edit().putStringSet(KEY_IGNORED, set).apply()
    }
    private fun ignoredSubs(): Set<String> = prefsSp.getStringSet(KEY_IGNORED, emptySet()).orEmpty()

    // ---- Rates ----

    suspend fun refreshRatesIfOld(force: Boolean = false): String? {
        val existing = money.rates()
        val newest = existing.filter { !it.manual }.maxOfOrNull { it.updatedMillis } ?: 0L
        if (!force && System.currentTimeMillis() - newest < 20 * 3600_000L) return null
        return try {
            val fresh = RatesClient.fetch()
            val manual = existing.filter { it.manual }.map { it.code }.toSet()
            val now = System.currentTimeMillis()
            money.saveRates(fresh.filterKeys { it !in manual }.map { (c, v) -> RateEntity(c, v, now) })
            null
        } catch (e: Exception) {
            e.message ?: "Couldn't get today's rates"
        }
    }

    /** A rate the user typed in. [toQar] null goes back to daily rates. */
    suspend fun setManualRate(code: String, toQar: Double?) {
        if (toQar == null) { money.saveRates(listOf(RateEntity(code, Currency.toQar(1.0, code), 0L, manual = false))); refreshRatesIfOld(true) }
        else money.saveRates(listOf(RateEntity(code, toQar, System.currentTimeMillis(), manual = true)))
    }

    suspend fun ratesInfo() = money.rates()

    companion object {
        private const val KEY_CONNECTED = "gmail_connected"
        private const val KEY_LAST_SYNC = "gmail_last_sync"
        private const val KEY_PACE = "gmail_pace_ms"
        private const val KEY_PACE_NOTE = "gmail_pace_note"
        private const val KEY_IGNORED = "ignored_subscriptions"
        private const val KEY_PAIRS = "kept_apart_pairs"
        private const val KEY_SENT = "sent_alerts"
        private const val KEY_SCAN_FROM = "scan_from"
        private const val KEY_CATEGORIES = "custom_categories"
        private const val KEY_SCAN_TO = "scan_to"
        private const val KEY_GOAL_NAME = "goal_name"
        private const val KEY_GOAL_TARGET = "goal_target"
        private const val KEY_GOAL_START = "goal_start"
        private const val KEY_GOAL_BY = "goal_by"
        private const val KEY_GOAL_SAVED = "goal_saved"
        @Volatile private var instance: TallyRepository? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: TallyRepository(context.applicationContext).also { instance = it }
        }
    }
}
