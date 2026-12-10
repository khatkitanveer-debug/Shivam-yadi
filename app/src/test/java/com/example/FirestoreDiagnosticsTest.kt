package com.example

import com.example.core.FirestoreDatabase
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirestoreDiagnosticsTest {

    @Test
    fun `blank and default ids resolve to the default database`() {
        assertTrue(FirestoreDatabase.isDefaultDatabaseId(""))
        assertTrue(FirestoreDatabase.isDefaultDatabaseId("   "))
        assertTrue(FirestoreDatabase.isDefaultDatabaseId("(default)"))
        assertTrue(FirestoreDatabase.isDefaultDatabaseId("DEFAULT"))
        assertFalse(FirestoreDatabase.isDefaultDatabaseId("ai-studio-android-shivamya"))
    }
}
