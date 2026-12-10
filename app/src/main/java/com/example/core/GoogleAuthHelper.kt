package com.example.core

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

private const val AUTH_TAG = "Auth"

private fun readWebClientId(context: Context): String {
    return try {
        context.getString(R.string.default_web_client_id).trim()
    } catch (_: Exception) {
        ""
    }
}

private fun isValidWebClientId(clientId: String): Boolean {
    // default_web_client_id is the OAuth Web client ID (ends with .apps.googleusercontent.com)
    // and must not be a placeholder/unresolved resource.
    return clientId.isNotBlank() &&
        !clientId.contains("CHANGE_ME", ignoreCase = true) &&
        clientId.endsWith(".apps.googleusercontent.com")
}

private fun maskClientId(clientId: String): String {
    if (clientId.isBlank()) return "<blank>"
    return if (clientId.length <= 18) clientId else clientId.take(12) + "..." + clientId.takeLast(18)
}

private fun diagnosticPrefix(context: Context, clientId: String): String {
    val pkg = runCatching { context.packageName }.getOrDefault("?")
    return "pkg=$pkg, webClientId=${maskClientId(clientId)}"
}

private fun formatException(e: Throwable): String {
    val type = e::class.simpleName ?: "Exception"
    val msg = (e.localizedMessage ?: e.message ?: "").trim().ifBlank { "no message" }
    val code = (e as? FirebaseAuthException)?.errorCode?.let { ", code=$it" } ?: ""
    return "$type$code: $msg"
}

private fun friendlyAuthError(context: Context, clientId: String, e: Exception): String {
    val msg = (e.localizedMessage ?: e.message ?: "").trim()
    val lower = msg.lowercase()
    val base = when {
        e is NoCredentialException ->
            "Is device par koi Google account/credential available nahi mila. Phone me Google account add/login karo, phir dobara try karo."
        "no credential" in lower || "no credentials" in lower ->
            "Koi Google credential available nahi mila. Phone me Google account add/login karke dobara try karo."
        "network_error" in lower || "network" in lower || "unable to resolve host" in lower || "timeout" in lower ->
            "Network error during Google Sign-In. Internet check karo aur dobara try karo."
        "developer_error" in lower || "10:" in lower || "12500" in lower || "12501" in lower ->
            "Google Sign-In configuration error (SHA-1/SHA-256, package name, ya OAuth Web client ID mismatch). Firebase/Google Cloud settings check karo."
        "invalidcredential" in lower || "credential is incorrect" in lower || "malformed" in lower || "expired" in lower || "id token" in lower ->
            "Google/Firebase credential invalid ya expired mila. Dobara try karo. Agar issue rahe to google-services.json aur Web client ID verify karo."
        "audience" in lower || ("client" in lower && "not" in lower && "authorized" in lower) ->
            "OAuth client configuration mismatch. google-services.json / default_web_client_id (Web client ID) check karo."
        "sign_in_failed" in lower || "apiexception" in lower ->
            "Google Sign-In failed. Firebase me Google provider enable hai aur SHA fingerprints sahi hain ye check karo."
        msg.isNotBlank() -> "Google Sign-In failed."
        else -> "Google Sign-In failed. Please try again."
    }
    // Always include actual exception details so failure is never hidden.
    return "$base\n[${diagnosticPrefix(context, clientId)}]\n${formatException(e)}"
}

private suspend fun firebaseSignInWithGoogleIdToken(idToken: String): String {
    val token = idToken.trim()
    if (token.isBlank()) error("Google ID token missing. Please try again.")
    val credential = GoogleAuthProvider.getCredential(token, null)
    val result = withTimeout(20_000) {
        Firebase.auth.signInWithCredential(credential).await()
    }
    val user = result.user ?: Firebase.auth.currentUser
    if (user == null) error("Firebase sign-in completed but no user session was created (auth.currentUser is null).")
    // Force-refresh token to confirm Firebase session is actually usable before moving ahead.
    runCatching {
        withTimeout(15_000) { user.getIdToken(true).await() }
    }.onFailure {
        Log.w(AUTH_TAG, "Firebase token refresh warning after sign-in: ${it.localizedMessage}", it)
    }
    Log.i(AUTH_TAG, "Firebase sign-in success uid=${user.uid}")
    return user.uid
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val clientId = readWebClientId(context)
    if (!isValidWebClientId(clientId)) {
        Log.w(AUTH_TAG, "Auto sign-in skipped: invalid/missing default_web_client_id (${diagnosticPrefix(context, clientId)})")
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    scope.launch {
        try {
            withTimeout(20_000) {
                val cred = credentialManager.getCredential(context, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    firebaseSignInWithGoogleIdToken(token)
                    if (Firebase.auth.currentUser != null) onAuthSuccess() else onUnauthenticated()
                } else {
                    onUnauthenticated()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(AUTH_TAG, "Auto sign-in skipped: ${formatException(e)}")
            onUnauthenticated()
        }
    }
}

private suspend fun getGoogleIdTokenCredential(
    activity: Activity,
    credentialManager: CredentialManager,
    request: GetCredentialRequest
): GoogleIdTokenCredential {
    val cred = credentialManager.getCredential(activity, request).credential
    if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        return GoogleIdTokenCredential.createFrom(cred.data)
    }
    val actualType = if (cred is CustomCredential) cred.type else (cred::class.simpleName ?: "unknown")
    error("Unexpected credential type: $actualType")
}

private fun shouldTryFallbackAfter(e: Exception): Boolean {
    val msg = ((e.localizedMessage ?: e.message ?: "") + " " + (e::class.simpleName ?: "")).lowercase()
    return e is NoCredentialException ||
        e is GetCredentialCancellationException ||
        "reauth" in msg ||
        "[16]" in msg ||
        "account reauth failed" in msg ||
        "no credential" in msg ||
        "user canceled" in msg ||
        "cancelled" in msg
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val clientId = readWebClientId(context)
    if (!isValidWebClientId(clientId)) {
        val pkg = runCatching { context.packageName }.getOrDefault("?")
        onAuthError(
            "Google Sign-In config missing/invalid.\n" +
                "pkg=$pkg\n" +
                "default_web_client_id=${maskClientId(clientId)}\n" +
                "Fix: Firebase google-services.json (Web OAuth client) + SHA-1/SHA-256 add karo, phir fresh build install karo."
        )
        return
    }
    val activity = context as? Activity
    if (activity == null) {
        onAuthError("Google Sign-In start nahi ho saka (Activity context missing). App reopen karo.\n[${diagnosticPrefix(context, clientId)}]")
        return
    }

    Log.i(AUTH_TAG, "Google Sign-In clicked (${diagnosticPrefix(context, clientId)})")

    // Primary: Google Sign-In button flow. Fallback: Google ID option (chooser/any account) for
    // cases like [16] Account reauth failed / no credential / stale credential-manager state.
    val primaryRequest = GetCredentialRequest.Builder()
        .addCredentialOption(GetSignInWithGoogleOption.Builder(serverClientId = clientId).build())
        .build()
    val fallbackRequest = GetCredentialRequest.Builder()
        .addCredentialOption(
            GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(clientId)
                .setAutoSelectEnabled(false)
                .build()
        )
        .build()

    scope.launch {
        try {
            withTimeout(60_000) {
                val primaryResult = runCatching {
                    getGoogleIdTokenCredential(activity, credentialManager, primaryRequest)
                }
                val googleCred = primaryResult.getOrElse { primaryErr ->
                    val e = primaryErr as? Exception ?: Exception(primaryErr)
                    if (!shouldTryFallbackAfter(e)) throw e
                    Log.w(AUTH_TAG, "Primary Google sign-in failed, trying fallback. reason=${formatException(e)}")
                    runCatching {
                        getGoogleIdTokenCredential(activity, credentialManager, fallbackRequest)
                    }.getOrElse { fallbackErr ->
                        val fe = fallbackErr as? Exception ?: Exception(fallbackErr)
                        val combined = "Primary: ${formatException(e)}\nFallback: ${formatException(fe)}"
                        throw Exception("Google Sign-In failed after fallback. $combined", fe)
                    }
                }

                firebaseSignInWithGoogleIdToken(googleCred.idToken)
                val signedInUser = Firebase.auth.currentUser
                if (signedInUser == null) {
                    onAuthError(
                        "Firebase sign-in session create nahi hui (auth.currentUser null).\n" +
                            "[${diagnosticPrefix(context, clientId)}]\n" +
                            "FirebaseAuth.signInWithCredential ke baad session confirm nahi hua."
                    )
                    return@withTimeout
                }
                Log.i(AUTH_TAG, "Sign-in flow complete, handing off to AuthStateListener/UI uid=${signedInUser.uid}")
                onAuthSuccess()
            }
        } catch (e: GetCredentialCancellationException) {
            // Should usually be handled by fallback, but keep safe user-visible diagnostic.
            Log.w(AUTH_TAG, "Google Sign-In cancelled/reauth issue: ${formatException(e)}")
            onAuthError(
                "Google Sign-In cancel/reauth issue aaya.\n" +
                    "[${diagnosticPrefix(context, clientId)}]\n${formatException(e)}\n" +
                    "Tip: Device me Google account re-login karo, phir app retry karo."
            )
            onAuthCancelled()
        } catch (e: NoCredentialException) {
            Log.e(AUTH_TAG, "No Google credential available", e)
            onAuthError(friendlyAuthError(context, clientId, e))
        } catch (e: GetCredentialException) {
            Log.e(AUTH_TAG, "Credential Manager sign-in error: ${e.type}: ${e.message}", e)
            onAuthError(friendlyAuthError(context, clientId, e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(AUTH_TAG, "Google Sign-In failed", e)
            onAuthError(friendlyAuthError(context, clientId, e))
        }
    }
}

fun performGoogleSignOut(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(AUTH_TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}
