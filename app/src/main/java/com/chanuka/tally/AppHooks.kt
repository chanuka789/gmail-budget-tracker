package com.chanuka.tally

import android.content.Context
import com.chanuka.tally.data.TallyRepository

/** Connects the parts that react to new data: widgets now, backup in the daily check. */
object AppHooks {
    fun install(context: Context) {
        val repo = TallyRepository.get(context)
        repo.listeners += { _ -> com.chanuka.tally.widget.TallyWidgets.refresh(context) }
        repo.dailyHooks += { ctx -> com.chanuka.tally.widget.TallyWidgets.refresh(ctx) }
        repo.dailyHooks += { ctx -> if (repo.prefs.value.backup) com.chanuka.tally.data.backup.DriveBackup.runDaily(ctx) }
    }
}
