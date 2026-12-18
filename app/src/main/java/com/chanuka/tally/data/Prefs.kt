package com.chanuka.tally.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The switches in Settings. Saved on the phone. */
data class Prefs(
    val smartMatch: Boolean = true,
    val monthlySummary: Boolean = true,
    val readNotifications: Boolean = false,
    val notifyPurchases: Boolean = true,
    val notifyBudgets: Boolean = true,
    val notifyRenewals: Boolean = true,
    val notifyDeposits: Boolean = true,
    val notifySummary: Boolean = true,
    val lock: Boolean = false,
    val backup: Boolean = false,
    val quietFrom: Int = 22,
    val quietTo: Int = 7,
    /** The currency every amount is shown in. Amounts are kept in QAR. */
    val mainCurrency: String = "QAR",
)

class PrefsStore(context: Context) {
    private val sp = context.getSharedPreferences("tally_prefs", Context.MODE_PRIVATE)
    private val _prefs = MutableStateFlow(load())
    val prefs: StateFlow<Prefs> = _prefs.asStateFlow()

    private fun load() = Prefs(
        smartMatch = sp.getBoolean("smartMatch", true),
        monthlySummary = sp.getBoolean("monthlySummary", true),
        readNotifications = sp.getBoolean("readNotifications", false),
        notifyPurchases = sp.getBoolean("notifyPurchases", true),
        notifyBudgets = sp.getBoolean("notifyBudgets", true),
        notifyRenewals = sp.getBoolean("notifyRenewals", true),
        notifyDeposits = sp.getBoolean("notifyDeposits", true),
        notifySummary = sp.getBoolean("notifySummary", true),
        lock = sp.getBoolean("lock", false),
        backup = sp.getBoolean("backup", false),
        quietFrom = sp.getInt("quietFrom", 22),
        quietTo = sp.getInt("quietTo", 7),
        mainCurrency = sp.getString("mainCurrency", "QAR") ?: "QAR",
    )

    fun update(change: (Prefs) -> Prefs) {
        val p = change(_prefs.value)
        sp.edit()
            .putBoolean("smartMatch", p.smartMatch).putBoolean("monthlySummary", p.monthlySummary)
            .putBoolean("readNotifications", p.readNotifications).putBoolean("notifyPurchases", p.notifyPurchases)
            .putBoolean("notifyBudgets", p.notifyBudgets).putBoolean("notifyRenewals", p.notifyRenewals)
            .putBoolean("notifyDeposits", p.notifyDeposits).putBoolean("notifySummary", p.notifySummary)
            .putBoolean("lock", p.lock).putBoolean("backup", p.backup)
            .putInt("quietFrom", p.quietFrom).putInt("quietTo", p.quietTo)
            .putString("mainCurrency", p.mainCurrency)
            .apply()
        _prefs.value = p
    }

    /** Small values the app remembers, like when it last notified about a budget. */
    fun getLong(key: String) = sp.getLong(key, 0L)
    fun putLong(key: String, v: Long) = sp.edit().putLong(key, v).apply()
}
