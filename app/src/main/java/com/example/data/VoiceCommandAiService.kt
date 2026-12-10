package com.example.data

import android.util.Log
import com.example.core.TextNormalizer
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val AI_TAG = "VoiceCommandAiService"
private const val PRIMARY_TIMEOUT_MS = 10_000L
private const val FALLBACK_TIMEOUT_MS = 12_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class VoiceCommandAiService {

    private val voiceCommandSchema = Schema.obj(
        properties = mapOf(
            "intent" to Schema.enumeration(
                values = listOf(
                    "ADD_ORDER",
                    "SEARCH_COMPANY",
                    "SEARCH_VENDOR",
                    "SEARCH_PRODUCT",
                    "SHOW_ALL",
                    "UNKNOWN"
                ),
                description = "Whether the user wants to add order items or search/view pending orders."
            ),
            "searchQuery" to Schema.string(
                description = "Company, vendor, or product name to search when intent is SEARCH_COMPANY, SEARCH_VENDOR, or SEARCH_PRODUCT. Empty string otherwise."
            ),
            "assistantNote" to Schema.string(
                description = "Short 1-line confirmation or clarification message in simple Hinglish/English."
            ),
            "items" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "companyName" to Schema.string(
                            description = "Clean brand or company name (e.g., 'Crazy Cat'). Carry forward the last spoken company if omitted on subsequent items."
                        ),
                        "productName" to Schema.string(
                            description = "Clean standardized product/item name (e.g., 'PIN No. 1', 'PIN No. 2')."
                        ),
                        "quantity" to Schema.integer(
                            description = "Positive integer quantity (minimum 1)."
                        ),
                        "unit" to Schema.string(
                            description = "Standardized unit such as 'Box', 'Pcs', 'Doz', 'Carton', 'Packet', 'Kg', 'Set', or 'Bag'. Default 'Box'."
                        )
                    )
                ),
                description = "List of parsed product order entries when intent is ADD_ORDER. Empty array for search intents."
            )
        )
    )

    private val systemPrompt = content {
        text(
            """
            You are the voice order parser for SHIVAM YADI, an Indian wholesale business order app.
            Users speak in Hindi, Gujarati, Hinglish, or English.
            Convert the spoken or typed text into clean structured JSON matching the schema.

            RULES:
            1. ADD_ORDER intent:
               - Extract every product line with companyName, productName, quantity (integer >= 1), and unit.
               - If the speaker states a company once and then lists multiple products (e.g. "Crazy Cat PIN number 1, 20 box. PIN number 2, 40 box."), carry forward "Crazy Cat" to BOTH items!
               - Standardize spoken patterns cleanly:
                 * "PIN number 1" / "pin no 1" / "पिन नंबर 1" / "પિન નંબર 1" -> "PIN No. 1"
                 * "box" / "baksa" / "dabba" / "बॉक्स" / "બોક્સ" -> "Box"
                 * "piece" / "pis" / "nag" / "पीस" / "પીસ" -> "Pcs"
                 * "dozen" / "darjan" / "दर्जन" / "ડઝન" -> "Doz"
                 * "carton" / "peti" / "पेटी" / "પેટી" -> "Carton"
                 * "packet" / "pkt" / "पैकेट" / "પેકેટ" -> "Packet"
               - Convert Hindi/Gujarati number words (ek, do, das, bees, tees, chalis, pachas, sau, વીસ, ચાલીસ, પચાસ) into integer digits.
               - If a known company name closely matches phonetically (e.g. "Krazy Kat" vs known "Crazy Cat"), use the exact known company spelling.
               - Always output clean Title Case Latin script for companyName and productName when they are English/Hinglish brand names so duplicates aggregate cleanly across staff phones.

            2. SEARCH intents:
               - "Crazy Cat ka order batao" / "Crazy Cat nu order batavo" / "Show Crazy Cat order" -> intent = "SEARCH_COMPANY", searchQuery = "Crazy Cat"
               - If the name matches a known VENDOR name (e.g. "ABC Party ka order batao") -> intent = "SEARCH_VENDOR", searchQuery = "ABC Party"
               - "Sab order dikhao" / "All vendor orders" / "Badha order batavo" -> intent = "SHOW_ALL", searchQuery = ""
               - "PIN No. 1 kidhar hai" / "Search PIN 1" -> intent = "SEARCH_PRODUCT", searchQuery = "PIN No. 1"

            3. Never invent products that were not mentioned. If no valid order or search can be inferred, set intent = "UNKNOWN" and provide a helpful short assistantNote.
            """.trimIndent()
        )
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = voiceCommandSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(AI_TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(AI_TAG, "Primary model hit transient failure; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun parseVoiceCommand(
        utterance: String,
        knownCompanies: List<String>,
        knownVendors: List<String>
    ): ParsedVoiceCommand {
        val prompt = buildString {
            appendLine("Known Companies: ${knownCompanies.take(60).joinToString(", ").ifBlank { "(none yet)" }}")
            appendLine("Known Vendors: ${knownVendors.take(40).joinToString(", ").ifBlank { "(none yet)" }}")
            appendLine("User utterance: $utterance")
        }

        val jsonString = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI returned an empty response. Please try speaking again.")
        }

        val root = JSONObject(jsonString)
        val rawIntent = root.optString("intent", "UNKNOWN").uppercase()
        val intent = VoiceIntent.entries.firstOrNull { it.name == rawIntent } ?: VoiceIntent.UNKNOWN
        val searchQuery = TextNormalizer.normalizeDisplay(root.optString("searchQuery", ""), 80)
        val assistantNote = root.optString("assistantNote", "").trim()

        val itemsArray = root.optJSONArray("items")
        val parsedItems = mutableListOf<ParsedOrderLine>()
        var lastCompany = ""
        if (itemsArray != null) {
            for (i in 0 until itemsArray.length()) {
                val obj = itemsArray.optJSONObject(i) ?: continue
                val rawCompany = TextNormalizer.normalizeDisplay(obj.optString("companyName", ""), 80)
                val company = rawCompany.ifBlank { lastCompany }
                if (company.isNotBlank()) {
                    lastCompany = company
                }
                val product = TextNormalizer.normalizeDisplay(obj.optString("productName", ""), 120)
                val qty = obj.optLong("quantity", 0L).coerceIn(0L, 1_000_000L)
                val unit = TextNormalizer.normalizeUnit(obj.optString("unit", "Box"))
                if (company.isNotBlank() && product.isNotBlank() && qty >= 1L) {
                    parsedItems.add(
                        ParsedOrderLine(
                            companyName = company,
                            productName = product,
                            quantity = qty,
                            unit = unit
                        )
                    )
                }
            }
        }

        return ParsedVoiceCommand(
            intent = intent,
            searchQuery = searchQuery,
            items = parsedItems,
            assistantNote = assistantNote
        )
    }
}
