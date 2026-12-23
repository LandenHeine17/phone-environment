package dev.landen.env.google

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import java.security.MessageDigest
import kotlin.coroutines.resume

/** What happened when we asked Google for access. */
sealed interface GoogleAuth {
    data class Token(val token: String) : GoogleAuth
    /** Google needs to show its own consent screen first. */
    data class NeedsYou(val intent: PendingIntent) : GoogleAuth
    data class Failed(val why: String) : GoogleAuth
}

/**
 * Google's own sign-in sheet (through Play services) for exactly one kind of access: read-only Gmail,
 * or Google Tasks. Tokens stay with Play services; nothing is kept here.
 *
 * It needs your Google Cloud project with an Android OAuth client for this app (Settings shows how).
 */
class GoogleAccess(context: Context, private val scope: String) {
    private val app = context.applicationContext

    /** From an Activity, so Google's sheet can show. From the background it only succeeds silently. */
    suspend fun authorize(context: Context = app): GoogleAuth = runCatching {
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(scope))).build()
        Identity.getAuthorizationClient(context).authorize(request).await().toAuth()
    }.getOrElse { failure(it) }

    /** After Google's sheet comes back. */
    fun finish(context: Context, data: Intent?): GoogleAuth = runCatching {
        Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data).toAuth()
    }.getOrElse { failure(it) }

    private fun AuthorizationResult.toAuth(): GoogleAuth {
        val pending = pendingIntent
        val access = accessToken
        return when {
            hasResolution() && pending != null -> GoogleAuth.NeedsYou(pending)
            access != null -> GoogleAuth.Token(access)
            else -> GoogleAuth.Failed("Google didn't give access. Try again.")
        }
    }

    private fun failure(e: Throwable): GoogleAuth.Failed {
        val code = (e as? ApiException)?.statusCode
        Log.w(TAG, "authorize failed: ${e.javaClass.simpleName} $code")
        return GoogleAuth.Failed(
            when (code) {
                10 -> "Google doesn't know this app yet. Add an Android OAuth client with the package name and SHA-1 shown here, then try again."
                7 -> "No internet connection."
                12501, 16 -> "Sign-in was cancelled."
                else -> "Google sign-in didn't work${if (code != null) " (code $code)" else ""}. Check the steps here."
            },
        )
    }

    companion object {
        private const val TAG = "EnvGoogle"

        /** The SHA-1 of this build's signing key, which the Google Cloud OAuth client needs. */
        fun signingSha1(context: Context): String? = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val cert = info.signingInfo?.apkContentsSigners?.firstOrNull() ?: return null
            MessageDigest.getInstance("SHA-1").digest(cert.toByteArray()).joinToString(":") { "%02X".format(it) }
        }.getOrNull()
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWith(Result.failure(it)) }
    addOnCanceledListener { cont.cancel() }
}
