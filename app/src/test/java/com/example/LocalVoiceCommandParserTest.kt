package com.example

import com.example.core.LocalVoiceCommandParser
import com.example.data.VoiceIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the "app asks like an AI" flow: a NEW brand/product spoken
 * without quantities ("beauty people nail") must parse as an ADD_ORDER candidate so
 * the vendor-ask dialog opens and the shop's vocabulary learns — never a dead-end error.
 */
class LocalVoiceCommandParserTest {

    private val companies = listOf("Crazy Cat", "Beauty People", "Beauty Berry")
    private val vendors = listOf("Mitali", "Hari Paan")

    @Test
    fun `bare brand and product becomes ADD_ORDER for new brand`() {
        val result = LocalVoiceCommandParser.parse("Beauty people nail", companies, vendors)
        assertEquals(VoiceIntent.ADD_ORDER, result.intent)
        assertEquals(1, result.items.size)
        assertEquals("Beauty People", result.items[0].companyName)
        assertEquals("nail", result.items[0].productName)
        assertEquals(1L, result.items[0].quantity)
    }

    @Test
    fun `unknown brand mention still becomes ADD_ORDER so vendor is asked`() {
        val result = LocalVoiceCommandParser.parse("beauty berry nail polish", listOf("Crazy Cat"), vendors)
        assertEquals(VoiceIntent.ADD_ORDER, result.intent)
        assertEquals("beauty berry", result.items[0].companyName)
        assertEquals("nail polish", result.items[0].productName)
    }

    @Test
    fun `command verbs are stripped from the mention`() {
        val result = LocalVoiceCommandParser.parse("please add beauty people kajal", companies, vendors)
        assertEquals(VoiceIntent.ADD_ORDER, result.intent)
        assertEquals("Beauty People", result.items[0].companyName)
        assertEquals("kajal", result.items[0].productName)
    }

    @Test
    fun `product for known brand is not mistaken for a search`() {
        // "beauty kajal" fuzzy-similar to "Beauty People" — must still be an ADD_ORDER,
        // not a search. (Regression guard for strict intent matching.)
        val result = LocalVoiceCommandParser.parse("beauty kajal add karo", companies, vendors)
        assertEquals(VoiceIntent.ADD_ORDER, result.intent)
        assertEquals("kajal", result.items[0].productName)
    }

    @Test
    fun `quantity line still parses with known company`() {
        val result = LocalVoiceCommandParser.parse("crazy cat pin 1 20 box", companies, vendors)
        assertEquals(VoiceIntent.ADD_ORDER, result.intent)
        assertEquals("Crazy Cat", result.items[0].companyName)
        assertEquals("PIN No. 1", result.items[0].productName)
        assertEquals(20L, result.items[0].quantity)
        assertEquals("Box", result.items[0].unit)
    }

    @Test
    fun `qty-less add karo splits two word brand from product`() {
        val result = LocalVoiceCommandParser.parse("beauty people kajal add karo", companies, vendors)
        assertEquals(VoiceIntent.ADD_ORDER, result.intent)
        assertEquals("Beauty People", result.items[0].companyName)
        assertEquals("kajal", result.items[0].productName)
    }

    @Test
    fun `numeric product keeps single word brand`() {
        // "amul butter 500 gm" style: the numeric token means brand is one word.
        val result = LocalVoiceCommandParser.parse("amul butter 500 gm 20 box", emptyList(), vendors)
        assertEquals(VoiceIntent.ADD_ORDER, result.intent)
        assertEquals("amul", result.items[0].companyName)
        assertTrue(result.items[0].productName.startsWith("butter"))
    }

    @Test
    fun `mispronounced brand resolves through learned alias`() {
        val aliases = mapOf("buti_pipal" to "Beauty People")
        val result = LocalVoiceCommandParser.parse("buti pipal kajal add karo", companies, vendors, aliases)
        assertEquals(VoiceIntent.ADD_ORDER, result.intent)
        assertEquals("Beauty People", result.items[0].companyName)
        assertEquals("kajal", result.items[0].productName)
    }

    @Test
    fun `abbreviation bp resolves to beauty people`() {
        val result = LocalVoiceCommandParser.parse("bp kajal add karo", companies, vendors)
        assertEquals(VoiceIntent.ADD_ORDER, result.intent)
        assertEquals("Beauty People", result.items[0].companyName)
        assertEquals("kajal", result.items[0].productName)
    }

    @Test
    fun `bare known vendor name is a search not an order`() {
        val result = LocalVoiceCommandParser.parse("mitali", companies, vendors)
        assertEquals(VoiceIntent.SEARCH_VENDOR, result.intent)
        assertEquals("Mitali", result.searchQuery)
    }

    @Test
    fun `known brand plus order word is a search`() {
        val result = LocalVoiceCommandParser.parse("crazy cat order", companies, vendors)
        assertEquals(VoiceIntent.SEARCH_COMPANY, result.intent)
        assertEquals("Crazy Cat", result.searchQuery)
    }

    @Test
    fun `known brand alone is a search`() {
        val result = LocalVoiceCommandParser.parse("beauty people", companies, vendors)
        assertEquals(VoiceIntent.SEARCH_COMPANY, result.intent)
    }

    @Test
    fun `bare mention carries brand forward across comma separated products`() {
        val result = LocalVoiceCommandParser.parse("beauty people nail, lipstick", companies, vendors)
        assertEquals(VoiceIntent.ADD_ORDER, result.intent)
        assertEquals(2, result.items.size)
        assertEquals("Beauty People", result.items[0].companyName)
        assertEquals("nail", result.items[0].productName)
        assertEquals("Beauty People", result.items[1].companyName)
        assertEquals("lipstick", result.items[1].productName)
    }

    @Test
    fun `pure quantity fragment is not treated as a brand`() {
        val result = LocalVoiceCommandParser.parse("20 box", companies, vendors)
        assertEquals(VoiceIntent.UNKNOWN, result.intent)
    }

    @Test
    fun `greeting only is not treated as a brand`() {
        val result = LocalVoiceCommandParser.parse("hello", companies, vendors)
        assertEquals(VoiceIntent.UNKNOWN, result.intent)
    }

    @Test
    fun `extractOrderMention strips verbs and digits`() {
        assertEquals("beauty people nail", LocalVoiceCommandParser.extractOrderMention("beauty people nail add karo"))
        assertEquals("crazy cat", LocalVoiceCommandParser.extractOrderMention("crazy cat order"))
        assertEquals("", LocalVoiceCommandParser.extractOrderMention("ok thanks"))
    }
}
