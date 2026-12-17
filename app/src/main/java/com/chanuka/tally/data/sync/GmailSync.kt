package com.chanuka.tally.data.sync

import com.chanuka.tally.data.db.PurchaseEntity
import com.chanuka.tally.data.gmail.MailSource
import com.chanuka.tally.domain.Currency
import com.chanuka.tally.domain.parse.ReceiptParsers
import java.time.Instant
import java.time.ZoneId

/** Saves purchases; the Room DAO in the app, a list in tests. */
fun interface PurchaseStore {
    /** Returns how many were new (already-saved emails are skipped). */
    suspend fun insert(items: List<PurchaseEntity>): Int
}

data class SyncResult(val checked: Int, val added: Int)

/**
 * Finds receipt emails, reads them, and saves new purchases.
 * Each email is read once: its Gmail id is the purchase's key.
 */
class GmailSync(
    private val mail: MailSource,
    private val store: PurchaseStore,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    suspend fun run(lastSyncMillis: Long?, max: Int = 500): SyncResult {
        val ids = mail.search(query(lastSyncMillis), max)
        val items = ids.mapNotNull { id ->
            val email = mail.fetch(id)
            val r = ReceiptParsers.parse(email) ?: return@mapNotNull null
            val at = Instant.ofEpochMilli(email.receivedAtMillis).atZone(zone)
            PurchaseEntity(
                sourceKey = "gmail:$id",
                merchant = r.merchant,
                category = r.category.name,
                amount = r.amount,
                currency = r.currency,
                amountQar = Currency.toQar(r.amount, r.currency),
                epochDay = at.toLocalDate().toEpochDay(),
                minuteOfDay = at.hour * 60 + at.minute,
                sources = "Email",
                sender = ReceiptParsers.senderName(email.from),
                summary = email.subject.take(140),
                cardLast4 = r.cardLast4,
                isWithdrawal = r.isWithdrawal,
                needsCheck = !r.confident,
            )
        }
        return SyncResult(checked = ids.size, added = if (items.isEmpty()) 0 else store.insert(items))
    }

    companion object {
        private const val SENDERS = "cbq.qa OR uber.com OR careem.com OR talabat.com OR snoonu.com OR google.com OR ooredoo.qa"
        private const val WORDS = "receipt OR invoice OR payment OR order OR subscription OR charged OR \"card was used\""

        /**
         * First run looks back 6 months. Later runs look back 3 days before the
         * last check, so emails that arrive late are still picked up.
         */
        fun query(lastSyncMillis: Long?): String {
            val window = if (lastSyncMillis == null) "newer_than:180d"
            else "after:${(lastSyncMillis / 1000) - 3 * 24 * 3600}"
            return "$window (from:($SENDERS) OR subject:($WORDS))"
        }
    }
}
