package com.chanuka.tally.work

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.chanuka.tally.data.TallyRepository
import com.chanuka.tally.domain.parse.NotificationParser
import com.chanuka.tally.domain.parse.PaymentNote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Reads payment notifications from Google Wallet and the CBQ app only, and only while
 * "Read payment notifications" is on in Settings. Every other app's notifications are ignored at once.
 */
class PaymentListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!NotificationParser.isAllowed(sbn.packageName)) return
        val repo = TallyRepository.get(applicationContext)
        if (!repo.prefs.value.readNotifications) return
        val extras = sbn.notification.extras
        val note = PaymentNote(
            app = sbn.packageName,
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty(),
            postedAtMillis = sbn.postTime,
        )
        scope.launch { runCatching { repo.addFromNotification(note) } }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
