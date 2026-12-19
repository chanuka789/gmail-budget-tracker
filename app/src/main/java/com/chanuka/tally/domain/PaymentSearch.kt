package com.chanuka.tally.domain

/** Search the active book. A nonblank query ignores the selected calendar period. */
fun searchPayments(all: List<Purchase>, period: List<Purchase>, query: String, category: Category?): List<Purchase> {
    val searching = query.isNotBlank()
    val scope = if (searching) all else period
    val term = query.trim()
    val amount = term.replace(",", "").toBigDecimalOrNull()
    return scope.filter { payment ->
        (category == null || payment.category == category) &&
            (!searching || payment.merchant.contains(term, true) ||
                payment.summary.contains(term, true) || payment.note.orEmpty().contains(term, true) ||
                (amount != null && listOf(payment.amount, payment.originalAmount).any {
                    it.toBigDecimal().setScale(2, java.math.RoundingMode.HALF_UP).compareTo(amount) == 0
                }))
    }
}
