package com.example.core

/**
 * Pure-Kotlin speech & language intelligence shared by TTS, replies and parsing.
 *
 * - [detectLanguage]: which language the user spoke (Gujarati / Hindi / Hinglish-English)
 *   so the app can REPLY in the same language ("jawab uski hi language me").
 * - [splitByScript]: splits mixed text into Gujarati / Devanagari / Latin segments so TTS
 *   can switch voice per segment — brand names like "Beauty People" are pronounced by the
 *   English voice even inside a Gujarati sentence ("perfect bole").
 * - [expandForSpeech]: rewrites written shortcuts ("PIN No. 1", "20 Pcs", "BP") into
 *   naturally speakable words ("PIN number 1", "20 pieces", "B P").
 * - Friendly reply templates in gu / hi / en used for TTS confirmations.
 */
object SpeechText {

    const val LANG_GUJARATI = "gu"
    const val LANG_HINDI = "hi"
    const val LANG_ENGLISH = "en"

    // ------------------------------------------------------------- language detection

    /** Detects the language of [text] by Unicode script. Latin script maps to Hinglish/English ("en"). */
    fun detectLanguage(text: String): String {
        var gujarati = 0
        var devanagari = 0
        var latin = 0
        for (ch in text) {
            when (ch.code) {
                in 0x0A80..0x0AFF -> gujarati++
                in 0x0900..0x097F -> devanagari++
                in 0x0020..0x024F -> if (ch.isLetter()) latin++
            }
        }
        return when {
            gujarati > 0 && gujarati >= devanagari -> LANG_GUJARATI
            devanagari > 0 -> LANG_HINDI
            else -> LANG_ENGLISH
        }
    }

    // ------------------------------------------------------------- script segmentation

    const val SCRIPT_GUJARATI = 0
    const val SCRIPT_DEVANAGARI = 1
    const val SCRIPT_LATIN = 2

    data class SpeechSegment(val script: Int, val text: String)

    /**
     * Splits [text] into maximal same-script runs. Digits/punctuation are "neutral" and
     * stick to the surrounding letter run so "20 Box" stays with the Latin part and
     * "20 બોક્સ" with the Gujarati part.
     */
    fun splitByScript(text: String): List<SpeechSegment> {
        if (text.isBlank()) return emptyList()
        val out = mutableListOf<SpeechSegment>()
        var current = StringBuilder()
        var currentScript = -1
        val pendingNeutral = StringBuilder()

        fun flushNeutralInto(script: Int, sb: StringBuilder) {
            if (pendingNeutral.isNotEmpty() && script != -1) {
                sb.append(pendingNeutral)
                pendingNeutral.clear()
            }
        }

        fun flushCurrent() {
            val text1 = current.toString().trim(' ', ',', ';', ':')
            if (text1.isNotEmpty()) out.add(SpeechSegment(currentScript, text1))
            current = StringBuilder()
        }

        for (ch in text) {
            val script = when (ch.code) {
                in 0x0A80..0x0AFF -> SCRIPT_GUJARATI
                in 0x0900..0x097F -> SCRIPT_DEVANAGARI
                else -> if (ch.isLetter()) SCRIPT_LATIN else -1 // neutral: digits, space, punctuation
            }
            if (script == -1) {
                if (currentScript == -1) pendingNeutral.append(ch) else current.append(ch)
                continue
            }
            if (script != currentScript) {
                // neutral tail belongs to whichever script comes next only if nothing spoken yet;
                // otherwise it stays with the run it followed.
                flushCurrent()
                currentScript = script
                flushNeutralInto(script, current)
                current.append(ch)
            } else {
                flushNeutralInto(script, current)
                current.append(ch)
            }
        }
        // Trailing neutral characters attach to the last script run.
        if (pendingNeutral.isNotEmpty() && currentScript != -1) current.append(pendingNeutral)
        flushCurrent()
        return out
    }

    // ------------------------------------------------------------- speakable expansion

    private val abbreviationWords = mapOf(
        "no" to "number", "no." to "number", "nos" to "numbers",
        "pin" to "pin", "pkt" to "packet", "pkts" to "packet",
        "ctn" to "carton", "doz" to "dozen", "pcs" to "pieces", "pc" to "piece",
        "kg" to "kilo", "kgs" to "kilo", "gm" to "gram", "gms" to "gram",
        "approx" to "approximately", "vs" to "versus"
    )

    /** 2-3 letter ALL-CAPS tokens spoken letter-by-letter ("BP" → "B P"), except known words. */
    private val keepCapsWords = setOf("PIN", "OK", "GST", "NO")

    /** Rewrites written text into the way a human would SAY it, so TTS reads names/shortcuts naturally. */
    fun expandForSpeech(text: String): String {
        var out = text
        // Symbols that engines read badly or skip entirely.
        out = out.replace("₹", " rupees ")
            .replace("$", " rupees ")
            .replace("%", " percent ")
            .replace("&", " and ")
            .replace("M/s.", "messrs ")
            .replace("M/s", "messrs ")
            .replace(Regex("(?i)\\bpvt\\.?\\s*ltd\\.?"), "private limited")
        out = out.replace(Regex("(?i)\\bpin\\s*(no\\.?|number|num)?\\s*(\\d+)\\b"), "PIN number $2")
        out = out.replace(Regex("(?i)\\b(no\\.?|num)\\s*(\\d+)\\b"), "number $2")
        out = out.replace(Regex("(?i)\\b(no\\.|nos\\.)\\s*"), "number ")
        // unit/quantity shorthand
        out = out.replace(Regex("(?i)\\b(\\d+)\\s*kg\\b"), "$1 kilo")
        out = out.replace(Regex("(?i)\\b(\\d+)\\s*gm\\b"), "$1 gram")
        out = out.replace(Regex("(?i)\\b(\\d+)\\s*pcs\\b"), "$1 pieces")
        out = out.replace(Regex("(?i)\\b(\\d+)\\s*doz\\b"), "$1 dozen")
        out = out.replace(Regex("(?i)\\b(\\d+)\\s*ctn\\b"), "$1 carton")
        out = out.replace(Regex("(?i)\\b(\\d+)\\s*pkt\\b"), "$1 packet")
        // plain words
        out = out.split(Regex("\\s+")).joinToString(" ") { token ->
            val bare = token.trim(',', '.', ':')
            when {
                bare.length in 2..3 && bare.all { it.isUpperCase() && it in 'A'..'Z' } && bare !in keepCapsWords ->
                    token.replace(bare, bare.toCharArray().joinToString(" ") { it.toString() })
                bare.lowercase() in abbreviationWords && !token[0].isUpperCase() ->
                    token.replace(bare, abbreviationWords[bare.lowercase()] ?: bare)
                else -> token
            }
        }
        // "1.0.8" style version numbers → "one point zero eight" style is overkill; engines handle it.
        return out.replace(Regex("\\s+"), " ").trim()
    }

    // ------------------------------------------------------------- friendly replies (gu / hi / en)

    private data class Replies(val ok: String, val added: String, val question: String, val speakOrType: String, val noMatch: String)

    private val replies = mapOf(
        LANG_GUJARATI to Replies("ઠીક છે", "ઉમેરાઈ ગયું", "કયા વેન્ડર પાસેથી આવે છે?", "વેન્ડરનું નામ બોલો કે લખો", "માફ કરો, સાંભળી શક્યો નથી. ફરી બોલો કે નીચે લખો."),
        LANG_HINDI to Replies("ठीक है", "जुड़ गया", "किस वेंडर से आता है?", "वेंडर का नाम बोलिए या लिखिए", "माफ़ कीजिए, समझ नहीं आया. फिर बोलिए या नीचे लिखिए."),
        LANG_ENGLISH to Replies("Done", "added", "kaunsa vendor se aata hai?", "Vendor ka naam boliye ya type kijiye", "Sorry, samajh nahi aaya. Phir boliye ya neeche type kijiye.")
    )

    private fun repliesFor(language: String): Replies = replies[language] ?: replies.getValue(LANG_GUJARATI)

    /** "Order add thai gayu / जुड़ गया / added" confirmation line for [summary]. */
    fun orderAddedReply(language: String, summary: String): String {
        val r = repliesFor(language)
        return when (language) {
            LANG_GUJARATI -> "જી, $summary ઉમેરાઈ ગયું."
            LANG_HINDI -> "जी, $summary ${r.added}."
            else -> "${r.ok}, $summary ${r.added}."
        }
    }

    /** Vendor question spoken for an unmapped brand, in the user's language. */
    fun vendorQuestionReply(language: String, about: String): String {
        val r = repliesFor(language)
        return if (language == LANG_GUJARATI) "બોલો, $about ${r.question}"
        else if (language == LANG_HINDI) "बोलिए, $about ${r.question}"
        else "$about ${r.question}"
    }

    /** Vendor mapping saved confirmation. */
    fun vendorMappedReply(language: String, company: String, vendor: String, isNew: Boolean): String {
        return when (language) {
            LANG_GUJARATI -> if (isNew) "નવો વેન્ડર $vendor ઉમેરાયો. $company હવે $vendor પાસે જશે."
            else "$company હવે $vendor પાસે જશે."
            LANG_HINDI -> if (isNew) "नया वेंडर $vendor जुड़ गया. $company अब $vendor के पास जाएगा."
            else "$company अब $vendor के पास जाएगा."
            else -> if (isNew) "New vendor $vendor created. $company now goes to $vendor."
            else "$company now goes to $vendor."
        }
    }

    /** Friendly "I couldn't hear you" line in the user's language. */
    fun notUnderstoodReply(language: String): String = repliesFor(language).noMatch

    /** Fallback "did not understand" line used when nothing could be parsed. */
    fun couldNotParseReply(language: String): String = when (language) {
        LANG_GUJARATI -> "સમજાયું નથી. આ રીતે બોલો: 'Crazy Cat PIN number 1, 20 box' અથવા 'Beauty People nail'."
        LANG_HINDI -> "समझ नहीं आया. ऐसे बोलिए: 'Crazy Cat PIN number 1, 20 box' या 'Beauty People nail'."
        else -> "Samajh nahi aaya. Try: 'Crazy Cat PIN number 1, 20 box' or 'Beauty People nail'."
    }

    // ----- Camera scan replies -----

    /**
     * Non-product guard reply: a wall / person / unusable photo must never become a
     * product. The staff member is asked out loud to capture the product itself.
     */
    fun scanRejectedReply(language: String, rejection: String): String {
        val reason = rejection.uppercase()
        return when (language) {
            LANG_GUJARATI -> when (reason) {
                "WALL" -> "આ તો દિવાલ છે. પ્રોડક્ટના ફોટા તરફ કૅમેરા ફેરવીને ફરી ખેંચો."
                "PERSON" -> "આમાં વ્યક્તિ દેખાય છે. પ્રોડક્ટનો ફોટો ખેંચો, ચહેરો નહીં."
                "BLURRY" -> "ફોટો ઝાંખો છે. પ્રોડક્ટ નજીકથી સ્પષ્ટ ખેંચો."
                "DARK" -> "ફોટો ઘાટો છે. પ્રકાશમાં ફરી ખેંચો."
                else -> "આમાં પ્રોડક્ટ દેખાતી નથી. પ્રોડક્ટનો ફોટો ખેંચો."
            }
            LANG_HINDI -> when (reason) {
                "WALL" -> "यह तो दीवार है. प्रोडक्ट की तरफ कैमरा घुमाकर फिर खींचें."
                "PERSON" -> "इसमें व्यक्ति दिख रहा है. प्रोडक्ट का फोटो खींचिए, चेहरा नहीं."
                "BLURRY" -> "फोटो धुंधला है. प्रोडक्ट पास से साफ खींचें."
                "DARK" -> "फोटो गहरा है. उजाले में फिर खींचें."
                else -> "इसमें प्रोडक्ट नहीं दिख रहा. प्रोडक्ट का फोटो खींचें."
            }
            else -> when (reason) {
                "WALL" -> "Yeh to deewar hai. Product ki taraf camera ghumakar dobara kheencho."
                "PERSON" -> "Isme person dikh raha hai. Product ka photo kheencho, chehra nahi."
                "BLURRY" -> "Photo dhundhla hai. Product paas se saaf kheencho."
                "DARK" -> "Photo dark hai. Ujale me dobara kheencho."
                else -> "Isme product nahi dikh raha. Product ka photo kheencho."
            }
        }
    }

    /** Scan saved confirmation: "<Type> — vendor સાથે સાચવાઈ ગઈ". */
    fun scanSavedReply(language: String, productType: String, vendor: String, isNewVendor: Boolean): String {
        return when (language) {
            LANG_GUJARATI -> if (isNewVendor) "નવો વેન્ડર $vendor ઉમેરાયો. $productType ફોટા સાથે $vendor પાસે સાચવાઈ."
            else "$productType $vendor પાસે ફોટા સાથે સાચવાઈ."
            LANG_HINDI -> if (isNewVendor) "नया वेंडर $vendor जुड़ गया. $productType फोटो के साथ $vendor पर सेव हुआ."
            else "$productType फोटो के साथ $vendor पर सेव हुआ."
            else -> if (isNewVendor) "New vendor $vendor created. $productType saved with photo under $vendor."
            else "$productType saved with photo under $vendor."
        }
    }

    /** Question spoken when a scanned item's vendor is not known yet. */
    fun scanAskVendorReply(language: String, productType: String): String {
        return when (language) {
            LANG_GUJARATI -> "આ $productType કયા વેન્ડર પાસેથી આવે છે? નામ બોલો કે લખો."
            LANG_HINDI -> "यह $productType किस वेंडर से आता है? नाम बोलिए या लिखिए."
            else -> "Yeh $productType kaunse vendor se aata hai? Naam boliye ya likhiye."
        }
    }

    /**
     * Spoken line when the AI scan could not run (offline / quota / slow): the photo is
     * NOT lost — staff types the product name + vendor and the scan still saves.
     */
    fun scanManualFallbackReply(language: String): String {
        return when (language) {
            LANG_GUJARATI -> "સ્કેન થઈ નથી. પ્રોડક્ટનું નામ અને વેન્ડર લખીને સાચવો, ફોટો સાથે રહેશે."
            LANG_HINDI -> "स्कैन नहीं हुआ. प्रोडक्ट का नाम और वेंडर लिखकर सेव करें, फोटो साथ रहेगा."
            else -> "Scan nahi hua. Product name aur vendor likhkar save karo — photo saath rahega."
        }
    }
}
