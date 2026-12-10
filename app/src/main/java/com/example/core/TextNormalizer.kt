package com.example.core

import com.example.data.PendingOrderItem
import com.google.firebase.Timestamp
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object TextNormalizer {
    private const val JOIN_CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val secureRandom = SecureRandom()

    fun normalizeDisplay(raw: String, maxLen: Int = 80): String {
        return raw.trim()
            .replace(Regex("\\s+"), " ")
            .take(maxLen)
    }

    /**
     * Converts any label (English, Hinglish, or Indic transliteration) into a safe
     * lowercase Firestore document/key slug matching `^[a-z0-9_\-]+$` (1..maxLen).
     */
    fun toFirestoreKey(raw: String, maxLen: Int = 64): String {
        val cleaned = raw.trim()
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
        if (cleaned.isNotEmpty()) {
            return cleaned.take(maxLen).trimEnd('_').ifEmpty { shortHash(raw) }
        }
        return "k_${shortHash(raw)}"
    }

    fun buildOrderItemDocId(
        vendorKey: String,
        companyKey: String,
        productKey: String,
        unit: String
    ): String {
        val unitKey = toFirestoreKey(unit, 16)
        val combined = "${vendorKey}_${companyKey}_${productKey}_${unitKey}"
        return if (combined.length <= 110) {
            combined
        } else {
            "${combined.take(92)}_${shortHash(combined)}"
        }
    }

    fun normalizeUnit(raw: String): String {
        val trimmed = raw.trim().lowercase(Locale.US)
        return when (trimmed) {
            "", "box", "boxes", "baksa", "dabba", "dibba", "bx", "बॉक्स", "બોક્સ" -> "Box"
            "pc", "pcs", "piece", "pieces", "nag", "pice", "पीस", "પીસ" -> "Pcs"
            "doz", "dozen", "darjan", "darzan", "दर्जन", "ડઝન" -> "Doz"
            "ctn", "carton", "cartons", "peti", "पेटी", "પેટી" -> "Carton"
            "pkt", "pkts", "pack", "packet", "packets", "पैकेट", "પેકેટ" -> "Packet"
            "kg", "kilo", "kilogram", "किलो", "કિલો" -> "Kg"
            "set", "sets", "सेट", "સેટ" -> "Set"
            "bag", "bags", "bora", "बोरी", "બોરી" -> "Bag"
            else -> raw.trim().replaceFirstChar { it.uppercaseChar() }.take(30)
        }
    }

    fun generateJoinCode(): String {
        return buildString(6) {
            repeat(6) {
                append(JOIN_CODE_CHARS[secureRandom.nextInt(JOIN_CODE_CHARS.length)])
            }
        }
    }

    fun generateWorkspaceId(): String {
        val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
        return buildString(24) {
            append("ws_")
            repeat(21) {
                append(chars[secureRandom.nextInt(chars.length)])
            }
        }
    }

    fun generateSubmissionId(): String {
        val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
        return buildString(20) {
            append("sub_")
            repeat(16) {
                append(chars[secureRandom.nextInt(chars.length)])
            }
        }
    }

    fun formatTimestamp(ts: Timestamp?): String {
        val date = ts?.toDate() ?: Date()
        val formatter = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
        return formatter.format(date)
    }

    fun formatVendorOrderForShare(
        shopName: String,
        vendorName: String,
        items: List<PendingOrderItem>
    ): String {
        val grouped = items.groupBy { it.companyName }
            .toSortedMap(String.CASE_INSENSITIVE_ORDER)
        return buildString {
            appendLine("*$shopName — Pending Order*")
            appendLine("Vendor: *$vendorName*")
            appendLine("Date: ${SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date())}")
            appendLine()
            grouped.forEach { (company, companyItems) ->
                appendLine("*$company:*")
                companyItems.sortedBy { it.productName.lowercase(Locale.US) }.forEach { item ->
                    appendLine("• ${item.productName} – ${item.quantity} ${item.unit}")
                }
                appendLine()
            }
        }.trim()
    }

    private fun shortHash(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }
}
