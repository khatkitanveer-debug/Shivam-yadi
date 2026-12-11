package com.example.ui.screens

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.ProductMemory
import com.example.ui.ScanUiStatus
import com.example.ui.theme.ShivamAccentCyan
import com.example.ui.theme.ShivamBorderSubtle
import com.example.ui.theme.ShivamDangerCoral
import com.example.ui.theme.ShivamOnAccent
import com.example.ui.theme.ShivamSilverBright
import com.example.ui.theme.ShivamSilverMid
import com.example.ui.theme.ShivamSilverMuted
import com.example.ui.theme.ShivamSuccessGreen
import com.example.ui.theme.ShivamSurfaceCard
import com.example.ui.theme.ShivamSurfaceElevated
import com.example.ui.theme.ShivamSurfaceGlass
import com.example.ui.theme.ShivamWarningAmber
import java.util.concurrent.Executors

/**
 * Full-screen camera scan layer (opened from the bottom capsule Camera button).
 * Glass iPhone-style controls over a live CameraX preview. Capture -> KB-size compress ->
 * AI guard (wall/person rejection) + product identification -> vendor auto-link or
 * vendor-ask -> product memory saved with the compressed photo.
 *
 * This is a PLAIN full-screen Box (NOT a Compose Dialog): dialog windows size/inset
 * content unpredictably on some OEM builds, which clipped the circular capture button
 * below the screen edge. Rendered as the last child of the activity's edge-to-edge root
 * Box, the system bars apply exactly once and the button can never be cut off.
 */
@Composable
fun CameraScanOverlay(
    scanStatus: ScanUiStatus,
    productMemories: List<ProductMemory>,
    knownVendors: List<String>,
    isSubmitting: Boolean,
    isListening: Boolean,
    onCaptured: (ByteArray) -> Unit,
    onSpeakVendorAnswer: () -> Unit,
    onTextTyped: () -> Unit,
    onConfirmVendor: (vendorName: String, productName: String) -> Unit,
    onRetake: () -> Unit,
    onClose: () -> Unit
) {
    // Back ALWAYS closes the scan overlay — no dead ends (same rule as the activity overlay).
    BackHandler(enabled = true) { onClose() }

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val captureExecutor = remember { Executors.newSingleThreadExecutor() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
            // Live camera preview (kept bound while the overlay is open so a retake is instant)
            CameraScanPreview(
                onReady = { imageCapture = it },
                onCameraError = { cameraError = it }
            )

            // Dark glass veil so white text stays readable over any scene
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.45f),
                            0.4f to Color.Transparent,
                            0.62f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.72f)
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    // With the vendor-ask form open the keyboard must never cover the
                    // Save/Cancel buttons — the whole column lifts above the IME.
                    .imePadding()
            ) {
                // ---- TOP GLASS BAR ----
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = onClose,
                        shape = CircleShape,
                        color = ShivamSurfaceGlass,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                        modifier = Modifier.testTag("scan_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close product scan",
                            tint = ShivamSilverBright,
                            modifier = Modifier
                                .padding(10.dp)
                                .size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "પ્રોડક્ટ સ્કેન",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = ShivamSilverBright
                        )
                        Text(
                            text = "પ્રોડક્ટને ફ્રેમમાં રાખીને ફોટો ખેંચો",
                            style = MaterialTheme.typography.labelSmall,
                            color = ShivamSilverMid
                        )
                    }
                }

                // ---- MIDDLE REGION (status cards) ----
                // Weighted + scrollable: whatever cards show (scan spinner, error,
                // vendor-ask with keyboard open) they scroll inside this region — the
                // capture button below can NEVER be pushed below the screen edge again.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                ) {
                    Spacer(modifier = Modifier.weight(1f, fill = false))

                    cameraError?.let { message ->
                        ScanStateCard(accent = ShivamDangerCoral) {
                            Text(
                                text = message,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = ShivamSilverBright,
                                textAlign = TextAlign.Center
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                // ---- RESULT / STATE CARDS ----
                when (val status = scanStatus) {
                    ScanUiStatus.Ready -> RecentScansStrip(productMemories)
                    ScanUiStatus.Scanning -> ScanStateCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = ShivamAccentCyan,
                                strokeWidth = 2.5.dp
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "સ્કેન થાય છે…",
                                style = MaterialTheme.typography.titleMedium,
                                color = ShivamSilverBright
                            )
                        }
                    }
                    is ScanUiStatus.Rejected -> ScanStateCard(accent = ShivamDangerCoral) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = ShivamDangerCoral,
                                modifier = Modifier.size(34.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = status.message,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = ShivamSilverBright,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            RetakeButton(onRetake = onRetake)
                        }
                    }
                    is ScanUiStatus.Error -> ScanStateCard(accent = ShivamWarningAmber) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = ShivamWarningAmber,
                                modifier = Modifier.size(34.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = status.message,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = ShivamSilverBright,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            RetakeButton(onRetake = onRetake)
                        }
                    }
                    is ScanUiStatus.Saved -> ScanStateCard(accent = ShivamSuccessGreen) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = ShivamSuccessGreen,
                                modifier = Modifier.size(30.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            ScanThumbnail(status.imageBase64)
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = status.productType,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = ShivamSuccessGreen
                            )
                            Text(
                                text = "${status.vendorName} પાસે ફોટા સાથે સાચવાઈ" +
                                    if (status.isNewVendor) " • નવો વેન્ડર ઉમેરાયો" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = ShivamSilverMid,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            RetakeButton(onRetake = onRetake)
                        }
                    }
                    is ScanUiStatus.AskVendor -> ScanVendorAskCard(
                        status = status,
                        knownVendors = knownVendors,
                        isSubmitting = isSubmitting,
                        isListening = isListening,
                        onSpeakVendorAnswer = onSpeakVendorAnswer,
                        onTextTyped = onTextTyped,
                        onConfirmVendor = onConfirmVendor,
                        onRetake = onRetake
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                }

                // ---- CAPTURE BUTTON (ready state only) ----
                // Only shown while the live camera is ready to shoot. Error / vendor-ask
                // cards carry their own buttons (retry / save / cancel), so the capture
                // button never fights for space or gets clipped off-screen.
                if (scanStatus is ScanUiStatus.Ready && cameraError == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            onClick = {
                                val capture = imageCapture
                                if (capture != null) {
                                    capturePhoto(
                                        capture,
                                        captureExecutor,
                                        onCaptured = onCaptured,
                                        onFailed = { cameraError = "ફોટો ખેંચાયો નથી. ફરી પ્રયાસ કરો." }
                                    )
                                } else {
                                    // Camera still binding (or bind failed silently): a tap
                                    // must NEVER be a silent no-op — tell staff and rebind.
                                    cameraError = "કૅમેરા તૈયાર નથી. થોડી વાર રાહ જોઈને ફરી ટૅપ કરો."
                                }
                            },
                            shape = CircleShape,
                            color = ShivamAccentCyan,
                            border = BorderStroke(3.dp, Color.White.copy(alpha = 0.75f)),
                            shadowElevation = 12.dp,
                            modifier = Modifier
                                .size(78.dp)
                                .testTag("scan_capture_button")
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                Icon(
                                    imageVector = Icons.Rounded.PhotoCamera,
                                    contentDescription = "Capture product photo",
                                    tint = ShivamOnAccent,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.height(10.dp))
                }
            }
        }
}

/** Fires a still capture and forwards the raw JPEG bytes (compression happens in the ViewModel). */
private fun capturePhoto(
    imageCapture: ImageCapture,
    executor: java.util.concurrent.Executor,
    onCaptured: (ByteArray) -> Unit,
    onFailed: () -> Unit
) {
    imageCapture.takePicture(
        executor,
        object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val bytes = runCatching {
                    val plane = image.planes[0]
                    val buffer = plane.buffer
                    val data = ByteArray(buffer.remaining())
                    buffer.get(data)
                    data
                }.getOrNull()
                image.close()
                if (bytes != null && bytes.isNotEmpty()) {
                    onCaptured(bytes)
                } else {
                    onFailed()
                }
            }

            override fun onError(exception: ImageCaptureException) {
                android.util.Log.w("CameraScan", "capture failed", exception)
                onFailed()
            }
        }
    )
}

@Composable
private fun ScanStateCard(
    accent: Color = ShivamAccentCyan,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = ShivamSurfaceCard.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

@Composable
private fun RetakeButton(onRetake: () -> Unit) {
    OutlinedButton(
        onClick = onRetake,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, ShivamAccentCyan.copy(alpha = 0.6f)),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
        modifier = Modifier.testTag("scan_retake_button")
    ) {
        Icon(
            imageVector = Icons.Rounded.Refresh,
            contentDescription = null,
            tint = ShivamAccentCyan,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text("ફરી ખેંચો", color = ShivamSilverBright)
    }
}

@Composable
private fun ScanThumbnail(imageBase64: String) {
    val bitmap = remember(imageBase64) {
        runCatching {
            val bytes = Base64.decode(imageBase64, Base64.NO_WRAP)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Scanned product photo",
            modifier = Modifier
                .size(width = 132.dp, height = 100.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, ShivamBorderSubtle, RoundedCornerShape(12.dp))
        )
    }
}

/** Recently scanned products — proof of what the camera flow saved with which vendor. */
@Composable
private fun RecentScansStrip(productMemories: List<ProductMemory>) {
    if (productMemories.isEmpty()) return
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "તાજેતરના સ્કેન",
            style = MaterialTheme.typography.labelMedium,
            color = ShivamSilverMid,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            productMemories.take(8).forEach { memory ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ShivamSurfaceCard.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, ShivamBorderSubtle)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(8.dp)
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
                                    .size(width = 92.dp, height = 64.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.PhotoCamera,
                                contentDescription = null,
                                tint = ShivamSilverMuted,
                                modifier = Modifier.size(width = 92.dp, height = 64.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = memory.productType.take(18),
                            style = MaterialTheme.typography.labelSmall,
                            color = ShivamSilverBright,
                            maxLines = 1
                        )
                        Text(
                            text = memory.vendorName.take(18),
                            style = MaterialTheme.typography.labelSmall,
                            color = ShivamAccentCyan,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
    Spacer(modifier = Modifier.height(10.dp))
}

/** Vendor question card — mirrors the smooth voice/assistant vendor-ask dialog. */
@Composable
private fun ScanVendorAskCard(
    status: ScanUiStatus.AskVendor,
    knownVendors: List<String>,
    isSubmitting: Boolean,
    isListening: Boolean,
    onSpeakVendorAnswer: () -> Unit,
    onTextTyped: () -> Unit,
    onConfirmVendor: (vendorName: String, productName: String) -> Unit,
    onRetake: () -> Unit
) {
    var vendorInput by remember(status.imageBase64) { mutableStateOf("") }
    // Product name is editable: pre-filled with the AI's detected name, blank in the
    // manual fallback so staff types what the photo shows. Confirm always saves what
    // is in the field — the AI guess is only a suggestion, never gospel.
    var productNameInput by remember(status.imageBase64) {
        mutableStateOf(if (status.aiFailed) "" else status.productName.ifBlank { status.productType })
    }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    // Open the keyboard right away so typing ALWAYS works (same fix as the order vendor dialog).
    LaunchedEffect(status.imageBase64) {
        kotlinx.coroutines.delay(350)
        runCatching {
            if (status.aiFailed) {
                focusRequester.requestFocus()
                keyboard?.show()
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = ShivamSurfaceCard.copy(alpha = 0.97f),
        border = BorderStroke(1.dp, ShivamWarningAmber.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp)
        ) {
            if (status.aiFailed) {
                Text(
                    text = "સ્કેન થઈ નથી — નામ અને વેન્ડર લખીને સાચવો. ફોટો સાથે સાચવાશે.",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = ShivamWarningAmber
                )
                if (status.aiErrorHint.isNotBlank()) {
                    // The REAL reason the AI scan failed (quota / network / app-check).
                    // Silent failures are forbidden — staff must see why.
                    Text(
                        text = "કારણ: " + status.aiErrorHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = ShivamSilverMid
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScanThumbnail(status.imageBase64)
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = status.productType,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = ShivamSilverBright
                    )
                    Text(
                        text = if (status.aiFailed) "આ ફોટો કયા વેન્ડર પાસેની છે?" else "આ ${status.productType} કયા વેન્ડર પાસેથી આવે છે?",
                        style = MaterialTheme.typography.bodySmall,
                        color = ShivamSilverMid
                    )
                }
            }

            OutlinedButton(
                onClick = onSpeakVendorAnswer,
                enabled = !isSubmitting,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, if (isListening) ShivamDangerCoral else ShivamAccentCyan.copy(alpha = 0.6f)),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("scan_speak_vendor_button")
            ) {
                Icon(
                    imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = null,
                    tint = if (isListening) ShivamDangerCoral else ShivamAccentCyan,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isListening) "સાંભળી રહ્યો છું… બંધ કરવા ટૅપ કરો" else "બોલીને વેન્ડર કહો",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isListening) ShivamDangerCoral else ShivamSilverBright
                )
            }

            OutlinedTextField(
                value = productNameInput,
                onValueChange = {
                    productNameInput = it.take(120)
                },
                label = { Text("પ્રોડક્ટનું નામ") },
                singleLine = true,
                colors = shivamTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("scan_product_input")
            )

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
                    .focusRequester(focusRequester)
                    .testTag("scan_vendor_input")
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

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { onConfirmVendor(vendorInput, productNameInput) },
                    enabled = !isSubmitting && vendorInput.isNotBlank() && productNameInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ShivamAccentCyan,
                        contentColor = ShivamOnAccent
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scan_confirm_vendor_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Storefront,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("સાચવો")
                }
                OutlinedButton(
                    onClick = onRetake,
                    enabled = !isSubmitting,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ShivamBorderSubtle),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("રદ કરો", color = ShivamSilverMid)
                }
            }
        }
    }
}

/**
 * Binds the CameraX back-camera preview to this composable's lifecycle and hands the
 * ready [ImageCapture] use case to the caller. Unbinds cleanly on dispose.
 */
@Composable
private fun CameraScanPreview(
    onReady: (ImageCapture) -> Unit,
    onCameraError: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context) }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }
    var reportedError by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        var boundProvider: ProcessCameraProvider? = null
        val mainExecutor = ContextCompat.getMainExecutor(context)
        future.addListener({
            try {
                val provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageCapture
                )
                boundProvider = provider
                if (!reportedError) onReady(imageCapture)
            } catch (t: Throwable) {
                android.util.Log.w("CameraScan", "camera bind failed", t)
                if (!reportedError) {
                    reportedError = true
                    onCameraError("કૅમેરા ચાલુ નથી. પરમિશન ચેક કરીને ફરી ખોલો.")
                }
            }
        }, mainExecutor)
        onDispose {
            runCatching { boundProvider?.unbindAll() }
        }
    }

    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
}
