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
        "show all", "all orders", "all order", "sab order", "sab dikhao", "badha order", "badha dikhao",
        "બધા ઓર્ડર", "બધા ઓર્ડર બતાવો", "બધું બતાવો", "ઓર્ડર બતાવો",
        "सब ऑर्डर", "सारे ऑर्डर", "सब दिखाओ", "ऑर्डर दिखाओ"
    )

    fun parse(
        utterance: String,
        knownCompanies: List<String> = emptyList(),
        knownVendors: List<String> = emptyList(),
        companyAliases: Map<String, String> = emptyMap(),
        vendorAliases: Map<String, String> = emptyMap()
    ): ParsedVoiceCommand {
        val raw = convertSpokenNumbers(utterance.trim())
        if (raw.isBlank()) return ParsedVoiceCommand(VoiceIntent.UNKNOWN, "", emptyList(), "Empty command")
        val lower = raw.lowercase()

        if (showAllPhrases.any { lower.contains(it) }) {
            return ParsedVoiceCommand(VoiceIntent.SHOW_ALL, "", emptyList(), "Showing all pending orders")
        }

        val search = detectSearch(raw, lower, knownCompanies, knownVendors, companyAliases, vendorAliases)
        if (search != null) return search

        // A bare known name ("crazy cat order", "mitali") with no quantity spoken is a
        // SHOW request, not an add — do this before the add parsing kicks in. STRICT
        // matching only: fuzzy would misroute "beauty kajal" (an order) into a search.
        if (!raw.contains(Regex("\\d"))) {
            val quickMention = extractOrderMention(raw)
            if (quickMention.isNotBlank() && quickMention.split(Regex("\\s+")).size <= 2) {
                val companyHit = VoiceVocabulary.strictMatchTerm(quickMention, knownCompanies, companyAliases)
                if (companyHit != null) {
                    return ParsedVoiceCommand(VoiceIntent.SEARCH_COMPANY, companyHit, emptyList(), "Company search")
                }
                val vendorHit = VoiceVocabulary.strictMatchTerm(quickMention, knownVendors, vendorAliases)
                if (vendorHit != null) {
                    return ParsedVoiceCommand(VoiceIntent.SEARCH_VENDOR, vendorHit, emptyList(), "Vendor search")
                }
            }
        }

        val items = parseAddItems(raw, knownCompanies, companyAliases)
        if (items.isNotEmpty()) {
            return ParsedVoiceCommand(VoiceIntent.ADD_ORDER, "", items, "Parsed on device")
        }

        return ParsedVoiceCommand(VoiceIntent.UNKNOWN, "", emptyList(), "")
    }

    // ------------------------------------------------------------------ bare mention

    /**
     * Command verbs / filler words that carry no product meaning. Anything spoken around
     * them is treated as the brand/product mention itself ("beauty people nail",
     * "please add crazy cat kajal"). Exact token match only, so real names are safe.
     */
    private val mentionFillerTokens = setOf(
        // Hinglish/English verbs + fillers
        "add", "adds", "karo", "kar", "kro", "kardo", "karna", "do", "de", "dedo",
        "daalo", "dalo", "daal", "daaldo", "maaldo", "maldo",
        "nakh", "nakho", "nakhdo", "lakh", "lakho", "likh", "likho", "likhdo",
        "bana", "banao", "banado", "mangwa", "mangavo", "mangva",
        "bhej", "bhejo", "bhejdo", "chahiye", "chahiya", "joie", "joiye",
        "order", "orders", "ordar", "list", "entry", "entries",
        "please", "plz", "plzz", "pls", "jaldi", "abhi", "have", "atare", "pere",
        // greetings / auxiliary verbs
        "hello", "hi", "hey", "namaste", "namaskar", "ok", "okay", "acha", "achha",
        "theek", "thik", "haan", "han", "ha", "nahi", "nah", "yes", "yeah", "sorry",
        "thanks", "thank", "thanx", "hai", "hain", "ho", "tha", "thi", "che", "chhe",
        // particles / possessives
        "ka", "ki", "ke", "no", "nu", "ni", "na", "ne", "ma", "thi", "par",
        // Gujarati script verbs
        "કરો", "કરજો", "કરવું", "ઉમેરો", "ઉમેરી", "નાખો", "મોકલો", "લખો", "જોઈએ", "આપો", "આપી", "કરે",
        "નાખજો", "નાખી", "દેજો", "દે", "આપજો", "ભેજી", "બોલ", "બોલો", "લખજો", "કરી", "કરવા",
        "માંગજો", "મોકલજો", "કરીદો", "આવે", "આવી",
        "ઉમેરો", "ઉમેરી", "ઉમેરીઆપો", "ઉમેરીદો", "નાખો", "નાખી", "નાખીઆપો",
        "મૂકો", "મૂકી", "મૂકીઆપો", "ભેજો", "ભેજી", "આપો", "આપી", "કરો", "કરી",
        "જોડો", "જોડી", "જોડીઆપો", "લખો", "લખી", "લખીઆપો", "હવે", "થી", "ના", "ની", "નો",
        // Hindi script verbs
        "करो", "करदो", "डालो", "डालदो", "भेजो", "चाहिए", "लिखो", "मंगवाओ", "कर", "दो", "दे",
        "मांगो", "देजो", "देदो", "भेजदो", "बताओ", "बतादो", "कीजिए", "बोलो", "लिखदो", "डाल",
        "मंगाओ", "लिखदो", "करवा", "दीजिए", "बोलिए", "लिखिए", "डालिए",
        "जोड़ो", "जोड़", "जोड़दो", "जोड़ा", "जोड़ी", "मिलाओ", "मिलाइए", "अब", "के", "की", "का", "को", "में", "पर", "से", "ने"
    )

    /** True when the token contains a digit (quantity fragments like "20", "500gm"). */
    private fun numericLike(token: String): Boolean = token.matches(Regex(".*\\d.*"))

    /** Unit words alone are quantity fragments, never a brand ("20" stripped leaves "box"). */
    private val unitWords = setOf(
        "box", "boxes", "pcs", "pc", "piece", "pieces", "doz", "dozen", "carton", "ctn",
        "packet", "pkt", "pack", "kg", "kilo", "set", "bag", "unit", "number",
        "peti", "petti", "baksa", "baksa", "dabba", "dibba", "bori", "bora", "darjan", "darzan", "paket",
        "બોક્સ", "પીસ", "ડઝન", "પેટી", "પેકેટ", "બોરી", "કિલો", "સેટ", "ડબ્બો", "બસ્તા",
        "बॉक्स", "पीस", "दर्जन", "पेटी", "पैकेट", "बोरी", "किलो", "सेट", "डब्बा", "बोरा"
    )

    /**
     * Spoken number words (Hindi/Gujarati/Hinglish, Latin + Indic script) → digits.
     * "beauty people kajal bees box" → "beauty people kajal 20 box" so quantity parsing
     * works in ANY language the staff speaks. Conversions only fire when a UNIT follows
     * or "number" precedes, so verb phrases like "add kar do" are never corrupted.
     */
    private val spokenNumberWords = linkedMapOf(
        "hazaar" to 1000L, "hajar" to 1000L, "sau" to 100L, "nabbe" to 90L, "assi" to 80L,
        "sattar" to 70L, "saath" to 60L, "pachas" to 50L, "chalis" to 40L, "tees" to 30L,
        "bees" to 20L, "barah" to 12L, "das" to 10L, "nau" to 9L, "aath" to 8L, "saat" to 7L,
        "chhah" to 6L, "chhe" to 6L, "panch" to 5L, "chaar" to 4L, "char" to 4L,
        "teen" to 3L, "do" to 2L, "ek" to 1L,
        // Gujarati script
        "હજાર" to 1000L, "સો" to 100L, "નબ્બે" to 90L, "એંસી" to 80L, "સત્તર" to 70L,
        "સાઠ" to 60L, "પચાસ" to 50L, "ચાલીસ" to 40L, "ત્રીસ" to 30L, "વીસ" to 20L,
        "બાર" to 12L, "દસ" to 10L, "નવ" to 9L, "આઠ" to 8L, "સાત" to 7L, "છ" to 6L,
        "પાંચ" to 5L, "ચાર" to 4L, "ત્રણ" to 3L, "બે" to 2L, "એક" to 1L,
        // Devanagari script
        "हज़ार" to 1000L, "हजार" to 1000L, "सौ" to 100L, "नब्बे" to 90L, "अस्सी" to 80L,
        "सत्तर" to 70L, "साठ" to 60L, "पचास" to 50L, "चालीस" to 40L, "तीस" to 30L,
        "बीस" to 20L, "बारह" to 12L, "दस" to 10L, "नौ" to 9L, "आठ" to 8L, "सात" to 7L,
        "छह" to 6L, "छ" to 6L, "पांच" to 5L, "चार" to 4L, "तीन" to 3L, "दो" to 2L, "एक" to 1L
    )

    private val unitAlternation: String =
        unitWords.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }

    /** Replaces spoken number words with digits when a unit follows or "number" precedes. */
    fun convertSpokenNumbers(raw: String): String {
        if (raw.isBlank()) return raw
        var out = raw
        // "pin number bees" / "number teen" → "pin number 20"
        for ((word, num) in spokenNumberWords) {
            val re = Regex(
                "(?i)(?<![\\p{L}\\p{N}])((?:pin|number|num|no\\.?)\\s+)${Regex.escape(word)}(?![\\p{L}\\p{N}])"
            )
            out = re.replace(out) { mr -> mr.groupValues[1] + num }
        }
        // "bees box" / "do dozen" / "પચાસ કિલો" → digits; never when a verb ("kar/kro") precedes
        for ((word, num) in spokenNumberWords) {
            val re = Regex(
                "(?i)(?<!kar )(?<!kro )(?<![\\p{L}\\p{N}])${Regex.escape(word)}(?=[\\s,]*(?:$unitAlternation)(?![\\p{L}\\p{N}]))"
            )
            out = re.replace(out, num.toString())
        }
        return out
    }

    /**
     * Strips command verbs/fillers from the utterance and returns the remaining
     * brand/product mention ("beauty people nail add karo" → "beauty people nail").
     * Returns "" when nothing meaningful was spoken.
     */
    fun extractOrderMention(raw: String): String {
        val tokens = raw.trim()
            .split(Regex("[\\s,.;!?।]+"))
            .filter { it.isNotBlank() }
            .filterNot { it.lowercase() in mentionFillerTokens }
            .filterNot { it.all { ch -> ch.isDigit() } }
        val text = tokens.joinToString(" ").trim(' ', ',', '-', ':')
        return TextNormalizer.normalizeDisplay(text, 120)
    }

    /**
     * Builds order line(s) from a bare brand/product mention with no quantity spoken.
     * This is what lets a NEW brand reach the vendor-ask flow instead of an error:
     * "beauty people nail" → line(Beauty people, nail, 1 Box). Empty when the mention
     * is a pure quantity fragment or gibberish that cannot be a brand.
     */
    fun bareMentionOrderLines(
        mention: String,
        knownCompanies: List<String>,
        companyAliases: Map<String, String>,
        lastCompany: String = ""
    ): List<ParsedOrderLine> {
        val text = mention.trim()
        if (text.length < 2) return emptyList()
        val tokens = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty() || tokens.all { numericLike(it) }) return emptyList()
        if (tokens.size == 1 && lastCompany.isBlank()) {
            val lone = tokens.first()
            if (lone.lowercase() in unitWords) return emptyList()
            val name = TextNormalizer.normalizeDisplay(lone, 80)
            return listOf(ParsedOrderLine(name, normalizeProduct(name), 1L, "Box"))
        }
        val (company, product) = splitCompanyAndProduct(text, lastCompany, knownCompanies, companyAliases)
        if (company.isBlank()) return emptyList()
        return listOf(
            ParsedOrderLine(
                TextNormalizer.normalizeDisplay(company, 80),
                normalizeProduct(product.ifBlank { company }),
                1L,
                "Box"
            )
        )
    }

    private fun detectSearch(
        raw: String,
        lower: String,
        knownCompanies: List<String>,
        knownVendors: List<String>,
        companyAliases: Map<String, String>,
        vendorAliases: Map<String, String>
    ): ParsedVoiceCommand? {
        val searchMarkers = listOf(
            "ka order", "ki order", "nu order", "no order", "order batao", "order batavo",
            "order dikhao", "show order", "search ", "find ", "kidhar", "kya hai",
            "ઓર્ડર બતાવો", "ઓર્ડર દેખાડો", "બતાવો", "દેખાડો", "શોધો", "ક્યાં છે",
            "ऑर्डर बताओ", "ऑर्डर दिखाओ", "दिखाओ", "दिखाइए", "बताओ", "बताइए", "शोधो", "कहाँ है", "कहां है"
        )
        val looksLikeSearch = searchMarkers.any { lower.contains(it) } || lower.startsWith("show ") || lower.startsWith("search ")
        if (!looksLikeSearch) return null

        val cleaned = raw
            .replace(Regex("(?i)\\b(show|search|find|order|ka|ki|ke|nu|no|batao|batavo|dikhao|please|kya|hai|kidhar|list)\\b"), " ")
            .replace(Regex("(ઓર્ડર|બતાવો|દેખાડો|શોધો|ક્યાં|છે|બધા|લિસ્ટ)"), " ")
            .replace(Regex("(ऑर्डर|दिखाओ|दिखाइए|बताओ|बताइए|शोधो|कहाँ|कहां|सब|लिस्ट)"), " ")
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

    /**
     * Strips command verbs/fillers hanging at the END of a segment ("... 20 box add karo"
     * → "... 20 box") so quantity parsing still works when staff attach polite verbs
     * after the quantity — a very common Hindi/Gujarati speaking style.
     */
    private fun stripTrailingFiller(segment: String): String {
        var tokens = segment.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        while (tokens.size > 1 && tokens.last().lowercase() in mentionFillerTokens) {
            tokens = tokens.dropLast(1)
        }
        return tokens.joinToString(" ")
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
            val cleanedSegment = stripTrailingFiller(segment)
            val parsed = parseSegment(cleanedSegment, lastCompany, knownCompanies, companyAliases)
            if (parsed != null) {
                if (parsed.companyName.isNotBlank()) lastCompany = parsed.companyName
                results += parsed
                continue
            }
            // Try multiple entries inside one segment: "<company> pin 1 20 box pin 2 40 box"
            val multi = parseMultiItemSegment(cleanedSegment, lastCompany, knownCompanies, companyAliases)
            if (multi.isNotEmpty()) {
                lastCompany = multi.last().companyName.ifBlank { lastCompany }
                results += multi
                continue
            }
            // Bare brand/product mention with no quantity and no verb
            // ("beauty people nail") — becomes an order candidate so a NEW brand
            // reaches the vendor-ask flow instead of a dead-end error. Comma-separated
            // mentions become separate items with the brand carried forward.
            segment.split(Regex("\\s*,\\s*"))
                .filter { it.isNotBlank() }
                .forEach { part ->
                    val bare = bareMentionOrderLines(
                        extractOrderMention(part),
                        knownCompanies,
                        companyAliases,
                        lastCompany
                    )
                    if (bare.isNotEmpty()) {
                        lastCompany = bare.last().companyName.ifBlank { lastCompany }
                        results += bare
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
        val trailingUnitWord = m.groupValues[3].trim()
        var beforeQty = m.groupValues[1].trim().trim(',', '-', ':')
        var qty = m.groupValues[2].toLongOrNull()?.coerceIn(1L, 1_000_000L) ?: return null

        // A bare trailing number right after an indexed-product marker is part of the
        // PRODUCT NAME ("crazy cat pin 1" → product "pin 1"), not a quantity — UNLESS a
        // unit word follows it ("crazy cat pin 1 20 box" → pin 1 × 20 Box). Without this,
        // Gujarati/Hindi verb endings like "… ઉમેરો / जोड़ो" swallow the index digit.
        if (trailingUnitWord.isBlank() && productIndexMarkerRegex.containsMatchIn(beforeQty)) {
            beforeQty = "$beforeQty $qty"
            qty = 1L
        }

        val unit = TextNormalizer.normalizeUnit(trailingUnitWord.ifBlank { "Box" })
        if (beforeQty.isBlank()) return null

        val (company, product) = splitCompanyAndProduct(beforeQty, lastCompany, knownCompanies, companyAliases)
        if (company.isBlank() || product.isBlank()) return null
        return ParsedOrderLine(company, normalizeProduct(product), qty, unit)
    }

    /** Indexed-product markers a trailing index digit can attach to ("PIN No. 1", "shade 2"). */
    private val productIndexMarkerRegex = Regex(
        "(?i)(pin|no|nos|num|number|model|shade|code|series|size|variant|pack|kaata|કટા|નંબર|नंबर|नं)$"
    )

    private val qtyLessAddRegex = Regex(
        "(?i)\\b(add karo|add kar do|add kar|add|karo|kar do|daalo|dalo|daal do|maaldo|mal do|" +
            "jodo|jod do|jod|bhejo|bhej do|mango|mang do|chahiye|chahiya|ઉમેરો|ઉમેરી|ઉમેરીઆપો|નાખો|નાખી|" +
            "મૂકો|મૂકી|આપો|આપી|કરો|કરી|જોડો|જોડી|ભેજો|ભેજી|जोड़ो|जोड़दो|डालो|डालदो|करो|करदो|दो|दे)\\b"
    )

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
        // Heuristic: brands in this trade are usually 2 words ("Crazy Cat", "Beauty People").
        // A numeric token near the product means the brand is shorter ("amul butter 500 gm").
        return when {
            tokens.size >= 4 -> {
                if (numericLike(tokens[2])) {
                    TextNormalizer.normalizeDisplay(tokens.first(), 80) to tokens.drop(1).joinToString(" ")
                } else {
                    TextNormalizer.normalizeDisplay(tokens.take(2).joinToString(" "), 80) to tokens.drop(2).joinToString(" ")
                }
            }
            tokens.size == 3 -> {
                if (numericLike(tokens[1]) || numericLike(tokens[2])) {
                    TextNormalizer.normalizeDisplay(tokens.first(), 80) to tokens.drop(1).joinToString(" ")
                } else {
                    TextNormalizer.normalizeDisplay(tokens.take(2).joinToString(" "), 80) to tokens.drop(2).joinToString(" ")
                }
            }
            tokens.size == 2 -> {
                TextNormalizer.normalizeDisplay(tokens.first(), 80) to tokens.drop(1).joinToString(" ")
            }
            else -> "" to text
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
