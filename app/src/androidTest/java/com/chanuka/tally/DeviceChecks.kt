package com.chanuka.tally

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.chanuka.tally.data.net.Net
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Checks on a real Android system (the emulator in GitHub): network, lock and no sample data. */
@RunWith(AndroidJUnit4::class)
class DeviceChecks {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    private fun shell(cmd: String) = device.executeShellCommand(cmd)

    @After fun clean() {
        context.getSharedPreferences("tally_prefs", Context.MODE_PRIVATE).edit().putBoolean("lock", false).commit()
        shell("locksettings clear --old 1111")
    }

    @Test fun appHasInternetPermission() {
        val info = context.packageManager.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
        assertTrue(info.requestedPermissions.orEmpty().contains(android.Manifest.permission.INTERNET))
    }

    @Test fun gmailServerAnswers() {
        // Without a sign-in Gmail answers 401: the server was found and reached.
        val code = Net.client(30).newCall(Request.Builder().url("https://gmail.googleapis.com/gmail/v1/users/me/profile").build())
            .execute().use { it.code }
        assertTrue("HTTP $code", code in 400..499)
    }

    @Test fun deepSeekServerAnswers() {
        val code = Net.client(30).newCall(Request.Builder().url("https://api.deepseek.com/models").build()).execute().use { it.code }
        assertTrue("HTTP $code", code in 400..499)
    }

    @Test fun backupLookupFindsGmail() {
        assertTrue(Net.lookupOverHttps("gmail.googleapis.com").isNotEmpty())
    }

    @Test fun lockAsksOnOpen() {
        shell("locksettings set-pin 1111")
        context.getSharedPreferences("tally_prefs", Context.MODE_PRIVATE).edit().putBoolean("lock", true).commit()
        assertTrue(MainActivity.canLock(context))
        ActivityScenario.launch(MainActivity::class.java).use {
            assertTrue("Lock screen", device.wait(Until.hasObject(By.text("Tally is locked")), 10_000))
            assertTrue("Unlock prompt", device.wait(Until.hasObject(By.textContains("Unlock Tally")), 10_000) ||
                device.wait(Until.hasObject(By.textContains("PIN")), 5_000))
        }
    }

    @Test fun noLockWithoutPhoneLock() {
        context.getSharedPreferences("tally_prefs", Context.MODE_PRIVATE).edit().putBoolean("lock", true).commit()
        ActivityScenario.launch(MainActivity::class.java).use {
            // The phone has no screen lock, so Tally must open instead of shutting you out.
            assertTrue(device.wait(Until.hasObject(By.text("Connect your Gmail")), 15_000))
        }
    }

    @Test fun startsEmptyWithNoSampleData() {
        ActivityScenario.launch(MainActivity::class.java).use {
            assertTrue(device.wait(Until.hasObject(By.text("Connect your Gmail")), 15_000))
            assertTrue("No sample amounts", !device.hasObject(By.textContains("Rent")))
        }
    }
}
