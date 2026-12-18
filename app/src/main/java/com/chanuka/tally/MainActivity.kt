package com.chanuka.tally

import android.content.Intent
import android.content.IntentSender
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.chanuka.tally.data.TallyRepository
import com.chanuka.tally.ui.LockScreen
import com.chanuka.tally.ui.TallyApp
import com.chanuka.tally.ui.theme.TallyTheme

/**
 * FragmentActivity so the fingerprint prompt can show.
 * With the lock on, Tally locks every time you leave it, and asks again when you come back.
 * Trips that Tally starts itself (Google sign-in, opening an email, saving an export)
 * don't lock it, unless you stay away longer than five minutes.
 */
class MainActivity : FragmentActivity() {
    private val locked = mutableStateOf(false)
    private var prompting = false
    private var ownTrip = false
    private var leftAt = 0L

    private fun lockOn() = TallyRepository.get(this).prefs.value.lock

    /** A page to open, set by a notification (the Sunday summary opens the chat). */
    private val openPage = mutableStateOf<String?>(null)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(OPEN)?.let { openPage.value = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestHighestRefreshRate()
        locked.value = lockOn() && canLock(this)
        openPage.value = intent?.getStringExtra(OPEN)
        setContent {
            TallyTheme {
                if (locked.value) LockScreen(onUnlock = ::unlock) else TallyApp(openPage.value) { openPage.value = null }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (locked.value) unlock()
    }

    override fun onStop() {
        super.onStop()
        leftAt = SystemClock.elapsedRealtime()
        if (!isChangingConfigurations && lockOn() && !ownTrip && !prompting) locked.value = true
    }

    override fun onStart() {
        super.onStart()
        val away = if (leftAt > 0) SystemClock.elapsedRealtime() - leftAt else 0L
        if (ownTrip && away > 5 * 60_000 && lockOn()) locked.value = true
        ownTrip = false
        if (locked.value && !canLock(this)) locked.value = false
    }

    @Deprecated("Still used by the activity result launchers")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        ownTrip = true
        @Suppress("DEPRECATION") super.startActivityForResult(intent, requestCode, options)
    }

    @Deprecated("Still used by Google sign-in")
    override fun startIntentSenderForResult(
        intent: IntentSender, requestCode: Int, fillInIntent: Intent?, flagsMask: Int, flagsValues: Int, extraFlags: Int, options: Bundle?,
    ) {
        ownTrip = true
        @Suppress("DEPRECATION") super.startIntentSenderForResult(intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags, options)
    }

    private fun unlock() {
        if (prompting) return
        prompting = true
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                prompting = false
                locked.value = false
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                prompting = false
                // No fingerprint or screen lock on the phone any more: don't shut you out of your own app.
                if (errorCode in listOf(
                        BiometricPrompt.ERROR_NO_BIOMETRICS, BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL,
                        BiometricPrompt.ERROR_HW_NOT_PRESENT, BiometricPrompt.ERROR_HW_UNAVAILABLE,
                    ) && !canLock(this@MainActivity)
                ) locked.value = false
            }
        })
        runCatching { prompt.authenticate(promptInfo()) }.onFailure { prompting = false }
    }

    companion object {
        /** Extra on the intent naming a page to open, like "chat". */
        const val OPEN = "open"
        private const val authenticators =
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

        fun promptInfo(): BiometricPrompt.PromptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Tally")
            .setSubtitle("Use your fingerprint, face or phone PIN")
            .setAllowedAuthenticators(authenticators)
            .build()

        /** True when the phone has a fingerprint, face or screen lock that can unlock Tally. */
        fun canLock(context: android.content.Context): Boolean =
            BiometricManager.from(context).canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }
}
