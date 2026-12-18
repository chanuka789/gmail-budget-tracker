package com.chanuka.tally

import android.app.Application
import com.chanuka.tally.work.DailyWorker
import com.chanuka.tally.work.Notifier

class TallyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifier.createChannels(this)
        runCatching { DailyWorker.schedule(this) }
        runCatching { com.chanuka.tally.work.MailWorker.schedule(this) }
        AppHooks.install(this)
    }
}
