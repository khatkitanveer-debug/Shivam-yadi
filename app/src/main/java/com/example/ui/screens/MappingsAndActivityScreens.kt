package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.TextNormalizer
import com.example.data.CompanyMapping
import com.example.data.OrderActivityLog
import com.example.ui.theme.ShivamAccentCyan
import com.example.ui.theme.ShivamBorderSilver
import com.example.ui.theme.ShivamBorderSubtle
import com.example.ui.theme.ShivamDangerCoral
import com.example.ui.theme.ShivamOnAccent
import com.example.ui.theme.ShivamSilverBright
import com.example.ui.theme.ShivamSilverMid
import com.example.ui.theme.ShivamSilverMuted
import com.example.ui.theme.ShivamSuccessGreen
import com.example.ui.theme.ShivamSurfaceCard
import com.example.ui.theme.ShivamSurfaceElevated
import com.example.ui.theme.ShivamWarningAmber

@Composable
fun CompanyMappingsScreen(
    mappings: List<CompanyMapping>,
    onAddMappingClick: () -> Unit,
    onEditMappingClick: (CompanyMapping) -> Unit,
    onDeleteMappingClick: (CompanyMapping) -> Unit,
    modifier: Modifier = Modifier
) {
    var search by remember { mutableStateOf("") }
    val filtered = remember(mappings, search) {
        val q = search.trim().lowercase()
        if (q.isBlank()) mappings else mappings.filter {
            it.companyName.lowercase().contains(q) || it.vendorName.lowercase().contains(q)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Company → Vendor Rules",
                        style = MaterialTheme.typography.titleLarge,
                        color = ShivamSilverBright
                    )
                    Text(
                        text = "Saved permanently across all staff phones",
                        style = MaterialTheme.typography.bodySmall,
                        color = ShivamSilverMuted
                    )
                }
                Button(
                    onClick = onAddMappingClick,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ShivamAccentCyan,
                        contentColor = ShivamOnAccent
                    ),
                    modifier = Modifier.testTag("add_mapping_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.cd_add_mapping),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add")
                }
            }
        }

        item {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search company or vendor…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = ShivamSilverMuted) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = shivamTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (filtered.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ShivamSurfaceCard,
                    border = BorderStroke(1.dp, ShivamBorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            tint = ShivamAccentCyan,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "No Company–Vendor Mappings Yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = ShivamSilverBright
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Whenever anyone speaks a new brand like \"Crazy Cat\", Shivam Yadi asks once for its vendor (e.g. \"ABC Party\") and remembers it forever.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ShivamSilverMuted,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { mapping ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ShivamSurfaceCard,
                    border = BorderStroke(1.dp, ShivamBorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = mapping.companyName,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = ShivamSilverBright
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Vendor: ${mapping.vendorName}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ShivamAccentCyan
                            )
                            Text(
                                text = "Updated by ${mapping.updatedByName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ShivamSilverMuted
                            )
                        }
                        IconButton(onClick = { onEditMappingClick(mapping) }) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Edit mapping",
                                tint = ShivamSilverMid
                            )
                        }
                        IconButton(onClick = { onDeleteMappingClick(mapping) }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete mapping",
                                tint = ShivamDangerCoral
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ActivityLogScreen(
    logs: List<OrderActivityLog>,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Live Team Activity Log",
                    style = MaterialTheme.typography.titleLarge,
                    color = ShivamSilverBright
                )
                Text(
                    text = "Every entry recorded with staff name & timestamp",
                    style = MaterialTheme.typography.bodySmall,
                    color = ShivamSilverMuted
                )
            }
        }

        if (logs.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ShivamSurfaceCard,
                    border = BorderStroke(1.dp, ShivamBorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = ShivamAccentCyan,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "No Activity Yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = ShivamSilverBright
                        )
                        Text(
                            text = "Entries added or cleared by your staff will appear here in real time.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ShivamSilverMuted,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(logs, key = { it.id }) { log ->
                val badgeColor = when (log.actionType) {
                    "ADD" -> ShivamSuccessGreen
                    "CLEAR_VENDOR" -> ShivamDangerCoral
                    "MAP_VENDOR" -> ShivamWarningAmber
                    else -> ShivamAccentCyan
                }
                val badgeLabel = when (log.actionType) {
                    "ADD" -> "ADDED"
                    "EDIT" -> "EDITED"
                    "DELETE" -> "REMOVED"
                    "CLEAR_VENDOR" -> "ORDER GIVEN"
                    "MAP_VENDOR" -> "MAPPED"
                    else -> log.actionType
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ShivamSurfaceCard,
                    border = BorderStroke(1.dp, ShivamBorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = badgeColor.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.4f))
                            ) {
                                Text(
                                    text = badgeLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = badgeColor,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            Text(
                                text = TextNormalizer.formatTimestamp(log.createdAt),
                                style = MaterialTheme.typography.labelSmall,
                                color = ShivamSilverMuted
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = log.summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = ShivamSilverBright
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Vendor: ${log.vendorName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ShivamAccentCyan
                            )
                            Text(
                                text = "By ${log.actorName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = ShivamSilverMid
                            )
                        }
                    }
                }
            }
        }
    }
}
