package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.TextNormalizer
import android.util.Base64
import android.graphics.BitmapFactory
import com.example.data.CompanyOrderGroup
import com.example.data.PendingOrderItem
import com.example.data.ProductMemory
import com.example.data.VendorOrderSummary
import com.example.ui.theme.ShivamAccentCyan
import com.example.ui.theme.ShivamBorderSilver
import com.example.ui.theme.ShivamBorderSubtle
import com.example.ui.theme.ShivamDangerContainer
import com.example.ui.theme.ShivamDangerCoral
import com.example.ui.theme.ShivamSilverBright
import com.example.ui.theme.ShivamSilverMid
import com.example.ui.theme.ShivamSilverMuted
import com.example.ui.theme.ShivamSurfaceCard
import com.example.ui.theme.ShivamSurfaceElevated

@Composable
fun VendorOrderDetailScreen(
    summary: VendorOrderSummary,
    productMemories: List<ProductMemory> = emptyList(),
    highlightedCompanyKey: String?,
    isSubmitting: Boolean,
    onBack: () -> Unit,
    onShareOrder: (VendorOrderSummary) -> Unit,
    onAdjustQuantity: (PendingOrderItem, Long) -> Unit,
    onEditItem: (PendingOrderItem) -> Unit,
    onDeleteItem: (PendingOrderItem) -> Unit,
    onConfirmClearVendorList: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    var showClearConfirmDialog by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        // Detail Header
        Surface(
            color = ShivamSurfaceCard.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, ShivamBorderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("vendor_detail_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = ShivamSilverBright
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = summary.vendorName,
                        style = MaterialTheme.typography.titleLarge,
                        color = ShivamSilverBright
                    )
                    Text(
                        text = "${summary.totalItemCount} item(s) • ${summary.unitSummary}",
                        style = MaterialTheme.typography.bodySmall,
                        color = ShivamAccentCyan
                    )
                }
                IconButton(
                    onClick = { onShareOrder(summary) },
                    modifier = Modifier.testTag("share_vendor_order_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = stringResource(R.string.cd_share_order),
                        tint = ShivamAccentCyan
                    )
                }
            }
        }

        // Grouped Company -> Products List
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Saved product photos for THIS vendor (from camera scans), shown first.
            if (productMemories.isNotEmpty()) {
                item(key = "vendor_product_memories") {
                    VendorProductMemoriesRow(productMemories)
                }
            }
            items(summary.companyGroups, key = { it.companyKey }) { group ->
                CompanyOrderGroupCard(
                    group = group,
                    isHighlighted = highlightedCompanyKey != null && group.companyKey == highlightedCompanyKey,
                    onAdjustQuantity = onAdjustQuantity,
                    onEditItem = onEditItem,
                    onDeleteItem = onDeleteItem
                )
            }
            item { Spacer(modifier = Modifier.height(16.dp)) }
        }

        // Sticky Bottom "ORDER GIVEN – CLEAR LIST" Action Bar
        Surface(
            color = ShivamSurfaceCard,
            border = BorderStroke(1.dp, ShivamDangerCoral.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Button(
                    onClick = { showClearConfirmDialog = true },
                    enabled = !isSubmitting,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ShivamDangerContainer,
                        contentColor = ShivamDangerCoral
                    ),
                    border = BorderStroke(1.dp, ShivamDangerCoral.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .testTag("order_given_clear_list_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(horizontalAlignment = Alignment.Start) {
                        Text(
                            text = stringResource(R.string.order_given_clear_list),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = stringResource(R.string.order_given_clear_list_hi),
                            style = MaterialTheme.typography.labelSmall,
                            color = ShivamDangerCoral.copy(alpha = 0.85f)
                        )
                    }
                }
            }
        }
    }

    // Mandatory Confirmation Dialog before clearing the vendor's list
    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            containerColor = ShivamSurfaceCard,
            titleContentColor = ShivamSilverBright,
            textContentColor = ShivamSilverMid,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = ShivamDangerCoral,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(
                    text = "Clear ${summary.vendorName}'s Order?",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Text(
                    text = "Confirm that you have given this order to ${summary.vendorName}.\n\n" +
                        "All ${summary.totalItemCount} pending item(s) for ${summary.vendorName} will be deleted and a fresh empty list will start.\n\n" +
                        "Other vendors' pending orders will remain untouched.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirmDialog = false
                        onConfirmClearVendorList()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ShivamDangerCoral,
                        contentColor = ShivamSurfaceCard
                    ),
                    modifier = Modifier.testTag("confirm_clear_vendor_dialog_button")
                ) {
                    Text("Yes, Clear List", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmDialog = false }) {
                    Text("Cancel", color = ShivamSilverMid)
                }
            }
        )
    }
}

@Composable
private fun CompanyOrderGroupCard(
    group: CompanyOrderGroup,
    isHighlighted: Boolean,
    onAdjustQuantity: (PendingOrderItem, Long) -> Unit,
    onEditItem: (PendingOrderItem) -> Unit,
    onDeleteItem: (PendingOrderItem) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = ShivamSurfaceCard,
        border = BorderStroke(
            width = if (isHighlighted) 1.5.dp else 1.dp,
            color = if (isHighlighted) ShivamAccentCyan else ShivamBorderSilver.copy(alpha = 0.4f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${group.companyName}:",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = ShivamAccentCyan
                )
                Text(
                    text = "${group.items.size} item(s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = ShivamSilverMuted
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            group.items.forEachIndexed { index, item ->
                if (index > 0) {
                    HorizontalDivider(
                        color = ShivamBorderSubtle.copy(alpha = 0.7f),
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "• ${item.productName}",
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = ShivamSilverBright
                            )
                            Text(
                                text = "By ${item.lastUpdatedByName} • ${TextNormalizer.formatTimestamp(item.updatedAt ?: item.createdAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = ShivamSilverMuted
                            )
                        }

                        Surface(
                            color = ShivamSurfaceElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ShivamBorderSubtle)
                        ) {
                            Text(
                                text = "${item.quantity} ${item.unit}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = ShivamSilverBright,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // Fast inline controls: -1, +1, Edit, Delete
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SmallActionPill(
                            icon = Icons.Rounded.Remove,
                            contentDescription = "Decrease quantity",
                            onClick = { onAdjustQuantity(item, -1L) },
                            enabled = item.quantity > 1L
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        SmallActionPill(
                            icon = Icons.Rounded.Add,
                            contentDescription = "Increase quantity",
                            onClick = { onAdjustQuantity(item, 1L) }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        SmallActionPill(
                            icon = Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.cd_edit_item),
                            onClick = { onEditItem(item) }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        SmallActionPill(
                            icon = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.cd_delete_item),
                            tint = ShivamDangerCoral,
                            onClick = { onDeleteItem(item) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: androidx.compose.ui.graphics.Color = ShivamSilverMid,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        color = ShivamSurfaceElevated,
        border = BorderStroke(1.dp, ShivamBorderSubtle),
        modifier = Modifier.size(40.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) tint else tint.copy(alpha = 0.35f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * Saved product photos for this vendor (camera scan records): KB-size compressed photo +
 * AI product type. Linked to the vendor record so staff can see what was registered.
 */
@Composable
private fun VendorProductMemoriesRow(memories: List<ProductMemory>) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ShivamSurfaceCard,
        border = BorderStroke(1.dp, ShivamBorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "સ્કેન કરેલા પ્રોડક્ટ ફોટા",
                style = MaterialTheme.typography.labelLarge,
                color = ShivamSilverMid
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                memories.take(10).forEach { memory ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ShivamSurfaceElevated,
                        border = BorderStroke(1.dp, ShivamBorderSubtle)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(6.dp)
                        ) {
                            val bitmap = remember(memory.id) {
                                runCatching {
                                    val bytes = Base64.decode(memory.imageBase64, Base64.NO_WRAP)
                                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                }.getOrNull()
                            }
                            if (bitmap != null) {
                                Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = memory.productType,
                                    modifier = Modifier
                                        .size(width = 88.dp, height = 62.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(width = 88.dp, height = 62.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(ShivamSurfaceCard),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = memory.productType.take(12),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ShivamSilverMuted
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = memory.productType.take(16),
                                style = MaterialTheme.typography.labelSmall,
                                color = ShivamSilverBright,
                                maxLines = 1
                            )
                            Text(
                                text = memory.companyName.take(16),
                                style = MaterialTheme.typography.labelSmall,
                                color = ShivamAccentCyan,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
