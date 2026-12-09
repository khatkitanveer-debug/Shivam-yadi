package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.TextNormalizer
import com.example.data.VendorOrderSummary
import com.example.ui.SearchScope
import com.example.ui.ShivamUiState
import com.example.ui.VoiceUiStatus
import com.example.ui.theme.ShivamAccentCyan
import com.example.ui.theme.ShivamAccentCyanDark
import com.example.ui.theme.ShivamBorderSilver
import com.example.ui.theme.ShivamBorderSubtle
import com.example.ui.theme.ShivamDangerCoral
import com.example.ui.theme.ShivamMidnightMid
import com.example.ui.theme.ShivamOnAccent
import com.example.ui.theme.ShivamSilverBright
import com.example.ui.theme.ShivamSilverMid
import com.example.ui.theme.ShivamSilverMuted
import com.example.ui.theme.ShivamSuccessGreen
import com.example.ui.theme.ShivamSurfaceCard
import com.example.ui.theme.ShivamSurfaceElevated
import com.example.ui.theme.ShivamTealTop

@Composable
fun HomeVoiceScreen(
    uiState: ShivamUiState,
    vendorSummaries: List<VendorOrderSummary>,
    totalPendingItems: Int,
    onMicClick: () -> Unit,
    onSelectLocale: (String) -> Unit,
    onSubmitTypedCommand: (String) -> Unit,
    onOpenManualEntry: () -> Unit,
    onSearchChanged: (String, SearchScope) -> Unit,
    onOpenVendor: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var typedCommand by remember { mutableStateOf("") }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. HERO VOICE ENTRY CARD (Large Microphone + Language Chips + Quick Type Bar)
        item(key = "hero_voice_card") {
            VoiceHeroCard(
                voiceStatus = uiState.voiceStatus,
                preferredLocale = uiState.preferredLocale,
                typedCommand = typedCommand,
                onTypedCommandChanged = { typedCommand = it },
                onMicClick = onMicClick,
                onSelectLocale = onSelectLocale,
                onSubmitTyped = {
                    val trimmed = typedCommand.trim()
                    if (trimmed.isNotBlank()) {
                        onSubmitTypedCommand(trimmed)
                        typedCommand = ""
                    }
                },
                onOpenManualEntry = onOpenManualEntry
            )
        }

        // 2. SEARCH BY VENDOR / COMPANY / PRODUCT
        item(key = "search_section") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = { onSearchChanged(it, uiState.searchScope) },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.search_placeholder),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = ShivamSilverMuted
                        )
                    },
                    trailingIcon = {
                        if (uiState.searchQuery.isNotBlank()) {
                            IconButton(
                                onClick = { onSearchChanged("", SearchScope.ALL) }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_clear_search),
                                    tint = ShivamSilverMuted
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = shivamTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("order_search_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SearchScope.entries.forEach { scope ->
                        FilterChip(
                            selected = uiState.searchScope == scope,
                            onClick = { onSearchChanged(uiState.searchQuery, scope) },
                            label = { Text(scope.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ShivamAccentCyan,
                                selectedLabelColor = ShivamOnAccent,
                                containerColor = ShivamSurfaceCard,
                                labelColor = ShivamSilverMid
                            )
                        )
                    }
                }
            }
        }

        // 3. SECTION HEADER
        item(key = "vendors_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "VENDOR PENDING ORDERS",
                    style = MaterialTheme.typography.labelLarge,
                    color = ShivamSilverMid
                )
                Surface(
                    color = ShivamSurfaceElevated,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, ShivamBorderSubtle)
                ) {
                    Text(
                        text = "${vendorSummaries.size} Vendors • $totalPendingItems Items",
                        style = MaterialTheme.typography.labelSmall,
                        color = ShivamAccentCyan,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // 4. VENDOR CARDS OR FRIENDLY EMPTY STATE
        if (vendorSummaries.isEmpty()) {
            item(key = "empty_orders") {
                EmptyVendorOrdersCard(
                    hasQuery = uiState.searchQuery.isNotBlank(),
                    onClearSearch = { onSearchChanged("", SearchScope.ALL) },
                    onTrySample = { onSubmitTypedCommand("Crazy Cat PIN number 1, 20 box. PIN number 2, 40 box.") }
                )
            }
        } else {
            items(vendorSummaries, key = { it.vendorKey }) { summary ->
                VendorOrderSummaryCard(
                    summary = summary,
                    onClick = { onOpenVendor(summary.vendorKey) }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}

@Composable
private fun VoiceHeroCard(
    voiceStatus: VoiceUiStatus,
    preferredLocale: String,
    typedCommand: String,
    onTypedCommandChanged: (String) -> Unit,
    onMicClick: () -> Unit,
    onSelectLocale: (String) -> Unit,
    onSubmitTyped: () -> Unit,
    onOpenManualEntry: () -> Unit
) {
    val isListening = voiceStatus is VoiceUiStatus.Listening
    val isProcessing = voiceStatus is VoiceUiStatus.Processing

    val infiniteTransition = rememberInfiniteTransition(label = "micPulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = ShivamSurfaceCard,
        border = BorderStroke(
            width = if (isListening) 1.5.dp else 1.dp,
            color = if (isListening) ShivamAccentCyan else ShivamBorderSilver.copy(alpha = 0.45f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            ShivamTealTop.copy(alpha = 0.72f),
                            ShivamSurfaceCard
                        )
                    )
                )
                .padding(18.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Language selector pills (Hindi / Gujarati / English)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val locales = listOf(
                        "hi-IN" to "हिन्दी / Hinglish",
                        "gu-IN" to "ગુજરાતી",
                        "en-IN" to "English"
                    )
                    locales.forEach { (code, label) ->
                        FilterChip(
                            selected = preferredLocale == code,
                            onClick = { onSelectLocale(code) },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ShivamAccentCyan.copy(alpha = 0.22f),
                                selectedLabelColor = ShivamAccentCyan,
                                containerColor = ShivamMidnightMid.copy(alpha = 0.7f),
                                labelColor = ShivamSilverMuted
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = preferredLocale == code,
                                borderColor = ShivamBorderSubtle,
                                selectedBorderColor = ShivamAccentCyan
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // LARGE MICROPHONE BUTTON WITH PULSING HALO
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(124.dp)
                ) {
                    if (isListening) {
                        val ampBoost = (voiceStatus as? VoiceUiStatus.Listening)?.amplitude ?: 0f
                        Box(
                            modifier = Modifier
                                .size(118.dp)
                                .scale(pulseScale + ampBoost * 0.14f)
                                .clip(CircleShape)
                                .background(ShivamAccentCyan.copy(alpha = 0.22f))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(110.dp)
                                .clip(CircleShape)
                                .background(ShivamAccentCyan.copy(alpha = 0.10f))
                        )
                    }

                    Surface(
                        onClick = onMicClick,
                        enabled = !isProcessing,
                        shape = CircleShape,
                        color = when {
                            isListening -> ShivamDangerCoral
                            isProcessing -> ShivamSurfaceElevated
                            else -> ShivamAccentCyan
                        },
                        shadowElevation = 8.dp,
                        border = BorderStroke(2.dp, ShivamSilverBright.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .size(92.dp)
                            .testTag("home_mic_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            when {
                                isProcessing -> CircularProgressIndicator(
                                    modifier = Modifier.size(34.dp),
                                    color = ShivamAccentCyan,
                                    strokeWidth = 3.dp
                                )
                                isListening -> Icon(
                                    imageVector = Icons.Rounded.Stop,
                                    contentDescription = stringResource(R.string.cd_mic_button),
                                    tint = ShivamSilverBright,
                                    modifier = Modifier.size(40.dp)
                                )
                                else -> Icon(
                                    imageVector = Icons.Rounded.Mic,
                                    contentDescription = stringResource(R.string.cd_mic_button),
                                    tint = ShivamOnAccent,
                                    modifier = Modifier.size(42.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = when (voiceStatus) {
                        is VoiceUiStatus.Idle -> stringResource(R.string.voice_hint_idle)
                        is VoiceUiStatus.Listening -> stringResource(R.string.voice_hint_listening)
                        is VoiceUiStatus.Processing -> stringResource(R.string.voice_hint_processing)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isListening) ShivamAccentCyan else ShivamSilverBright,
                    textAlign = TextAlign.Center
                )

                // Live transcript preview while listening or processing
                val liveText = when (voiceStatus) {
                    is VoiceUiStatus.Listening -> voiceStatus.partialText
                    is VoiceUiStatus.Processing -> voiceStatus.utterance
                    VoiceUiStatus.Idle -> ""
                }
                AnimatedVisibility(visible = liveText.isNotBlank()) {
                    Surface(
                        color = ShivamMidnightMid.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ShivamAccentCyan.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = ShivamAccentCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "\"$liveText\"",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ShivamSilverBright
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Quick voice-style typed entry bar (works seamlessly on any device or quiet shop floor)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = typedCommand,
                        onValueChange = onTypedCommandChanged,
                        placeholder = {
                            Text(
                                text = "e.g. Crazy Cat PIN 1, 20 box…",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onSubmitTyped() }),
                        colors = shivamTextFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("typed_voice_command_input")
                    )

                    Surface(
                        onClick = onSubmitTyped,
                        enabled = !isProcessing && typedCommand.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        color = if (typedCommand.isNotBlank()) ShivamAccentCyan else ShivamSurfaceElevated,
                        modifier = Modifier
                            .size(52.dp)
                            .testTag("send_typed_command_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "Submit command",
                                tint = if (typedCommand.isNotBlank()) ShivamOnAccent else ShivamSilverMuted
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Secondary action row: Manual structured form + Example voice search cue
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onOpenManualEntry,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ShivamBorderSilver),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("open_manual_entry_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = ShivamAccentCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.manual_entry),
                            style = MaterialTheme.typography.labelMedium,
                            color = ShivamSilverBright
                        )
                    }

                    Text(
                        text = "Ask: \"Crazy Cat ka order batao\"",
                        style = MaterialTheme.typography.bodySmall,
                        color = ShivamSilverMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun VendorOrderSummaryCard(
    summary: VendorOrderSummary,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = ShivamSurfaceCard,
        border = BorderStroke(1.dp, ShivamBorderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag("vendor_card_${summary.vendorKey}")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = ShivamAccentCyanDark.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Storefront,
                                contentDescription = null,
                                tint = ShivamAccentCyan,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = summary.vendorName,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = ShivamSilverBright,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${summary.totalItemCount} item(s) • ${summary.unitSummary}",
                            style = MaterialTheme.typography.bodySmall,
                            color = ShivamAccentCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                    contentDescription = "Open vendor order",
                    tint = ShivamSilverMuted,
                    modifier = Modifier.size(16.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Preview of companies & top items inside this vendor card
            summary.companyGroups.take(2).forEach { group ->
                Surface(
                    color = ShivamSurfaceElevated.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(
                            text = group.companyName,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = ShivamSilverBright
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        group.items.take(3).forEach { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "• ${item.productName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ShivamSilverMid,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${item.quantity} ${item.unit}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ShivamSilverBright
                                )
                            }
                        }
                        if (group.items.size > 3) {
                            Text(
                                text = "+${group.items.size - 3} more item(s)…",
                                style = MaterialTheme.typography.labelSmall,
                                color = ShivamAccentCyan
                            )
                        }
                    }
                }
            }

            if (summary.companyGroups.size > 2) {
                Text(
                    text = "+${summary.companyGroups.size - 2} more brand(s) in this vendor list",
                    style = MaterialTheme.typography.labelSmall,
                    color = ShivamSilverMuted
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = ShivamSuccessGreen,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = summary.lastUpdatedByName.ifBlank { "Team" },
                        style = MaterialTheme.typography.labelSmall,
                        color = ShivamSilverMuted
                    )
                }
                Text(
                    text = TextNormalizer.formatTimestamp(summary.lastUpdatedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = ShivamSilverMuted
                )
            }
        }
    }
}

@Composable
private fun EmptyVendorOrdersCard(
    hasQuery: Boolean,
    onClearSearch: () -> Unit,
    onTrySample: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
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
                imageVector = Icons.Rounded.Inventory2,
                contentDescription = null,
                tint = ShivamAccentCyan.copy(alpha = 0.7f),
                modifier = Modifier.size(44.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = if (hasQuery) "No Matching Pending Orders" else "No Pending Vendor Orders Yet",
                style = MaterialTheme.typography.titleMedium,
                color = ShivamSilverBright,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (hasQuery) {
                    "Try a different vendor, company, or product name."
                } else {
                    "Tap the large mic above and speak:\n\"Crazy Cat PIN number 1, 20 box. PIN number 2, 40 box.\""
                },
                style = MaterialTheme.typography.bodySmall,
                color = ShivamSilverMuted,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(14.dp))
            if (hasQuery) {
                OutlinedButton(
                    onClick = onClearSearch,
                    border = BorderStroke(1.dp, ShivamAccentCyan)
                ) {
                    Text("Show All Vendors", color = ShivamAccentCyan)
                }
            } else {
                OutlinedButton(
                    onClick = onTrySample,
                    border = BorderStroke(1.dp, ShivamBorderSilver),
                    modifier = Modifier.testTag("try_sample_voice_command_button")
                ) {
                    Text("Try Example: Crazy Cat Order", color = ShivamAccentCyan)
                }
            }
        }
    }
}
