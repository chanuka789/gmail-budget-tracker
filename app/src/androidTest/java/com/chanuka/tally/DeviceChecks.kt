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

    /** The same switch as Settings > Fingerprint lock. */
    private fun setLock(on: Boolean) = com.chanuka.tally.data.TallyRepository.get(context).prefsStore.update { it.copy(lock = on) }

    /** Waits for [text]; if it never shows, writes what the screen shows to the test log ("TallyDebug"). */
    private fun seen(text: String, contains: Boolean = false): Boolean {
        val ok = device.wait(Until.hasObject(if (contains) By.textContains(text) else By.text(text)), 30_000)
        if (!ok) {
            val focus = shell("dumpsys window").lines().filter { "mCurrentFocus" in it || "mFocusedApp" in it }.joinToString(" | ")
            android.util.Log.i("TallyDebug", "Waiting for '$text'. Focus: $focus")
            val f = java.io.File(context.cacheDir, "ui.xml")
            runCatching { device.dumpWindowHierarchy(f) }
            Regex("""text="([^"]+)"""").findAll(runCatching { f.readText() }.getOrDefault(""))
                .map { it.groupValues[1] }.toList().chunked(20).forEach { android.util.Log.i("TallyDebug", "On screen: " + it.joinToString(" / ")) }
        }
        return ok
    }

    /** Presses Back until the phone's "Unlock Tally" PIN screen is gone. */
    private fun closeUnlockPrompt() {
        repeat(4) {
            if (!device.hasObject(By.textContains("Unlock Tally")) && !device.hasObject(By.textContains("Enter your PIN"))) return
            device.pressBack()
            device.waitForIdle(1_000)
        }
    }

    /** Waits until the phone really has no screen lock, so one test's PIN can't spill into the next. */
    private fun noPhoneLock() {
        closeUnlockPrompt()
        shell("locksettings clear --old 1111")
        // The emulator's own lock screen can stay up after a test PIN; wake and dismiss it.
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        val until = System.currentTimeMillis() + 15_000
        while (MainActivity.canLock(context) && System.currentTimeMillis() < until) Thread.sleep(250)
    }

    @After fun clean() {
        closeUnlockPrompt()
        setLock(false)
        shell("locksettings clear --old 1111")
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
    }

    /** The background glow's GPU shader compiles on a real Android 14 system. */
    @Test fun backgroundGlowShaderWorks() {
        val shader = com.chanuka.tally.ui.components.GlowShader.create(
            androidx.compose.ui.graphics.Color(0xFFFAF7F3), androidx.compose.ui.graphics.Color(0xFFF2A27E),
            androidx.compose.ui.graphics.Color(0xFFF7C7AE), androidx.compose.ui.graphics.Color(0xFFF5D3B8), 0.85f,
        )
        com.chanuka.tally.ui.components.GlowShader.update(shader, 1080f, 2400f, 12f)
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
        setLock(true)
        assertTrue(MainActivity.canLock(context))
        ActivityScenario.launch(MainActivity::class.java).use {
            // The phone's unlock prompt opens over Tally's lock screen.
            assertTrue("Unlock prompt", seen("Unlock Tally", contains = true))
            assertTrue("Money hidden", !device.hasObject(By.text("Connect your Gmail")))
            // Close the phone's PIN screen, so it doesn't stay on top of the next tests.
            closeUnlockPrompt()
        }
    }

    @Test fun noLockWithoutPhoneLock() {
        noPhoneLock()
        setLock(true)
        ActivityScenario.launch(MainActivity::class.java).use {
            // The phone has no screen lock, so Tally must open instead of shutting you out.
            assertTrue(seen("Connect your Gmail"))
        }
    }

    @Test fun startsEmptyWithNoSampleData() {
        noPhoneLock()
        setLock(false)
        ActivityScenario.launch(MainActivity::class.java).use {
            assertTrue(seen("Connect your Gmail"))
            assertTrue("No sample amounts", !device.hasObject(By.textContains("Rent")))
        }
    }
}
