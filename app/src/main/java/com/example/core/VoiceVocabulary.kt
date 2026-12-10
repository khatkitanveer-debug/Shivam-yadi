package com.example.core

import android.content.Context
import android.util.Log
import org.json.JSONObject

/**
 * Self-learning vocabulary that maps what staff actually SAY to the real company/vendor
 * names of the workspace. Example: "Buti pipal", "butipeople", "BP" → "Beauty People".
 *
 * Matching strategy (fast → slow):
 *  1. exact Firestore-key equality
 *  2. learned alias hit (alias key → canonical)   ← persisted, so it gets better over time
 *  3. word-boundary containment (alias/canonical inside the spoken text)
 *  4. fuzzy Levenshtein similarity ≥ 0.62
 *  5. abbreviation / initials ("bp" → "Beauty People", "hp" → "Hari Paan")
 *
 * Learning is persisted per-workspace in SharedPreferences (device-local; no Firestore
 * schema change needed) so each staff phone keeps learning its owner's pronunciation.
 */
object VoiceVocabulary {

    private const val TAG = "VoiceVocabulary"
    private const val PREFS = "voice_vocabulary"
    private const val MAX_ALIASES_PER_TERM = 40

    // ---------------------------------------------------------------- persistence

    private fun readMap(context: Context, kind: String, workspaceId: String): MutableMap<String, String> {
        val out = mutableMapOf<String, String>()
        if (workspaceId.isBlank()) return out
        return try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val raw = prefs.getString("${kind}_$workspaceId", null) ?: return out
            val json = JSONObject(raw)
            val keys = json.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = json.optString(k)
            }
            out
        } catch (t: Throwable) {
            Log.w(TAG, "readMap failed kind=$kind", t)
            out
        }
    }

    private fun writeMap(context: Context, kind: String, workspaceId: String, map: Map<String, String>) {
        if (workspaceId.isBlank()) return
        try {
            val json = JSONObject()
            map.entries.take(400).forEach { (k, v) -> json.put(k, v) }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("${kind}_$workspaceId", json.toString())
                .apply()
        } catch (t: Throwable) {
            Log.w(TAG, "writeMap failed kind=$kind", t)
        }
    }

    // ---------------------------------------------------------------- public API

    fun companyAliases(context: Context, workspaceId: String): Map<String, String> =
        readMap(context, "company", workspaceId)

    fun vendorAliases(context: Context, workspaceId: String): Map<String, String> =
        readMap(context, "vendor", workspaceId)

    /** Records that [spoken] is how someone pronounces the company [canonical]. */
    fun learnCompany(context: Context, workspaceId: String, spoken: String, canonical: String) {
        learn(context, "company", workspaceId, spoken, canonical)
    }

    /** Records that [spoken] is how someone pronounces the vendor [canonical]. */
    fun learnVendor(context: Context, workspaceId: String, spoken: String, canonical: String) {
        learn(context, "vendor", workspaceId, spoken, canonical)
    }

    /**
     * Learns company aliases by finding the longest token-prefix of [utterance] that
     * fuzzy-matches each [companies] name (but is not already its exact key).
     * Called after a successful order so the vocabulary improves with every use.
     */
    fun learnCompaniesFromUtterance(
        context: Context,
        workspaceId: String,
        utterance: String,
        companies: List<String>
    ) {
        if (utterance.isBlank() || companies.isEmpty()) return
        val text = utterance.trim().lowercase()
        val tokens = text.split(Regex("[\\s,.;!?।]+")).filter { it.isNotBlank() }
        val existing = companyAliases(context, workspaceId)
        for (company in companies) {
            val canonicalKey = TextNormalizer.toFirestoreKey(company, 80)
            if (canonicalKey.isBlank()) continue
            for (k in minOf(tokens.size, 5) downTo 1) {
                val prefix = tokens.take(k).joinToString(" ")
                val prefixKey = TextNormalizer.toFirestoreKey(prefix, 80)
                if (prefixKey == canonicalKey) break // already exact; nothing to learn
                if (isFuzzyMatch(prefix, company) || initialsMatch(prefixKey, canonicalKey)) {
                    if (existing[prefixKey] != canonicalKey) {
                        learn(context, "company", workspaceId, prefix, company)
                    }
                    break
                }
            }
        }
    }

    private fun learn(context: Context, kind: String, workspaceId: String, spoken: String, canonical: String) {
        val spokenKey = TextNormalizer.toFirestoreKey(spoken, 80)
        val canonicalKey = TextNormalizer.toFirestoreKey(canonical, 80)
        if (spokenKey.isBlank() || canonicalKey.isBlank() || spokenKey == canonicalKey) return
        val map = readMap(context, kind, workspaceId)
        if (map.size >= MAX_ALIASES_PER_TERM * 10 && !map.containsKey(spokenKey)) {
            // keep memory bounded: drop an arbitrary old alias when the map grows too large
            map.remove(map.keys.first())
        }
        map[spokenKey] = canonical.trim()
        writeMap(context, kind, workspaceId, map)
        Log.d(TAG, "learned $kind alias '$spoken' → '$canonical' (ws=$workspaceId)")
    }

    // ---------------------------------------------------------------- matching

    /**
     * Returns the canonical term that [spoken] refers to, or null.
     * [candidates] are the real names; [aliases] maps learned-alias-key → canonical display name.
     */
    fun matchTerm(
        spoken: String,
        candidates: List<String>,
        aliases: Map<String, String> = emptyMap()
    ): String? {
        val raw = spoken.trim()
        if (raw.isBlank()) return null
        val key = TextNormalizer.toFirestoreKey(raw, 80)
        if (key.isBlank()) return null
        val candidateKeys = candidates.associateBy { TextNormalizer.toFirestoreKey(it, 80) }

        // 1. exact
        candidateKeys[key]?.let { return it }

        // 2. learned alias
        aliases[key]?.let { canonical ->
            candidateKeys.values.firstOrNull { it.equals(canonical, ignoreCase = true) }?.let { return it }
            candidateKeys[TextNormalizer.toFirestoreKey(canonical, 80)]?.let { return it }
        }

        // 3. containment (alias or canonical appears inside the spoken text)
        for ((aliasKey, canonical) in aliases) {
            if (aliasKey.length >= 3 && (key.contains(aliasKey) || aliasKey.contains(key))) {
                candidateKeys.values.firstOrNull { it.equals(canonical, ignoreCase = true) }?.let { return it }
            }
        }
        candidateKeys.entries
            .sortedByDescending { it.key.length }
            .firstOrNull { (candKey, _) ->
                candKey.length >= 4 && (key.contains(candKey) || candKey.contains(key))
            }
            ?.let { return it.value }

        // 4. fuzzy similarity
        var best: Pair<String, Double>? = null
        for ((candKey, candName) in candidateKeys) {
            val sim = similarity(key, candKey)
            if (sim >= 0.62 && (best == null || sim > best.second)) best = candName to sim
        }
        best?.let { return it.first }

        // 4b. phonetic skeleton: "buti pipal" → "btppl" ≈ "beauty people" → "btyppl"
        // (mispronunciations/transliteration variants that plain Levenshtein misses)
        val skeleton = consonantSkeleton(key)
        if (skeleton.length >= 3) {
            var bestSkeleton: Pair<String, Double>? = null
            for ((candKey, candName) in candidateKeys) {
                val candSkeleton = consonantSkeleton(candKey)
                if (candSkeleton.length < 3) continue
                val sim = similarity(skeleton, candSkeleton)
                if (sim >= 0.72 && (bestSkeleton == null || sim > bestSkeleton.second)) {
                    bestSkeleton = candName to sim
                }
            }
            bestSkeleton?.let { return it.first }
        }

        // 5. initials / abbreviation ("bp" → beauty_people)
        for ((candKey, candName) in candidateKeys) {
            if (initialsMatch(key, candKey)) return candName
        }
        return null
    }

    fun isFuzzyMatch(a: String, b: String): Boolean {
        val ka = TextNormalizer.toFirestoreKey(a, 80)
        val kb = TextNormalizer.toFirestoreKey(b, 80)
        if (ka.isBlank() || kb.isBlank()) return false
        if (ka == kb) return true
        if (similarity(ka, kb) >= 0.62) return true
        if (initialsMatch(ka, kb)) return true
        val sa = consonantSkeleton(ka)
        val sb = consonantSkeleton(kb)
        return sa.length >= 3 && sb.length >= 3 && similarity(sa, sb) >= 0.72
    }

    /**
     * STRICT resolution used for intent detection (bare spoken name alone): exact name,
     * learned alias, or initials only. No fuzzy/containment — "beauty kajal" (an order for
     * product kajal) must NOT be mistaken for a search of "Beauty People".
     */
    fun strictMatchTerm(
        spoken: String,
        candidates: List<String>,
        aliases: Map<String, String> = emptyMap()
    ): String? {
        val raw = spoken.trim()
        if (raw.isBlank()) return null
        val key = TextNormalizer.toFirestoreKey(raw, 80)
        if (key.isBlank()) return null
        val candidateKeys = candidates.associateBy { TextNormalizer.toFirestoreKey(it, 80) }
        candidateKeys[key]?.let { return it }
        aliases[key]?.let { canonical ->
            candidateKeys.values.firstOrNull { it.equals(canonical, ignoreCase = true) }?.let { return it }
            candidateKeys[TextNormalizer.toFirestoreKey(canonical, 80)]?.let { return it }
        }
        for ((candKey, candName) in candidateKeys) {
            if (initialsMatch(key, candKey)) return candName
        }
        return null
    }

    /** Consonant skeleton: vowels removed ("beauty_people" → "btyppl"). Phonetic-ish key for fuzzy matching. */
    private fun consonantSkeleton(key: String): String {
        if (key.isBlank()) return ""
        return key.filter { it !in "aeiou_" }
    }

    /** True when [spokenKey] equals the initials of [canonicalKey] ("bp" vs "beauty_people"). */
    private fun initialsMatch(spokenKey: String, canonicalKey: String): Boolean {
        if (spokenKey.isBlank() || spokenKey.length > 6 || canonicalKey.isBlank()) return false
        val initials = canonicalKey.split("_").filter { it.isNotBlank() }
            .map { it.first() }.joinToString("")
        if (initials.isEmpty() || initials == canonicalKey) return false
        return spokenKey == initials || spokenKey.replace("_", "") == initials
    }

    /** Normalized Levenshtein similarity in 0..1 (1 = identical). */
    fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val maxDist = maxOf(a.length, b.length)
        // cheap length gate to keep matching fast
        if (kotlin.math.abs(a.length - b.length) > maxDist / 2 + 1) return 0.0
        var prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            System.arraycopy(curr, 0, prev, 0, b.length + 1)
        }
        val dist = prev[b.length]
        return 1.0 - dist.toDouble() / maxOf(a.length, b.length)
    }
}
