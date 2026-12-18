package com.chanuka.tally.data.auth

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Asks Google for read-only Gmail access (and the hidden Drive app folder for backup).
 * Needs the Android OAuth client in Google Cloud with this app's package name and SHA-1.
 * No web client or server is involved: the token stays on the phone.
 */
object GoogleAuth {
    const val GMAIL_READONLY = "https://www.googleapis.com/auth/gmail.readonly"
    const val DRIVE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"

    sealed interface Result {
        data class Token(val accessToken: String) : Result
        /** The user has to approve on a Google screen first. */
        data class NeedsApproval(val intent: PendingIntent) : Result
        data class Failed(val message: String) : Result
    }

    private fun request() = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(GMAIL_READONLY), Scope(DRIVE_APPDATA)))
        .build()

    /** Silent when access was already given; otherwise returns the approval screen to show. */
    suspend fun authorize(context: Context): Result = suspendCancellableCoroutine { cont ->
        Identity.getAuthorizationClient(context).authorize(request())
            .addOnSuccessListener { r -> cont.resume(toResult(r)) }
            .addOnFailureListener { e -> cont.resume(Result.Failed(e.message ?: "Google sign-in failed")) }
    }

    /** Reads the result after the approval screen closes. */
    fun fromIntent(context: Context, data: Intent?): Result = try {
        toResult(Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data))
    } catch (e: Exception) {
        Result.Failed(e.message ?: "Google sign-in was cancelled")
    }

    private fun toResult(r: AuthorizationResult): Result {
        val pending = r.pendingIntent
        return when {
            r.hasResolution() && pending != null -> Result.NeedsApproval(pending)
            // Google lets you untick boxes on its screen. Without the Gmail box, nothing can be read.
            r.accessToken != null && r.grantedScopes.isNotEmpty() && GMAIL_READONLY !in r.grantedScopes ->
                Result.Failed("Gmail access wasn't allowed. Tap Connect Gmail and tick \"View your email messages and settings\" on Google's screen.")
            r.accessToken != null -> Result.Token(r.accessToken!!)
            else -> Result.Failed("Google gave no access")
        }
    }

    /** Drops a token Google won't accept, so the next sign-in asks again. */
    suspend fun forget(context: Context, token: String) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching { com.google.android.gms.auth.GoogleAuthUtil.clearToken(context, token) }
    }

}
