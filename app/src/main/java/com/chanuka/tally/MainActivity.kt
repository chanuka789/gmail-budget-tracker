package com.chanuka.tally

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.chanuka.tally.data.TallyRepository
import com.chanuka.tally.ui.LockScreen
import com.chanuka.tally.ui.TallyApp
import com.chanuka.tally.ui.theme.TallyTheme

/** FragmentActivity so the fingerprint prompt can show. */
class MainActivity : FragmentActivity() {
    private val locked = mutableStateOf(false)
    private var leftAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestHighestRefreshRate()
        locked.value = TallyRepository.get(this).prefs.value.lock
        setContent {
            TallyTheme {
                if (locked.value) LockScreen(onUnlock = ::unlock) else TallyApp()
            }
        }
        if (locked.value) unlock()
    }

    override fun onStop() {
        super.onStop()
        leftAt = System.currentTimeMillis()
    }

    override fun onStart() {
        super.onStart()
        // Lock again after a minute away, so a quick trip to Gmail or Google's sign-in doesn't ask again.
        if (leftAt > 0 && System.currentTimeMillis() - leftAt > 60_000 && TallyRepository.get(this).prefs.value.lock) {
            locked.value = true
            unlock()
        }
    }

    private fun unlock() {
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { locked.value = false }
        })
        runCatching {
            prompt.authenticate(
                BiometricPrompt.PromptInfo.Builder()
                    .setTitle("Unlock Tally")
                    .setSubtitle("Use your fingerprint, face or phone PIN")
                    .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
                    .build(),
            )
        }.onFailure { locked.value = false }
    }
}
