package com.example.core

import com.google.firebase.firestore.FirebaseFirestoreException
import java.io.IOException

/**
 * Diagnostic breakdown of a Firestore failure.
 *
 * The app used to collapse every `UNAVAILABLE` into a generic "internet is off"
 * message and hid the actual SDK exception. That made real backend problems
 * (wrong database id, rules, App Check, auth token, DNS/TLS) impossible to
 * distinguish from a genuinely offline phone. This model keeps the raw facts
 * next to the friendly text so the UI/log always shows what actually failed.
 */
data class FirestoreErrorDetails(
    val exceptionClass: String,
    val firestoreCode: String?,
    val rawMessage: String,
    val isOffline: Boolean,
    val isPermissionDenied: Boolean,
    val isNotFound: Boolean,
    val isUnauthenticated: Boolean,
    val isDatabaseConfigError: Boolean
) {
    /** Compact one-line suffix used in the UI and logs. */
    fun format(): String = buildString {
        append("[Details] ")
        append(exceptionClass)
        firestoreCode?.let { append(" | code=").append(it) }
        append(" | message=").append(rawMessage)
    }
}

/** Finds the first [FirebaseFirestoreException] in the cause chain. */
fun Throwable.findFirestoreException(): FirebaseFirestoreException? =
    generateSequence(this) { it.cause }
        .filterIsInstance<FirebaseFirestoreException>()
        .firstOrNull()

/** Builds a diagnostic breakdown for any throwable. */
fun Throwable.toFirestoreErrorDetails(): FirestoreErrorDetails {
    val firestoreException = findFirestoreException()
    val root = firestoreException ?: this
    val code = firestoreException?.code
    val causeChain = generateSequence(this) { it.cause }.toList()
    val isOffline = code == FirebaseFirestoreException.Code.UNAVAILABLE ||
        code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ||
        causeChain.any { it is IOException }
    return FirestoreErrorDetails(
        exceptionClass = root::class.java.name,
        firestoreCode = code?.name,
        rawMessage = root.message?.takeIf { it.isNotBlank() } ?: root.toString(),
        isOffline = isOffline,
        isPermissionDenied = code == FirebaseFirestoreException.Code.PERMISSION_DENIED,
        isNotFound = code == FirebaseFirestoreException.Code.NOT_FOUND,
        isUnauthenticated = code == FirebaseFirestoreException.Code.UNAUTHENTICATED,
        isDatabaseConfigError = code == FirebaseFirestoreException.Code.NOT_FOUND ||
            code == FirebaseFirestoreException.Code.FAILED_PRECONDITION
    )
}

/** True when the failure means "Firestore/backend unreachable right now". */
fun Throwable.isOfflineFirestoreError(): Boolean = toFirestoreErrorDetails().isOffline
