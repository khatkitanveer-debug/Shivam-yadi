package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val activeWorkspaceId: String? = null,
    val preferredLocale: String = "hi-IN",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Workspace(
    @DocumentId val id: String = "",
    val name: String = "",
    val joinCode: String = "",
    val ownerId: String = "",
    val ownerName: String = "",
    val memberUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CompanyMapping(
    @DocumentId val id: String = "",
    val workspaceId: String = "",
    val companyName: String = "",
    val companyKey: String = "",
    val vendorName: String = "",
    val vendorKey: String = "",
    val memberUids: List<String> = emptyList(),
    val createdByUid: String = "",
    val createdByName: String = "",
    val updatedByUid: String = "",
    val updatedByName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PendingOrderItem(
    @DocumentId val id: String = "",
    val workspaceId: String = "",
    val vendorName: String = "",
    val vendorKey: String = "",
    val companyName: String = "",
    val companyKey: String = "",
    val productName: String = "",
    val productKey: String = "",
    val quantity: Long = 0L,
    val unit: String = "Box",
    val lastSubmissionId: String = "",
    val memberUids: List<String> = emptyList(),
    val createdByUid: String = "",
    val createdByName: String = "",
    val lastUpdatedByUid: String = "",
    val lastUpdatedByName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class OrderActivityLog(
    @DocumentId val id: String = "",
    val workspaceId: String = "",
    val actionType: String = "ADD",
    val vendorName: String = "",
    val companyName: String = "",
    val summary: String = "",
    val actorUid: String = "",
    val actorName: String = "",
    val memberUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null
)

/**
 * A product the staff registered by SCANNING it with the camera: the KB-size compressed
 * photo, the AI-detected product type ("Rubber", "Finger Rings", "Bracelet"...) and the
 * vendor it comes from. Persisted so future scans auto-match the vendor and voice
 * commands recognise the brand instantly.
 */
@Keep
@IgnoreExtraProperties
data class ProductMemory(
    @DocumentId val id: String = "",
    val workspaceId: String = "",
    val companyName: String = "",
    val companyKey: String = "",
    val productName: String = "",
    val productKey: String = "",
    val productType: String = "",
    val vendorName: String = "",
    val vendorKey: String = "",
    val imageBase64: String = "",
    val memberUids: List<String> = emptyList(),
    val createdByUid: String = "",
    val createdByName: String = "",
    val updatedByUid: String = "",
    val updatedByName: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class CompanyOrderGroup(
    val companyKey: String,
    val companyName: String,
    val items: List<PendingOrderItem>
)

data class VendorOrderSummary(
    val vendorKey: String,
    val vendorName: String,
    val companyGroups: List<CompanyOrderGroup>,
    val totalItemCount: Int,
    val totalQuantity: Long,
    val unitSummary: String,
    val lastUpdatedByName: String,
    val lastUpdatedAt: Timestamp?
)

enum class VoiceIntent {
    ADD_ORDER,
    SEARCH_COMPANY,
    SEARCH_VENDOR,
    SEARCH_PRODUCT,
    SHOW_ALL,
    UNKNOWN
}

data class ParsedOrderLine(
    val companyName: String,
    val productName: String,
    val quantity: Long,
    val unit: String
)

data class ParsedVoiceCommand(
    val intent: VoiceIntent,
    val searchQuery: String,
    val items: List<ParsedOrderLine>,
    val assistantNote: String
)

data class PendingMappingPrompt(
    val companyName: String,
    val companyKey: String,
    val queuedItems: List<ParsedOrderLine>,
    val submissionId: String,
    /** Staff-corrected brand name typed in the ask dialog (guess split is often wrong for new brands). */
    val editedCompanyName: String? = null,
    /** Staff-corrected queued lines after editing brand/product in the ask dialog. */
    val editedItems: List<ParsedOrderLine>? = null
) {
    /** The company name that should be saved/used — the staff correction when present. */
    val effectiveCompanyName: String
        get() = editedCompanyName?.takeIf { it.isNotBlank() } ?: companyName

    /** The queued lines that should be committed — staff corrections applied when present. */
    val effectiveItems: List<ParsedOrderLine>
        get() = editedItems ?: queuedItems
}

data class ClearVendorOrdersResult(
    val requestedCount: Int,
    val deletedCount: Int,
    val failedIds: List<String> = emptyList(),
    val logRecorded: Boolean = false
) {
    val isPartial: Boolean get() = failedIds.isNotEmpty()
}

sealed interface CommandParseSource {
    data object Local : CommandParseSource
    data object Ai : CommandParseSource
}

data class VoiceCommandParseResult(
    val command: ParsedVoiceCommand,
    val source: CommandParseSource
)
