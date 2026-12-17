package com.chanuka.tally.data.sync

import com.chanuka.tally.data.ai.Assistant
import com.chanuka.tally.data.ai.BadKeyException
import com.chanuka.tally.data.db.PurchaseEntity
import com.chanuka.tally.data.gmail.MailSource
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Currency
import com.chanuka.tally.domain.merchantKey
import com.chanuka.tally.domain.parse.ParsedReceipt
import com.chanuka.tally.domain.parse.ReceiptParsers
import java.time.Instant
import java.time.ZoneId

/** Saves purchases; the Room DAO in the app, a list in tests. */
fun interface PurchaseStore {
    /** Returns how many were new (already-saved emails are skipped). */
    suspend fun insert(items: List<PurchaseEntity>): Int
}

data class SyncResult(val checked: Int, val added: Int, val askedAi: Int = 0, val aiProblem: String? = null)

/**
 * Finds receipt emails, reads them, and saves new purchases.
 * Each email is read once: its Gmail id is the purchase's key.
 * When the fixed readers are unsure and a DeepSeek key is set, DeepSeek reads the email.
 * Categories the user chose for a merchant always win.
 */
class GmailSync(
    private val mail: MailSource,
    private val store: PurchaseStore,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val assistant: Assistant? = null,
    private val rules: Map<String, Category> = emptyMap(),
    private val rates: Map<String, Double> = emptyMap(),
    private val maxAiCalls: Int = 60,
) {
    suspend fun run(lastSyncMillis: Long?, max: Int = 500): SyncResult {
        val ids = mail.search(query(lastSyncMillis), max)
        var aiCalls = 0
        var aiProblem: String? = null
        val items = ids.mapNotNull { id ->
            val email = mail.fetch(id)
            var r: ParsedReceipt? = ReceiptParsers.parse(email)
            var domain: String? = null
            if ((r == null || !r.confident) && assistant != null && aiProblem == null && aiCalls < maxAiCalls &&
                ReceiptParsers.looksLikeReceipt(email)
            ) {
                aiCalls++
                try {
                    assistant.readReceipt(email)?.let { ai -> r = ai.receipt; domain = ai.domain }
                } catch (_: BadKeyException) {
                    aiProblem = "DeepSeek didn't accept your key"
                } catch (e: Exception) {
                    aiProblem = e.message ?: "DeepSeek couldn't be reached"
                }
            }
            val found = r ?: return@mapNotNull null
            val at = Instant.ofEpochMilli(email.receivedAtMillis).atZone(zone)
            val category = rules[merchantKey(found.merchant)] ?: found.category
            PurchaseEntity(
                sourceKey = "gmail:$id",
                merchant = found.merchant,
                category = category.name,
                amount = found.amount,
                currency = found.currency,
                amountQar = Currency.toQar(found.amount, found.currency, rates),
                epochDay = at.toLocalDate().toEpochDay(),
                minuteOfDay = at.hour * 60 + at.minute,
                sources = "Email",
                sender = ReceiptParsers.senderName(email.from),
                summary = email.subject.take(140),
                cardLast4 = found.cardLast4,
                isWithdrawal = found.isWithdrawal,
                needsCheck = !found.confident,
                domain = domain,
            )
        }
        return SyncResult(ids.size, if (items.isEmpty()) 0 else store.insert(items), aiCalls, aiProblem)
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
