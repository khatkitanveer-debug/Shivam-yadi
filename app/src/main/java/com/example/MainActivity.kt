package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings as SettingsGear
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.KeyboardArrowRight as ChevronRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import com.example.core.AppUpdateInfo
import com.example.core.AppUpdateManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.FirestoreDatabase
import com.example.core.TextNormalizer
import com.example.core.VoiceRecognizerManager
import com.example.core.VoiceTTSManager
import com.example.core.configureAppCheck
import com.example.core.performGoogleSignOut
import com.example.data.CompanyMapping
import com.example.data.PendingOrderItem
import com.example.data.ShivamOrderRepository
import com.example.data.VoiceCommandAiService
import com.example.ui.HomeTab
import com.example.ui.ShivamYadiViewModel
import com.example.ui.screens.CameraScanOverlay
import com.example.ui.VoiceUiStatus
import com.example.ui.screens.ActivityLogScreen
import com.example.ui.screens.AddOrEditMappingDialog
import com.example.ui.screens.AssignVendorPromptDialog
import com.example.ui.screens.CompanyMappingsScreen
import com.example.ui.screens.EditOrderItemDialog
import com.example.ui.screens.HomeVoiceScreen
import com.example.ui.screens.ManualOrderEntryDialog
import com.example.ui.screens.OpeningAuthScreen
import com.example.ui.screens.TeamAndShopDialog
import com.example.ui.screens.VendorOrderDetailScreen
import com.example.ui.screens.WorkspaceSetupScreen
import com.example.ui.theme.ShivamAccentCyan
import com.example.ui.theme.ShivamBackgroundBrush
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
import com.example.ui.theme.ShivamYadiTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent BEFORE UI or Firebase operations
        configureAppCheck(this, intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        setContent {
            ShivamYadiTheme {
                ShivamYadiAppRoot()
            }
        }
    }
}

@Composable
private fun ShivamYadiAppRoot() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            val u = auth.currentUser
            android.util.Log.i("Auth", "AuthStateListener fired signedIn=${u != null} uid=${u?.uid ?: "null"}")
            currentUser = u
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    val user = currentUser
    if (user == null) {
        OpeningAuthScreen(
            onAuthSuccess = {
                val u = Firebase.auth.currentUser
                android.util.Log.i("Auth", "OpeningAuthScreen onAuthSuccess callback; currentUser=${u?.uid ?: "null"}")
                currentUser = u
            }
        )
    } else {
        val uid = user.uid
        val displayName = user.displayName?.takeIf { it.isNotBlank() }
            ?: user.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
            ?: "Staff Member"

        // Key composition & ViewModel by uid so sign-out / account switches tear down cleanly
        key(uid) {
            AuthenticatedShivamApp(
                currentUserId = uid,
                currentUserName = displayName
            )
        }
    }
}

@Composable
private fun AuthenticatedShivamApp(
    currentUserId: String,
    currentUserName: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    // --- Text-to-speech feedback (spoken confirmations + vendor questions) ---
    val ttsManager = remember(context) { VoiceTTSManager(context) }
    DisposableEffect(ttsManager) {
        ttsManager.start()
        onDispose { ttsManager.shutdown() }
    }
    var ttsEnabled by remember { mutableStateOf(ttsManager.isEnabled) }
    var availableUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var isDownloadingUpdate by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val update = AppUpdateManager.checkForUpdate()
        if (update != null) {
            availableUpdate = update
            showUpdateDialog = true
        }
    }

    val viewModel: ShivamYadiViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val db = FirestoreDatabase.get(app)
                ShivamYadiViewModel(
                    appContext = app.applicationContext,
                    repository = ShivamOrderRepository(db),
                    aiService = VoiceCommandAiService(),
                    productScanService = com.example.data.ProductScanAiService(),
                    currentUserId = currentUserId,
                    currentUserName = currentUserName
                )
            }
        }
    )

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val bundle by viewModel.workspaceBundle.collectAsStateWithLifecycle()
    val filteredVendorSummaries by viewModel.vendorSummaries.collectAsStateWithLifecycle()
    val allVendorSummaries by viewModel.allVendorSummaries.collectAsStateWithLifecycle()
    val knownVendors by viewModel.knownVendors.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    // --- Voice language: fully automatic, no selector ---
    // 1) Remembers the language that last produced a successful recognition (self-learning).
    // 2) Otherwise auto-detects from the device's configured languages: Gujarati → Hindi → English.
    var lastVoiceLocale by remember { mutableStateOf<String?>(null) }

    fun resolveVoiceLocale(): String {
        lastVoiceLocale?.let { return it }
        // Each staff member keeps their own remembered speaking language on this phone.
        com.example.core.VoiceProfile.localeFor(context, currentUserId)?.let { return it }
        context.getSharedPreferences("voice_prefs", Context.MODE_PRIVATE)
            .getString("last_good_locale", null)
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        val locales = context.resources.configuration.locales
        for (i in 0 until locales.size()) {
            when (locales.get(i).language) {
                "gu" -> return "gu-IN"
                "hi" -> return "hi-IN"
            }
        }
        return "en-IN"
    }

    fun rememberVoiceLocale(locale: String) {
        lastVoiceLocale = locale
        context.getSharedPreferences("voice_prefs", Context.MODE_PRIVATE).edit()
            .putString("last_good_locale", locale)
            .apply()
    }

    // Voice Recognizer bound cleanly to composable lifecycle
    val voiceManager = remember(context, viewModel) {
        VoiceRecognizerManager(
            context = context,
            onListeningChanged = { viewModel.onVoiceListeningChanged(it) },
            onPartialResult = { viewModel.onVoicePartialResult(it) },
            onFinalResult = { spoken ->
                lastVoiceLocale?.let { rememberVoiceLocale(it) }
                val usedLocale = lastVoiceLocale ?: resolveVoiceLocale()
                lastVoiceLocale = usedLocale
                com.example.core.VoiceProfile.rememberLocale(context, currentUserId, usedLocale)
                com.example.core.VoiceProfile.rememberReplyLanguage(
                    context,
                    currentUserId,
                    com.example.core.SpeechText.detectLanguage(spoken)
                )
                // While the camera scan is asking for a vendor, spoken words ARE that answer.
                // While an order vendor prompt is open, the next spoken words ARE the vendor answer.
                when {
                    viewModel.uiState.value.scanStatus is com.example.ui.ScanUiStatus.AskVendor ->
                        viewModel.answerScanVendorWithVoice(spoken)
                    viewModel.uiState.value.pendingMappingQueue.isNotEmpty() ->
                        viewModel.answerVendorPromptWithVoice(spoken)
                    else ->
                        viewModel.processVoiceOrTextCommand(spoken)
                }
            },
            onRmsChanged = { viewModel.onVoiceAmplitude(it) },
            onError = { viewModel.onVoiceError(it) }
        )
    }
    DisposableEffect(voiceManager) {
        onDispose { voiceManager.release() }
    }

    var micPermissionRequested by remember { mutableStateOf(false) }
    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            runCatching {
                val locale = resolveVoiceLocale()
                lastVoiceLocale = locale
                voiceManager.startListening(locale)
            }
                .onFailure {
                    android.util.Log.e("Mic", "startListening after grant failed", it)
                    viewModel.onVoiceError("માઇક શરૂ થઈ નથી. નીચે ટાઇપ કરીને ઓર્ડર આપી શકો છો.")
                }
        } else {
            val activity = context as? Activity
            val permanentlyDenied = micPermissionRequested &&
                activity != null &&
                !androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(
                    activity,
                    Manifest.permission.RECORD_AUDIO
                )
            if (permanentlyDenied) {
                viewModel.onMicPermissionPermanentlyDenied()
            } else {
                viewModel.onVoiceError("Microphone permission denied. You can still type orders below.")
            }
        }
    }

    fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    // ---- Camera scan (bottom-right capsule button) ----
    var cameraPermissionRequested by remember { mutableStateOf(false) }
    var showCameraScan by remember { mutableStateOf(false) }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showCameraScan = true
        } else {
            val activity = context as? Activity
            val permanentlyDenied = cameraPermissionRequested &&
                activity != null &&
                !androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(
                    activity,
                    Manifest.permission.CAMERA
                )
            viewModel.onVoiceError(
                if (permanentlyDenied) {
                    "Camera permission blocked. Enable it in App Settings to scan products."
                } else {
                    "કૅમેરા પરમિશન જરૂરી છે. પ્રોડક્ટ સ્કેન કરવા પરમિશન આપો."
                }
            )
        }
    }

    fun handleCameraTap() {
        runCatching {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                ttsManager.stop() // never let TTS audio bleed into any capture/answer flow
                showCameraScan = true
            } else {
                cameraPermissionRequested = true
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }.onFailure { t ->
            android.util.Log.e("CameraScan", "camera tap failed", t)
            viewModel.onVoiceError("કૅમેરા શરૂ થયો નથી. ફરી પ્રયાસ કરો.")
        }
    }

    fun handleMicTap() {
        // Mic tap must NEVER crash the app; any framework-level failure surfaces as a hint.
        runCatching {
            if (uiState.voiceStatus is VoiceUiStatus.Listening) {
                // Stop tap = finalize what was spoken: instant Processing feedback, then results.
                // (If nothing was spoken yet the recognizer is cancelled instantly — no hang.)
                viewModel.onManualStopRequested()
                voiceManager.requestManualStop()
                return
            }
            if (uiState.voiceStatus is VoiceUiStatus.Processing) {
                // Tap while the app is still thinking = user changed their mind.
                // Cancel cleanly and go idle — the very next tap starts fresh.
                voiceManager.stopListening()
                viewModel.cancelVoiceProcessing()
                return
            }
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                ttsManager.stop() // never let TTS audio bleed into the mic
                val locale = resolveVoiceLocale()
                lastVoiceLocale = locale
                voiceManager.startListening(locale)
            } else {
                micPermissionRequested = true
                recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }.onFailure { t ->
            android.util.Log.e("Mic", "Mic tap failed", t)
            viewModel.onVoiceError("માઇક શરૂ થઈ નથી. નીચે ટાઇપ કરીને ઓર્ડર આપી શકો છો.")
        }
    }

    fun shareText(text: String, chooserTitle: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(shareIntent, chooserTitle))
    }

    // Surface banner & error messages via Snackbar, and speak them (TTS feedback)
    LaunchedEffect(uiState.bannerMessage, uiState.errorMessage, bundle.streamError, uiState.showMicSettingsAction) {
        val msg = uiState.errorMessage ?: bundle.streamError ?: uiState.bannerMessage
        if (!msg.isNullOrBlank()) {
            val action = if (uiState.showMicSettingsAction) "Open Settings" else null
            val result = snackbarHostState.showSnackbar(message = msg, actionLabel = action, withDismissAction = true)
            if (result == androidx.compose.material3.SnackbarResult.ActionPerformed && uiState.showMicSettingsAction) {
                openAppSettings()
            }
            viewModel.clearBannerAndError()
        }
    }

    // Speak order confirmations/errors via TTS (instant spoken feedback)
    LaunchedEffect(uiState.ttsSpeak) {
        uiState.ttsSpeak?.let { message ->
            ttsManager.speak(message)
            viewModel.consumeTtsSpeak()
        }
    }

    val activeWorkspace = bundle.activeWorkspace

    if (bundle.isLoading) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ShivamBackgroundBrush),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(
                    painter = painterResource(id = R.drawable.ic_shivam_monogram),
                    contentDescription = stringResource(R.string.cd_brand_logo),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                )
                Spacer(modifier = Modifier.height(16.dp))
                CircularProgressIndicator(color = ShivamAccentCyan)
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Connecting to SHIVAM YADI…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ShivamSilverMid
                )
            }
        }
        return
    }

    if (activeWorkspace == null) {
        WorkspaceSetupScreen(
            userName = currentUserName,
            isSubmitting = uiState.isSubmitting,
            errorMessage = uiState.errorMessage ?: bundle.streamError,
            onCreateShop = { viewModel.createNewWorkspace(it) },
            onJoinShop = { viewModel.joinWorkspace(it) },
            onSignOut = {
                voiceManager.stopListening()
                performGoogleSignOut(credentialManager, scope)
            }
        )
        return
    }

    // Local dialog states
    var showManualDialog by remember { mutableStateOf(false) }
    var showTeamDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showActivityOverlay by remember { mutableStateOf(false) }
    var editingOrderItem by remember { mutableStateOf<PendingOrderItem?>(null) }
    var showAddMappingDialog by remember { mutableStateOf(false) }
    var editingMapping by remember { mutableStateOf<CompanyMapping?>(null) }

    val selectedVendorSummary = remember(uiState.selectedVendorKey, allVendorSummaries) {
        uiState.selectedVendorKey?.let { key ->
            allVendorSummaries.firstOrNull { it.vendorKey == key }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ShivamBackgroundBrush)
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(hostState = snackbarHostState) { data ->
                    val isErr = uiState.errorMessage != null || bundle.streamError != null
                    Snackbar(
                        snackbarData = data,
                        containerColor = if (isErr) MaterialTheme.colorScheme.errorContainer else ShivamSurfaceElevated,
                        contentColor = if (isErr) ShivamDangerCoral else ShivamSilverBright,
                        shape = RoundedCornerShape(14.dp)
                    )
                }
            },
            topBar = {
                if (selectedVendorSummary == null) {
                    ShivamTopHeader(
                        shopName = activeWorkspace.name,
                        brandsSelected = uiState.selectedTab == HomeTab.MAPPINGS,
                        onBrandsClick = { viewModel.selectTab(HomeTab.MAPPINGS) },
                        onSettingsClick = { showSettingsDialog = true }
                    )
                }
            },
            bottomBar = {
                if (selectedVendorSummary == null) {
                    ShivamVoiceBottomBar(
                        selectedTab = uiState.selectedTab,
                        isListening = uiState.voiceStatus is VoiceUiStatus.Listening,
                        isProcessing = uiState.voiceStatus is VoiceUiStatus.Processing,
                        cameraActive = showCameraScan,
                        onOrdersClick = { viewModel.selectTab(HomeTab.ORDERS) },
                        onCameraClick = { handleCameraTap() },
                        onMicClick = { handleMicTap() }
                    )
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .widthIn(max = 720.dp)
                    .align(Alignment.Center)
            ) {
                if (selectedVendorSummary != null) {
                    VendorOrderDetailScreen(
                        summary = selectedVendorSummary,
                        productMemories = bundle.productMemories.filter { it.vendorKey == selectedVendorSummary.vendorKey },
                        highlightedCompanyKey = uiState.highlightedCompanyKey,
                        isSubmitting = uiState.isSubmitting,
                        onBack = { viewModel.closeVendorDetail() },
                        onShareOrder = { summary ->
                            val items = summary.companyGroups.flatMap { it.items }
                            val text = TextNormalizer.formatVendorOrderForShare(
                                shopName = activeWorkspace.name,
                                vendorName = summary.vendorName,
                                items = items
                            )
                            shareText(text, "Share ${summary.vendorName} Order")
                        },
                        onAdjustQuantity = { item, delta -> viewModel.adjustItemQuantity(item, delta) },
                        onEditItem = { editingOrderItem = it },
                        onDeleteItem = { viewModel.deleteOrderItem(it) },
                        onConfirmClearVendorList = {
                            viewModel.clearVendorOrdersConfirmed(
                                vendorKey = selectedVendorSummary.vendorKey,
                                vendorName = selectedVendorSummary.vendorName
                            )
                        },
                        modifier = Modifier.statusBarsPadding()
                    )
                } else {
                    // Keyboard suggestions: known brands/vendors/products the staff types often.
                    val typedSuggestions = remember(bundle.mappings, bundle.orderItems, knownVendors) {
                        (
                            bundle.mappings.map { it.companyName } +
                                bundle.orderItems.map { it.companyName } +
                                bundle.orderItems.map { it.productName } +
                                knownVendors
                            )
                            .map { it.trim() }
                            .filter { it.isNotBlank() }
                            .distinctBy { it.lowercase() }
                            .take(24)
                    }
                    when (uiState.selectedTab) {
                        HomeTab.ORDERS -> HomeVoiceScreen(
                            uiState = uiState,
                            vendorSummaries = filteredVendorSummaries,
                            totalPendingItems = bundle.orderItems.size,
                            onSubmitTypedCommand = { viewModel.processVoiceOrTextCommand(it) },
                            onOpenManualEntry = { showManualDialog = true },
                            onSearchChanged = { q, s -> viewModel.updateSearch(q, s) },
                            onOpenVendor = { vendorKey -> viewModel.openVendorDetail(vendorKey) },
                            typedSuggestions = typedSuggestions
                        )

                        HomeTab.MAPPINGS -> CompanyMappingsScreen(
                            mappings = bundle.mappings,
                            onAddMappingClick = {
                                editingMapping = null
                                showAddMappingDialog = true
                            },
                            onEditMappingClick = { mapping ->
                                editingMapping = mapping
                                showAddMappingDialog = true
                            },
                            onDeleteMappingClick = { viewModel.deleteMapping(it) }
                        )

                        HomeTab.ACTIVITY -> ActivityLogScreen(
                            logs = bundle.activityLogs
                        )
                    }
                }
            }
        }

        // 8. Camera scan layer (bottom-right capsule button): capture -> AI product scan
        // -> vendor auto-link / vendor-ask. Closes with the X button or system back.
        // Rendered as the LAST child of the root Box (on top of the Scaffold) instead of
        // a Compose Dialog: the activity window is already edge-to-edge, so status/nav
        // bar padding applies exactly once and the circular capture button can NEVER be
        // clipped below the screen edge (the dialog-window sizing bug on some devices).
        if (showCameraScan) {
            CameraScanOverlay(
                scanStatus = uiState.scanStatus,
                productMemories = bundle.productMemories,
                knownVendors = knownVendors,
                isSubmitting = uiState.isSubmitting,
                isListening = uiState.voiceStatus is VoiceUiStatus.Listening,
                onCaptured = { bytes -> viewModel.onScanCaptured(bytes) },
                onSpeakVendorAnswer = {
                    runCatching {
                        ttsManager.stop() // never let TTS bleed into the mic
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            val locale = resolveVoiceLocale()
                            lastVoiceLocale = locale
                            voiceManager.startListening(locale)
                        } else {
                            micPermissionRequested = true
                            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }.onFailure { t ->
                        android.util.Log.e("Mic", "scan vendor answer mic failed", t)
                        viewModel.onVoiceError("માઇક શરૂ થઈ નથી. વેન્ડરનું નામ લખો.")
                    }
                },
                onTextTyped = {
                    // Staff switched to the keyboard while the scan asks for a vendor.
                    if (uiState.voiceStatus is VoiceUiStatus.Listening) {
                        voiceManager.stopListening()
                    }
                },
                onConfirmVendor = { vendor, product -> viewModel.confirmScanVendor(vendor, product) },
                onRetake = { viewModel.resetScanToReady() },
                onClose = {
                    voiceManager.stopListening()
                    viewModel.closeScanOverlay()
                    showCameraScan = false
                }
            )
        }
    }

    // --- MODALS & DIALOGS ---

    // 1. Permanent Company -> Vendor Mapping Prompt (triggered automatically when an unmapped brand is spoken)
    val currentMappingPrompt = uiState.pendingMappingQueue.firstOrNull()

    // Back button ALWAYS closes the vendor question (and any listening/TTS session):
    // the "back kaam kar raha hai" fix. Without this the stray auto-started recognizer
    // could re-open the dialog right after dismissing it.
    androidx.activity.compose.BackHandler(enabled = currentMappingPrompt != null) {
        voiceManager.stopListening()
        ttsManager.stop()
        viewModel.dismissCurrentMappingPrompt()
    }

    if (currentMappingPrompt != null) {
        AssignVendorPromptDialog(
            prompt = currentMappingPrompt,
            knownVendors = knownVendors,
            knownCompanies = bundle.mappings.map { it.companyName },
            isSubmitting = uiState.isSubmitting,
            isListening = uiState.voiceStatus is VoiceUiStatus.Listening,
            onConfirmVendor = { vendor -> viewModel.confirmVendorForQueuedCompany(vendor) },
            onSpeakVendorAnswer = {
                runCatching {
                    ttsManager.stop() // never let TTS bleed into the mic
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        val locale = resolveVoiceLocale()
                        lastVoiceLocale = locale
                        voiceManager.startListening(locale)
                    } else {
                        micPermissionRequested = true
                        recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }.onFailure { t ->
                    android.util.Log.e("Mic", "vendor answer mic failed", t)
                    viewModel.onVoiceError("Mic start nahi hua. Vendor ka naam type kar dijiye.")
                }
            },
            onTextTyped = {
                // Staff switched to the keyboard: immediately free the mic/keyboard so typing just works.
                if (uiState.voiceStatus is VoiceUiStatus.Listening) {
                    voiceManager.stopListening()
                }
            },
            onPromptEdited = { company, product -> viewModel.editCurrentMappingPrompt(company, product) },
            onDismiss = {
                voiceManager.stopListening()
                ttsManager.stop()
                viewModel.dismissCurrentMappingPrompt()
            }
        )
    }

    // 2. Manual Order Entry Dialog
    if (showManualDialog) {
        ManualOrderEntryDialog(
            mappings = bundle.mappings,
            knownVendors = knownVendors,
            isSubmitting = uiState.isSubmitting,
            onSubmit = { company, vendorOverride, product, qty, unit ->
                viewModel.submitManualOrderEntry(company, vendorOverride, product, qty, unit)
            },
            onDismiss = { showManualDialog = false }
        )
    }

    // 3. Edit Order Item Dialog
    val itemToEdit = editingOrderItem
    if (itemToEdit != null) {
        EditOrderItemDialog(
            item = itemToEdit,
            onSave = { prod, qty, unit -> viewModel.updateOrderItem(itemToEdit, prod, qty, unit) },
            onDismiss = { editingOrderItem = null }
        )
    }

    // 4. Add / Edit Company -> Vendor Mapping Dialog
    if (showAddMappingDialog) {
        AddOrEditMappingDialog(
            initialMapping = editingMapping,
            knownVendors = knownVendors,
            onSave = { company, vendor -> viewModel.saveOrEditMapping(company, vendor) },
            onDismiss = {
                showAddMappingDialog = false
                editingMapping = null
            }
        )
    }

    // 5. Team & Shop Code Dialog
    if (showTeamDialog) {
        TeamAndShopDialog(
            workspace = activeWorkspace,
            allWorkspaces = bundle.workspaces,
            userName = currentUserName,
            onSwitchWorkspace = { viewModel.switchWorkspace(it) },
            onJoinAnotherCode = { viewModel.joinWorkspace(it) },
            onShareCode = { code ->
                shareText(
                    text = "Join ${activeWorkspace.name} on SHIVAM YADI!\nUse Shop Code: $code",
                    chooserTitle = "Share SHIVAM YADI Shop Code"
                )
            },
            onSignOut = {
                voiceManager.stopListening()
                performGoogleSignOut(credentialManager, scope)
            },
            onDismiss = { showTeamDialog = false }
        )
    }

    // 6. Settings dialog: Sounds (spoken replies) + Team activity + shop/join code + version.
    if (showSettingsDialog) {
        ShivamSettingsDialog(
            ttsEnabled = ttsEnabled,
            joinCode = activeWorkspace.joinCode,
            memberCount = activeWorkspace.memberUids.size,
            onToggleTts = {
                val next = !ttsEnabled
                ttsEnabled = next
                ttsManager.setEnabled(next)
            },
            onOpenActivity = {
                showSettingsDialog = false
                showActivityOverlay = true
            },
            onOpenTeam = {
                // Full join-code management (share code, switch shop, sign out) lives in
                // the team dialog — opened from here so the top bar stays clean.
                showSettingsDialog = false
                showTeamDialog = true
            },
            onDismiss = { showSettingsDialog = false }
        )
    }

    // 7. Team activity overlay (opens from Settings; closes with the X button OR system
    // back — the old tab version had no visible way out and staff had to restart the app).
    if (showActivityOverlay) {
        androidx.activity.compose.BackHandler(enabled = true) { showActivityOverlay = false }
        Dialog(
            onDismissRequest = { showActivityOverlay = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                color = ShivamMidnightMid,
                modifier = Modifier
                    .fillMaxSize()
                    .background(ShivamBackgroundBrush)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { showActivityOverlay = false },
                            modifier = Modifier.testTag("close_activity_overlay_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close team activity",
                                tint = ShivamSilverBright
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "ટીમ એક્ટિવિટી",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = ShivamSilverBright
                        )
                    }
                    ActivityLogScreen(logs = bundle.activityLogs)
                }
            }
        }
    }

    val pendingUpdate = availableUpdate
    if (showUpdateDialog && pendingUpdate != null) {
        AlertDialog(
            onDismissRequest = { if (!isDownloadingUpdate) showUpdateDialog = false },
            containerColor = ShivamSurfaceCard,
            title = { Text("Update Available / નવું અપડેટ", color = ShivamSilverBright) },
            text = {
                Text(
                    "તમારું વર્ઝન: v${BuildConfig.VERSION_NAME}\nનવું વર્ઝન: v${pendingUpdate.versionName}\n\n${pendingUpdate.releaseNotes.ifBlank { "Mic crash fix and improvements." }}",
                    color = ShivamSilverMid
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!AppUpdateManager.canInstallPackages(context)) {
                            AppUpdateManager.openUnknownAppSourcesSettings(context)
                            return@Button
                        }
                        isDownloadingUpdate = true
                        val id = AppUpdateManager.downloadAndInstall(context, pendingUpdate)
                        if (id == null) {
                            isDownloadingUpdate = false
                        } else {
                            showUpdateDialog = false
                        }
                    },
                    enabled = !isDownloadingUpdate,
                    colors = ButtonDefaults.buttonColors(containerColor = ShivamAccentCyan, contentColor = ShivamOnAccent)
                ) { Text(if (isDownloadingUpdate) "Downloading..." else "Update Now") }
            },
            dismissButton = {
                TextButton(onClick = { showUpdateDialog = false }, enabled = !isDownloadingUpdate) {
                    Text("Later", color = ShivamSilverMid)
                }
            }
        )
    }
}

@Composable
private fun ShivamTopHeader(
    shopName: String,
    brandsSelected: Boolean,
    onBrandsClick: () -> Unit,
    onSettingsClick: () -> Unit
) {
    Surface(
        color = ShivamMidnightMid.copy(alpha = 0.85f),
        border = BorderStroke(0.5.dp, ShivamBorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(id = R.drawable.ic_shivam_monogram),
                    contentDescription = stringResource(R.string.cd_brand_logo),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = stringResource(R.string.brand_wordmark),
                        style = MaterialTheme.typography.titleMedium.copy(
                            letterSpacing = 2.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = ShivamSilverBright
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(ShivamSuccessGreen)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "$shopName • Live",
                            style = MaterialTheme.typography.labelSmall,
                            color = ShivamSilverMuted
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                // Brands action moved UP here from the bottom capsule — the top bar stays
                // clean: shop identity + brands + settings. The join code now lives in
                // Settings (gear icon) so it no longer crowds this bar.
                Surface(
                    onClick = onBrandsClick,
                    shape = RoundedCornerShape(12.dp),
                    color = if (brandsSelected) ShivamAccentCyan.copy(alpha = 0.22f) else ShivamSurfaceElevated,
                    border = BorderStroke(
                        1.dp,
                        if (brandsSelected) ShivamAccentCyan else ShivamBorderSubtle
                    ),
                    modifier = Modifier.testTag("top_brands_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = stringResource(R.string.tab_mappings),
                            tint = ShivamAccentCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.tab_mappings),
                            style = MaterialTheme.typography.labelMedium,
                            color = ShivamSilverBright
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                // Settings: sounds + team activity + shop/join code live here (one tidy gear icon).
                Surface(
                    onClick = onSettingsClick,
                    shape = RoundedCornerShape(12.dp),
                    color = ShivamSurfaceElevated,
                    border = BorderStroke(1.dp, ShivamBorderSubtle),
                    modifier = Modifier.testTag("top_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SettingsGear,
                        contentDescription = "Settings",
                        tint = ShivamSilverBright,
                        modifier = Modifier
                            .padding(9.dp)
                            .size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ShivamVoiceBottomBar(
    selectedTab: HomeTab,
    isListening: Boolean,
    isProcessing: Boolean,
    cameraActive: Boolean,
    onOrdersClick: () -> Unit,
    onCameraClick: () -> Unit,
    onMicClick: () -> Unit
) {
    val pulseScale by rememberInfiniteTransition(label = "barMicPulse").animateFloat(
        initialValue = 1f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "barPulseScale"
    )

    // Flowing ripple rings behind the mic while listening ("kuch flow wala animation").
    val ringProgress by rememberInfiniteTransition(label = "micRings").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1700, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringProgress"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        // Frosted-glass floating capsule (iPhone-style): translucent fill + light sheen
        // + bright hairline border so it reads as glass over the dark background.
        Surface(
            shape = RoundedCornerShape(50),
            color = ShivamMidnightMid.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(66.dp)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Glass sheen: light band across the top edge, subtle glow at the bottom.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.White.copy(alpha = 0.10f),
                                0.45f to Color.Transparent,
                                1f to Color.White.copy(alpha = 0.05f)
                            )
                        )
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxSize()
                ) {
                    CapsuleNavItem(
                        icon = Icons.Rounded.Inventory2,
                        label = stringResource(R.string.tab_orders),
                        selected = selectedTab == HomeTab.ORDERS,
                        onClick = onOrdersClick,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(72.dp))
                    // Camera scan replaced the Brands item (brands moved to the top bar):
                    // scan a product -> AI identifies it -> vendor links automatically.
                    CapsuleNavItem(
                        icon = Icons.Rounded.PhotoCamera,
                        label = stringResource(R.string.tab_camera),
                        selected = cameraActive,
                        onClick = onCameraClick,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Flowing ripple rings (only while listening) behind the mic button.
        if (isListening) {
            listOf(0f, 0.5f).forEach { phase ->
                val t = (ringProgress + phase) % 1f
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .scale(1f + t * 1.15f)
                        .alpha((1f - t) * 0.45f)
                        .clip(CircleShape)
                        .background(ShivamAccentCyan.copy(alpha = 0.5f))
                )
            }
        }

        // Center mic button (iPhone-style, floats above the glass capsule)
        Surface(
            onClick = onMicClick,
            enabled = true, // always tappable: second tap stops, tap during processing cancels
            shape = CircleShape,
            color = when {
                isListening -> ShivamDangerCoral
                isProcessing -> ShivamSurfaceElevated
                else -> ShivamAccentCyan
            },
            shadowElevation = 10.dp,
            border = BorderStroke(2.dp, ShivamSilverBright.copy(alpha = 0.6f)),
            modifier = Modifier
                .size(62.dp)
                .scale(if (isListening) pulseScale else 1f)
                .testTag("home_mic_button")
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                when {
                    isProcessing -> CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        color = ShivamAccentCyan,
                        strokeWidth = 2.5.dp
                    )
                    isListening -> Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = stringResource(R.string.cd_mic_button),
                        tint = ShivamSilverBright,
                        modifier = Modifier.size(28.dp)
                    )
                    else -> Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = stringResource(R.string.cd_mic_button),
                        tint = ShivamOnAccent,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CapsuleNavItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        modifier = modifier.fillMaxHeight()
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxHeight()
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) ShivamAccentCyan else ShivamSilverMuted,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) ShivamAccentCyan else ShivamSilverMuted,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ShivamSettingsDialog(
    ttsEnabled: Boolean,
    joinCode: String,
    memberCount: Int,
    onToggleTts: () -> Unit,
    onOpenActivity: () -> Unit,
    onOpenTeam: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ShivamSurfaceCard,
        titleContentColor = ShivamSilverBright,
        textContentColor = ShivamSilverMid,
        title = { Text("સેટિંગ્સ") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // SOUNDS — spoken replies after every order.
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ShivamSurfaceElevated,
                    border = BorderStroke(1.dp, ShivamBorderSubtle),
                    modifier = Modifier.testTag("settings_sounds_row")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (ttsEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                            contentDescription = null,
                            tint = if (ttsEnabled) ShivamAccentCyan else ShivamSilverMuted,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "અવાજ (Sounds)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ShivamSilverBright
                            )
                            Text(
                                text = "ઓર્ડર પછી જવાબ બોલે",
                                style = MaterialTheme.typography.labelSmall,
                                color = ShivamSilverMuted
                            )
                        }
                        Switch(
                            checked = ttsEnabled,
                            onCheckedChange = { onToggleTts() },
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = ShivamAccentCyan,
                                checkedThumbColor = ShivamOnAccent
                            ),
                            modifier = Modifier.testTag("settings_sounds_switch")
                        )
                    }
                }

                // SHOP / JOIN CODE — moved here from the top bar so the header stays clean.
                Surface(
                    onClick = onOpenTeam,
                    shape = RoundedCornerShape(14.dp),
                    color = ShivamSurfaceElevated,
                    border = BorderStroke(1.dp, ShivamBorderSubtle),
                    modifier = Modifier.testTag("settings_team_code_row")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = null,
                            tint = ShivamAccentCyan,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ટીમ અને શોપ કોડ",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ShivamSilverBright
                            )
                            Text(
                                text = "$joinCode ($memberCount) • શેર કરો / બદલો",
                                style = MaterialTheme.typography.labelSmall,
                                color = ShivamSilverMuted
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = ShivamSilverMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // TEAM ACTIVITY — moved here from the header icon that never closed.
                Surface(
                    onClick = onOpenActivity,
                    shape = RoundedCornerShape(14.dp),
                    color = ShivamSurfaceElevated,
                    border = BorderStroke(1.dp, ShivamBorderSubtle),
                    modifier = Modifier.testTag("settings_team_activity_row")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = ShivamAccentCyan,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ટીમ એક્ટિવિટી",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ShivamSilverBright
                            )
                            Text(
                                text = "કોણે કયો ઓર્ડર આપ્યો",
                                style = MaterialTheme.typography.labelSmall,
                                color = ShivamSilverMuted
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = ShivamSilverMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Text(
                    text = "SHIVAM YADI v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelSmall,
                    color = ShivamSilverMuted,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = ShivamAccentCyan, contentColor = ShivamOnAccent)
            ) {
                Text("બંધ કરો")
            }
        }
    )
}
