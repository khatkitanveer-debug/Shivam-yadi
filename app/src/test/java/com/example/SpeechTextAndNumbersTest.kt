package com.example

import com.example.core.LocalVoiceCommandParser
import com.example.core.SpeechText
import com.example.data.VoiceIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `symbols and company suffixes are spoken naturally`() {
        assertTrue(SpeechText.expandForSpeech("₹ 500").contains("rupees"))
        assertTrue(SpeechText.expandForSpeech("20%").contains("percent"))
        assertTrue(SpeechText.expandForSpeech("M/s Beauty People").contains("messrs"))
        assertTrue(SpeechText.expandForSpeech("ABC Pvt Ltd").contains("private limited"))
    }

    @Test
    fun `vendor question sounds friendly and stays short`() {
        val gu = SpeechText.vendorQuestionReply(SpeechText.LANG_GUJARATI, "Crazy")
        assertTrue(gu.contains("બોલો"))
        assertTrue(gu.contains("Crazy"))
        assertFalse(gu.contains("\n"))
    }

    @Test
    fun `hindi and gujarati command verbs are understood`() {
        val hi = LocalVoiceCommandParser.parse("beauty people kajal जोड़ो", emptyList(), emptyList())
        assertEquals(VoiceIntent.ADD_ORDER, hi.intent)
        assertEquals("beauty people", hi.items[0].companyName)
        assertEquals("kajal", hi.items[0].productName)

        val gu = LocalVoiceCommandParser.parse("crazy cat pin 1 ઉમેરો", emptyList(), emptyList())
        assertEquals(VoiceIntent.ADD_ORDER, gu.intent)
        assertEquals("crazy cat", gu.items[0].companyName)
        // Index digit stays part of the product name; standardised form is PIN No. 1.
        assertEquals("PIN No. 1", gu.items[0].productName)
        assertEquals(1L, gu.items[0].quantity)
    }

    @Test
    fun `hindi units like peti and darjan parse`() {
        val result = LocalVoiceCommandParser.parse("crazy cat pin 1 das peti", emptyList(), emptyList())
        assertEquals(VoiceIntent.ADD_ORDER, result.intent)
        assertEquals(10L, result.items[0].quantity)
        assertEquals("Carton", result.items[0].unit)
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
