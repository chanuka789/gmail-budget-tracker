package com.chanuka.tally.data

import android.content.ContentResolver
import android.provider.Telephony.Sms
import com.chanuka.tally.domain.SmsPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** User-initiated picker only. Request one column, never message bodies or contacts. */
suspend fun inboxSenders(resolver: ContentResolver): List<String> = withContext(Dispatchers.IO) {
    val senders = linkedSetOf<String>()
    val cursor = resolver.query(Sms.Inbox.CONTENT_URI, arrayOf(Sms.ADDRESS), null, null, Sms.DEFAULT_SORT_ORDER)
        ?: error("Inbox is unavailable")
    cursor.use {
        val index = it.getColumnIndexOrThrow(Sms.ADDRESS)
        while (it.moveToNext()) {
            ensureActive()
            val id = SmsPolicy.sender(it.getString(index).orEmpty())
            if (id.any { ch -> ch.isLetterOrDigit() }) senders.add(id)
        }
    }
    senders.toList()
}
