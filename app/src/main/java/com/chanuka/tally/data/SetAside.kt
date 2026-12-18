package com.chanuka.tally.data

import com.chanuka.tally.domain.Purchase

/**
 * A payment out of your totals that can come back: "merged" (joined into [keptId]), "deleted", or "blocked"
 * (removed by a "Never count emails like this" rule).
 */
data class SetAside(
    val id: Long,
    val reason: String,
    val keptId: Long?,
    val purchase: Purchase,
    val why: String,
    val atMillis: Long,
)
