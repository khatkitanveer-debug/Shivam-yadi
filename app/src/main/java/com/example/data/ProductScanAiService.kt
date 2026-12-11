package com.example.data

import android.util.Base64
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val SCAN_TAG = "ProductScanAiService"
// FAST SCAN: primary model gets a tight deadline; on any failure a lighter model gets
// one more short attempt. The caller falls back to manual entry if both miss — the
// scan flow always reaches a terminal state within ~10s.
private const val SCAN_PRIMARY_TIMEOUT_MS = 5_000L
private const val SCAN_FALLBACK_TIMEOUT_MS = 4_500L

/**
 * AI vision inspection for the camera scan flow. A captured KB-size JPEG is checked for:
 *  - NON-PRODUCT GUARD: wall / plain surface / ceiling / floor / person must be REJECTED
 *    with a clear reason so staff are asked to capture an actual product.
 *  - PRODUCT TYPE: what the item is (Finger Rings, Rubber, Bracelet, ...).
 *  - BRAND: any brand/company name readable on the packaging ("Beauty People", "Crazy Cat").
 *  - PRODUCT NAME: a short clean name suggestion for the order/record.
 */
class ProductScanAiService {

    data class ProductScanResult(
        val isProduct: Boolean,
        val rejection: String,
        val productType: String,
        val brandName: String,
        val productName: String,
        val confidence: String
    )

    private val scanSchema = Schema.obj(
        properties = mapOf(
            "isProduct" to Schema.boolean(
                description = "True only when the photo primarily shows a physical wholesale product/item."
            ),
            "rejection" to Schema.enumeration(
                values = listOf("NONE", "WALL", "PERSON", "BLURRY", "DARK", "NOT_PRODUCT"),
                description = "Why the photo was rejected. NONE when it is a product photo."
            ),
            "productType" to Schema.string(
                description = "Short Title Case product category, e.g. 'Finger Rings', 'Rubber', 'Bracelet', 'Earrings', 'Hair Clip'. Empty string when not a product."
            ),
            "brandName" to Schema.string(
                description = "Brand/company name printed or visible on the product packaging, e.g. 'Beauty People'. Empty string when none is readable."
            ),
            "productName" to Schema.string(
                description = "Short clean product name suggestion in Title Case, e.g. 'Rubber', 'Finger Rings', 'PIN No. 3'. Empty string when not a product."
            ),
            "confidence" to Schema.enumeration(
                values = listOf("HIGH", "MEDIUM", "LOW"),
                description = "Confidence of the identification."
            )
        )
    )

    private val model: GenerativeModel by lazy {
        // PRIMARY = gemini-2.5-flash-lite: ~10x the free-tier quota of flash and plenty
        // accurate for photo classification. Vision calls are quota-heavy, so the old
        // flash-first ordering burned the free quota within days and every scan then
        // fell back to manual entry ("scanner nahi chalra"). Flash remains as fallback.
        buildScanModel("gemini-2.5-flash-lite")
    }

    private val fallbackModel: GenerativeModel by lazy {
        buildScanModel("gemini-2.5-flash")
    }

    private fun buildScanModel(modelName: String): GenerativeModel {
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = scanSchema
                maxOutputTokens = 512
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            },
            systemInstruction = content {
                text(
                    """
                    You inspect photos for SHIVAM YADI, an Indian wholesale business app for
                    jewelry/accessory vendors.

                    1. NON-PRODUCT GUARD (very important):
                       - If the photo is primarily a WALL, plain surface, ceiling, floor, door,
                         bedsheet, blanket, empty table or any background without a clear
                         physical item -> isProduct = false, rejection = "WALL".
                       - If the photo primarily shows a PERSON, face, or body -> isProduct =
                         false, rejection = "PERSON".
                       - If the photo shows a bare HAND, ARM, FINGERS or SKIN with NO actual
                         merchandise item visible -> isProduct = false, rejection = "PERSON".
                         A hand HOLDING or pointing at a real product IS acceptable (the
                         product is the subject), but skin-only close-ups are NOT.
                       - Too blurry or too dark to identify anything -> rejection "BLURRY"/"DARK".
                       - Any other non-product (screenshot, document, car, food...) ->
                         rejection "NOT_PRODUCT".
                       When in doubt about whether a real merchandise item is the main
                       subject, answer isProduct = false. Never guess a product into existence.

                    2. PRODUCT IDENTIFICATION when isProduct = true:
                       - productType: the wholesale category, e.g. "Finger Rings", "Rubber"
                         (hair rubber band), "Bracelet", "Bangle", "Earrings", "Necklace",
                         "Hair Clip", "Anklet", "Chain", "Pendant", "Hair Pin", "Comb",
                         "Packet". Use the closest short Title Case English label.
                       - brandName: EXACT brand/company text visible on the packet, card,
                         sticker or box (e.g. "Beauty People", "Crazy Cat", "Vama"). Clean up
                         OCR noise but do NOT invent a brand. Empty when nothing is readable.
                       - productName: short clean product name (e.g. "Rubber", "Finger Rings",
                         "PIN No. 3" if a number is printed). Empty when impossible.
                    """.trimIndent()
                )
            }
        )
    }

    /**
     * Runs the vision scan on a compressed (KB-size) JPEG. Primary model first with a
     * tight deadline; the second model gets one retry for transient hiccups (quota rush,
     * overload, weak network). Throws only after BOTH attempts fail — the ViewModel
     * then switches to the manual product-name fallback so the flow never dead-ends.
     */
    suspend fun scanProductImage(imageBase64: String): ProductScanResult {
        if (imageBase64.isBlank()) throw IllegalArgumentException("Empty scan image")
        val imageBytes = Base64.decode(imageBase64, Base64.NO_WRAP)
        val request = content {
            inlineData(imageBytes, "image/jpeg")
            text(
                "Inspect this photo for a wholesale shop. Apply the non-product guard first " +
                    "(wall / bedsheet / person / bare hand or arm / blurry / dark / other), then " +
                    "identify the product type, any readable brand on the packaging, and a clean " +
                    "product name. If no real merchandise item is the main subject, reject the photo."
            )
        }
        // Attempt 1: primary lite vision model (generous free quota).
        try {
            return withTimeout(SCAN_PRIMARY_TIMEOUT_MS) {
                val response = model.generateContent(request)
                finishScan(response.text)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(SCAN_TAG, "primary scan model failed; trying flash fallback", e)
        }
        // Attempt 2: flash model (higher quality, one more short attempt).
        return withTimeout(SCAN_FALLBACK_TIMEOUT_MS) {
            val response = fallbackModel.generateContent(request)
            finishScan(response.text)
        }
    }

    private fun finishScan(rawText: String?): ProductScanResult {
        val json = rawText.orEmpty().trim()
        if (json.isBlank()) throw IllegalStateException("AI returned an empty scan response")
        return parseResult(json)
    }

    private fun parseResult(json: String): ProductScanResult {
        val root = JSONObject(json)
        val isProduct = root.optBoolean("isProduct", false)
        val rejection = root.optString("rejection", if (isProduct) "NONE" else "NOT_PRODUCT").uppercase()
        val productType = com.example.core.TextNormalizer.normalizeDisplay(root.optString("productType", ""), 60)
        val brandName = com.example.core.TextNormalizer.normalizeDisplay(root.optString("brandName", ""), 80)
        val productName = com.example.core.TextNormalizer.normalizeDisplay(root.optString("productName", ""), 120)
        val confidence = root.optString("confidence", "MEDIUM").uppercase()
        return ProductScanResult(
            isProduct = isProduct,
            rejection = rejection,
            productType = productType,
            brandName = brandName,
            productName = productName,
            confidence = confidence
        )
    }
}
