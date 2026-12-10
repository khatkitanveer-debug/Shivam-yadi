package com.example

import com.example.core.VoiceVocabulary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceVocabularyTest {

    private val companies = listOf("Beauty People", "Beauty Berry", "Mitali Tailors", "Harpic")

    @Test
    fun `exact match works`() {
        assertEquals("Beauty People", VoiceVocabulary.matchTerm("Beauty People", companies))
        assertEquals("Mitali Tailors", VoiceVocabulary.matchTerm("mitali tailors", companies))
    }

    @Test
    fun `mispronunciation resolves via phonetic skeleton`() {
        assertEquals("Beauty People", VoiceVocabulary.matchTerm("Buti pipal", companies))
        assertEquals("Beauty People", VoiceVocabulary.matchTerm("biti pipal", companies))
        assertEquals("Beauty People", VoiceVocabulary.matchTerm("Beuti pipal", companies))
        assertEquals("Harpic", VoiceVocabulary.matchTerm("harpik", companies))
    }

    @Test
    fun `abbreviation resolves via initials`() {
        assertEquals("Beauty People", VoiceVocabulary.matchTerm("BP", companies))
        assertEquals("Mitali Tailors", VoiceVocabulary.matchTerm("mt", companies))
    }

    @Test
    fun `learned alias resolves`() {
        val aliases = mapOf("buti_pipal" to "Beauty People")
        assertEquals("Beauty People", VoiceVocabulary.matchTerm("buti pipal", companies, aliases))
    }

    @Test
    fun `different companies stay distinct`() {
        // "Beauty Berry" is a separate company; must NOT resolve to Beauty People.
        assertEquals("Beauty Berry", VoiceVocabulary.matchTerm("beauty berry", companies))
        assertNull(VoiceVocabulary.matchTerm("totally unknown brand", companies))
    }

    @Test
    fun `fuzzy helper matches variants but rejects unrelated names`() {
        assertTrue(VoiceVocabulary.isFuzzyMatch("Buti pipal", "Beauty People"))
        assertTrue(VoiceVocabulary.isFuzzyMatch("BP", "Beauty People"))
        assertFalse(VoiceVocabulary.isFuzzyMatch("Beauty Berry", "Beauty People"))
        assertFalse(VoiceVocabulary.isFuzzyMatch("Harpic", "Mitali Tailors"))
    }

    @Test
    fun `similarity is bounded and sane`() {
        assertEquals(1.0, VoiceVocabulary.similarity("same", "same"), 0.001)
        assertTrue(VoiceVocabulary.similarity("", "x") == 0.0)
        assertTrue(VoiceVocabulary.similarity("beauty_people", "buti_pipal") > 0.0)
    }
}
