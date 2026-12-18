package com.chanuka.tally.data.sync

import com.chanuka.tally.domain.parse.Direction

import com.chanuka.tally.data.ai.Assistant
import com.chanuka.tally.data.ai.BadKeyException
import com.chanuka.tally.data.db.PurchaseEntity
import com.chanuka.tally.data.gmail.MailSource
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Currency
import com.chanuka.tally.domain.merchantKey
import com.chanuka.tally.domain.parse.ParsedReceipt
import com.chanuka.tally.domain.parse.EmailIn
import com.chanuka.tally.domain.ai.Verify
import com.chanuka.tally.domain.parse.ReceiptParsers
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Saves purchases; the Room DAO in the app, a list in tests. */
fun interface PurchaseStore {
    /** Returns how many were new (already-saved emails are skipped). */
    suspend fun insert(items: List<PurchaseEntity>): Int
}

/** [checked] counts emails read this time; [alreadyRead] those skipped because Tally had read them before. */
data class SyncResult(
    val checked: Int, val added: Int, val askedAi: Int = 0, val aiProblem: String? = null, val alreadyRead: Int = 0,
    /** Emails DeepSeek couldn't read this time. They aren't saved yet; the next check reads them again. */
    val retry: List<String> = emptyList(),
)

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
    private val maxAiCalls: Int = 400,
    /** What you taught Tally about an email's sender or shop, given to DeepSeek as context. */
    private val learned: suspend (EmailIn) -> List<String> = { emptyList() },
    /** Turns a PDF into pictures of its first pages, for receipts that only come as a PDF. Null in tests without PDFs. */
    private val pdfPages: (suspend (ByteArray) -> List<ByteArray>)? = null,
) {
    /** The regular check. Emails already in Tally are skipped, so only new ones are read. */
    suspend fun run(
        lastSyncMillis: Long?, max: Int = 500, isKnown: suspend (String) -> Boolean = { false },
        progress: (done: Int, total: Int) -> Unit = { _, _ -> },
        retry: List<String> = emptyList(),
    ): SyncResult {
        val ids = (retry + mail.search(query(lastSyncMillis), max)).distinct()
        return readAll(ids, isKnown = isKnown, progress = progress)
    }

    /**
     * Reads every receipt-like email between [from] and [to] (both included), for the manual scan.
     * With a DeepSeek key, DeepSeek reads each one; emails already in Tally are skipped first.
     */
    suspend fun runRange(
        from: LocalDate, to: LocalDate, isKnown: suspend (String) -> Boolean,
        progress: (done: Int, total: Int) -> Unit, max: Int = 5000,
    ): SyncResult {
        val ids = mail.search(rangeQuery(from, to), max)
        return readAll(ids, isKnown = isKnown, progress = progress)
    }

    private suspend fun readAll(
        ids: List<String>, isKnown: suspend (String) -> Boolean,
        progress: (Int, Int) -> Unit,
    ): SyncResult {
        var aiCalls = 0
        var aiProblem: String? = null
        var aiDown = false
        val retry = mutableListOf<String>()
        var added = 0
        val items = mutableListOf<PurchaseEntity>()
        // Emails read before are left out first, so a scan that stopped carries on where it was
        // instead of counting from 0 again, and only new emails are fetched.
        val todo = ids.filterNot { isKnown("gmail:$it") }
        val alreadyRead = ids.size - todo.size
        // Saved in small groups as Tally goes, so a stop halfway keeps what was found and the next run carries on from there.
        suspend fun flush() { if (items.isNotEmpty()) { added += store.insert(items.toList()); items.clear() } }
        todo.forEachIndexed { i, id ->
            if (items.size >= 20) flush()
            progress(i, todo.size)
            val email = mail.fetch(id)
            if (fromUber(email.from)) return@forEachIndexed
            val rule: ParsedReceipt? = ReceiptParsers.parse(email)
            var r: ParsedReceipt? = rule
            var domain: String? = null
            var why: String? = null
            val candidate = rule != null || ReceiptParsers.looksLikeReceipt(email)
            // DeepSeek reads every email that may be a payment, and its answer is checked against the email and the fixed reader.
            if (assistant != null && aiProblem == null && candidate) {
                if (aiDown || aiCalls >= maxAiCalls) { retry += id; return@forEachIndexed }
                aiCalls++
                try {
                    val v = assistant.read(email, learned(email))
                    val out = Verify.combine(rule, v.receipt, v.notSpending, email.text)
                    r = out.receipt; why = out.reason
                    if (v.receipt != null && out.receipt != null && !out.receipt.isWithdrawal) domain = v.receipt.domain
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: com.chanuka.tally.data.gmail.GmailSlowDownException) {
                    throw e
                } catch (_: BadKeyException) {
                    // A key DeepSeek refuses: Tally's own reader carries on, and Settings says why.
                    aiProblem = "DeepSeek didn't accept your key"
                } catch (_: Exception) {
                    // Offline or busy: this email and the rest wait for the next check, so nothing is added unchecked.
                    aiDown = true; retry += id; return@forEachIndexed
                }
            }
            // The receipt is only in an attached PDF (the email just says "your invoice is attached").
            val pdf = email.pdfs.firstOrNull { it.size in 1..8_000_000 }
            if (r?.confident != true && pdf != null && pdfPages != null && assistant != null && aiProblem == null && !aiDown && aiCalls < maxAiCalls &&
                (ReceiptParsers.looksLikeReceipt(email) || Regex("(?i)receipt|invoice|bill|order|payment").containsMatchIn(pdf.name))
            ) {
                aiCalls++
                try {
                    val pages = pdfPages.invoke(mail.attachment(id, pdf.attachmentId))
                    val v = assistant.readPages(email, pages)
                    when {
                        v?.receipt != null -> { r = v.receipt.receipt; domain = v.receipt.domain; why = null }
                        v?.notSpending == true -> r = null
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: BadKeyException) {
                    aiProblem = "DeepSeek didn't accept your key"
                } catch (e: com.chanuka.tally.data.gmail.GmailSlowDownException) {
                    throw e
                } catch (_: Exception) {
                    // A PDF that can't be opened is skipped; the email's own text was already read.
                }
            }
            val found = r ?: return@forEachIndexed
            val at = Instant.ofEpochMilli(email.receivedAtMillis).atZone(zone)
            val kind = when (found.direction) {
                Direction.Received -> "in"
                Direction.Sent -> "out"
                Direction.Spent -> "spend"
            }
            val category = if (kind == "spend") rules[merchantKey(found.merchant)] ?: found.category else Category.Other
            if (found.refund) why = why ?: "Refund"
            val row = PurchaseEntity(
                sourceKey = "gmail:$id",
                merchant = found.merchant,
                category = category.name,
                // A refund is saved as a negative payment: it brings its category's total down and adds to the account.
                amount = if (found.refund) -found.amount else found.amount,
                currency = found.currency,
                amountQar = Currency.toQar(if (found.refund) -found.amount else found.amount, found.currency, rates),
                epochDay = at.toLocalDate().toEpochDay(),
                minuteOfDay = at.hour * 60 + at.minute,
                sources = "Email",
                sender = ReceiptParsers.senderName(email.from),
                fromAddress = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+").find(email.from)?.value?.lowercase(),
                summary = email.subject.take(140),
                cardLast4 = found.cardLast4,
                isWithdrawal = found.isWithdrawal,
                needsCheck = !found.confident,
                checkReason = why.takeIf { !found.confident },
                domain = if (kind == "spend") domain ?: com.chanuka.tally.domain.CardNames.of(found.merchant)?.domain ?: ReceiptParsers.merchantSite(email.from, found.merchant) else null,
                kind = kind,
                balanceAfter = found.balance,
            )
            items += row
            // A transfer's bank charge is spending of its own, so it shows in your spending as a bank fee.
            found.fee?.takeIf { it > 0 && kind == "out" }?.let { fee ->
                items += row.copy(
                    sourceKey = "gmail:$id:fee", merchant = "Transfer charge", category = Category.Fees.name,
                    amount = fee, amountQar = Currency.toQar(fee, found.currency, rates), kind = "spend", needsCheck = false,
                )
            }
        }
        flush()
        progress(todo.size, todo.size)
        return SyncResult(todo.size - retry.size, added, aiCalls, aiProblem, alreadyRead, retry)
    }

    companion object {
        private const val SENDERS = "cbq.qa OR cbq.com OR combank.lk OR combank.net OR nationstrust.com OR ntb.lk OR careem.com OR talabat.com OR snoonu.com OR google.com OR ooredoo.qa"
        private const val WORDS = "receipt OR invoice OR payment OR order OR subscription OR charged OR \"card was used\" OR credited OR salary OR transfer OR remittance"

        /**
         * The first run looks back 2 days (older emails only through Scan older emails). Later runs look back 3 days before the
         * last check, so emails that arrive late are still picked up.
         */
        private val day = java.time.format.DateTimeFormatter.ofPattern("yyyy/MM/dd")

        /** Wider than the daily check: any email in the range that talks about paying. */
        /** Gmail tabs and folders that never hold receipts Tally needs. */
        const val SKIP = "-category:promotions -category:social -in:spam -in:trash -from:uber.com"

        /** Uber's own emails are never counted: Uber payments come from the bank's card alert, so they're never counted twice. */
        fun fromUber(from: String): Boolean = Regex("""(?i)@([\w-]+\.)*uber\.com\b""").containsMatchIn(from)

        fun rangeQuery(from: LocalDate, to: LocalDate): String =
            "after:${from.format(day)} before:${to.plusDays(1).format(day)} $SKIP " +
                "(from:($SENDERS) OR receipt OR invoice OR payment OR paid OR order OR subscription OR charged OR transaction OR purchase OR \"card was used\")"

        fun query(lastSyncMillis: Long?): String {
            // The first check reads only the last two days: older emails come in only when you
            // run Scan older emails yourself.
            val window = if (lastSyncMillis == null) "newer_than:2d"
            else "after:${(lastSyncMillis / 1000) - 3 * 24 * 3600}"
            return "$window $SKIP (from:($SENDERS) OR subject:($WORDS))"
        }
    }
}
