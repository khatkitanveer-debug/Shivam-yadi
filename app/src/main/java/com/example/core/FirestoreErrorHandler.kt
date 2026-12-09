package com.example.core

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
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

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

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

    val isUnavailable = rootError is FirebaseFirestoreException && rootError.code == FirebaseFirestoreException.Code.UNAVAILABLE
    val isPermission = rootError is FirebaseFirestoreException && rootError.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
    val friendly = when {
        currentUser == null -> "Sign in required. Please sign in again to sync with Cloud Firestore."
        isUnavailable -> "Network/offline issue. Your connection to Cloud Firestore is unavailable. Please check internet and try again."
        isPermission -> "Permission denied by Firestore rules. Please recheck sign-in and team/workspace access."
        rootError is FirebaseFirestoreException -> "Firestore ${operationType.value} failed (${rootError.code.name.lowercase().replace('_',' ')}). Please try again."
        else -> rootError.message ?: "Something went wrong while syncing with Cloud Firestore."
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("friendlyMessage", friendly)
        put("errorCode", (rootError as? FirebaseFirestoreException)?.code?.name)
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    Log.e("FirestoreError", "Firestore Error: $errorInfoJson")
    return friendly
}
