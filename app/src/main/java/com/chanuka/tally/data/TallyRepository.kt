package com.chanuka.tally.data

import android.content.Context
import com.chanuka.tally.data.auth.GoogleAuth
import com.chanuka.tally.data.db.PurchaseEntity
import com.chanuka.tally.data.db.TallyDatabase
import com.chanuka.tally.data.gmail.AuthExpiredException
import com.chanuka.tally.data.gmail.GmailClient
import com.chanuka.tally.data.sync.GmailSync
import com.chanuka.tally.data.sync.PurchaseStore
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.Source
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.LocalTime

/** Where Gmail stands, for banners and Settings. */
sealed interface GmailState {
    data object NotConnected : GmailState
    data object Checking : GmailState
    data class Connected(val lastSyncMillis: Long?, val lastAdded: Int) : GmailState
    data class NeedsSignIn(val approval: android.app.PendingIntent?) : GmailState
    data class Error(val message: String) : GmailState
}

class TallyRepository private constructor(private val context: Context) {
    private val db = TallyDatabase.get(context)
    private val prefs = context.getSharedPreferences("tally", Context.MODE_PRIVATE)

    private val _gmail = MutableStateFlow<GmailState>(
        if (prefs.getBoolean(KEY_CONNECTED, false)) GmailState.Connected(lastSync(), 0) else GmailState.NotConnected,
    )
    val gmail: StateFlow<GmailState> = _gmail.asStateFlow()

    val purchases: Flow<List<Purchase>> = db.purchases().observeAll().map { list -> list.map { it.toPurchase() } }

    private fun lastSync(): Long? = prefs.getLong(KEY_LAST_SYNC, 0L).takeIf { it > 0 }

    /** Called after the user approves on Google's screen, or on start when already connected. */
    suspend fun sync(token: String? = null) {
        _gmail.value = GmailState.Checking
        val access = token ?: when (val r = GoogleAuth.authorize(context)) {
            is GoogleAuth.Result.Token -> r.accessToken
            is GoogleAuth.Result.NeedsApproval -> { _gmail.value = GmailState.NeedsSignIn(r.intent); return }
            is GoogleAuth.Result.Failed -> { _gmail.value = GmailState.Error(r.message); return }
        }
        try {
            val store = PurchaseStore { items -> db.purchases().insertAll(items).count { it != -1L } }
            val result = GmailSync(GmailClient(access), store).run(lastSync())
            val now = System.currentTimeMillis()
            prefs.edit().putBoolean(KEY_CONNECTED, true).putLong(KEY_LAST_SYNC, now).apply()
            _gmail.value = GmailState.Connected(now, result.added)
        } catch (_: AuthExpiredException) {
            _gmail.value = GmailState.NeedsSignIn(null)
        } catch (e: Exception) {
            _gmail.value = GmailState.Error(e.message ?: "Couldn't reach Gmail")
        }
    }

    fun isConnected() = prefs.getBoolean(KEY_CONNECTED, false)

    companion object {
        private const val KEY_CONNECTED = "gmail_connected"
        private const val KEY_LAST_SYNC = "gmail_last_sync"
        @Volatile private var instance: TallyRepository? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: TallyRepository(context.applicationContext).also { instance = it }
        }
    }
}

private fun PurchaseEntity.toPurchase() = Purchase(
    id = id,
    merchant = merchant,
    category = runCatching { Category.valueOf(category) }.getOrDefault(Category.Other),
    amount = amountQar,
    date = LocalDate.ofEpochDay(epochDay),
    time = LocalTime.of(minuteOfDay / 60, minuteOfDay % 60),
    sources = sources.split(",").mapNotNull { s -> Source.entries.firstOrNull { it.name == s.trim() } },
    sender = sender,
    summary = summary,
    cardLast4 = cardLast4,
)
