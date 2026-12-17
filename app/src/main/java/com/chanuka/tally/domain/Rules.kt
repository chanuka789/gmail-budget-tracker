package com.chanuka.tally.domain

/** The key used to remember a merchant: lower case, letters and digits only, so "UBER *TRIP" and "Uber" match. */
fun merchantKey(merchant: String): String {
    val base = merchant.lowercase().substringBefore("*").substringBefore(" - ").trim()
    return base.filter { it.isLetterOrDigit() }.ifBlank { merchant.lowercase().filter { it.isLetterOrDigit() } }
}
