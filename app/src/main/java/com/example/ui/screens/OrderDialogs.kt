package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.core.TextNormalizer
import com.example.data.CompanyMapping
import com.example.data.PendingMappingPrompt
import com.example.data.PendingOrderItem
import com.example.data.Workspace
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

private val COMMON_UNITS = listOf("Box", "Pcs", "Doz", "Carton", "Packet", "Kg", "Set")

@Composable
fun AssignVendorPromptDialog(
    prompt: PendingMappingPrompt,
    knownVendors: List<String>,
    knownCompanies: List<String>,
    isSubmitting: Boolean,
    isListening: Boolean,
    onConfirmVendor: (String) -> Unit,
    onSpeakVendorAnswer: () -> Unit,
    onTextTyped: () -> Unit,
    onPromptEdited: (company: String, product: String) -> Unit,
    onDismiss: () -> Unit
) {
    var vendorInput by remember(prompt.submissionId) { mutableStateOf("") }
    var companyInput by remember(prompt.submissionId) { mutableStateOf(prompt.companyName) }
    var productInput by remember(prompt.submissionId) {
        mutableStateOf(prompt.queuedItems.firstOrNull()?.productName.orEmpty())
    }
    val productEditable = prompt.queuedItems.size == 1

    // The vendor field is where staff answer — open the keyboard for it right away so
    // typing ALWAYS works (the "manually likhne ka koi option nahi" fix).
    val vendorFieldFocus = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(prompt.submissionId) {
        kotlinx.coroutines.delay(350) // let the dialog window settle first
        runCatching {
            vendorFieldFocus.requestFocus()
            keyboardController?.show()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false),
        containerColor = ShivamSurfaceCard,
        titleContentColor = ShivamSilverBright,
        textContentColor = ShivamSilverMid,
        title = {
            Text(
                text = "વેન્ડર પસંદ કરો",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "\"${prompt.effectiveCompanyName}\" કયા વેન્ડર પાસેથી આવે છે?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ShivamSilverBright
                )

                // Speak the vendor name (mic button) — speech only starts on purpose now.
                OutlinedButton(
                    onClick = onSpeakVendorAnswer,
                    enabled = !isSubmitting,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, if (isListening) ShivamDangerCoral else ShivamAccentCyan.copy(alpha = 0.6f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("speak_vendor_answer_button")
                ) {
                    Icon(
                        imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = if (isListening) ShivamDangerCoral else ShivamAccentCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isListening) "સાંભળી રહ્યો છું… બંધ કરવા ટૅપ કરો"
                        else "બોલીને જવાબ આપો",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isListening) ShivamDangerCoral else ShivamSilverBright
                    )
                }

                OutlinedTextField(
                    value = vendorInput,
                    onValueChange = {
                        vendorInput = it.take(80)
                        onTextTyped()
                    },
                    label = { Text("વેન્ડરનું નામ") },
                    singleLine = true,
                    colors = shivamTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(vendorFieldFocus)
                        .testTag("assign_vendor_input")
                )

                if (knownVendors.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        knownVendors.forEach { vendor ->
                            FilterChip(
                                selected = vendorInput.equals(vendor, ignoreCase = true),
                                onClick = { vendorInput = vendor },
                                label = { Text(vendor) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ShivamAccentCyan,
                                    selectedLabelColor = ShivamOnAccent,
                                    containerColor = ShivamSurfaceElevated,
                                    labelColor = ShivamSilverBright
                                )
                            )
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = companyInput,
                        onValueChange = {
                            companyInput = it.take(80)
                            onPromptEdited(companyInput, productInput)
                            onTextTyped()
                        },
                        label = { Text("બ્રાન્ડ") },
                        singleLine = true,
                        colors = shivamTextFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("assign_company_input")
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedTextField(
                        value = productInput,
                        onValueChange = {
                            productInput = it.take(120)
                            onPromptEdited(companyInput, productInput)
                            onTextTyped()
                        },
                        enabled = productEditable,
                        label = { Text("પ્રોડક્ટ") },
                        singleLine = true,
                        colors = shivamTextFieldColors(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("assign_product_input")
                    )
                }

                Text(
                    text = "ઉમેરાશે: " + prompt.effectiveItems.joinToString(" · ") { "${it.productName} – ${it.quantity} ${it.unit}" },
                    style = MaterialTheme.typography.labelMedium,
                    color = ShivamSilverMuted
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmVendor(vendorInput) },
                enabled = !isSubmitting && vendorInput.isNotBlank() && companyInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ShivamAccentCyan,
                    contentColor = ShivamOnAccent
                ),
                modifier = Modifier.testTag("confirm_assign_vendor_button")
            ) {
                Text("સાચવો અને ઉમેરો")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSubmitting) {
                Text("રદ કરો", color = ShivamSilverMuted)
            }
        }
    )
}

@Composable
fun ManualOrderEntryDialog(
    mappings: List<CompanyMapping>,
    knownVendors: List<String>,
    isSubmitting: Boolean,
    onSubmit: (company: String, vendorOverride: String?, product: String, qty: Long, unit: String) -> Unit,
    onDismiss: () -> Unit
) {
    var company by remember { mutableStateOf("") }
    var vendor by remember { mutableStateOf("") }
    var product by remember { mutableStateOf("") }
    var qtyText by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("Box") }

    val matchedMapping = remember(company, mappings) {
        val key = TextNormalizer.toFirestoreKey(company, 80)
        mappings.firstOrNull {
            company.isNotBlank() && (it.companyKey == key || it.companyName.equals(company.trim(), ignoreCase = true))
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        containerColor = ShivamSurfaceCard,
        titleContentColor = ShivamSilverBright,
        title = { Text("નવો ઓર્ડર લખો") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = company,
                    onValueChange = { company = it.take(80) },
                    label = { Text("કંપની / બ્રાન્ડ (દા.ત. Crazy Cat)") },
                    singleLine = true,
                    colors = shivamTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_company_input")
                )

                if (mappings.isNotEmpty() && company.length < 25) {
                    val suggestions = mappings.filter {
                        company.isBlank() || it.companyName.contains(company, ignoreCase = true)
                    }.take(8)
                    if (suggestions.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            suggestions.forEach { m ->
                                FilterChip(
                                    selected = matchedMapping?.id == m.id,
                                    onClick = { company = m.companyName },
                                    label = { Text(m.companyName) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ShivamAccentCyan,
                                        selectedLabelColor = ShivamOnAccent,
                                        containerColor = ShivamSurfaceElevated,
                                        labelColor = ShivamSilverMid
                                    )
                                )
                            }
                        }
                    }
                }

                if (matchedMapping != null) {
                    Surface(
                        color = ShivamSuccessGreen.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, ShivamSuccessGreen.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "વેન્ડર આપોઆપ પસંદ થયો: ${matchedMapping.vendorName}",
                            color = ShivamSuccessGreen,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = vendor,
                        onValueChange = { vendor = it.take(80) },
                        label = { Text("વેન્ડરનું નામ (કાયમ સાચવાશે)") },
                        singleLine = true,
                        colors = shivamTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_vendor_input")
                    )
                    if (knownVendors.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            knownVendors.take(8).forEach { v ->
                                FilterChip(
                                    selected = vendor.equals(v, ignoreCase = true),
                                    onClick = { vendor = v },
                                    label = { Text(v) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ShivamAccentCyan,
                                        selectedLabelColor = ShivamOnAccent,
                                        containerColor = ShivamSurfaceElevated,
                                        labelColor = ShivamSilverMid
                                    )
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = product,
                    onValueChange = { product = it.take(120) },
                    label = { Text("પ્રોડક્ટ / વસ્તુ (દા.ત. PIN No. 1)") },
                    singleLine = true,
                    colors = shivamTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_product_input")
                )

                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { raw -> qtyText = raw.filter { it.isDigit() }.take(6) },
                    label = { Text("જથ્થો (દા.ત. 20)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = shivamTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_qty_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    COMMON_UNITS.forEach { u ->
                        FilterChip(
                            selected = unit == u,
                            onClick = { unit = u },
                            label = { Text(u) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ShivamAccentCyan,
                                selectedLabelColor = ShivamOnAccent,
                                containerColor = ShivamSurfaceElevated,
                                labelColor = ShivamSilverMid
                            )
                        )
                    }
                }
            }
        },
        confirmButton = {
            val qty = qtyText.toLongOrNull() ?: 0L
            Button(
                onClick = {
                    onSubmit(company, matchedMapping?.vendorName ?: vendor, product, qty, unit)
                    onDismiss()
                },
                enabled = !isSubmitting && company.isNotBlank() && product.isNotBlank() && qty >= 1L,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ShivamAccentCyan,
                    contentColor = ShivamOnAccent
                ),
                modifier = Modifier.testTag("submit_manual_order_button")
            ) {
                Text("ઓર્ડરમાં ઉમેરો")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("રદ કરો", color = ShivamSilverMuted)
            }
        }
    )
}

@Composable
fun EditOrderItemDialog(
    item: PendingOrderItem,
    onSave: (productName: String, quantity: Long, unit: String) -> Unit,
    onDismiss: () -> Unit
) {
    var productName by remember(item.id) { mutableStateOf(item.productName) }
    var qtyText by remember(item.id) { mutableStateOf(item.quantity.toString()) }
    var unit by remember(item.id) { mutableStateOf(item.unit) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ShivamSurfaceCard,
        titleContentColor = ShivamSilverBright,
        title = { Text("વસ્તુ સુધારો • ${item.companyName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = productName,
                    onValueChange = { productName = it.take(120) },
                    label = { Text("પ્રોડક્ટનું નામ") },
                    singleLine = true,
                    colors = shivamTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { raw -> qtyText = raw.filter { it.isDigit() }.take(6) },
                    label = { Text("જથ્થો") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = shivamTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    COMMON_UNITS.forEach { u ->
                        FilterChip(
                            selected = unit == u,
                            onClick = { unit = u },
                            label = { Text(u) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ShivamAccentCyan,
                                selectedLabelColor = ShivamOnAccent,
                                containerColor = ShivamSurfaceElevated,
                                labelColor = ShivamSilverMid
                            )
                        )
                    }
                }
            }
        },
        confirmButton = {
            val qty = qtyText.toLongOrNull() ?: 0L
            Button(
                onClick = {
                    onSave(productName, qty, unit)
                    onDismiss()
                },
                enabled = productName.isNotBlank() && qty >= 1L,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ShivamAccentCyan,
                    contentColor = ShivamOnAccent
                )
            ) {
                Text("ફેરફાર સાચવો")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("રદ કરો", color = ShivamSilverMuted)
            }
        }
    )
}

@Composable
fun AddOrEditMappingDialog(
    initialMapping: CompanyMapping?,
    knownVendors: List<String>,
    onSave: (company: String, vendor: String) -> Unit,
    onDismiss: () -> Unit
) {
    var company by remember(initialMapping?.id) { mutableStateOf(initialMapping?.companyName.orEmpty()) }
    var vendor by remember(initialMapping?.id) { mutableStateOf(initialMapping?.vendorName.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ShivamSurfaceCard,
        titleContentColor = ShivamSilverBright,
        title = {
            Text(if (initialMapping == null) "બ્રાન્ડ → વેન્ડર ઉમેરો" else "મેપિંગ સુધારો")
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = company,
                    onValueChange = { company = it.take(80) },
                    enabled = initialMapping == null,
                    label = { Text("કંપની / બ્રાન્ડનું નામ") },
                    singleLine = true,
                    colors = shivamTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = vendor,
                    onValueChange = { vendor = it.take(80) },
                    label = { Text("વેન્ડરનું નામ") },
                    singleLine = true,
                    colors = shivamTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (knownVendors.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        knownVendors.take(10).forEach { v ->
                            FilterChip(
                                selected = vendor.equals(v, ignoreCase = true),
                                onClick = { vendor = v },
                                label = { Text(v) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ShivamAccentCyan,
                                    selectedLabelColor = ShivamOnAccent,
                                    containerColor = ShivamSurfaceElevated,
                                    labelColor = ShivamSilverMid
                                )
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(company, vendor)
                    onDismiss()
                },
                enabled = company.isNotBlank() && vendor.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ShivamAccentCyan,
                    contentColor = ShivamOnAccent
                )
            ) {
                Text("મેપિંગ સાચવો")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("રદ કરો", color = ShivamSilverMuted)
            }
        }
    )
}

@Composable
fun TeamAndShopDialog(
    workspace: Workspace,
    allWorkspaces: List<Workspace>,
    userName: String,
    onSwitchWorkspace: (String) -> Unit,
    onJoinAnotherCode: (String) -> Unit,
    onShareCode: (String) -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    var joinCode by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ShivamSurfaceCard,
        titleContentColor = ShivamSilverBright,
        title = { Text("ટીમ અને દુકાન") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "$userName તરીકે સાઇન ઇન",
                    style = MaterialTheme.typography.bodySmall,
                    color = ShivamSilverMuted
                )
                Text(
                    text = "App version v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.labelSmall,
                    color = ShivamSilverMid
                )
                Surface(
                    color = ShivamSurfaceElevated,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ShivamBorderSilver.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = workspace.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = ShivamSilverBright
                        )
                        Text(
                            text = "${workspace.memberUids.size} ફોન જોડાયેલા",
                            style = MaterialTheme.typography.bodySmall,
                            color = ShivamSuccessGreen
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "દુકાન જોડાણ કોડ",
                            style = MaterialTheme.typography.labelSmall,
                            color = ShivamSilverMuted
                        )
                        Text(
                            text = workspace.joinCode,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                letterSpacing = 6.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = ShivamAccentCyan
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(workspace.joinCode))
                                    copied = true
                                },
                                border = BorderStroke(1.dp, ShivamBorderSilver)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (copied) "Copied!" else "Copy")
                            }
                            Button(
                                onClick = { onShareCode(workspace.joinCode) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ShivamAccentCyan,
                                    contentColor = ShivamOnAccent
                                )
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("શેર કરો")
                            }
                        }
                    }
                }

                if (allWorkspaces.size > 1) {
                    Text(
                        text = "દુકાન બદલો:",
                        style = MaterialTheme.typography.labelMedium,
                        color = ShivamSilverMuted
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        allWorkspaces.forEach { ws ->
                            FilterChip(
                                selected = ws.id == workspace.id,
                                onClick = {
                                    onSwitchWorkspace(ws.id)
                                    onDismiss()
                                },
                                label = { Text(ws.name) }
                            )
                        }
                    }
                }

                HorizontalDivider(color = ShivamBorderSubtle)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = joinCode,
                        onValueChange = { raw -> joinCode = raw.uppercase().filter { it.isLetterOrDigit() }.take(6) },
                        label = { Text("દુકાન કોડ") },
                        singleLine = true,
                        colors = shivamTextFieldColors(),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            onJoinAnotherCode(joinCode)
                            onDismiss()
                        },
                        enabled = joinCode.length == 6,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ShivamAccentCyan,
                            contentColor = ShivamOnAccent
                        )
                    ) {
                        Icon(Icons.Rounded.GroupAdd, contentDescription = "Join", modifier = Modifier.size(18.dp))
                    }
                }

                HorizontalDivider(color = ShivamBorderSubtle)

                TextButton(
                    onClick = {
                        onDismiss()
                        onSignOut()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_sign_out_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Logout,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("સાઇન આઉટ", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("બંધ કરો", color = ShivamAccentCyan)
            }
        }
    )
}

@Composable
fun shivamTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = ShivamAccentCyan,
    unfocusedBorderColor = ShivamBorderSubtle,
    focusedTextColor = ShivamSilverBright,
    unfocusedTextColor = ShivamSilverBright,
    focusedLabelColor = ShivamAccentCyan,
    unfocusedLabelColor = ShivamSilverMuted,
    cursorColor = ShivamAccentCyan
)
