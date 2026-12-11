package com.example

import com.example.ui.ScanUiErrorReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The scan failure reason shown on the vendor-ask card must NEVER be blank or generic:
 * staff must see WHY the AI scan fell back to manual save (quota / network / app-check /
 * server). Every exception shape maps to a short, actionable line.
 */
class ScanUiErrorReasonTest {

    @Test
    fun `quota exhaustion gets a quota-specific reason`() {
        val reason = ScanUiErrorReason.shortReason(
            RuntimeException("Resource has been exhausted (e.g. check quota), 429")
        )
        assertTrue(reason.contains("quota"))
    }

    @Test
    fun `app check blocks are named explicitly`() {
        val reason = ScanUiErrorReason.shortReason(
            RuntimeException("App check failed: request rejected by appcheck verification")
        )
        assertTrue(reason.contains("App Check"))
    }

    @Test
    fun `timeouts get a slow-network reason`() {
        val reason = ScanUiErrorReason.shortReason(java.io.IOException("request timed out"))
        assertTrue(reason.contains("ધીમો") || reason.contains("network", ignoreCase = true) || reason.contains("નેટવર્ક"))
    }

    @Test
    fun `server overload gets a busy reason`() {
        val reason = ScanUiErrorReason.shortReason(
            RuntimeException("The service is currently unavailable, 503 overloaded")
        )
        assertTrue(reason.contains("busy"))
    }

    @Test
    fun `nested causes are unwrapped to find the real reason`() {
        val reason = ScanUiErrorReason.shortReason(
            RuntimeException("outer wrapper", java.io.IOException("Unable to resolve host firebaseml.googleapis.com"))
        )
        assertTrue(reason.contains("નેટવર્ક"))
    }

    @Test
    fun `unknown errors still get a non-empty fallback line`() {
        val reason = ScanUiErrorReason.shortReason(RuntimeException(null as String?))
        assertTrue(reason.isNotBlank())
        assertTrue(reason.contains("AI"))
    }

    @Test
    fun `permission errors are surfaced as access blocked`() {
        val reason = ScanUiErrorReason.shortReason(RuntimeException("request denied: 403 permission denied"))
        assertTrue(reason.contains("permission") || reason.contains("blocked"))
    }

    @Test
    fun `reason is always a single short line`() {
        val reason = ScanUiErrorReason.shortReason(RuntimeException("Resource has been exhausted (e.g. check quota)"))
        assertEquals(1, reason.lines().size)
        assertTrue(reason.length < 80)
    }
}
