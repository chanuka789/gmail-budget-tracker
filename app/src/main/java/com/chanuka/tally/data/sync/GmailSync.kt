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
import java.time.LocalDate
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
    /** The regular check. Emails already in Tally are skipped, so only new ones are read. */
    suspend fun run(
        lastSyncMillis: Long?, max: Int = 500, isKnown: suspend (String) -> Boolean = { false },
        progress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): SyncResult {
        val ids = mail.search(query(lastSyncMillis), max)
        return readAll(ids, forceAi = false, isKnown = isKnown, progress = progress)
    }

    /**
     * Reads every receipt-like email between [from] and [to] (both included), for the manual scan.
     * With a DeepSeek key, DeepSeek reads each one; emails already in Tally are skipped first.
     */
    suspend fun runRange(
        from: LocalDate, to: LocalDate, isKnown: suspend (String) -> Boolean,
        progress: (done: Int, total: Int) -> Unit, max: Int = 400,
    ): SyncResult {
        val ids = mail.search(rangeQuery(from, to), max)
        return readAll(ids, forceAi = true, isKnown = isKnown, progress = progress)
    }

    private suspend fun readAll(
        ids: List<String>, forceAi: Boolean, isKnown: suspend (String) -> Boolean,
        progress: (Int, Int) -> Unit,
    ): SyncResult {
        var aiCalls = 0
        var aiProblem: String? = null
        var added = 0
        val items = mutableListOf<PurchaseEntity>()
        // Saved in small groups as Tally goes, so a stop halfway keeps what was found and the next run carries on from there.
        suspend fun flush() { if (items.isNotEmpty()) { added += store.insert(items.toList()); items.clear() } }
        ids.forEachIndexed { i, id ->
            if (items.size >= 20) flush()
            progress(i, ids.size)
            if (isKnown("gmail:$id")) return@forEachIndexed
            val email = mail.fetch(id)
            var r: ParsedReceipt? = ReceiptParsers.parse(email)
            var domain: String? = null
            val ask = assistant != null && aiProblem == null && aiCalls < maxAiCalls &&
                // A bank alert names the shop but not its category, so DeepSeek sorts it too.
                (forceAi || r == null || !r!!.confident || (r!!.category == Category.Other && !r!!.isWithdrawal)) &&
                ReceiptParsers.looksLikeReceipt(email)
            if (ask) {
                aiCalls++
                try {
                    val v = assistant!!.read(email)
                    val ai = v.receipt
                    if (ai != null) { r = ai.receipt; domain = ai.domain }
                    // DeepSeek says it isn't money spent (a refund, an offer, a code): it isn't counted.
                    else if (v.notSpending) r = null
                    // DeepSeek's answer couldn't be read: keep only what a fixed reader was sure about.
                    else if (r?.confident != true) r = null
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: BadKeyException) {
                    aiProblem = "DeepSeek didn't accept your key"
                } catch (e: Exception) {
                    aiProblem = e.message ?: "DeepSeek couldn't be reached"
                }
            }
            val found = r ?: return@forEachIndexed
            val at = Instant.ofEpochMilli(email.receivedAtMillis).atZone(zone)
            val category = rules[merchantKey(found.merchant)] ?: found.category
            items += PurchaseEntity(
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
                domain = domain ?: ReceiptParsers.merchantSite(email.from, found.merchant),
            )
        }
        flush()
        progress(ids.size, ids.size)
        return SyncResult(ids.size, added, aiCalls, aiProblem)
    }

    companion object {
        private const val SENDERS = "cbq.qa OR uber.com OR careem.com OR talabat.com OR snoonu.com OR google.com OR ooredoo.qa"
        private const val WORDS = "receipt OR invoice OR payment OR order OR subscription OR charged OR \"card was used\""

        /**
         * First run looks back 6 months. Later runs look back 3 days before the
         * last check, so emails that arrive late are still picked up.
         */
        private val day = java.time.format.DateTimeFormatter.ofPattern("yyyy/MM/dd")

        /** Wider than the daily check: any email in the range that talks about paying. */
        /** Gmail tabs and folders that never hold receipts Tally needs. */
        const val SKIP = "-category:promotions -category:social -in:spam -in:trash"

        fun rangeQuery(from: LocalDate, to: LocalDate): String =
            "after:${from.format(day)} before:${to.plusDays(1).format(day)} $SKIP " +
                "(from:($SENDERS) OR receipt OR invoice OR payment OR paid OR order OR subscription OR charged OR transaction OR purchase OR \"card was used\")"

        fun query(lastSyncMillis: Long?): String {
            val window = if (lastSyncMillis == null) "newer_than:180d"
            else "after:${(lastSyncMillis / 1000) - 3 * 24 * 3600}"
            return "$window $SKIP (from:($SENDERS) OR subject:($WORDS))"
        }
    }
}
