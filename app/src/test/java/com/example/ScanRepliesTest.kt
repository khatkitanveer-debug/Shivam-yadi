package com.example

import com.example.core.SpeechText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Camera scan flow replies: wall/person rejection must speak a clear Gujarati/Hindi/
 * Hinglish instruction, and save/ask-vendor replies must name the product type + vendor.
 */
class ScanRepliesTest {

    @Test
    fun `wall rejection asks staff to point camera at product`() {
        val msg = SpeechText.scanRejectedReply(SpeechText.LANG_GUJARATI, "WALL")
        assertTrue(msg.contains("દિવાલ"))
        assertTrue(msg.contains("ફરી ખેંચો") || msg.contains("ખેંચો"))
    }

    @Test
    fun `person rejection never treats a human as a product`() {
        val msg = SpeechText.scanRejectedReply(SpeechText.LANG_GUJARATI, "PERSON")
        assertTrue(msg.contains("વ્યક્તિ"))
        val msgHi = SpeechText.scanRejectedReply(SpeechText.LANG_HINDI, "PERSON")
        assertTrue(msgHi.contains("व्यक्ति"))
    }

    @Test
    fun `blurry and dark have their own instructions`() {
        assertTrue(SpeechText.scanRejectedReply(SpeechText.LANG_GUJARATI, "BLURRY").contains("ઝાંખો"))
        assertTrue(SpeechText.scanRejectedReply(SpeechText.LANG_GUJARATI, "DARK").contains("ઘાટો"))
    }

    @Test
    fun `unknown rejection still guides to product photo`() {
        val msg = SpeechText.scanRejectedReply(SpeechText.LANG_GUJARATI, "NOT_PRODUCT")
        assertTrue(msg.contains("પ્રોડક્ટ"))
    }

    @Test
    fun `scan saved reply names product type and vendor`() {
        val msg = SpeechText.scanSavedReply(SpeechText.LANG_GUJARATI, "Rubber", "ABC Party", false)
        assertTrue(msg.contains("Rubber"))
        assertTrue(msg.contains("ABC Party"))
        val newVendorMsg = SpeechText.scanSavedReply(SpeechText.LANG_GUJARATI, "Finger Rings", "Shree Traders", true)
        assertTrue(newVendorMsg.contains("નવો વેન્ડર"))
        assertTrue(newVendorMsg.contains("Shree Traders"))
    }

    @Test
    fun `scan ask vendor reply speaks the question`() {
        val msg = SpeechText.scanAskVendorReply(SpeechText.LANG_GUJARATI, "Bracelet")
        assertTrue(msg.contains("Bracelet"))
        assertTrue(msg.contains("વેન્ડર"))
        assertTrue(msg.contains("બોલો") || msg.contains("લખો"))
    }

    @Test
    fun `english and hinglish replies fall back cleanly`() {
        assertTrue(SpeechText.scanSavedReply(SpeechText.LANG_ENGLISH, "Rubber", "ABC Party", false).contains("ABC Party"))
        assertTrue(SpeechText.scanAskVendorReply(SpeechText.LANG_ENGLISH, "Rubber").contains("vendor"))
    }

    @Test
    fun `manual fallback reply never loses the photo promise`() {
        // When the AI scan is unreachable the flow must still complete by hand:
        // the spoken reply promises name + vendor entry AND that the photo is kept.
        val gu = SpeechText.scanManualFallbackReply(SpeechText.LANG_GUJARATI)
        assertTrue(gu.contains("સાચવો"))
        assertTrue(gu.contains("ફોટો"))
        val hi = SpeechText.scanManualFallbackReply(SpeechText.LANG_HINDI)
        assertTrue(hi.contains("वेंडर"))
        val en = SpeechText.scanManualFallbackReply(SpeechText.LANG_ENGLISH)
        assertTrue(en.contains("vendor"))
        assertTrue(en.contains("photo"))
    }
}
