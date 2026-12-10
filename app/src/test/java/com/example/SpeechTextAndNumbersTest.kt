package com.example

import com.example.core.LocalVoiceCommandParser
import com.example.core.SpeechText
import com.example.data.VoiceIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Multi-language understanding + smart speech tests: spoken Hindi/Gujarati number words,
 * script detection for language-aware replies, and TTS text preparation that reads
 * names/shortcuts the way a human says them.
 */
class SpeechTextAndNumbersTest {

    // ---------------- spoken numbers (Hindi / Gujarati / Hinglish) ----------------

    @Test
    fun `hindi number word before unit becomes digits`() {
        assertEquals("beauty people kajal 20 box", SpeechTextAndNumbersFix.convert("beauty people kajal bees box"))
        assertEquals("crazy cat pin 1 10 dozen", SpeechTextAndNumbersFix.convert("crazy cat pin 1 das dozen"))
        assertEquals("mitali 50 kg", SpeechTextAndNumbersFix.convert("mitali pachas kg"))
    }

    @Test
    fun `verb kar do is never corrupted into a digit`() {
        assertEquals("add kar do", SpeechTextAndNumbersFix.convert("add kar do"))
        assertEquals("beauty people nail kar do", SpeechTextAndNumbersFix.convert("beauty people nail kar do"))
    }

    @Test
    fun `number word after number keyword becomes digits`() {
        assertEquals("pin number 20", SpeechTextAndNumbersFix.convert("pin number bees"))
        assertEquals("crazy cat pin number 3", SpeechTextAndNumbersFix.convert("crazy cat pin number teen"))
    }

    @Test
    fun `full order with spoken numbers parses as ADD_ORDER`() {
        val result = LocalVoiceCommandParser.parse("beauty people kajal bees box add karo", emptyList(), emptyList())
        assertEquals(VoiceIntent.ADD_ORDER, result.intent)
        assertEquals(20L, result.items[0].quantity)
    }

    @Test
    fun `gujarati spoken numbers parse`() {
        val result = LocalVoiceCommandParser.parse("beauty people kajal વીસ બોક્સ", emptyList(), emptyList())
        assertEquals(VoiceIntent.ADD_ORDER, result.intent)
        assertEquals(20L, result.items[0].quantity)
    }

    // ---------------- language detection (reply in the user's own language) ----------------

    @Test
    fun `gujarati script detected`() {
        assertEquals(SpeechText.LANG_GUJARATI, SpeechText.detectLanguage("ઓર્ડર ઉમેરાઈ ગયું"))
    }

    @Test
    fun `hindi script detected`() {
        assertEquals(SpeechText.LANG_HINDI, SpeechText.detectLanguage("ऑर्डर जुड़ गया"))
    }

    @Test
    fun `latin script detected as hinglish`() {
        assertEquals(SpeechText.LANG_ENGLISH, SpeechText.detectLanguage("beauty people kajal add karo"))
    }

    @Test
    fun `replies come in the user's language`() {
        assertTrue(SpeechText.couldNotParseReply(SpeechText.LANG_GUJARATI).contains("સમજાયું"))
        assertTrue(SpeechText.couldNotParseReply(SpeechText.LANG_HINDI).contains("समझ"))
        assertTrue(SpeechText.couldNotParseReply(SpeechText.LANG_ENGLISH).contains("Crazy Cat"))
        assertTrue(SpeechText.vendorMappedReply(SpeechText.LANG_HINDI, "Beauty People", "Mitali", false).contains("Mitali"))
        assertTrue(SpeechText.vendorMappedReply(SpeechText.LANG_GUJARATI, "Beauty People", "Mitali", true).contains("નવો વેન્ડર"))
    }

    // ---------------- smart TTS text preparation ----------------

    @Test
    fun `script segmentation separates gujarati and latin runs`() {
        val segments = SpeechText.splitByScript("Crazy Cat ના 20 Box")
        assertEquals(3, segments.size)
        assertEquals(SpeechText.SCRIPT_LATIN, segments[0].script)
        assertEquals("Crazy Cat", segments[0].text)
        assertEquals(SpeechText.SCRIPT_GUJARATI, segments[1].script)
        assertTrue(segments[1].text.contains("ના"))
        assertTrue(segments[1].text.contains("20"))
        assertEquals(SpeechText.SCRIPT_LATIN, segments[2].script)
        assertEquals("Box", segments[2].text)
    }

    @Test
    fun `devanagari run detected separately`() {
        val segments = SpeechText.splitByScript("Order जोड़ा gaya")
        assertTrue(segments.any { it.script == SpeechText.SCRIPT_DEVANAGARI })
        assertTrue(segments.any { it.script == SpeechText.SCRIPT_LATIN })
    }

    @Test
    fun `abbreviations expand for speech`() {
        assertEquals("PIN number 1", SpeechText.expandForSpeech("PIN No. 1"))
        assertTrue(SpeechText.expandForSpeech("20 Pcs").contains("pieces"))
        assertTrue(SpeechText.expandForSpeech("BP kajal").contains("B P"))
        assertTrue(SpeechText.expandForSpeech("5 kg").contains("kilo"))
    }
}

/** LocalVoiceCommandParser lives in the app codebase; helper keeps tests readable. */
private object SpeechTextAndNumbersFix {
    fun convert(text: String): String = LocalVoiceCommandParser.convertSpokenNumbers(text)
}
