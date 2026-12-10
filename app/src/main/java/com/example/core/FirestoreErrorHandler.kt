package com.example.core

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

/**
 * Friendly message plus the raw diagnostic facts for one Firestore failure.
 * The UI shows both so a wrong database id / rules / App Check / auth-token
 * problem is never disguised as "internet is off".
 */
data class FirestoreErrorReport(
    val details: FirestoreErrorDetails,
    val userMessage: String
)

fun describeFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?
): FirestoreErrorReport {
    val details = exception.toFirestoreErrorDetails()

    val auth = FirebaseAuth.getInstance()
    val currentUser = auth.currentUser

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val friendly = when {
        currentUser == null || details.isUnauthenticated ->
            "Sign in required. Please sign in again to sync with Cloud Firestore."
        details.isOffline ->
            "Network/offline issue. Your connection to Cloud Firestore is unavailable. Please check internet and try again."
        details.isPermissionDenied ->
            "Permission denied by Firestore rules. Please recheck sign-in and team/workspace access."
        details.isNotFound ->
            "Firestore database or document not found. Check that the app is pointed at the Firestore database that actually exists in this Firebase project."
        details.isDatabaseConfigError ->
            "Firestore rejected the request because of a database/configuration precondition. Check the database id, rules and indexes."
        details.firestoreCode != null ->
            "Firestore ${operationType.value} failed (${details.firestoreCode.lowercase().replace('_', ' ')}). Please try again."
        else -> details.rawMessage
    }

    val errorInfoJson = JSONObject().apply {
        put("error", details.rawMessage)
        put("friendlyMessage", friendly)
        put("exceptionClass", details.exceptionClass)
        put("errorCode", details.firestoreCode)
        put("isOffline", details.isOffline)
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    Log.e("FirestoreError", "Firestore Error: $errorInfoJson")
    return FirestoreErrorReport(details, "$friendly\n${details.format()}")
}

/** Backwards-compatible helper: returns the user-facing message (always logs). */
fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?
): String = describeFirestoreError(exception, operationType, path).userMessage
