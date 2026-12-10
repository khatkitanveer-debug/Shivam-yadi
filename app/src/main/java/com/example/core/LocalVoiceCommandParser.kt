package com.example.core

import com.example.data.ParsedOrderLine
import com.example.data.ParsedVoiceCommand
import com.example.data.VoiceIntent

/**
 * Deterministic, on-device command parser (free/offline-friendly).
 * Handles common Hinglish/Hindi/Gujarati/English patterns used by this app.
 * Returns UNKNOWN when confidence is low so cloud AI can be used as optional fallback.
 */
object LocalVoiceCommandParser {

    private val showAllPhrases = listOf(
        "show all", "all orders", "all order", "sab order", "sab dikhao", "badha order", "badha dikhao", "બધા ઓર્ડર", "सब ऑर्डर"
    )

    fun parse(
        utterance: String,
        knownCompanies: List<String> = emptyList(),
        knownVendors: List<String> = emptyList(),
        companyAliases: Map<String, String> = emptyMap(),
        vendorAliases: Map<String, String> = emptyMap()
    ): ParsedVoiceCommand {
        val raw = utterance.trim()
        if (raw.isBlank()) return ParsedVoiceCommand(VoiceIntent.UNKNOWN, "", emptyList(), "Empty command")
        val lower = raw.lowercase()

        if (showAllPhrases.any { lower.contains(it) }) {
            return ParsedVoiceCommand(VoiceIntent.SHOW_ALL, "", emptyList(), "Showing all pending orders")
        }

        val search = detectSearch(raw, lower, knownCompanies, knownVendors, companyAliases, vendorAliases)
        if (search != null) return search

        val items = parseAddItems(raw, knownCompanies, companyAliases)
        if (items.isNotEmpty()) {
            return ParsedVoiceCommand(VoiceIntent.ADD_ORDER, "", items, "Parsed on device")
        }

        return ParsedVoiceCommand(VoiceIntent.UNKNOWN, "", emptyList(), "")
    }

    private fun detectSearch(
        raw: String,
        lower: String,
        knownCompanies: List<String>,
        knownVendors: List<String>,
        companyAliases: Map<String, String>,
        vendorAliases: Map<String, String>
    ): ParsedVoiceCommand? {
        val searchMarkers = listOf("ka order", "ki order", "nu order", "no order", "order batao", "order batavo", "order dikhao", "show order", "search ", "find ", "kidhar", "kya hai")
        val looksLikeSearch = searchMarkers.any { lower.contains(it) } || lower.startsWith("show ") || lower.startsWith("search ")
        if (!looksLikeSearch) return null

        val cleaned = raw
            .replace(Regex("(?i)\\b(show|search|find|order|ka|ki|ke|nu|no|batao|batavo|dikhao|please|kya|hai|kidhar|list)\\b"), " ")
            .replace(Regex("[?।|]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val query = TextNormalizer.normalizeDisplay(cleaned, 80)
        if (query.isBlank()) return ParsedVoiceCommand(VoiceIntent.SHOW_ALL, "", emptyList(), "Showing all pending orders")

        // Learned/fuzzy matching first: "buti pipal order" or "bp ka order" both resolve.
        val vendorHit = VoiceVocabulary.matchTerm(query, knownVendors, vendorAliases)
        if (vendorHit != null) return ParsedVoiceCommand(VoiceIntent.SEARCH_VENDOR, vendorHit, emptyList(), "Vendor search")

        val companyHit = VoiceVocabulary.matchTerm(query, knownCompanies, companyAliases)
        if (companyHit != null) return ParsedVoiceCommand(VoiceIntent.SEARCH_COMPANY, companyHit, emptyList(), "Company search")

        // Heuristic: if user said vendor/party word, prefer vendor search.
        return if (lower.contains("vendor") || lower.contains("party")) {
            ParsedVoiceCommand(VoiceIntent.SEARCH_VENDOR, query, emptyList(), "Vendor search")
        } else {
            ParsedVoiceCommand(VoiceIntent.SEARCH_COMPANY, query, emptyList(), "Company search")
        }
    }

    private fun parseAddItems(raw: String, knownCompanies: List<String>, companyAliases: Map<String, String>): List<ParsedOrderLine> {
        // Split by line breaks / separators common in speech-to-text.
        val segments = raw
            .replace("।", ".")
            .split(Regex("[\\n\\r\\.;]+"))
            .flatMap { part ->
                // also split on ", <number>" boundaries lightly by keeping as is; regex below extracts
                listOf(part)
            }
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val results = mutableListOf<ParsedOrderLine>()
        var lastCompany = ""
        for (segment in segments) {
            val parsed = parseSegment(segment, lastCompany, knownCompanies, companyAliases)
            if (parsed != null) {
                if (parsed.companyName.isNotBlank()) lastCompany = parsed.companyName
                results += parsed
            } else {
                // Try multiple entries inside one segment: "<company> pin 1 20 box pin 2 40 box"
                val multi = parseMultiItemSegment(segment, lastCompany, knownCompanies, companyAliases)
                if (multi.isNotEmpty()) {
                    lastCompany = multi.last().companyName.ifBlank { lastCompany }
                    results += multi
                }
            }
        }
        return results
    }

    private fun parseSegment(
        segment: String,
        lastCompany: String,
        knownCompanies: List<String>,
        companyAliases: Map<String, String>
    ): ParsedOrderLine? {
        val trimmed = segment.trim()
        // Pattern: <product/company text> <qty> <unit>
        val m = Regex("""(?i)^(.*?)[,\s]+(\d{1,6})\s*([a-zA-Z\u0A80-\u0AFF\u0900-\u097F]+)?\s*$""").find(trimmed) ?: run {
            // No quantity spoken: "Beauty People kajal add karo" → add with qty 1.
            return parseQtyLessSegment(trimmed, lastCompany, knownCompanies, companyAliases)
        }
        val beforeQty = m.groupValues[1].trim().trim(',', '-', ':')
        val qty = m.groupValues[2].toLongOrNull()?.coerceIn(1L, 1_000_000L) ?: return null
        val unit = TextNormalizer.normalizeUnit(m.groupValues[3].ifBlank { "Box" })
        if (beforeQty.isBlank()) return null

        val (company, product) = splitCompanyAndProduct(beforeQty, lastCompany, knownCompanies, companyAliases)
        if (company.isBlank() || product.isBlank()) return null
        return ParsedOrderLine(company, normalizeProduct(product), qty, unit)
    }

    private val qtyLessAddRegex = Regex("(?i)\\b(add karo|add kar do|add kar|add|karo|kar do|daalo|dalo|daal do|maaldo|mal do)\\b")

    private fun parseQtyLessSegment(
        segment: String,
        lastCompany: String,
        knownCompanies: List<String>,
        companyAliases: Map<String, String>
    ): ParsedOrderLine? {
        if (!qtyLessAddRegex.containsMatchIn(segment)) return null
        val cleaned = segment
            .replace(qtyLessAddRegex, " ")
            .replace(Regex("\\b(kar|do|de|please)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim(',', '-', ':', ' ')
        if (cleaned.isBlank()) return null
        val (company, product) = splitCompanyAndProduct(cleaned, lastCompany, knownCompanies, companyAliases)
        if (company.isBlank()) return null
        return ParsedOrderLine(company, normalizeProduct(product.ifBlank { cleaned }), 1L, "Box")
    }

    private fun parseMultiItemSegment(
        segment: String,
        lastCompany: String,
        knownCompanies: List<String>,
        companyAliases: Map<String, String>
    ): List<ParsedOrderLine> {
        // Find repeated "<name> <qty> <unit>" chunks.
        val regex = Regex("""(?i)([A-Za-z0-9\u0A80-\u0AFF\u0900-\u097F\s.\-#]+?)\s+(\d{1,6})\s*(box|boxes|pcs|pc|piece|pieces|doz|dozen|carton|ctn|packet|pkt|kg|set|bag|બોક્સ|પીસ|ડઝન|પેટી|પેકેટ|બોરી|बॉक्स|पीस|दर्जन|पेटी|पैकेट|बोरी)?(?=\s+[A-Za-z0-9\u0A80-\u0AFF\u0900-\u097F]|$)""")
        val matches = regex.findAll(segment).toList()
        if (matches.isEmpty()) return emptyList()
        val out = mutableListOf<ParsedOrderLine>()
        var company = lastCompany
        for ((idx, m) in matches.withIndex()) {
            var chunk = m.groupValues[1].trim().trim(',', '-', ':')
            val qty = m.groupValues[2].toLongOrNull()?.coerceIn(1L, 1_000_000L) ?: continue
            val unit = TextNormalizer.normalizeUnit(m.groupValues[3].ifBlank { "Box" })
            if (idx == 0) {
                val split = splitCompanyAndProduct(chunk, lastCompany, knownCompanies, companyAliases)
                company = split.first.ifBlank { company }
                chunk = split.second
            } else {
                // subsequent chunks may include company again; try to strip known/current company prefix
                val split = splitCompanyAndProduct(chunk, company, knownCompanies, companyAliases)
                if (split.first.isNotBlank()) company = split.first
                chunk = split.second
            }
            val product = normalizeProduct(chunk)
            if (company.isNotBlank() && product.isNotBlank()) {
                out += ParsedOrderLine(company, product, qty, unit)
            }
        }
        return out
    }

    private fun splitCompanyAndProduct(
        beforeQty: String,
        lastCompany: String,
        knownCompanies: List<String>,
        companyAliases: Map<String, String>
    ): Pair<String, String> {
        val text = beforeQty.trim()
        val known = knownCompanies.firstOrNull { c ->
            val k = c.trim()
            k.isNotBlank() && (text.equals(k, true) || text.startsWith(k + " ", true) || text.lowercase().startsWith(k.lowercase() + " "))
        }
        if (known != null) {
            val product = text.removeRange(0, known.length).trim().trim(',', '-', ':')
            return TextNormalizer.normalizeDisplay(known, 80) to product.ifBlank { text }
        }

        // Learned/fuzzy/abbreviation matching on the LEADING token prefixes:
        // "Buti pipal kajal" → company "Beauty People", product "kajal"; "BP kajal" too.
        val tokens = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isNotEmpty() && knownCompanies.isNotEmpty()) {
            for (k in minOf(tokens.size, 4) downTo 1) {
                val prefix = tokens.take(k).joinToString(" ")
                val hit = VoiceVocabulary.matchTerm(prefix, knownCompanies, companyAliases)
                if (hit != null) {
                    val product = tokens.drop(k).joinToString(" ").trim(',', '-', ':')
                    if (product.isNotBlank()) {
                        return TextNormalizer.normalizeDisplay(hit, 80) to product
                    }
                }
            }
        }

        if (lastCompany.isNotBlank()) {
            // No explicit company: treat as product under carried-forward company.
            return TextNormalizer.normalizeDisplay(lastCompany, 80) to text
        }
        // Heuristic: first 1-3 words as company when there are 4+ tokens, else fail-safe split.
        return if (tokens.size >= 4) {
            val company = tokens.take(2).joinToString(" ")
            val product = tokens.drop(2).joinToString(" ")
            TextNormalizer.normalizeDisplay(company, 80) to product
        } else if (tokens.size >= 2) {
            TextNormalizer.normalizeDisplay(tokens.first(), 80) to tokens.drop(1).joinToString(" ")
        } else {
            "" to text
        }
    }

    private fun normalizeProduct(raw: String): String {
        var p = raw.trim()
            .replace(Regex("(?i)\\bpin\\s*(no\\.?|number)?\\s*(\\d+)\\b"), "PIN No. $2")
            .replace(Regex("\\s+"), " ")
            .trim(' ', ',', '-', ':')
        p = TextNormalizer.normalizeDisplay(p, 120)
        return p
    }
}
