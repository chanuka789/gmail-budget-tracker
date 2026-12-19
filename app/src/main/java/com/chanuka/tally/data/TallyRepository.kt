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
import com.chanuka.tally.domain.Book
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
    val imports = com.chanuka.tally.work.ImportSettings(context)
    fun selectImport(mode: com.chanuka.tally.work.ImportMode) {
        imports.update(mode)
        if (!imports.email) {
            syncJob?.cancel()
            stopScan()
        } else if (isConnected()) syncSoon()
    }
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
    /** Budgets of both sides: company budgets are saved with "c:" before the category. */
    val allBudgets: Flow<Map<Book, Map<Category, Double>>> = money.observeBudgets().map { l ->
        val (c, p) = l.partition { it.category.startsWith(COMPANY_BUDGET) }
        mapOf(
            Book.Personal to p.associate { category(it.category) to it.monthlyLimit },
            Book.Company to c.associate { category(it.category.removePrefix(COMPANY_BUDGET)) to it.monthlyLimit },
        )
    }.flowOn(Dispatchers.Default)
    val budgets: Flow<Map<Category, Double>> = allBudgets.map { it[Book.Personal].orEmpty() }
    val bills: Flow<List<com.chanuka.tally.domain.Bill>> = money.observeBills().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.Default)
    val accounts: Flow<List<Account>> = money.observeAccounts().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.Default)
    val deposits: Flow<List<Deposit>> = money.observeDeposits().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.Default)
    val incomes: Flow<List<Income>> = money.observeIncomes().map { l -> l.map { it.toDomain() } }.flowOn(Dispatchers.Default)
    val subscriptions: Flow<List<Subscription>> = combine(money.observeSubscriptions(), rates) { l, r -> l.map { it.toDomain(r) } }.flowOn(Dispatchers.Default)
    fun summary(month: YearMonth): Flow<String?> = money.observeSummary(month.toString()).map { it?.text }

    // Your own categories are loaded first, so every payment that uses one reads it back correctly.
    private val _categories = MutableStateFlow(loadCategories())
    /** Your own categories, after the built-in ones. */
    val customCategories: StateFlow<List<Category>> = _categories.asStateFlow()

    // ---- Personal and company ----

    private val _book = MutableStateFlow(if (prefsSp.getString(KEY_BOOK, null) == Book.Company.name) Book.Company else Book.Personal)
    /** Which side the app shows: your own money or the company's. */
    val book: StateFlow<Book> = _book.asStateFlow()
    fun setBook(b: Book) { _book.value = b; prefsSp.edit().putString(KEY_BOOK, b.name).apply() }

    /** The company's own settings. */
    data class CompanyInfo(val name: String, val currency: String, val registration: String, val alwaysCompany: Set<String>) {
        val shownName: String get() = name.ifBlank { "Company" }
    }
    private val _company = MutableStateFlow(loadCompany())
    val company: StateFlow<CompanyInfo> = _company.asStateFlow()
    private fun loadCompany() = CompanyInfo(
        prefsSp.getString(KEY_COMPANY_NAME, "").orEmpty(), prefsSp.getString(KEY_COMPANY_CURRENCY, "QAR") ?: "QAR",
        prefsSp.getString(KEY_COMPANY_REG, "").orEmpty(), prefsSp.getStringSet(KEY_COMPANY_MERCHANTS, emptySet()).orEmpty(),
    )
    fun setCompanyInfo(name: String, currency: String, registration: String) {
        prefsSp.edit().putString(KEY_COMPANY_NAME, name.trim().take(40)).putString(KEY_COMPANY_CURRENCY, currency)
            .putString(KEY_COMPANY_REG, registration.trim().take(40)).apply()
        _company.value = loadCompany()
    }
    /** Stops a merchant going to the company side by itself. */
    fun forgetCompanyMerchant(merchantKey: String) {
        prefsSp.edit().putStringSet(KEY_COMPANY_MERCHANTS, _company.value.alwaysCompany - merchantKey).apply()
        _company.value = loadCompany()
    }

    /**
     * Moves a payment to the company side or back to personal. With [always], every payment from that
     * merchant moves too, now and when Tally finds new ones.
     */
    suspend fun moveToBook(p: Purchase, company: Boolean, always: Boolean = false): Unit = withContext(Dispatchers.Default) {
        db.purchases().setCompany(p.id, company)
        teach(p.merchant) { it.copy(company = company) }
        if (always) {
            val key = merchantKey(p.merchant)
            val set = if (company) _company.value.alwaysCompany + key else _company.value.alwaysCompany - key
            prefsSp.edit().putStringSet(KEY_COMPANY_MERCHANTS, set).apply()
            _company.value = loadCompany()
            db.purchases().setCompanyForMerchant(p.merchant, company)
        }
    }

    /** A note on any payment, personal or company. Empty removes it. */
    suspend fun setNote(p: Purchase, note: String?): Unit = withContext(Dispatchers.Default) {
        val clean = note?.trim()?.take(300)?.ifBlank { null }
        db.purchases().setNote(p.id, clean)
        if (p.kind == com.chanuka.tally.domain.MoveKind.Spend && clean != null && clean != "Part of a split payment") teach(p.merchant) { it.copy(note = clean) }
    }

    /** Spending of one side, newest first. */
    suspend fun spendsOf(book: Book): List<Purchase> = com.chanuka.tally.domain.Moves.spending(db.purchases().all().map { it.toDomain() }, book)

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
        money.deleteBudget(c.name); money.deleteBudget(COMPANY_BUDGET + c.name)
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
        if (!imports.email || !gmailJob.tryLock()) return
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
            val store = PurchaseStore { items -> insertNew(items).also { added += it } }
            val client = GmailClient(
                access, allowed = { imports.email },
                onWait = { secs -> _gmail.value = GmailState.Slowing(secs, done, total, added) },
                onResume = { _gmail.value = GmailState.Checking(done, total, added) },
            )
            val waiting = prefsSp.getStringSet(KEY_AI_RETRY, emptySet()).orEmpty().toList()
            val result = GmailSync(client, store, assistant = assistant(), rules = rules, rates = rates.value, pdfPages = pdfPages, learned = { hintsFor(it) })
                .run(lastSync(), isKnown = { db.purchases().isKnown(it) }, progress = { d, t ->
                    done = d; total = t
                    if (_gmail.value !is GmailState.Slowing) _gmail.value = GmailState.Checking(d, t, added)
                }, retry = waiting)
            // Emails DeepSeek couldn't read this time are read again on the next check, before anything is added from them.
            prefsSp.edit().putStringSet(KEY_AI_RETRY, result.retry.take(2000).toSet()).apply()
            fixBankAmountsOnce(client)
            remitOnce(client)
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
        if (!imports.email) return
        if (_scan.value?.running == true) return
        // Remembered until it finishes, so a scan stopped by Android carries on by itself later.
        prefsSp.edit().putLong(KEY_SCAN_FROM, from.toEpochDay()).putLong(KEY_SCAN_TO, to.toEpochDay()).remove(KEY_SCAN_STOPPED).apply()
        _scan.value = ScanState(true, 0, 0)
        scanJob = scope.launch { gmailJob.withLock { scanLocked(from, to) } }
    }

    private var scanJob: kotlinx.coroutines.Job? = null

    /**
     * Stops the scan now, at your word. What it already found stays in Tally; Start scan again with the same dates carries on
     * where it stopped. Tally doesn't carry on by itself after you stop it.
     */
    fun stopScan() {
        val now = _scan.value ?: return
        if (!now.running) return
        prefsSp.edit().putBoolean(KEY_SCAN_STOPPED, true).apply()
        scanJob?.cancel()
        _scan.value = ScanState(false, now.done, now.total, alreadyRead = now.alreadyRead,
            message = "You stopped the scan after reading ${now.done} of ${now.total} new emails. What it found is saved. Start it again to carry on from there.")
    }

    /** The dates of a scan that hasn't finished yet, if there is one. */
    fun pendingScan(): Pair<LocalDate, LocalDate>? {
        if (!prefsSp.contains(KEY_SCAN_FROM)) return null
        return LocalDate.ofEpochDay(prefsSp.getLong(KEY_SCAN_FROM, 0)) to LocalDate.ofEpochDay(prefsSp.getLong(KEY_SCAN_TO, 0))
    }

    /** Carries on a scan that stopped (the app was closed or Gmail asked for a pause). */
    fun resumeScan(): Boolean {
        if (!imports.email) return false
        val (from, to) = pendingScan() ?: return false
        if (_scan.value?.running == true || !isConnected() || prefsSp.getBoolean(KEY_SCAN_STOPPED, false)) return false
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
                val store = PurchaseStore { items -> insertNew(items) }
                val client = GmailClient(access, allowed = { imports.email }, onWait = { _ ->
                    val now = _scan.value
                    _scan.value = ScanState(true, now?.done ?: 0, now?.total ?: 0, message = "Going slower to stay inside Gmail's limit. Still scanning.")
                }, onResume = {
                    val now = _scan.value
                    _scan.value = ScanState(true, now?.done ?: 0, now?.total ?: 0)
                })
                var already = 0
                val result = GmailSync(client, store, assistant = assistant(), rules = rules, rates = rates.value, maxAiCalls = 1500, pdfPages = pdfPages, learned = { hintsFor(it) })
                    .runRange(from, to, isKnown = { db.purchases().isKnown(it).also { k -> if (k) already++ } }, progress = { done, total -> _scan.value = ScanState(true, done, total, alreadyRead = already) })
                prefsSp.edit().remove(KEY_SCAN_FROM).remove(KEY_SCAN_TO)
                    .putStringSet(KEY_AI_RETRY, (prefsSp.getStringSet(KEY_AI_RETRY, emptySet()).orEmpty() + result.retry).take(2000).toSet()).apply()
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
                if (!prefsSp.getBoolean(KEY_SCAN_STOPPED, false)) _scan.value = ScanState(false, 0, 0, message = "The scan stopped when Tally closed. What was found is saved, and Tally carries on by itself the next time it checks Gmail.")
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
        cashPlaces()
        rightWay()
        reconcileMoves()
        dedupe()
        linkRefunds()
        judgeDuplicates()
        detectSubscriptions()
        if (prefs.value.monthlySummary) writeSummary(YearMonth.now().minusMonths(1), onlyIfMissing = true)
    }

    // ---- Money received and transfers home ----

    /**
     * Places money that isn't spending and new rows on the right side:
     * - each received or sent amount goes to the account it names (last 4 digits, or the bank and currency);
     * - payments from a company account, or from a merchant you always put in Company, go to the company side;
     * - received money that is a salary set up in Accounts is joined to it, so it's counted once (Tally asks when unsure);
     * - a transfer from CBQ and the money arriving in Sri Lanka are joined, at the rate you got, so neither is spending.
     */
    suspend fun reconcileMoves(): Unit = withContext(Dispatchers.Default) {
        val dao = db.purchases()
        val accounts = money.accounts().map { it.toDomain() }
        val incomes = money.incomes().map { it.toDomain() }
        val r = rates.value
        val lastDone = prefsSp.getLong(KEY_RECONCILED, 0L)
        var rows = dao.all()
        val companyMerchants = _company.value.alwaysCompany
        for (e in rows) {
            var x = e
            if (x.accountId == null && x.kind != "spend") findAccount(x, accounts)?.let { x = x.copy(accountId = it.id) }
            if (x.id > lastDone && !x.company) {
                val acc = accounts.firstOrNull { it.id == x.accountId } ?: x.cardLast4?.let { l4 -> accounts.firstOrNull { it.cardLast4 == l4 } }
                if (acc?.company == true || (x.kind == "spend" && merchantKey(x.merchant) in companyMerchants)) x = x.copy(company = true)
            }
            if (x != e) dao.update(x)
        }
        prefsSp.edit().putLong(KEY_RECONCILED, rows.maxOfOrNull { it.id } ?: lastDone).apply()
        rows = dao.all()
        val domain = rows.map { it.toDomain() }
        val today = LocalDate.now()
        // Salary: once Tally is sure, the received money is the income; when not sure, it asks.
        for (p in domain.filter { it.kind == com.chanuka.tally.domain.MoveKind.In && it.incomeId == null && it.transferId == null }) {
            val e = rows.first { it.id == p.id }
            if (e.summary.startsWith(DECIDED)) continue
            val best = com.chanuka.tally.domain.Moves.bestIncome(p, incomes, r) ?: continue
            when (best.second) {
                com.chanuka.tally.domain.Moves.Fit.Sure -> dao.update(e.copy(incomeId = best.first.id, merchant = best.first.name, needsCheck = false))
                else -> if (!e.needsCheck) dao.update(e.copy(needsCheck = true))
            }
        }
        // Transfers home: the sending side and the arriving side, joined.
        val fresh = dao.all().map { it.toDomain() }
        for (pair in com.chanuka.tally.domain.Moves.pairTransfers(fresh, fresh, r, accounts)) {
            val outE = dao.byId(pair.out.id) ?: continue
            val inE = dao.byId(pair.inn.id) ?: continue
            val toName = com.chanuka.tally.domain.Money.accountOf(pair.inn, accounts)?.name ?: com.chanuka.tally.domain.parse.ReceiptParsers.senderName(inE.sender)
            val fromName = com.chanuka.tally.domain.Money.accountOf(pair.out, accounts)?.name ?: com.chanuka.tally.domain.parse.ReceiptParsers.senderName(outE.sender)
            dao.update(outE.copy(transferId = outE.id, merchant = "Transfer to $toName", needsCheck = false))
            dao.update(inE.copy(transferId = outE.id, merchant = "Transfer from $fromName", needsCheck = false, company = outE.company))
            // In one currency, what didn't arrive is the bank's fee: it's spending, from the sending account, unless the email named it already.
            val fee = outE.amount - inE.amount
            if (outE.currency == inE.currency && fee > 0.009 && !dao.isKnown("${outE.sourceKey}:fee") && !dao.isKnown("transfer:${outE.id}:fee")) {
                dao.insert(outE.copy(
                    id = 0, sourceKey = "transfer:${outE.id}:fee", merchant = "Transfer charge", category = com.chanuka.tally.domain.Category.Fees.name,
                    amount = fee, amountQar = com.chanuka.tally.domain.Currency.toQar(fee, outE.currency, r), kind = "spend", transferId = null,
                    needsCheck = false, linkedKeys = null, balanceAfter = null,
                ))
            }
        }
        // One side only, after 5 days: Tally asks what it was.
        for (e in dao.all()) {
            if (e.kind == "spend" || e.transferId != null || e.incomeId != null || e.needsCheck || e.summary.startsWith(DECIDED)) continue
            val old = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.ofEpochDay(e.epochDay), today) >= 5
            val lonely = e.kind == "out" || (e.kind == "in" && e.currency != "QAR" && !e.merchant.equals("Salary", true))
            if (old && lonely) dao.update(e.copy(needsCheck = true))
        }
    }

    /** The account a bank email is about: its last 4 digits, else the only account at that bank in that currency. */
    private fun findAccount(e: PurchaseEntity, accounts: List<Account>): Account? {
        e.cardLast4?.let { l4 -> accounts.firstOrNull { it.cardLast4 == l4 }?.let { return it } }
        val bank = com.chanuka.tally.domain.parse.ReceiptParsers.bankOf(e.sender + " " + e.summary) ?: bankFromName(e.sender) ?: return null
        val words = when (bank) {
            "CBQ" -> listOf("cbq", "commercial bank of qatar")
            "Commercial Bank" -> listOf("commercial bank", "combank", "flash")
            else -> listOf("nations", "ntb")
        }
        val fits = accounts.filter { a -> a.kind == AccountKind.Bank && words.any { a.name.lowercase().contains(it) } && (a.currency == e.currency) }
            .filterNot { bank == "Commercial Bank" && it.name.lowercase().contains("qatar") }
        return fits.singleOrNull()
    }

    private fun bankFromName(sender: String): String? = when {
        sender.contains("CBQ", true) || sender.contains("Commercial Bank of Qatar", true) -> "CBQ"
        sender.contains("Nations Trust", true) || sender.contains("NTB", false) -> "Nations Trust"
        sender.contains("Commercial Bank", true) || sender.contains("ComBank", true) -> "Commercial Bank"
        else -> null
    }

    /** Your answer on received or sent money Tally wasn't sure about. */
    enum class MoveAnswer { IsSalary, OwnTransfer, OtherMoney, WasPayment, NotMine }

    suspend fun answerMove(p: Purchase, answer: MoveAnswer, income: Income? = null): Unit = withContext(Dispatchers.Default) {
        val e = db.purchases().byId(p.id) ?: return@withContext
        val decided = DECIDED + e.summary.removePrefix(DECIDED)
        when (answer) {
            MoveAnswer.IsSalary -> db.purchases().update(e.copy(incomeId = income?.id, merchant = income?.name ?: e.merchant, needsCheck = false, summary = decided))
            MoveAnswer.OwnTransfer, MoveAnswer.OtherMoney -> db.purchases().update(e.copy(needsCheck = false, summary = decided))
            MoveAnswer.WasPayment -> db.purchases().update(e.copy(kind = "spend", needsCheck = true, summary = decided))
            MoveAnswer.NotMine -> db.purchases().delete(e)
        }
    }

    /** Money received and sent of one side, newest first. */
    suspend fun movesOf(book: Book): List<Purchase> = db.purchases().moves().map { it.toDomain() }.filter { it.book == book }

    // ---- Weekly summary ----

    /** The Sunday summary, saved so the chat shows it. Returns its text, or null when there was no spending. */
    suspend fun writeWeekSummary(sunday: LocalDate = LocalDate.now()): String? = withContext(Dispatchers.Default) {
        val rows = db.purchases().all().map { it.toDomain() }
        val personal = com.chanuka.tally.domain.Insights.week(com.chanuka.tally.domain.Moves.spending(rows, Book.Personal), sunday)
        val comp = com.chanuka.tally.domain.Insights.week(com.chanuka.tally.domain.Moves.spending(rows, Book.Company), sunday)
        if (personal.payments == 0 && comp.payments == 0) return@withContext null
        val cur = prefs.value.mainCurrency
        val per = Currency.toQar(1.0, cur, rates.value)
        fun m(qar: Double) = cur + " " + String.format(java.util.Locale.US, "%,.2f", qar / per)
        val text = com.chanuka.tally.domain.Insights.weekText(personal, comp.takeIf { it.payments > 0 || it.lastWeek > 0 }, _company.value.shownName, ::m)
        money.saveSummary(SummaryEntity(WEEK + personal.from.toString(), text, System.currentTimeMillis()))
        text
    }

    /** The summary of the week that ended last Sunday (or today, on a Sunday). */
    fun latestWeek(): Flow<String?> {
        val sunday = LocalDate.now().with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.SUNDAY))
        return money.observeSummary(WEEK + sunday.minusDays(6).toString()).map { it?.text }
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

    fun removeDeepSeekKey() {
        if (imports.mode.value == com.chanuka.tally.work.ImportMode.SMS) selectImport(com.chanuka.tally.work.ImportMode.Off)
        secrets.put(SecretBox.DEEPSEEK_KEY, null)
        _ai.value = AiState.NoKey
    }

    /** Writes a short plain-words summary of [month]. Only totals per category are sent. Returns null on success. */
    suspend fun writeSummary(month: YearMonth, onlyIfMissing: Boolean = false): String? {
        if (onlyIfMissing && money.summaryOf(month.toString()) != null) return null
        val a = assistant() ?: return "Add your DeepSeek key in Settings first"
        val all = spendsOf(Book.Personal)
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
        teach(e.merchant) { it.copy(category = to.name) }
        if (rememberMerchant) {
            money.saveRule(MerchantRuleEntity(merchantKey(p.merchant), to.name, p.domain))
            db.purchases().recategorize(p.merchant, to.name)
        }
        // Put in Subscriptions: it shows on the Subscriptions screen straight away.
        if (to == Category.Subscriptions) withContext(Dispatchers.Default) { detectSubscriptions() }
    }

    suspend fun markChecked(p: Purchase): Unit = withContext(Dispatchers.Default) { db.purchases().byId(p.id)?.let { db.purchases().update(it.copy(needsCheck = false)) } }

    /** Cash or any manual spend. Cash comes out of the cash wallet. */
    suspend fun addManual(
        merchant: String, amount: Double, currency: String, category: Category, date: LocalDate,
        note: String?, accountId: Long?, company: Boolean = false,
    ): Unit = withContext(Dispatchers.Default) {
        val now = LocalTime.now()
        db.purchases().insert(
            PurchaseEntity(
                sourceKey = "manual:${System.nanoTime()}", merchant = merchant.trim().ifBlank { category.label },
                category = category.name, amount = amount, currency = currency,
                amountQar = Currency.toQar(amount, currency, rates.value), epochDay = date.toEpochDay(),
                minuteOfDay = now.hour * 60 + now.minute, sources = "Manual", sender = "Added by you",
                summary = note.orEmpty(), cardLast4 = null, isWithdrawal = false, needsCheck = false,
                accountId = accountId ?: if (company) null else cashWalletId(), note = note, company = company,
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
        // The shop's new name and category are used on its next payments. Amounts and dates change every time, so they aren't.
        if (e.kind == "spend") teach(e.merchant) { l ->
            l.copy(merchant = merchant.trim().takeIf { it.isNotBlank() && it != e.merchant } ?: l.merchant,
                category = category.name.takeIf { it != e.category } ?: l.category)
        }
        afterNewPurchases()
    }

    /**
     * Splits one payment into parts in different categories, like a supermarket bill that was partly
     * shopping. The parts are in the payment's own currency and replace it. An ATM withdrawal is
     * split into cash spends instead.
     */
    suspend fun splitPurchase(p: Purchase, parts: List<Pair<Category, Double>>): Unit =
        splitInto(p, parts.map { Triple(it.first, it.second, p.company) })

    /**
     * Splits one payment into parts, each with its own amount, category and side (personal or company). The parts must add up
     * to the payment, in its own currency. The payment as it was is kept, so Undo puts it back, and Tally learns the split for
     * the shop's next payments.
     */
    suspend fun splitInto(p: Purchase, parts: List<Triple<Category, Double, Boolean>>, learn: Boolean = true): Unit = withContext(Dispatchers.Default) {
        if (p.isWithdrawal) { splitWithdrawal(p, parts.map { (c, v, _) -> c to Currency.toQar(v, p.currency, rates.value) }); return@withContext }
        val e = db.purchases().byId(p.id) ?: throw java.io.IOException("That payment isn't in Tally any more")
        val kept = parts.filter { it.second > 0 }
        if (kept.size < 2) throw java.io.IOException("A split needs at least two parts")
        if (kotlin.math.abs(kept.sumOf { it.second } - e.amount) > 0.011) throw java.io.IOException("The parts must add up to ${e.currency} ${"%,.2f".format(e.amount)}")
        snapshot(e, "split", "You split it")
        writeSplit(e, kept.map { Triple(it.first.name, it.second, it.third) })
        if (learn && e.kind == "spend") teach(e.merchant) { l ->
            l.copy(split = com.chanuka.tally.domain.Learning.encode(com.chanuka.tally.domain.Learning.shares(kept.map { Triple(it.first.name, it.second, it.third) })), splitTotal = e.amount)
        }
        afterNewPurchases()
    }

    /** The first part keeps the payment itself (and its email), so the next Gmail check doesn't add it again. */
    private suspend fun writeSplit(e: PurchaseEntity, parts: List<Triple<String, Double, Boolean>>) {
        fun part(c: String, amount: Double, company: Boolean) = e.copy(
            category = c, amount = amount, amountQar = Currency.toQar(amount, e.currency, rates.value), needsCheck = false, company = company,
            note = listOfNotNull(e.note?.takeIf { it.isNotBlank() && it != "Part of a split payment" }, "Part of a split payment").joinToString(" · "),
        )
        db.purchases().update(part(parts[0].first, parts[0].second, parts[0].third))
        parts.drop(1).forEachIndexed { i, (c, amount, company) ->
            db.purchases().insert(part(c, amount, company).copy(id = 0, sourceKey = "split:${e.id}:$i:${System.nanoTime()}", linkedKeys = null))
        }
    }

    /** Takes back a split of ATM cash: its parts go, and the withdrawal shows again with all its cash. */
    suspend fun unsplitCash(withdrawalId: Long): Unit = withContext(Dispatchers.Default) {
        if (db.purchases().byId(withdrawalId)?.isWithdrawal != true) return@withContext
        db.purchases().deleteParts("split:$withdrawalId:")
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

    /**
     * Joins two records of one purchase. The kept one takes the other's card digits and account (so the bank account
     * still pays it) and its email key (so it's never read again). The joined one is set aside, never deleted for good:
     * "Restore" on it puts it back as it was.
     */
    suspend fun merge(keep: Purchase, other: Purchase, why: String = "You said they're the same payment") {
        val a = db.purchases().byId(keep.id) ?: return
        val b = db.purchases().byId(other.id) ?: return
        val sources = (a.sources.split(",") + b.sources.split(",")).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        db.purchases().update(
            a.copy(
                sources = sources.joinToString(","),
                smsEvidence = listOfNotNull(a.smsEvidence, b.smsEvidence).distinct().joinToString("\n\n").ifEmpty { null },
                cardLast4 = a.cardLast4 ?: b.cardLast4, domain = a.domain ?: b.domain,
                accountId = a.accountId ?: b.accountId, note = a.note ?: b.note,
                category = if (a.category == com.chanuka.tally.domain.Category.Other.name) b.category else a.category,
                balanceAfter = a.balanceAfter ?: b.balanceAfter,
                linkedKeys = (listOfNotNull(a.linkedKeys) + listOfNotNull(b.linkedKeys) + b.sourceKey).joinToString(","),
                needsCheck = false,
            ),
        )
        setAside(b, "merged", keptId = a.id, why = why)
    }

    private val entityJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    /** Takes a payment out of your totals but keeps it, so it can come back and its email isn't read again. */
    /** Keeps the payment as it is now, without removing it, so a change can be undone. Only the newest of each kind is kept. */
    private suspend fun snapshot(e: PurchaseEntity, reason: String, why: String) {
        db.purchases().snapshotOf(e.id, reason)?.let { db.purchases().unsetAside(it) }
        db.purchases().setAside(
            com.chanuka.tally.data.db.SetAsideEntity(
                reason = reason, keptId = e.id, sourceKey = e.sourceKey, json = entityJson.encodeToString(PurchaseEntity.serializer(), e),
                atMillis = System.currentTimeMillis(), why = why,
            ),
        )
    }

    private suspend fun setAside(e: PurchaseEntity, reason: String, keptId: Long? = null, why: String = "", ruleId: Long? = null) {
        db.purchases().setAside(
            com.chanuka.tally.data.db.SetAsideEntity(
                reason = reason, keptId = keptId, sourceKey = e.sourceKey, json = entityJson.encodeToString(PurchaseEntity.serializer(), e),
                atMillis = System.currentTimeMillis(), why = why, ruleId = ruleId,
            ),
        )
        db.purchases().delete(e)
    }

    val setAside: Flow<List<SetAside>> = db.purchases().observeSetAside()
        .map { l -> l.mapNotNull { s -> runCatching { SetAside(s.id, s.reason, s.keptId, entityJson.decodeFromString(PurchaseEntity.serializer(), s.json).toDomain(), s.why, s.atMillis) }.getOrNull() } }
        .flowOn(Dispatchers.Default)

    /** Puts a set-aside payment back. A joined one stays apart from then on: Tally won't join those two again. */
    suspend fun restore(id: Long): Unit = withContext(Dispatchers.Default) {
        val s = db.purchases().setAsideById(id) ?: return@withContext
        val e = entityJson.decodeFromString(PurchaseEntity.serializer(), s.json)
        if (s.reason in SNAPSHOTS) {
            // A change Tally or you made (a split, a fix, something learned): the payment goes back to how it was.
            db.purchases().deleteParts("split:${e.id}:")
            db.purchases().byId(e.id)?.let { db.purchases().delete(it) }
            db.purchases().unsetAside(s)
            db.purchases().insert(e)
            // You said it wasn't cash after all: Tally leaves it as you put it back.
            if (s.reason == "cash") prefsSp.edit().putStringSet(KEY_CASH_KEEP, prefsSp.getStringSet(KEY_CASH_KEEP, emptySet()).orEmpty() + e.sourceKey).apply()
            if (s.reason == "kind") prefsSp.edit().putStringSet(KEY_KIND_KEEP, prefsSp.getStringSet(KEY_KIND_KEEP, emptySet()).orEmpty() + e.sourceKey).apply()
            if (s.reason == "learned") db.purchases().byId(e.id)?.let { db.purchases().update(it.copy(needsCheck = true, checkReason = "You undid what Tally learned")) }
            afterNewPurchases()
            return@withContext
        }
        if (s.reason == "merged") {
            // The payment that holds it now: the one it was joined into, or whatever that one was joined into later.
            val holder = db.purchases().all().firstOrNull { k -> k.linkedKeys.orEmpty().split(",").any { it == e.sourceKey } }
                ?: s.keptId?.let { db.purchases().byId(it) }
            holder?.let { k ->
                val keys = k.linkedKeys.orEmpty().split(",").filter { it.isNotBlank() && it != e.sourceKey && it !in e.linkedKeys.orEmpty().split(",") }
                val remaining = k.smsEvidence?.split("\n\n")?.filterNot { it in e.smsEvidence.orEmpty().split("\n\n") }
                    ?.joinToString("\n\n")?.ifBlank { null }
                db.purchases().update(k.copy(linkedKeys = keys.joinToString(",").ifBlank { null },
                    smsEvidence = remaining, sources = if (remaining == null) k.sources.split(",").filterNot { it == "SMS" }.joinToString(",") else k.sources))
                keepBoth(k.toDomain(), e.toDomain())
            }
        }
        db.purchases().unsetAside(s)
        db.purchases().insert(e)
    }

    /** Deleting keeps the payment aside (so the email isn't read again and it can come back) instead of erasing it. */
    suspend fun deletePurchase(p: Purchase): Unit = withContext(Dispatchers.Default) {
        db.purchases().byId(p.id)?.let { setAside(it, "deleted", why = "You deleted it") }
    }

    // ---- Never count emails like this ----

    val blocks: Flow<List<com.chanuka.tally.data.db.EmailBlockEntity>> = db.purchases().observeBlocks()

    /** How a payment's email would be recognised by a "Never count" rule. */
    private fun blockOf(e: PurchaseEntity) = com.chanuka.tally.data.db.EmailBlockEntity(
        sender = e.sender, fromAddress = e.fromAddress, subjectShape = com.chanuka.tally.domain.Duplicates.subjectShape(e.summary),
        example = e.summary.take(120), createdMillis = System.currentTimeMillis(),
    )

    private fun matches(rule: com.chanuka.tally.data.db.EmailBlockEntity, sender: String, fromAddress: String?, subject: String): Boolean {
        val who = if (rule.fromAddress != null && fromAddress != null) rule.fromAddress.equals(fromAddress, true) else rule.sender.equals(sender, true)
        return who && rule.subjectShape == com.chanuka.tally.domain.Duplicates.subjectShape(subject)
    }

    /** True when a "Never count" rule covers this email. */
    suspend fun isBlocked(sender: String, fromAddress: String?, subject: String): Boolean =
        db.purchases().blocks().any { matches(it, sender, fromAddress, subject) }

    /** Other payments now in Tally that the same rule would cover, so the sheet can say how many go with it. */
    suspend fun likeThis(p: Purchase): Int = withContext(Dispatchers.Default) {
        val e = db.purchases().byId(p.id) ?: return@withContext 0
        val rule = blockOf(e)
        db.purchases().all().count { it.id != e.id && it.sourceKey.startsWith("gmail:") && matches(rule, it.sender, it.fromAddress, it.summary) }
    }

    /**
     * "Never count emails like this": removes this payment and every other one from the same sender with the same kind
     * of subject, and skips such emails from now on. Undoing the rule in Settings brings them all back.
     */
    suspend fun neverCount(p: Purchase): Int = withContext(Dispatchers.Default) {
        val e = db.purchases().byId(p.id) ?: return@withContext 0
        val rule = blockOf(e)
        val id = db.purchases().addBlock(rule)
        val saved = rule.copy(id = id)
        val hit = db.purchases().all().filter { it.sourceKey.startsWith("gmail:") && matches(saved, it.sender, it.fromAddress, it.summary) || it.id == e.id }
        hit.forEach { setAside(it, "blocked", why = "Never count emails like this", ruleId = id) }
        hit.size
    }

    /** Undoes a "Never count" rule and brings back what it removed. */
    suspend fun removeBlock(rule: com.chanuka.tally.data.db.EmailBlockEntity): Unit = withContext(Dispatchers.Default) {
        db.purchases().setAsideByRule(rule.id).forEach { s ->
            db.purchases().unsetAside(s)
            db.purchases().insert(entityJson.decodeFromString(PurchaseEntity.serializer(), s.json))
        }
        db.purchases().removeBlock(rule)
    }

    /** Saves new rows from Gmail, leaving out emails a "Never count" rule covers. */
    internal suspend fun insertNew(items: List<PurchaseEntity>): Int {
        if (!imports.email && items.any { it.sources == "Email" }) return 0
        val rules = db.purchases().blocks()
        val keep = if (rules.isEmpty()) items else items.filterNot { e -> rules.any { matches(it, e.sender, e.fromAddress, e.summary) } }
        val ids = db.purchases().insertAll(keep)
        ids.forEachIndexed { i, id -> if (id != -1L) runCatching { useLessons(keep[i].copy(id = id)) } }
        return ids.count { it != -1L }
    }

    // ---- Learning from your edits ----

    val lessons: Flow<List<com.chanuka.tally.data.db.LessonEntity>> = db.purchases().observeLessons()

    /** Keeps what you just taught Tally about a shop. */
    private suspend fun teach(merchant: String, change: (com.chanuka.tally.data.db.LessonEntity) -> com.chanuka.tally.data.db.LessonEntity) {
        val key = com.chanuka.tally.domain.Learning.keyOf(merchant)
        if (key.isBlank()) return
        val old = db.purchases().lesson(key) ?: com.chanuka.tally.data.db.LessonEntity(key = key, seenAs = merchant)
        db.purchases().saveLesson(change(old).copy(updatedMillis = System.currentTimeMillis()))
    }

    suspend fun forgetLesson(key: String) { db.purchases().forgetLesson(key) }

    /** The lessons for a shop: its own, and those for the name you renamed it to. */
    private suspend fun lessonFor(merchant: String): com.chanuka.tally.data.db.LessonEntity? {
        val first = db.purchases().lesson(com.chanuka.tally.domain.Learning.keyOf(merchant)) ?: return null
        val renamed = first.merchant?.let { db.purchases().lesson(com.chanuka.tally.domain.Learning.keyOf(it)) }?.takeIf { it.key != first.key } ?: return first
        return first.copy(
            category = first.category ?: renamed.category, company = first.company ?: renamed.company,
            accountId = first.accountId ?: renamed.accountId, note = first.note ?: renamed.note,
            split = first.split ?: renamed.split, splitTotal = first.splitTotal ?: renamed.splitTotal,
        )
    }

    /** Uses what Tally learned on a payment it just found. The payment as found is kept, so Undo puts it back. */
    private suspend fun useLessons(e: PurchaseEntity) {
        if (e.kind != "spend" || e.isWithdrawal || !e.sourceKey.startsWith("gmail:")) return
        val l = lessonFor(e.merchant) ?: return
        val parts = com.chanuka.tally.domain.Learning.decode(l.split)
        val accountOk = l.accountId?.let { id -> money.accounts().any { it.id == id } } == true
        val changed = e.copy(
            merchant = l.merchant ?: e.merchant,
            category = l.category?.takeIf { category(it) != Category.Other || it == Category.Other.name } ?: e.category,
            company = l.company ?: e.company,
            accountId = if (accountOk) l.accountId else e.accountId,
            note = e.note ?: l.note,
        )
        val splitFits = parts.isNotEmpty() && com.chanuka.tally.domain.Learning.splitFits(l.splitTotal, e.amount)
        if (changed == e && !splitFits && parts.isEmpty()) return
        snapshot(e, "learned", "Learned from your edit")
        if (parts.isNotEmpty() && !splitFits) {
            // Far from the bill the split was taught on: Tally asks instead of guessing.
            db.purchases().update(changed.copy(needsCheck = true, checkReason = "This is a different amount from the split you taught Tally"))
        } else {
            db.purchases().update(changed)
            if (splitFits) {
                val amounts = com.chanuka.tally.domain.Learning.amountsFor(e.amount, parts)
                writeSplit(changed, parts.mapIndexed { i, pt -> Triple(pt.category, amounts[i], pt.company) })
            }
        }
        db.purchases().saveLesson(l.copy(uses = l.uses + 1))
    }

    /** What you taught Tally about this email's shop, in words for DeepSeek. */
    private suspend fun hintsFor(email: com.chanuka.tally.domain.parse.EmailIn): List<String> {
        val name = com.chanuka.tally.domain.parse.ReceiptParsers.senderName(email.from)
        val all = db.purchases().lessons()
        val text = (email.subject + " " + email.text.take(600)).lowercase()
        return all.filter { l -> l.key.isNotBlank() && (text.contains(l.key) || name.lowercase().contains(l.key)) }.take(5).map { l ->
            listOfNotNull(
                "\"${l.seenAs}\"",
                l.merchant?.let { "is called $it" },
                l.category?.let { "goes in ${category(it).label}" },
                l.company?.let { if (it) "is a company payment" else "is personal" },
            ).joinToString(" ")
        }
    }

    // ---- One-time fixes for payments saved by older versions ----

    /**
     * CBQ's alerts were sometimes read wrongly before 1.5.0: the balance was taken as the payment ("Updated balance QAR 962.04"
     * on a CAD 1.50 payment). Each saved CBQ alert is read again once; a payment that changes keeps its old version, so Undo
     * puts it back.
     */
    private suspend fun fixBankAmountsOnce(client: com.chanuka.tally.data.gmail.MailSource) {
        if (prefsSp.getBoolean(KEY_BANK_FIXED, false)) return
        val rows = db.purchases().all().filter { e ->
            e.sourceKey.startsWith("gmail:") && !e.sourceKey.endsWith(":fee") &&
                com.chanuka.tally.domain.Duplicates.bankName("${e.sender} ${e.fromAddress.orEmpty()} ${e.summary}") == "CBQ"
        }.take(800)
        for (e in rows) {
            val email = runCatching { client.fetch(e.sourceKey.removePrefix("gmail:")) }.getOrElse { ex ->
                if (ex is kotlinx.coroutines.CancellationException || ex is com.chanuka.tally.data.gmail.GmailSlowDownException) throw ex
                null
            } ?: continue
            val r = com.chanuka.tally.domain.parse.ReceiptParsers.parse(email) ?: continue
            val wrongAmount = kotlin.math.abs(r.amount - e.amount) > 0.011 || r.currency != e.currency
            val becameCash = r.isWithdrawal && !e.isWithdrawal
            if (!wrongAmount && !becameCash && e.balanceAfter != null) continue
            if (wrongAmount || becameCash) snapshot(e, "corrected", "Tally read the amount again")
            db.purchases().update(e.copy(
                amount = r.amount, currency = r.currency, amountQar = Currency.toQar(r.amount, r.currency, rates.value),
                balanceAfter = r.balance, isWithdrawal = r.isWithdrawal || e.isWithdrawal,
                merchant = if (becameCash) "ATM withdrawal" else e.merchant,
                category = if (becameCash) Category.Other.name else e.category,
            ))
        }
        prefsSp.edit().putBoolean(KEY_BANK_FIXED, true).apply()
        afterNewPurchases()
    }

    /**
     * Uber is counted only from CBQ's card alert, never from Uber's own emails. Saved card names like "Ubr* Pending" become
     * "Uber" in Transport with its logo. An Uber email joined to its CBQ alert gives way to the alert; one with no alert is
     * kept, marked for you to check. Runs once; every change can be undone.
     */
    private suspend fun uberOnce() {
        if (prefsSp.getBoolean(KEY_UBER_FIXED, false)) return
        // Card names Tally can now name properly.
        db.purchases().all().filter { it.kind == "spend" && com.chanuka.tally.domain.CardNames.looksRaw(it.merchant) }.forEach { e ->
            val k = com.chanuka.tally.domain.CardNames.of(e.merchant) ?: return@forEach
            db.purchases().update(e.copy(merchant = k.name, domain = e.domain ?: k.domain,
                category = if (e.category == Category.Other.name) k.category.name else e.category))
        }
        val fromUber = { e: PurchaseEntity -> com.chanuka.tally.data.sync.GmailSync.fromUber(e.fromAddress.orEmpty()) }
        val aside = db.purchases().observeSetAside().first()
        for (u in db.purchases().all().filter { it.kind == "spend" && fromUber(it) }) {
            // Joined before with its CBQ alert kept aside: the alert comes back and the Uber email goes aside instead.
            val linked = u.linkedKeys.orEmpty().split(",").filter { it.isNotBlank() }
            val alert = aside.firstOrNull { it.reason == "merged" && it.sourceKey in linked }
            if (alert != null) {
                restore(alert.id)
                val bank = db.purchases().all().firstOrNull { it.sourceKey == alert.sourceKey }
                val uber = db.purchases().byId(u.id)
                if (bank != null && uber != null) {
                    val k = com.chanuka.tally.domain.CardNames.of(bank.merchant)
                    db.purchases().update(bank.copy(merchant = k?.name ?: "Uber", domain = bank.domain ?: "uber.com",
                        category = if (bank.category == Category.Other.name) Category.Transport.name else bank.category))
                    merge(db.purchases().byId(bank.id)!!.toDomain(), uber.toDomain(), "Uber counts from your CBQ alert")
                }
                continue
            }
            // A CBQ alert for the same ride, not joined yet.
            val twin = db.purchases().all().firstOrNull { b ->
                b.id != u.id && b.kind == "spend" && !fromUber(b) && kotlin.math.abs(b.amount - u.amount) < 0.011 && b.currency == u.currency &&
                    kotlin.math.abs(b.epochDay - u.epochDay) <= 2 && com.chanuka.tally.domain.CardNames.of(b.merchant)?.name?.startsWith("Uber") == true
            }
            if (twin != null) { merge(twin.toDomain(), u.toDomain(), "Uber counts from your CBQ alert"); continue }
            db.purchases().update(u.copy(needsCheck = true, checkReason = "Uber payments count from your CBQ alerts, and Tally found none for this one"))
        }
        prefsSp.edit().putBoolean(KEY_UBER_FIXED, true).apply()
    }

    /** Card payments at an ATM-like place (like "City Exchange Najma") are cash taken out, not spending. */
    private suspend fun cashPlaces() {
        val keep = prefsSp.getStringSet(KEY_CASH_KEEP, emptySet()).orEmpty()
        db.purchases().all().filter { e ->
            e.kind == "spend" && !e.isWithdrawal && e.amount > 0 && e.sources.contains("Email") && e.sourceKey !in keep &&
                com.chanuka.tally.domain.parse.ReceiptParsers.cashPlaces.containsMatchIn(e.merchant)
        }.forEach { e ->
            snapshot(e, "cash", "It was cash from an ATM")
            db.purchases().update(e.copy(isWithdrawal = true, category = Category.Other.name, merchant = "ATM withdrawal",
                note = listOfNotNull(e.note, "At ${e.merchant}").joinToString(" · ")))
        }
    }

    /**
     * Money that was saved the wrong way round: "Hasitha paid you" (money a friend paid you back) becomes money in, and a
     * card payment at an exchange company (like Unimoni) becomes money sent home, never spending. Each change can be undone.
     */
    private suspend fun rightWay() {
        val keep = prefsSp.getStringSet(KEY_KIND_KEEP, emptySet()).orEmpty()
        for (e in db.purchases().all()) {
            if (e.kind != "spend" || e.isWithdrawal || e.amount <= 0 || !e.sources.contains("Email") || e.sourceKey in keep) continue
            val paid = com.chanuka.tally.domain.parse.ReceiptParsers.paidYou.find(e.summary)
            when {
                paid != null -> {
                    snapshot(e, "kind", "Someone paid you: it's money in")
                    db.purchases().update(e.copy(kind = "in", category = Category.Other.name, needsCheck = false, checkReason = null,
                        merchant = paid.groupValues[1].trim().ifBlank { e.merchant }, summary = DECIDED + e.summary.removePrefix(DECIDED)))
                }
                com.chanuka.tally.domain.parse.ReceiptParsers.isRemittance(e.merchant) -> {
                    snapshot(e, "kind", "Money sent home through an exchange")
                    db.purchases().update(e.copy(kind = "out", category = Category.Other.name, needsCheck = false, checkReason = null))
                }
            }
        }
    }

    /**
     * Cash withdrawals that were really money sent home: a CBQ card used at an exchange company (like Unimoni) was taken
     * for cash before. Tally reads those emails again once; each one it changes can be undone.
     */
    private suspend fun remitOnce(client: com.chanuka.tally.data.gmail.MailSource) {
        if (prefsSp.getBoolean(KEY_REMIT_FIXED, false)) return
        val keep = prefsSp.getStringSet(KEY_KIND_KEEP, emptySet()).orEmpty()
        val all = db.purchases().all()
        val rows = all.filter { e ->
            e.isWithdrawal && e.kind == "spend" && e.sourceKey.startsWith("gmail:") && e.sourceKey !in keep &&
                com.chanuka.tally.domain.Duplicates.bankName("${e.sender} ${e.fromAddress.orEmpty()} ${e.summary}") == "CBQ"
        }.take(300)
        for (e in rows) {
            val email = runCatching { client.fetch(e.sourceKey.removePrefix("gmail:")) }.getOrElse { ex ->
                if (ex is kotlinx.coroutines.CancellationException || ex is com.chanuka.tally.data.gmail.GmailSlowDownException) throw ex
                null
            } ?: continue
            val r = com.chanuka.tally.domain.parse.ReceiptParsers.parse(email) ?: continue
            if (r.direction != com.chanuka.tally.domain.parse.Direction.Sent) continue
            // Cash you already split into what you spent stays as it is; Tally asks you instead.
            if (all.any { it.sourceKey.startsWith("split:${e.id}:") }) {
                db.purchases().update(e.copy(needsCheck = true, checkReason = "This looks like money sent home through ${r.merchant}, not cash"))
                continue
            }
            snapshot(e, "kind", "Money sent home through ${r.merchant}, not cash")
            db.purchases().update(e.copy(kind = "out", isWithdrawal = false, merchant = r.merchant, category = Category.Other.name,
                needsCheck = false, checkReason = null, note = e.note?.split(" · ")?.filterNot { it.startsWith("At ") }?.joinToString(" · ")?.ifBlank { null }))
        }
        prefsSp.edit().putBoolean(KEY_REMIT_FIXED, true).apply()
    }

    /**
     * You said where money that left an account went: Tally adds it arriving in [to], at the day's rate (change the amount
     * if your bank shows another), and joins the two so neither is spending or income.
     */
    suspend fun sentTo(p: Purchase, to: Account): Unit = withContext(Dispatchers.Default) {
        val out = db.purchases().byId(p.id) ?: return@withContext
        val got = com.chanuka.tally.domain.Money.convert(out.amount, out.currency, to.currency, rates.value)
        val accounts = money.accounts().map { it.toDomain() }
        val from = com.chanuka.tally.domain.Money.accountOf(out.toDomain(), accounts)?.name ?: com.chanuka.tally.domain.parse.ReceiptParsers.senderName(out.sender)
        db.purchases().update(out.copy(transferId = out.id, merchant = "Transfer to ${to.name}", needsCheck = false, checkReason = null,
            summary = DECIDED + out.summary.removePrefix(DECIDED)))
        if (!db.purchases().isKnown("sent:${out.id}")) db.purchases().insert(out.copy(
            id = 0, sourceKey = "sent:${out.id}", kind = "in", merchant = "Transfer from $from", amount = got, currency = to.currency,
            amountQar = Currency.toQar(got, to.currency, rates.value), accountId = to.id, transferId = out.id, cardLast4 = null,
            sources = "Manual", sender = "Added by you", smsEvidence = null, needsCheck = false, linkedKeys = null, balanceAfter = null, checkReason = null,
            note = "Amount at the day's rate. Change it if your bank shows another.", company = to.company,
        ))
    }

    /**
     * Changes a payment's name, amount, currency and date, and which way the money went: minus is money out, plus is
     * money in. A payment you make plus is money received (or a refund, if it already was one).
     */
    suspend fun editPayment(p: Purchase, merchant: String, amount: Double, currency: String, date: LocalDate, moneyIn: Boolean): Unit = withContext(Dispatchers.Default) {
        val e = db.purchases().byId(p.id) ?: throw java.io.IOException("That payment isn't in Tally any more")
        val size = kotlin.math.abs(amount)
        if (size <= 0) throw java.io.IOException("Type an amount above 0")
        val wasRefund = e.kind == "spend" && e.amount < 0
        val x = when {
            e.isWithdrawal || e.transferId != null -> e.copy(amount = size)
            moneyIn && wasRefund -> e.copy(amount = -size)
            moneyIn && e.kind == "spend" -> e.copy(kind = "in", amount = size, category = Category.Other.name, summary = DECIDED + e.summary.removePrefix(DECIDED))
            moneyIn -> e.copy(amount = size)
            e.kind == "in" -> e.copy(kind = "spend", amount = size, incomeId = null, summary = DECIDED + e.summary.removePrefix(DECIDED))
            else -> e.copy(amount = size)
        }
        val signed = x.amount
        if (x.kind != e.kind && e.sources.contains("Email")) prefsSp.edit().putStringSet(KEY_KIND_KEEP, prefsSp.getStringSet(KEY_KIND_KEEP, emptySet()).orEmpty() + e.sourceKey).apply()
        db.purchases().update(x.copy(
            merchant = merchant.trim().ifBlank { e.merchant }, currency = currency,
            amountQar = Currency.toQar(signed, currency, rates.value), epochDay = date.toEpochDay(), needsCheck = false, checkReason = null,
        ))
        if (e.kind == "spend" && x.kind == "spend" && merchant.trim().isNotBlank() && merchant.trim() != e.merchant) teach(e.merchant) { it.copy(merchant = merchant.trim()) }
        afterNewPurchases()
    }

    // ---- Accounts: chosen by hand, main accounts, and the bank's own balance ----

    /** Puts a payment on an account by hand, or on none ([com.chanuka.tally.domain.NO_ACCOUNT]); null lets Tally choose again. */
    suspend fun setAccount(p: Purchase, accountId: Long?): Unit = withContext(Dispatchers.Default) {
        db.purchases().byId(p.id)?.let { db.purchases().update(it.copy(accountId = accountId)) }
        if (accountId != null && accountId != com.chanuka.tally.domain.NO_ACCOUNT && p.kind == com.chanuka.tally.domain.MoveKind.Spend)
            teach(p.merchant) { it.copy(accountId = accountId) }
    }

    /** Makes an account the main one for its money (LKR, or QAR and USD), on its side; the others stop being main. */
    suspend fun setPrimary(a: Account, primary: Boolean): Unit = withContext(Dispatchers.Default) {
        val all = money.accounts().map { it.toDomain() }
        if (primary) all.filter { it.id != a.id && it.primary && it.zone == a.zone && it.company == a.company }
            .forEach { money.saveAccount(it.copy(primary = false).toEntity()) }
        money.saveAccount(a.copy(primary = primary).toEntity())
    }

    /** Tally's balance for an account today, from what's saved now. */
    suspend fun balanceOf(accountId: Long, until: java.time.LocalDateTime? = null): Double? = withContext(Dispatchers.Default) {
        val every = money.accounts().map { it.toDomain() }
        val a = every.firstOrNull { it.id == accountId } ?: return@withContext null
        com.chanuka.tally.domain.Money.balance(
            a, db.purchases().all().map { it.toDomain() }, money.incomes().map { it.toDomain() }, rates.value,
            until?.toLocalDate() ?: LocalDate.now(), every, until, money.deposits().map { it.toDomain() },
        )
    }

    /** Makes Tally's balance for an account [real] (what the bank shows), by moving its starting balance. */
    suspend fun correctBalance(accountId: Long, real: Double, until: java.time.LocalDateTime? = null): Unit = withContext(Dispatchers.Default) {
        val now = money.accounts().firstOrNull { it.id == accountId } ?: return@withContext
        val has = balanceOf(accountId, until) ?: return@withContext
        money.saveAccount(now.copy(openingBalance = now.openingBalance + (real - has)))
    }

    // ---- A payment's own email ----

    /** The email a payment came from, read again from Gmail (Tally keeps only the subject), and your Gmail address. */
    suspend fun sourceEmail(p: Purchase): kotlin.Pair<com.chanuka.tally.domain.parse.EmailIn, String?>? = withContext(Dispatchers.IO) {
        if (!imports.email) return@withContext null
        val id = p.gmailId?.substringBefore(":") ?: return@withContext null
        val token = (runCatching { GoogleAuth.authorize(context) }.getOrNull() as? GoogleAuth.Result.Token)?.accessToken ?: return@withContext null
        val client = GmailClient(token, allowed = { imports.email })
        val mail = runCatching { client.fetch(id) }.getOrNull() ?: return@withContext null
        val me = prefsSp.getString(KEY_GMAIL_ADDRESS, null) ?: client.address()?.also { prefsSp.edit().putString(KEY_GMAIL_ADDRESS, it).apply() }
        mail to me
    }

    // ---- Subscriptions ----

    /** Makes a payment a subscription: it shows under Subscriptions, renewing on its cycle from this payment's date. */
    suspend fun makeSubscription(p: Purchase, cycle: String): Unit = withContext(Dispatchers.Default) {
        val next = when (cycle) { "Weekly" -> p.date.plusWeeks(1); "Yearly" -> p.date.plusYears(1); else -> p.date.plusMonths(1) }
        var d = next
        val today = LocalDate.now()
        while (d.isBefore(today)) d = when (cycle) { "Weekly" -> d.plusWeeks(1); "Yearly" -> d.plusYears(1); else -> d.plusMonths(1) }
        val existing = money.subscriptions().firstOrNull { merchantKey(it.name) == merchantKey(p.merchant) && it.company == p.company }
        money.saveSubscription(
            (existing ?: com.chanuka.tally.data.db.SubscriptionEntity(
                name = p.merchant, domain = p.domain, category = com.chanuka.tally.domain.Category.Subscriptions.name, amount = p.originalAmount,
                currency = p.currency, cycle = cycle, nextRenewalEpochDay = d.toEpochDay(), active = true, autoDetected = false, company = p.company,
            )).copy(amount = p.originalAmount, currency = p.currency, cycle = cycle, nextRenewalEpochDay = d.toEpochDay(), active = true),
        )
        // The payment and the next ones from this merchant count as subscriptions.
        db.purchases().byId(p.id)?.let { db.purchases().update(it.copy(category = com.chanuka.tally.domain.Category.Subscriptions.name)) }
        money.saveRule(com.chanuka.tally.data.db.MerchantRuleEntity(merchantKey(p.merchant), com.chanuka.tally.domain.Category.Subscriptions.name, p.domain))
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

    internal suspend fun knownSms(key: String) = db.purchases().isKnown(key)

    internal suspend fun saveSms(key: String, sender: String, body: String, millis: Long,
        r: com.chanuka.tally.domain.parse.ParsedReceipt, session: String): Boolean {
        val at = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault())
        val kind = when (r.direction) {
            com.chanuka.tally.domain.parse.Direction.Received -> "in"
            com.chanuka.tally.domain.parse.Direction.Sent -> "out"
            else -> "spend"
        }
        val amount = if (r.refund) -r.amount else r.amount
        val rule = money.rules().firstOrNull { it.merchantKey == merchantKey(r.merchant) }
        val row = PurchaseEntity(
            sourceKey = key, merchant = r.merchant, category = rule?.category ?: r.category.name,
            amount = amount, currency = r.currency, amountQar = Currency.toQar(amount, r.currency, rates.value),
            epochDay = at.toLocalDate().toEpochDay(), minuteOfDay = at.hour * 60 + at.minute,
            sources = "SMS", sender = sender, summary = "Bank SMS", cardLast4 = r.cardLast4,
            isWithdrawal = r.isWithdrawal, needsCheck = !r.confident, kind = kind,
            checkReason = if (!r.confident) "Check the exchange rate" else null,
            balanceAfter = r.balance, smsEvidence = "$sender · ${at.toLocalDate()} ${at.toLocalTime().withSecond(0).withNano(0)}\n$body",
        )
        val rows = mutableListOf(row)
        if (kind == "out") r.fee?.let { fee ->
            rows += row.copy(sourceKey = "$key:fee", merchant = "Transfer charge", category = Category.Fees.name,
                amount = fee, amountQar = Currency.toQar(fee, r.currency, rates.value), kind = "spend")
        }
        if (knownSms(key) || !imports.accepts(sender, session)) return false
        val ids = db.purchases().insertAll(rows)
        if (ids.first() == -1L) return false
        ids.forEachIndexed { i, id -> if (id != -1L) runCatching { useLessons(rows[i].copy(id = id)) } }
        afterNewPurchases()
        listeners.forEach { it(ids.count { id -> id != -1L }) }
        return true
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
     * Finds one purchase saved more than once, from any source, in all your payments (so older copies are cleaned up too).
     * Sure ones are joined at once (and can be restored); unsure ones wait for you in Find duplicates.
     */
    suspend fun dedupe(): Unit = withContext(Dispatchers.Default) {
        val all = db.purchases().all().map { it.toDomain() }
        val pairs = com.chanuka.tally.domain.Duplicates.find(all, _ignoredPairs.value)
        for (pr in pairs.filter { it.level == com.chanuka.tally.domain.Duplicates.Level.Sure }) merge(pr.keep, pr.drop, pr.why)
    }

    /** Once after an update: joins copies already saved before Tally could catch them, so old months are right too. */
    suspend fun cleanUpOnce(): Unit = withContext(Dispatchers.Default) {
        uberOnce()
        cashPlaces()
        linkRefunds()
        if (prefsSp.getBoolean(KEY_CLEANED, false)) return@withContext
        dedupe()
        prefsSp.edit().putBoolean(KEY_CLEANED, true).apply()
    }

    /**
     * Links each refund to the payment it gives money back for: the same shop, at least as much, up to 90 days before.
     * The refund takes that payment's category, side and account, so the money goes back where it came from.
     */
    private suspend fun linkRefunds() {
        val all = db.purchases().all()
        val refunds = all.filter { it.kind == "spend" && it.amount < 0 && it.note?.contains("Refund for") != true }
        if (refunds.isEmpty()) return
        val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM")
        for (r in refunds) {
            val back = -r.amount
            val key = merchantKey(r.merchant)
            val original = all.filter { o ->
                o.kind == "spend" && o.amount > 0 && !o.isWithdrawal && o.currency == r.currency && o.amount + 0.011 >= back &&
                    o.epochDay in (r.epochDay - 90)..r.epochDay &&
                    (merchantKey(o.merchant) == key || (r.cardLast4 != null && o.cardLast4 == r.cardLast4 && kotlin.math.abs(o.amount - back) < 0.011))
            }.maxByOrNull { o -> (if (kotlin.math.abs(o.amount - back) < 0.011) 1000 else 0) + o.epochDay - r.epochDay } ?: continue
            db.purchases().update(r.copy(
                merchant = if (r.merchant == "Refund") original.merchant else r.merchant,
                category = original.category, company = original.company, accountId = r.accountId ?: original.accountId,
                domain = r.domain ?: original.domain,
                note = listOfNotNull(r.note, "Refund for the payment on ${java.time.LocalDate.ofEpochDay(original.epochDay).format(fmt)}").joinToString(" · "),
            ))
        }
    }

    private val _aiSays = MutableStateFlow(loadAiSays())
    /** DeepSeek's view on pairs that may be one payment: true when it thinks they're the same. Tally still asks you. */
    val aiSays: StateFlow<Map<String, Boolean>> = _aiSays.asStateFlow()

    private fun loadAiSays(): Map<String, Boolean> = prefsSp.getStringSet(KEY_AI_SAYS, emptySet()).orEmpty()
        .mapNotNull { e -> e.substringBeforeLast("=").takeIf { it.isNotBlank() }?.let { it to (e.substringAfterLast("=") == "1") } }.toMap()

    /** Asks DeepSeek about each unsure pair once (at most 20 at a time), to say on the card which ones look like one payment. */
    private suspend fun judgeDuplicates() {
        if (!prefs.value.smartMatch) return
        val ai = assistant() ?: return
        val known = _aiSays.value
        val pairs = com.chanuka.tally.domain.Duplicates.find(db.purchases().all().map { it.toDomain() }, _ignoredPairs.value)
            .filter { it.level == com.chanuka.tally.domain.Duplicates.Level.Maybe && it.key !in known }.take(20)
        if (pairs.isEmpty()) return
        val now = known.toMutableMap()
        for (pr in pairs) {
            val a = pr.keep; val b = pr.drop
            val hours = kotlin.math.abs(java.time.Duration.between(a.date.atTime(a.time), b.date.atTime(b.time)).toMinutes()) / 60.0
            val same = runCatching {
                ai.samePayment("${a.merchant} (${a.sender}: ${a.summary.take(80)})", a.amount, "${b.merchant} (${b.sender}: ${b.summary.take(80)})", b.amount, hours)
            }.getOrNull() ?: break
            now[pr.key] = same
        }
        _aiSays.value = now
        prefsSp.edit().putStringSet(KEY_AI_SAYS, now.entries.toList().takeLast(600).map { "${it.key}=${if (it.value) 1 else 0}" }.toSet()).apply()
    }

    /** Pairs that may be one purchase, for you to merge or keep both. */
    suspend fun possibleDuplicates(): List<com.chanuka.tally.domain.Duplicates.Pair> = withContext(Dispatchers.Default) {
        com.chanuka.tally.domain.Duplicates.find(db.purchases().all().map { it.toDomain() }, _ignoredPairs.value)
            .filter { it.level == com.chanuka.tally.domain.Duplicates.Level.Maybe }
    }

    // ---- Daily check ----

    private fun sentAlerts(): Set<String> = prefsSp.getStringSet(KEY_SENT, emptySet()).orEmpty()

    /** Budget, renewal and deposit alerts not sent yet. Marks them as sent. */
    suspend fun newAlerts(onlyKind: String? = null): List<com.chanuka.tally.domain.Alert> {
        val purchases = spendsOf(Book.Personal)
        val budgets = money.budgets().filterNot { it.category.startsWith(COMPANY_BUDGET) }.associate { category(it.category) to it.monthlyLimit }
        val subs = money.subscriptions().map { it.toDomain(rates.value) }
        val deposits = money.deposits().map { it.toDomain() }
        val today = LocalDate.now()
        val all = com.chanuka.tally.domain.Alerts.budgets(purchases, budgets, YearMonth.now()) +
            com.chanuka.tally.domain.Alerts.renewals(subs, today) +
            com.chanuka.tally.domain.Alerts.deposits(deposits, today) +
            com.chanuka.tally.domain.Alerts.bills(money.bills().map { it.toDomain() }, today)
        val sent = sentAlerts()
        val fresh = all.filter { it.key !in sent && (onlyKind == null || it.kind == onlyKind) }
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

    // A monthly amount to save, for each side, kept in QAR.
    private val _monthly = MutableStateFlow(Book.entries.associateWith { b -> prefsSp.getLong(KEY_MONTHLY_GOAL + "_" + b.name, -1L).takeIf { it != -1L }?.let { Double.fromBits(it) } })
    val monthlyGoals: StateFlow<Map<Book, Double?>> = _monthly.asStateFlow()

    /** Sets how much to save each month on one side, or removes it with null. */
    fun setMonthlyGoal(book: Book, qar: Double?) {
        val k = KEY_MONTHLY_GOAL + "_" + book.name
        if (qar == null || qar <= 0) prefsSp.edit().remove(k).apply() else prefsSp.edit().putLong(k, qar.toRawBits()).apply()
        _monthly.value = _monthly.value + (book to qar?.takeIf { it > 0 })
    }

    fun setMainCurrency(code: String) {
        prefsStore.update { it.copy(mainCurrency = code.trim().uppercase()) }
        com.chanuka.tally.domain.Display.set(code, rates.value)
    }

    // ---- The chat ----

    /** The DeepSeek chat. It belongs to the app, so leaving the screen doesn't lose it. */
    private val chats = java.util.concurrent.ConcurrentHashMap<Book, com.chanuka.tally.data.chat.ChatEngine>()
    /** Each side has its own chat, so a company question never mixes with your own money. */
    fun chatFor(b: Book): com.chanuka.tally.data.chat.ChatEngine = chats.getOrPut(b) {
        com.chanuka.tally.data.chat.ChatEngine({ chatApiForTests ?: secrets.get(SecretBox.DEEPSEEK_KEY)?.let { DeepSeekApi(it) } }, ChatSource(b))
    }
    /** The chat of the side the app shows now. */
    val chat: com.chanuka.tally.data.chat.ChatEngine get() = chatFor(_book.value)

    /** Emulator tests answer the chat with DeepSeek's real answer format, without the internet. */
    @Volatile internal var chatApiForTests: com.chanuka.tally.data.ai.ToolChatApi? = null
    internal fun aiReadyForTests() { _ai.value = AiState.Ready }

    /** Runs a chat message in the app's own scope, so it finishes even if the screen closes. */
    fun chatSend(text: String, jpegs: List<ByteArray> = emptyList(), files: List<String> = emptyList()) { val c = chat; scope.launch { c.send(text, jpegs, files) } }
    fun chatRetry() { val c = chat; scope.launch { c.retry() } }

    private inner class ChatSource(override val book: Book) : com.chanuka.tally.data.chat.ChatData {
        override fun today(): LocalDate = LocalDate.now()
        override val mainCurrency: String get() = prefs.value.mainCurrency
        override val companyName: String get() = _company.value.shownName
        override fun qarPer(currency: String): Double = Currency.toQar(1.0, currency, rates.value)
        private suspend fun rows() = db.purchases().all().map { it.toDomain() }
        override suspend fun purchases() = purchasesOf(book)
        override suspend fun purchasesOf(b: Book) = com.chanuka.tally.domain.Moves.spending(rows(), b)
        override suspend fun moves() = rows().filter { it.kind != com.chanuka.tally.domain.MoveKind.Spend && it.book == book }
        override suspend fun budgets() = allBudgets.first()[book].orEmpty()
        override suspend fun subscriptions() = money.subscriptions().filter { it.company == (book == Book.Company) }.map { it.toDomain(rates.value) }
        override suspend fun accounts(): List<Pair<Account, Double>> {
            val all = rows(); val inc = money.incomes().map { it.toDomain() }
            val every = money.accounts().map { it.toDomain() }
            return every.filter { it.company == (book == Book.Company) }
                .map { it to com.chanuka.tally.domain.Money.balance(it, all, inc, rates.value, accounts = every, deposits = money.deposits().map { d -> d.toDomain() }) }
        }
        override suspend fun deposits() = if (book == Book.Personal) money.deposits().map { it.toDomain() } else emptyList()
        override suspend fun addDeposit(d: com.chanuka.tally.domain.Deposit) = this@TallyRepository.saveDeposit(d)
        override suspend fun monthlyGoal() = _monthly.value[book]
        override suspend fun setMonthlyGoal(qar: Double?) = this@TallyRepository.setMonthlyGoal(book, qar)
        override suspend fun incomes() = money.incomes().map { it.toDomain() }.filter { it.company == (book == Book.Company) }
        override suspend fun goal() = if (book == Book.Personal) _goal.value else null
        override suspend fun bills() = money.bills().map { it.toDomain() }.filter { it.company == (book == Book.Company) }
        override suspend fun addPayment(merchant: String, amount: Double, currency: String, category: Category, date: LocalDate, note: String?) =
            addManual(merchant, amount, currency, category, date, note, null, company = book == Book.Company)
        override suspend fun updatePayment(p: Purchase, merchant: String, amount: Double, currency: String, category: Category, date: LocalDate) =
            updatePurchase(p, merchant, amount, currency, category, date)
        override suspend fun deletePayment(p: Purchase) = deletePurchase(p)
        override suspend fun splitPayment(p: Purchase, parts: List<Pair<Category, Double>>) = splitPurchase(p, parts)
        override suspend fun setBudget(category: Category, limitQar: Double?) { this@TallyRepository.setBudget(category, limitQar, book) }
        override suspend fun setGoal(goal: com.chanuka.tally.domain.SavingsGoal?) = this@TallyRepository.setGoal(goal)
        override suspend fun setMainCurrency(code: String) = this@TallyRepository.setMainCurrency(code)
        override suspend fun moveToBook(p: Purchase, company: Boolean, always: Boolean) = this@TallyRepository.moveToBook(p, company, always)
        override suspend fun setNote(p: Purchase, note: String?) = this@TallyRepository.setNote(p, note)
        override suspend fun addCategory(label: String): Category? =
            this@TallyRepository.addCategory(label, Category.palette[Category.entries.count { it.custom } % Category.palette.size])
        override suspend fun renameCategory(c: Category, label: String): Boolean = editCategory(c, label, c.argb)
        override suspend fun removeCategory(c: Category) { this@TallyRepository.removeCategory(c) }
        override suspend fun moveMerchant(merchant: String, to: Category): Int = withContext(Dispatchers.Default) {
            val n = db.purchases().recategorize(merchant, to.name)
            money.saveRule(com.chanuka.tally.data.db.MerchantRuleEntity(merchantKey(merchant), to.name))
            n
        }
        override suspend fun addBill(b: com.chanuka.tally.domain.Bill) = saveBill(b.copy(company = book == Book.Company))
        override suspend fun checkEmail(): String {
            if (!imports.email) return "Email imports are off. Choose Email in Transaction sources first."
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
            if (!imports.email) return "Email imports are off. Choose Email in Transaction sources first."
            if (!isConnected()) return "Gmail isn't connected yet. The user can connect it in Settings."
            if (_scan.value?.running == true) return "A scan of older emails is already running"
            scanRange(from, to)
            return "Started reading payment emails from $from to $to. It runs in the background; the payments show up as they are found."
        }
    }

    // ---- Budgets, accounts, deposits, income, subscriptions ----

    suspend fun setBudget(c: Category, limit: Double?, book: Book = Book.Personal) {
        val key = if (book == Book.Company) COMPANY_BUDGET + c.name else c.name
        if (limit == null || limit <= 0) money.deleteBudget(key) else money.saveBudget(BudgetEntity(key, limit))
    }

    // ---- Bills ----

    suspend fun saveBill(b: com.chanuka.tally.domain.Bill) { money.saveBill(b.toEntity()) }
    suspend fun deleteBill(b: com.chanuka.tally.domain.Bill) { money.deleteBill(b.toEntity()) }
    /** Marks a bill paid: a repeating one moves to its next due day, a one-off one goes. */
    suspend fun billPaid(b: com.chanuka.tally.domain.Bill) {
        val next = b.next()
        if (next == null) deleteBill(b) else saveBill(b.copy(due = next))
    }

    /** Saves an account and returns its id. */
    suspend fun saveAccount(a: Account): Long {
        val before = money.accounts().firstOrNull { it.id == a.id }
        val id = money.saveAccount(a.toEntity()).takeIf { it > 0 } ?: a.id
        // Turning an account into a company account (or back) moves its payments with it.
        if (before != null && before.company != a.company) db.purchases().setCompanyForAccount(a.id, a.company)
        if (before == null && id > 0) reconcileMoves()
        return id
    }
    suspend fun deleteAccount(a: Account) { if (a.kind != AccountKind.Cash) money.deleteAccount(a.toEntity()) }
    suspend fun saveDeposit(d: Deposit) { money.saveDeposit(d.toEntity()) }
    suspend fun deleteDeposit(d: Deposit) { money.deleteDeposit(d.toEntity()) }
    suspend fun saveIncome(i: Income) { money.saveIncome(i.toEntity()); reconcileMoves() }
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
        val rows = db.purchases().all().map { it.toDomain() }
        val all = rows.filter { it.kind == com.chanuka.tally.domain.MoveKind.Spend && it.amount > 0 }
        // The newest website seen for each merchant, from DeepSeek or the sender, so subscriptions get real logos.
        val sites = all.sortedByDescending { it.date }.filter { it.domain != null }.groupBy { merchantKey(it.merchant) }.mapValues { it.value.first().domain }
        // Each side finds its own: a company tool paid every month is a company subscription.
        for (b in Book.entries) {
            SubscriptionFinder.find(all.filter { it.book == b }).filter { merchantKey(it.merchant) !in known }.forEach { f ->
                money.saveSubscription(
                    com.chanuka.tally.data.db.SubscriptionEntity(
                        name = f.merchant, domain = sites[merchantKey(f.merchant)], category = f.category.name, amount = f.amount, currency = "QAR",
                        cycle = f.cycle, nextRenewalEpochDay = f.nextRenewal.toEpochDay(), active = true, autoDetected = true,
                        company = b == Book.Company,
                    ),
                )
            }
        }
        // A payment you put in Subscriptions (or that was read as one) is on the Subscriptions screen too.
        val nowKnown = money.subscriptions().map { merchantKey(it.name) }.toSet() + ignoredSubs()
        all.filter { it.category == com.chanuka.tally.domain.Category.Subscriptions && !it.isWithdrawal }
            .groupBy { merchantKey(it.merchant) to it.company }
            .filter { (k, _) -> k.first !in nowKnown }
            .forEach { (k, list) ->
                val last = list.maxBy { it.date }
                var d = last.date.plusMonths(1)
                val today0 = LocalDate.now()
                while (d.isBefore(today0)) d = d.plusMonths(1)
                money.saveSubscription(
                    com.chanuka.tally.data.db.SubscriptionEntity(
                        name = last.merchant, domain = last.domain ?: sites[k.first], category = com.chanuka.tally.domain.Category.Subscriptions.name,
                        amount = last.originalAmount, currency = last.currency, cycle = "Monthly", nextRenewalEpochDay = d.toEpochDay(),
                        active = true, autoDetected = true, company = k.second,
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
        private const val KEY_BOOK = "book"
        private const val KEY_COMPANY_NAME = "company_name"
        private const val KEY_COMPANY_CURRENCY = "company_currency"
        private const val KEY_COMPANY_REG = "company_registration"
        private const val KEY_COMPANY_MERCHANTS = "company_merchants"
        private const val KEY_GMAIL_ADDRESS = "gmail_address"
        private const val KEY_CLEANED = "duplicates_cleaned_1_5"
        private const val KEY_RECONCILED = "moves_reconciled_id"
        /** Company budgets are saved under this before the category's name. */
        const val COMPANY_BUDGET = "c:"
        /** Marks received or sent money you already answered about, so Tally doesn't ask again. */
        private const val DECIDED = "\u200B"
        private const val WEEK = "week:"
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
        private const val KEY_AI_RETRY = "ai_retry_ids"
        private const val KEY_SCAN_STOPPED = "scan_stopped_by_you"
        private const val KEY_AI_SAYS = "ai_duplicate_views"
        private const val KEY_BANK_FIXED = "bank_amounts_fixed_1_5"
        private const val KEY_CASH_KEEP = "cash_places_kept"
        private const val KEY_UBER_FIXED = "uber_from_cbq_1_5"
        private const val KEY_REMIT_FIXED = "remit_from_cbq_1_6"
        private const val KEY_KIND_KEEP = "kind_kept_by_you"
        private const val KEY_MONTHLY_GOAL = "monthly_saving_goal"
        /** Changes kept so they can be undone; the payment itself stays in Tally. */
        val SNAPSHOTS = setOf("split", "learned", "corrected", "cash", "kind")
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
