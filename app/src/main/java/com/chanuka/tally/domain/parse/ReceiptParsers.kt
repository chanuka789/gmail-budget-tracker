package com.chanuka.tally.domain.parse

import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Currency

/** One email, as much as the readers need. */
data class EmailIn(
    val id: String, val from: String, val subject: String, val text: String, val receivedAtMillis: Long,
    /** PDF files attached to the email, which Tally can open when the receipt is only in the PDF. */
    val pdfs: List<PdfRef> = emptyList(),
)

/** A PDF attached to an email: Gmail's id for it, its name and size. */
data class PdfRef(val attachmentId: String, val name: String, val size: Int)

/** What a reader found. [confident] is false when Tally should ask DeepSeek or the user. */
data class ParsedReceipt(
    val merchant: String,
    val amount: Double,
    val currency: String,
    val category: Category,
    val cardLast4: String? = null,
    val isWithdrawal: Boolean = false,
    val confident: Boolean = true,
    /** Spent, received (salary, a transfer arriving) or sent to your own account abroad. */
    val direction: Direction = Direction.Spent,
    /** A bank charge the email names separately, in [currency]. */
    val fee: Double? = null,
    /** The account's available balance the bank's email gave after this payment. */
    val balance: Double? = null,
    /** Money back from a shop for an earlier payment. Saved as a negative payment, so its category's total goes down. */
    val refund: Boolean = false,
)

/** Which way the money went. Only [Spent] counts as spending. */
enum class Direction { Spent, Received, Sent }

interface ReceiptReader {
    fun canRead(email: EmailIn): Boolean
    fun read(email: EmailIn): ParsedReceipt?
}

/**
 * Fixed readers for the main senders, then a careful general reader.
 * The exact wording of each sender's emails still has to be checked
 * against real receipts; until then the patterns are deliberately loose.
 */
object ReceiptParsers {
    // A number always starts with a digit, so "Customer, QAR 500" isn't read as the number ",".
    /** Any currency Tally knows, written as its code (QAR, USD, CAD, GBP…) or the usual short forms. */
    private val codes = "(?-i:" + (Currency.known - setOf("QAR", "USD", "LKR", "AED")).sorted().joinToString("|") + ")"
    private val amountBefore = Regex("""(?i)\b(QAR|QR\.?|USD|US\$|AED|LKR|Rs\.?|$codes)\s?(\d[\d,]*(?:\.\d{1,2})?)""")
    private val amountAfter = Regex("""(?i)(\d[\d,]*(?:\.\d{1,2})?)\s?(QAR|QR|USD|AED|LKR|$codes)\b""")

    /** CBQ's card alert: "Debit Card **4616 was used for CAD 1.50 at Patreon* Membership at 03:18 04-Nov-26". */
    private val usedFor = Regex("""(?i)\bwas used for\s+([A-Z]{3}|QR|Rs\.?)\s?(\d[\d,]*(?:\.\d{1,2})?)\s+at\s+(.+?)\s+at\s+\d{1,2}:\d{2}""")

    /**
     * Only the newest message of an email: Gmail can quote earlier alerts below it ("On … wrote:", "> …"),
     * and their amounts are other payments.
     */
    fun newest(text: String): String {
        val marks = listOf(
            Regex("""(?m)^\s*>"""), Regex("""(?im)^\s*On .{4,120}wrote:\s*$"""), Regex("""(?i)-{2,}\s*Original Message\s*-{2,}"""),
            Regex("""(?im)^\s*From:\s.*\n\s*(?:Sent|Date):"""),
        )
        val cut = marks.mapNotNull { it.find(text)?.range?.first }.filter { it > 0 }.minOrNull() ?: return text
        return text.substring(0, cut)
    }
    private val card = Regex("""(?i)(?:ending(?:\s+with|\s+in)?|card\s+no\.?|x{2,}|\*{2,}|•{2,})\s*(\d{4})\b""")
    private val atMerchant = Regex("""(?i)\bat\s+([A-Za-z0-9][A-Za-z0-9 &'.*\-/]{1,40}?)(?=\s+on\b|\s+for\b|\s*[.,;]|\s*\n|$)""")
    private val totalLine = Regex("""(?im)^\s*(?:total|amount charged|grand total|you paid|total paid)\b[^\n\d]{0,20}?(.+)$""")
    private val receiptWords = Regex("""(?i)\b(receipt|invoice|payment|paid|order|purchase|subscription|renew|charged|transaction|card was used|withdrawn|withdrawal)\b""")

    /** Emails that mention money but aren't money spent: refunds, codes, statements, failed payments, offers. */
    private val notSpendingText = Regex(
        """(?i)(\bupcoming payment\b|\bpayment reminder\b|\bwill be (?:charged|debited|deducted)\b|\bwill (?:auto[- ]?)?renew\b|\brenews on\b|\btrial ends\b|\bdue (?:on|date)\b|\bprice (?:change|increase)\b|\bearn (?:up to )?(?:QAR|QR|USD|AED|LKR|\d)|\bchance to win\b|\bcashback offer\b|\bpre-?approved\b|\byou could (?:get|win|save)\b|\brefunded\b|\brefund (?:of|is|has)\b|\byour refund\b|\bmoney back\b|\bone[- ]time password\b|\bOTP (?:is|for)\b|\bverification code is\b|\bamount due\b|\bminimum payment\b|\bpayment (?:has )?failed\b|\b(?:was|been) declined\b|\bcouldn'?t charge\b|\bcould not charge\b|\bunsuccessful\b|\bstatement is ready\b|\bhas shipped\b|\bout for delivery\b)""",
    )
    private val offerSubject = Regex("""(?i)(\d+\s?% off|\boffer\b|\bdeal\b|\bsale\b|\bpromo|\bvoucher|\bcoupon)""")

    /**
     * Subjects of an order's later emails, which repeat the amount but are no new payment:
     * on its way, shipped, out for delivery, ready for pickup, cancelled, a return, a request to rate it.
     */
    private val laterOrderSubject = Regex("""(?i)(\bon (?:its|the) way\b|\bdispatched\b|\bhas (?:been )?shipped\b|\bshipping (?:update|confirmation|notification)\b|\bout for delivery\b|\bready for (?:pick-?up|collection)\b|\btrack your (?:order|package|parcel|shipment)\b|\brate your\b|\bhow was your\b|\breview your\b|\bcancel(?:l)?ed\b|\bcancellation\b|\breturn (?:request|received|initiated|approved)\b|\bdelivery (?:update|attempt)\b)""")

    /** True when the email talks about money that wasn't spent, so it is never counted. */
    fun notSpending(email: EmailIn): Boolean =
        laterOrderSubject.containsMatchIn(email.subject) ||
        notSpendingText.containsMatchIn(email.subject + "\n" + email.text.take(3000)) ||
            (offerSubject.containsMatchIn(email.subject) && totalLine.find(email.text) == null)

    /** First amount and currency in the text. */
    fun findAmount(text: String): Pair<Double, String>? {
        val before = amountBefore.find(text)
        val after = amountAfter.find(text)
        val pick = listOfNotNull(before, after).minByOrNull { it.range.first } ?: return null
        val (num, cur) = if (pick == before) pick.groupValues[2] to pick.groupValues[1] else pick.groupValues[1] to pick.groupValues[2]
        val amount = num.replace(",", "").toDoubleOrNull() ?: return null
        val currency = Currency.normalize(cur) ?: return null
        return if (amount > 0) amount to currency else null
    }

    /** Amount on a "Total" line if there is one, else the first amount. */
    fun findTotal(text: String): Pair<Double, String>? =
        totalLine.findAll(text).mapNotNull { findAmount(it.groupValues[1]) }.lastOrNull() ?: findAmount(text)

    fun findCard(text: String): String? = card.find(text)?.groupValues?.get(1)

    /**
     * The merchant's own website from the sender, for its logo: only when the sender is the merchant itself
     * (an email from netflix.com about Netflix), never a bank writing about a shop.
     */
    fun merchantSite(from: String, merchant: String): String? {
        val host = Regex("""@([A-Za-z0-9.-]+\.[A-Za-z]{2,})""").find(from)?.groupValues?.get(1)?.lowercase() ?: return null
        val labels = host.split('.')
        val twoPart = labels.size >= 3 && labels[labels.size - 2] in setOf("com", "co", "net", "org", "gov", "edu")
        val site = labels.takeLast(if (twoPart) 3 else 2).joinToString(".")
        val name = site.substringBefore('.')
        val key = merchant.lowercase().filter { it.isLetterOrDigit() }
        if (name.length < 3 || key.length < 3) return null
        return site.takeIf { key.startsWith(name) || name.startsWith(key) }
    }

    private fun from(email: EmailIn, vararg domains: String) =
        domains.any { email.from.lowercase().contains(it) }

    private val receivedWords = Regex("""(?i)(\bcredited\b|\bhas been credited\b|\bdeposit(?:ed)?\b|\bsalary\b|\binward (?:remittance|transfer)\b|\bincoming (?:transfer|remittance|payment)\b|\breceived (?:an? )?(?:amount|transfer|payment|remittance|funds)\b|\bfunds received\b|\bcredit (?:alert|advice|transaction)\b)""")
    private val sentWords = Regex("""(?i)(\bfunds? transfer\b|\btransfer(?:red)? (?:of|to|from)\b|\b(?:outward|international) (?:remittance|transfer)\b|\bremittance\b|\bsent to\b|\bbeneficiary\b|\bwire transfer\b|\btelegraphic transfer\b)""")
    private val spentWords = Regex("""(?i)(\bwas used\b|\bpurchase\b|\bPOS\b|\bpoint of sale\b|\bcard transaction\b|\be-?commerce\b|\bdebited\b|\bpayment (?:to|at)\b|\bspent\b|\bbill payment\b|\bpaid\b)""")
    private val atmWords = Regex("""(?i)\b(atm|cash withdrawal|withdrawn)\b""")
    /** Places where a card alert means cash taken out, not a purchase: "City Exchange Najma" is an ATM. */
    val cashPlaces = Regex("""(?i)\b(atm|city exchange|cash withdrawal|cash advance)\b""")

    /**
     * Money exchange and remittance companies. A card payment there is money sent home to your own account, not cash
     * and not spending (like Unimoni Exchange). City Exchange is the exception: there you take cash out.
     */
    private val remitNames = Regex("""(?i)\b(unimoni|western union|moneygram|remitly|exchange)\b""")
    fun isRemittance(place: String): Boolean = remitNames.containsMatchIn(place) && !Regex("""(?i)city exchange""").containsMatchIn(place)

    /** "Hasitha Waruna paid you QAR23.77": a friend paid you back (Splitwise and the like). The name is who paid. */
    val paidYou = Regex("""(?i)(?:^|\n)\s*([\p{L}][\p{L}.' -]{0,40}?)\s+(?:paid|sent|transferred) you\s*(?:([A-Z]{3})\s?|([$£€₹]))?([\d,]+(?:\.\d+)?)""")

    /** Money a friend paid you, read from the subject or the first lines. */
    fun readPaidYou(email: EmailIn): ParsedReceipt? {
        val m = paidYou.find(email.subject) ?: paidYou.find(email.text.take(600)) ?: return null
        val amount = m.groupValues[4].replace(",", "").toDoubleOrNull()?.takeIf { it > 0 } ?: return null
        val cur = m.groupValues[2].takeIf { it.isNotBlank() }?.let { Currency.normalize(it) }
            ?: when (m.groupValues[3]) { "$" -> "USD"; "£" -> "GBP"; "€" -> "EUR"; "₹" -> "INR"; else -> null }
            ?: findAmount(email.subject + "\n" + email.text)?.second ?: "QAR"
        val name = m.groupValues[1].trim().takeIf { !it.equals("you", true) && !it.contains("@") } ?: senderName(email.from)
        return ParsedReceipt(name, amount, cur, Category.Other, direction = Direction.Received, confident = true)
    }

    /** The fixed reader is sure and DeepSeek can't overrule it: money a friend paid you, and money sent home through an exchange. */
    fun certain(r: ParsedReceipt, text: String): Boolean = r.confident &&
        ((r.direction == Direction.Sent && isRemittance(r.merchant)) || (r.direction == Direction.Received && paidYou.containsMatchIn(text)))
    private val feeLine = Regex("""(?i)\b(?:charges?|fees?|commission)\b[^\d\n]{0,20}?(?:(QAR|QR|USD|AED|LKR|Rs\.?)\s?(\d[\d,]*(?:\.\d{1,2})?)|(\d[\d,]*(?:\.\d{1,2})?)\s?(QAR|QR|USD|AED|LKR))""")
    private val salaryWord = Regex("""(?i)\bsalary\b|\bpayroll\b|\bWPS\b""")

    /** "Available balance: QAR 12,480.50", "Avl Bal QAR 12,480.50", "Current balance is LKR 640,000.00". */
    private val balanceLine = Regex("""(?i)\b(?:(?:available|avail\.?|avl\.?|current|ledger|closing|account|updated|new|remaining|your)\s+)?bal(?:ance)?\b\.?\s*(?:is|:|-)?\s*(?:QAR|QR|USD|LKR|Rs\.?|AED)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""")

    /** The account's balance an email gives, if any. */
    fun findBalance(text: String): Double? = balanceLine.find(text)?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull()

    /** A fee the email names on its own line, like "Charges: QAR 15.00". */
    fun findFee(text: String): Double? = feeLine.find(text)?.let { m ->
        (m.groupValues[2].ifBlank { m.groupValues[3] }).replace(",", "").toDoubleOrNull()?.takeIf { it > 0 }
    }

    /**
     * A bank's alert: money spent with a card, cash from an ATM, money received (salary, a transfer arriving)
     * or a transfer sent. An email from the bank that is none of these (an offer, a notice, a statement) isn't counted.
     */
    private fun bank(bankName: String, defaultCurrency: String, vararg domains: String) = object : ReceiptReader {
        override fun canRead(email: EmailIn) = from(email, *domains)
        override fun read(email: EmailIn): ParsedReceipt? = readBank(email)?.let { r -> r.copy(balance = findBalance(newest(email.text))) }

        private fun readBank(email: EmailIn): ParsedReceipt? {
            // CBQ's card alert names the amount and its own currency right after "was used for": that is the payment.
            usedFor.find(newest(email.text))?.let { m ->
                val cur = Currency.normalize(m.groupValues[1])
                val amount = m.groupValues[2].replace(",", "").toDoubleOrNull()
                if (cur != null && amount != null && amount > 0) {
                    val text = newest(email.text)
                    // A card payment at an exchange company is money sent home, never cash or spending.
                    if (isRemittance(m.groupValues[3])) return ParsedReceipt(tidy(m.groupValues[3]), amount, cur, Category.Other, findCard(text), direction = Direction.Sent, confident = true)
                    val atm = atmWords.containsMatchIn(text) || cashPlaces.containsMatchIn(m.groupValues[3])
                    return if (atm) ParsedReceipt("ATM withdrawal", amount, cur, Category.Other, findCard(text), isWithdrawal = true)
                    else {
                        // "UBR* PENDING.UBER.CO" is Uber: the name you know and its category. The money is taken, whatever "pending" says.
                        val known = com.chanuka.tally.domain.CardNames.of(m.groupValues[3])
                        ParsedReceipt(known?.name ?: tidy(m.groupValues[3]), amount, cur, known?.category ?: Category.Other, findCard(text), confident = true)
                    }
                }
            }
            // The balance line is taken out first, so its amount is never read as the payment.
            val body = balanceLine.replace(newest(email.text), " ")
            val text = email.subject + "\n" + body
            val amountAt = findAmount(body) ?: findAmount(email.subject)
            val (amount, cur) = amountAt ?: return null
            val currency = cur.ifBlank { defaultCurrency }
            val last4 = findCard(email.text)
            val withdrawal = atmWords.containsMatchIn(text) && !receivedWords.containsMatchIn(email.subject)
            val merchantAt = atMerchant.find(email.text)?.groupValues?.get(1)?.let(::tidy)
            return when {
                withdrawal -> ParsedReceipt("ATM withdrawal", amount, currency, Category.Other, last4, isWithdrawal = true)
                receivedWords.containsMatchIn(text) && !Regex("(?i)\\bwas used\\b|\\bpurchase\\b").containsMatchIn(text) ->
                    ParsedReceipt(
                        if (salaryWord.containsMatchIn(text)) "Salary" else "Money received at $bankName",
                        amount, currency, Category.Other, last4, direction = Direction.Received,
                    )
                sentWords.containsMatchIn(text) && merchantAt == null ->
                    ParsedReceipt("Transfer from $bankName", amount, currency, Category.Other, last4, direction = Direction.Sent, fee = findFee(email.text))
                spentWords.containsMatchIn(text) || merchantAt != null -> ParsedReceipt(
                    merchant = merchantAt ?: "Card payment", amount = amount, currency = currency,
                    category = Category.Other, cardLast4 = last4,
                    confident = merchantAt != null,
                )
                // Anything else from the bank (an offer, a notice, a balance) isn't a payment.
                else -> null
            }
        }
    }

    private val cbq = bank("CBQ", "QAR", "cbq.qa", "cbq.com")
    private val combank = bank("Commercial Bank", "LKR", "combank.lk", "combank.net")
    private val ntb = bank("Nations Trust", "LKR", "nationstrust.com", "ntb.lk")

    /** True when the email comes from one of the banks Tally knows. */
    fun isBank(email: EmailIn) = listOf(cbq, combank, ntb).any { it.canRead(email) }

    /** Which of your banks wrote the email: "CBQ", "Commercial Bank" or "Nations Trust", or null. */
    fun bankOf(from: String): String? = when {
        Regex("(?i)cbq\\.(qa|com)").containsMatchIn(from) -> "CBQ"
        Regex("(?i)combank\\.(lk|net)").containsMatchIn(from) -> "Commercial Bank"
        Regex("(?i)nationstrust\\.com|ntb\\.lk").containsMatchIn(from) -> "Nations Trust"
        else -> null
    }

    /** Words that show money was actually paid, not just talked about (a trip, an order, a receipt). */
    private val paidWords = Regex("""(?i)\b(receipt|invoice|paid|charged|your trip|thanks for (?:riding|your order|ordering)|your (?:trip|order|ride)|trip fare|order (?:is |has been )?(?:confirmed|placed|delivered)|payment (?:successful|received|confirmed|confirmation)|total (?:paid|charged)|amount (?:paid|charged)|card was used|purchase|transaction)\b""")

    private fun simple(merchant: String, category: Category, vararg domains: String) = object : ReceiptReader {
        override fun canRead(email: EmailIn) = from(email, *domains)
        override fun read(email: EmailIn): ParsedReceipt? {
            // A news email or offer from the same company mentions money but isn't a payment.
            if (!paidWords.containsMatchIn(email.subject + "\n" + email.text.take(4000)) && totalLine.find(email.text) == null) return null
            val (amount, cur) = findTotal(email.text) ?: return null
            return ParsedReceipt(merchant, amount, cur, category, findCard(email.text))
        }
    }

    private val googlePlay = object : ReceiptReader {
        override fun canRead(email: EmailIn) = from(email, "googleplay-noreply@google.com", "payments-noreply@google.com")
        override fun read(email: EmailIn): ParsedReceipt? {
            val (amount, cur) = findTotal(email.text) ?: return null
            val item = Regex("""(?im)^\s*(?:item|product|subscription)\s*[:\-]?\s*(.{2,60})$""").find(email.text)?.groupValues?.get(1)
            val name = item?.let(::tidy)?.substringBefore(" (")?.takeIf { it.isNotBlank() } ?: "Google Play"
            return ParsedReceipt(name, amount, cur, Category.Subscriptions, findCard(email.text))
        }
    }

    val readers: List<ReceiptReader> = listOf(
        cbq, combank, ntb,
        simple("Uber", Category.Transport, "uber.com"),
        simple("Careem", Category.Transport, "careem.com"),
        simple("Talabat", Category.Food, "talabat.com"),
        simple("Snoonu", Category.Food, "snoonu.com"),
        googlePlay,
        simple("Ooredoo", Category.Bills, "ooredoo.qa"),
    )

    /**
     * Reads one email. Known senders use their reader; anything else that looks
     * like a receipt is read loosely and marked not confident, for DeepSeek or you to check.
     */
    private val refundWords = Regex("""(?i)\b(refund(?:ed)?|reversal|reversed|credited back|money back|has been returned to your (?:card|account))\b""")
    private val notRefund = Regex("""(?i)\b(refund policy|request a refund|no refunds?|non-refundable|eligible for a refund|how to (?:get|request) a refund|refund request (?:received|submitted)|we(?:'re| are) reviewing)\b""")

    /**
     * Money back for an earlier payment: "A refund of QAR 12.00 from Uber has been credited to your card",
     * or a bank's reversal. The merchant is the shop the money came back from.
     */
    fun readRefund(email: EmailIn): ParsedReceipt? {
        val words = email.subject + "\n" + email.text
        if (!refundWords.containsMatchIn(words) || notRefund.containsMatchIn(words)) return null
        val body = balanceLine.replace(email.text, " ")
        val (amount, cur) = findAmount(body) ?: findAmount(email.subject) ?: return null
        if (amount <= 0) return null
        val from = Regex("""(?i)\bfrom\s+([A-Z][\w&' .*-]{1,40}?)(?:\s+(?:has|have|was|is|on|to|for)\b|[.,\n])""").find(body)?.groupValues?.get(1)?.trim()
        val bank = Regex("""(?i)cbq|combank|nationstrust|ntb\.lk|commercialbank""").containsMatchIn(email.from)
        val merchant = from?.takeIf { it.isNotBlank() && !it.equals("CBQ", true) } ?: if (bank) "Refund" else senderName(email.from)
        return ParsedReceipt(merchant, amount, cur, Category.Other, findCard(body), confident = !bank || from != null, refund = true, balance = findBalance(email.text))
    }

    fun parse(original: EmailIn): ParsedReceipt? {
        // Only the newest message counts: alerts quoted below it are other payments, already read on their own.
        val email = original.copy(text = newest(original.text))
        readRefund(email)?.let { return it }
        readPaidYou(email)?.let { return it }
        if (notSpending(email)) return null
        readers.firstOrNull { it.canRead(email) }?.let { return it.read(email) }
        val words = email.subject + "\n" + email.text
        if (!paidWords.containsMatchIn(words) && !(receiptWords.containsMatchIn(words) && totalLine.find(email.text) != null)) return null
        val (amount, cur) = findTotal(email.text) ?: return null
        return ParsedReceipt(
            merchant = senderName(email.from),
            amount = amount, currency = cur, category = Category.Other,
            cardLast4 = findCard(email.text), confident = false,
        )
    }

    /** True when the email talks about money spent, so it is worth asking DeepSeek. */
    fun looksLikeReceipt(email: EmailIn): Boolean =
        !notSpending(email) && receiptWords.containsMatchIn(email.subject + "\n" + email.text.take(3000)) && findAmount(email.text) != null

    fun senderName(from: String): String {
        val name = from.substringBefore("<").trim().trim('"')
        if (name.isNotBlank() && !name.contains("@")) return name
        val domain = from.substringAfter("@").substringBefore(">").substringBefore(".")
        return domain.replaceFirstChar { it.uppercase() }.ifBlank { "Unknown" }
    }

    private fun tidy(s: String): String = s.trim().trimEnd('.', ',', '*').split(Regex("\\s+"))
        .joinToString(" ") { w -> if (w.length > 3 && w == w.uppercase()) w.lowercase().replaceFirstChar { it.uppercase() } else w }
}
