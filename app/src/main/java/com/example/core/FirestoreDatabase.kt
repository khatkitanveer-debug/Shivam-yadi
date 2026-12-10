package com.example.core

import android.content.Context
import android.util.Log
import com.example.R
import com.google.firebase.firestore.FirebaseFirestore

/**
 * Resolves the Firestore database the app should talk to.
 *
 * Background: the app used to be hard-wired to a *named* AI Studio database id
 * (`ai-studio-android-...`). If the Firebase project actually contains the
 * `(default)` database, the client points at a database that does not exist,
 * Firestore reports the operation as unavailable, and the UI used to blame the
 * internet. `(default)` / blank now resolves to the project's default database;
 * a real named id still uses that named database.
 */
object FirestoreDatabase {
    private const val TAG = "FirestoreDatabase"

    fun configuredDatabaseId(context: Context): String =
        context.applicationContext.getString(R.string.firestore_database_id).trim()

    fun isDefaultDatabaseId(databaseId: String): Boolean =
        databaseId.isBlank() ||
            databaseId.equals("(default)", ignoreCase = true) ||
            databaseId.equals("default", ignoreCase = true)

    fun get(context: Context): FirebaseFirestore {
        val configured = configuredDatabaseId(context)
        val useDefault = isDefaultDatabaseId(configured)
        Log.i(TAG, "Firestore database resolved: ${if (useDefault) "(default)" else configured}")
        return if (useDefault) {
            FirebaseFirestore.getInstance()
        } else {
            FirebaseFirestore.getInstance(configured)
        }
    }
}
