package com.chanuka.tally.domain.ai

import com.chanuka.tally.domain.parse.Direction
import com.chanuka.tally.domain.parse.ParsedReceipt
import com.chanuka.tally.domain.parse.ReceiptParsers
import kotlin.math.abs

/**
 * DeepSeek reads every likely payment email, and its answer is checked against the email's own text
 * and against Tally's fixed reader before anything is saved. When the two disagree, the payment is
 * kept for you to check instead of guessing.
 */
object Verify {
    /** What came out of the check. [reason] says in plain words why a payment needs your look. */
    data class Outcome(val receipt: ParsedReceipt?, val reason: String? = null)

    private fun close(a: Double, b: Double) = abs(a - b) <= maxOf(0.011, 0.005 * maxOf(a, b))

    /** True when [amount] is written in the email (as 1,250.50, 1250.5 or 1250.50). */
    fun inText(amount: Double, text: String): Boolean {
        val numbers = Regex("""\d[\d,]*(?:\.\d+)?""").findAll(text).mapNotNull { it.value.replace(",", "").toDoubleOrNull() }
        return numbers.any { close(it, amount) }
    }

    /**
     * [rule] is the fixed reader's result, [ai] DeepSeek's, [aiSaysNo] true when DeepSeek clearly said it isn't money
     * moving. [text] is the newest message of the email.
     */
    fun combine(rule: ParsedReceipt?, ai: AiText.AiReceipt?, aiSaysNo: Boolean, text: String): Outcome {
        val newest = ReceiptParsers.newest(text)
        val balance = rule?.balance ?: ReceiptParsers.findBalance(newest)
        val a = ai?.receipt
        return when {
            // Neither found money moving.
            a == null && (rule == null || (aiSaysNo && !rule.confident)) -> Outcome(null)
            // A friend paying you back, or money sent home through an exchange: the email says it plainly.
            rule != null && ReceiptParsers.certain(rule, newest) -> Outcome(rule.copy(balance = rule.balance ?: balance))
            // DeepSeek says no, the fixed reader was sure: kept, but you check it.
            a == null && aiSaysNo -> Outcome(rule!!.copy(confident = false), "Tally's AI wasn't sure this is a payment")
            // DeepSeek's answer couldn't be read: the fixed reader's result stands as it was.
            a == null -> Outcome(rule)
            // DeepSeek took the balance for the payment, or named an amount that isn't in the email.
            balance != null && close(a.amount, balance) && rule != null && !close(rule.amount, balance) ->
                Outcome(merge(rule, a, rule.confident))
            !inText(a.amount, newest) && rule != null -> Outcome(rule.copy(confident = false), "The amounts didn't match")
            !inText(a.amount, newest) -> Outcome(a.copy(confident = false), "The amount isn't written in the email")
            rule == null -> Outcome(a.copy(balance = balance))
            // Both read it: they must agree on the amount, the currency and which way the money went.
            close(rule.amount, a.amount) && rule.currency == a.currency && sameWay(rule, a) -> Outcome(merge(rule, a, true))
            !sameWay(rule, a) -> Outcome(merge(rule, a, false).copy(direction = rule.direction), "Tally wasn't sure which way the money went")
            else -> Outcome(rule.copy(confident = false), "The amounts didn't match")
        }
    }

    private fun sameWay(r: ParsedReceipt, a: ParsedReceipt) =
        r.direction == a.direction && r.refund == a.refund && (r.isWithdrawal == a.isWithdrawal || r.direction != Direction.Spent)

    /** The fixed reader's numbers (amount, currency, card, balance) with DeepSeek's name and category. */
    private fun merge(rule: ParsedReceipt, ai: ParsedReceipt, sure: Boolean) = rule.copy(
        merchant = if (rule.isWithdrawal || ai.isWithdrawal) rule.merchant.takeIf { rule.isWithdrawal } ?: "ATM withdrawal" else ai.merchant,
        category = if (rule.isWithdrawal || ai.isWithdrawal) rule.category else ai.category,
        isWithdrawal = rule.isWithdrawal || ai.isWithdrawal,
        cardLast4 = rule.cardLast4 ?: ai.cardLast4,
        fee = rule.fee ?: ai.fee,
        confident = sure,
    )
}
