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
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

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

private fun friendlyAuthError(e: Exception): String {
    val msg = (e.localizedMessage ?: e.message ?: "").trim()
    val lower = msg.lowercase()
    return when {
        e is NoCredentialException ->
            "Is device par koi Google account/credential available nahi mila. Phone me Google account add karo, phir dobara try karo."
        "no credential" in lower || "no credentials" in lower ->
            "Koi Google credential available nahi mila. Phone me Google account add/login karke dobara try karo."
        "network_error" in lower || "network" in lower || "unable to resolve host" in lower || "timeout" in lower ->
            "Network error during Google Sign-In. Internet check karo aur dobara try karo."
        "developer_error" in lower || "10:" in lower || "12500" in lower || "12501" in lower ->
            "Google Sign-In configuration error (SHA-1/SHA-256, package name, ya OAuth Web client ID mismatch). Firebase/Google Cloud settings check karo."
        "invalidcredential" in lower || "credential is incorrect" in lower || "malformed" in lower || "expired" in lower || "id token" in lower ->
            "Google/Firebase credential invalid ya expired mila. Dobara sign-in try karo. Agar issue rahe to google-services.json aur Web client ID verify karo."
        "audience" in lower || ("client" in lower && "not" in lower && "authorized" in lower) ->
            "OAuth client configuration mismatch. google-services.json / default_web_client_id (Web client ID) check karo."
        "sign_in_failed" in lower || "apiexception" in lower ->
            "Google Sign-In failed ($msg). Firebase me Google Sign-In enable hai aur SHA fingerprints sahi hain ye check karo."
        msg.isNotBlank() -> "Google Sign-In failed: $msg"
        else -> "Google Sign-In failed. Please try again."
    }
}

private suspend fun firebaseSignInWithGoogleIdToken(idToken: String) {
    val token = idToken.trim()
    if (token.isBlank()) error("Google ID token missing. Please try again.")
    val credential = GoogleAuthProvider.getCredential(token, null)
    val result = Firebase.auth.signInWithCredential(credential).await()
    val user = result.user ?: Firebase.auth.currentUser
    if (user == null) error("Firebase sign-in completed but no user session was created.")
    Log.i(AUTH_TAG, "Firebase sign-in success uid=${user.uid}")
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
        Log.w(AUTH_TAG, "Auto sign-in skipped: invalid/missing default_web_client_id")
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
            val cred = credentialManager.getCredential(context, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                firebaseSignInWithGoogleIdToken(token)
                if (Firebase.auth.currentUser != null) onAuthSuccess() else onUnauthenticated()
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(AUTH_TAG, "Auto sign-in skipped: ${e.localizedMessage ?: e.javaClass.simpleName}")
            onUnauthenticated()
        }
    }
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
        onAuthError("Google Sign-In config missing/invalid (default_web_client_id). Firebase google-services.json me Web OAuth client ID aur package SHA-1/SHA-256 add karo.")
        return
    }
    val activity = context as? Activity
    if (activity == null) {
        onAuthError("Google Sign-In start nahi ho saka (Activity context missing). App ko reopen karke try karo.")
        return
    }

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val googleCred = GoogleIdTokenCredential.createFrom(cred.data)
                firebaseSignInWithGoogleIdToken(googleCred.idToken)
                if (Firebase.auth.currentUser == null) {
                    onAuthError("Firebase sign-in session create nahi hui. Dobara try karo (Auth state confirm nahi hua).")
                    return@launch
                }
                onAuthSuccess()
            } else {
                onAuthError("Google Sign-In se valid credential nahi mila (unexpected credential type). Dobara try karo.")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(AUTH_TAG, "Google Sign-In cancelled/dismissed: ${e.message}")
            onAuthCancelled()
        } catch (e: NoCredentialException) {
            Log.e(AUTH_TAG, "No Google credential available", e)
            onAuthError(friendlyAuthError(e))
        } catch (e: GetCredentialException) {
            Log.e(AUTH_TAG, "Credential Manager sign-in error: ${e.type}: ${e.message}", e)
            onAuthError(friendlyAuthError(e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(AUTH_TAG, "Google Sign-In failed", e)
            onAuthError(friendlyAuthError(e))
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
