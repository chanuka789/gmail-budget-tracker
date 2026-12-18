package com.chanuka.tally

import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.chanuka.tally.data.db.PurchaseEntity
import com.chanuka.tally.data.db.TallyDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * Measures how smoothly Tally scrolls with a year of made-up spending (900 payments):
 * Android's own frame report while flinging Home and Activity up and down.
 * The numbers go to the test log under "TallyFrames".
 */
@RunWith(AndroidJUnit4::class)
class FrameTimes {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val pkg = context.packageName

    @After fun clean() { TallyDatabase.get(context).clearAllTables() }

    private fun seed() = runBlocking {
        device.executeShellCommand("locksettings clear --old 1111")
        device.executeShellCommand("input keyevent KEYCODE_WAKEUP")
        device.executeShellCommand("wm dismiss-keyguard")
        com.chanuka.tally.data.TallyRepository.get(context).prefsStore.update { it.copy(lock = false) }
        val shops = listOf("Talabat" to "Food", "Monoprix" to "Groceries", "Uber" to "Transport", "Decathlon" to "Shopping", "Ooredoo" to "Bills", "Netflix" to "Subscriptions")
        val today = LocalDate.now()
        val rows = (0 until 900).map { i ->
            val (shop, cat) = shops[i % shops.size]
            PurchaseEntity(
                sourceKey = "frames:$i", merchant = shop, category = cat, amount = 10.0 + i % 90, currency = "QAR",
                amountQar = 10.0 + i % 90, epochDay = today.minusDays((i / 3).toLong()).toEpochDay(), minuteOfDay = 600 + i % 600,
                sources = "Email", sender = shop, summary = "", cardLast4 = null, isWithdrawal = false, needsCheck = false,
            )
        }
        TallyDatabase.get(context).purchases().insertAll(rows)
    }

    private fun fling(times: Int) {
        val w = device.displayWidth; val h = device.displayHeight
        repeat(times) {
            device.swipe(w / 2, (h * 0.75).toInt(), w / 2, (h * 0.3).toInt(), 12)
            device.waitForIdle(300)
        }
        repeat(times) {
            device.swipe(w / 2, (h * 0.3).toInt(), w / 2, (h * 0.75).toInt(), 12)
            device.waitForIdle(300)
        }
    }

    private fun report(screen: String) {
        val out = device.executeShellCommand("dumpsys gfxinfo $pkg")
        val keep = out.lines().filter { l ->
            listOf("Total frames rendered", "Janky frames", "50th percentile", "90th percentile", "95th percentile", "99th percentile")
                .any { l.trim().startsWith(it) }
        }.take(6)
        Log.i("TallyFrames", "$screen: " + keep.joinToString(" | ") { it.trim() })
    }

    @Test fun scrollWithAYearOfPayments() {
        seed()
        ActivityScenario.launch(MainActivity::class.java).use {
            device.wait(Until.hasObject(By.text("Spending breakdown")), 20_000)
            device.waitForIdle(2_000)
            device.executeShellCommand("dumpsys gfxinfo $pkg reset")
            fling(6)
            report("Home")
            device.findObject(By.text("Activity"))?.click()
            device.wait(Until.hasObject(By.textContains("payments")), 10_000)
            device.waitForIdle(1_500)
            device.executeShellCommand("dumpsys gfxinfo $pkg reset")
            fling(10)
            report("Activity")
            device.executeShellCommand("dumpsys gfxinfo $pkg reset")
            for (t in listOf("Subscriptions", "Settings", "Home", "Activity", "Home")) {
                device.findObject(By.text(t))?.click()
                device.waitForIdle(1_500)
            }
            report("Switching tabs")
        }
    }
}
