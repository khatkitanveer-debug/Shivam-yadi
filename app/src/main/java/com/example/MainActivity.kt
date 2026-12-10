package com.example

import android.Manifest
import android.app.Activity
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.example.core.configureAppCheck
import com.example.core.performGoogleSignOut
import com.example.data.CompanyMapping
import com.example.data.PendingOrderItem
import com.example.data.ShivamOrderRepository
import com.example.data.VoiceCommandAiService
import com.example.ui.HomeTab
import com.example.ui.ShivamYadiViewModel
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
                    repository = ShivamOrderRepository(db),
                    aiService = VoiceCommandAiService(),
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

    // Voice Recognizer bound cleanly to composable lifecycle
    val voiceManager = remember(context, viewModel) {
        VoiceRecognizerManager(
            context = context,
            onListeningChanged = { viewModel.onVoiceListeningChanged(it) },
            onPartialResult = { viewModel.onVoicePartialResult(it) },
            onFinalResult = { spoken -> viewModel.processVoiceOrTextCommand(spoken) },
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
            runCatching { voiceManager.startListening(uiState.preferredLocale) }
                .onFailure {
                    android.util.Log.e("Mic", "startListening after grant failed", it)
                    viewModel.onVoiceError("Mic start failed. Aap niche type karke order de sakte ho.")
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

    fun handleMicTap() {
        // Mic tap must NEVER crash the app; any framework-level failure surfaces as a hint.
        runCatching {
            if (uiState.voiceStatus is VoiceUiStatus.Listening) {
                voiceManager.stopListening()
                return
            }
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                voiceManager.startListening(uiState.preferredLocale)
            } else {
                micPermissionRequested = true
                recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }.onFailure { t ->
            android.util.Log.e("Mic", "Mic tap failed", t)
            viewModel.onVoiceError("Mic start failed. Aap niche type karke order de sakte ho.")
        }
    }

    fun shareText(text: String, chooserTitle: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(shareIntent, chooserTitle))
    }

    // Surface banner & error messages via Snackbar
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
                        memberCount = activeWorkspace.memberUids.size,
                        joinCode = activeWorkspace.joinCode,
                        onTeamClick = { showTeamDialog = true }
                    )
                }
            },
            bottomBar = {
                if (selectedVendorSummary == null) {
                    NavigationBar(
                        containerColor = ShivamSurfaceCard.copy(alpha = 0.96f),
                        contentColor = ShivamSilverBright,
                        tonalElevation = 0.dp
                    ) {
                        NavigationBarItem(
                            selected = uiState.selectedTab == HomeTab.ORDERS,
                            onClick = { viewModel.selectTab(HomeTab.ORDERS) },
                            icon = { Icon(Icons.Rounded.Inventory2, contentDescription = null) },
                            label = { Text(stringResource(R.string.tab_orders)) },
                            colors = shivamNavItemColors(),
                            modifier = Modifier.testTag("nav_tab_orders")
                        )
                        NavigationBarItem(
                            selected = uiState.selectedTab == HomeTab.MAPPINGS,
                            onClick = { viewModel.selectTab(HomeTab.MAPPINGS) },
                            icon = { Icon(Icons.Rounded.Link, contentDescription = null) },
                            label = { Text(stringResource(R.string.tab_mappings)) },
                            colors = shivamNavItemColors(),
                            modifier = Modifier.testTag("nav_tab_mappings")
                        )
                        NavigationBarItem(
                            selected = uiState.selectedTab == HomeTab.ACTIVITY,
                            onClick = { viewModel.selectTab(HomeTab.ACTIVITY) },
                            icon = { Icon(Icons.Rounded.History, contentDescription = null) },
                            label = { Text(stringResource(R.string.tab_activity)) },
                            colors = shivamNavItemColors(),
                            modifier = Modifier.testTag("nav_tab_activity")
                        )
                    }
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
                    when (uiState.selectedTab) {
                        HomeTab.ORDERS -> HomeVoiceScreen(
                            uiState = uiState,
                            vendorSummaries = filteredVendorSummaries,
                            totalPendingItems = bundle.orderItems.size,
                            onMicClick = { handleMicTap() },
                            onSelectLocale = { viewModel.setVoiceLocale(it) },
                            onSubmitTypedCommand = { viewModel.processVoiceOrTextCommand(it) },
                            onOpenManualEntry = { showManualDialog = true },
                            onSearchChanged = { q, s -> viewModel.updateSearch(q, s) },
                            onOpenVendor = { vendorKey -> viewModel.openVendorDetail(vendorKey) }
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
    }

    // --- MODALS & DIALOGS ---

    // 1. Permanent Company -> Vendor Mapping Prompt (triggered automatically when an unmapped brand is spoken)
    val currentMappingPrompt = uiState.pendingMappingQueue.firstOrNull()
    if (currentMappingPrompt != null) {
        AssignVendorPromptDialog(
            prompt = currentMappingPrompt,
            knownVendors = knownVendors,
            isSubmitting = uiState.isSubmitting,
            onConfirmVendor = { vendor -> viewModel.confirmVendorForQueuedCompany(vendor) },
            onDismiss = { viewModel.dismissCurrentMappingPrompt() }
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

    val pendingUpdate = availableUpdate
    if (showUpdateDialog && pendingUpdate != null) {
        AlertDialog(
            onDismissRequest = { if (!isDownloadingUpdate) showUpdateDialog = false },
            containerColor = ShivamSurfaceCard,
            title = { Text("Update Available / नया अपडेट", color = ShivamSilverBright) },
            text = {
                Text(
                    "Shivam Yadi v${pendingUpdate.versionName} ready hai.\n\n${pendingUpdate.releaseNotes.ifBlank { "New improvements and fixes." }}",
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
    memberCount: Int,
    joinCode: String,
    onTeamClick: () -> Unit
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

            Surface(
                onClick = onTeamClick,
                shape = RoundedCornerShape(12.dp),
                color = ShivamSurfaceElevated,
                border = BorderStroke(1.dp, ShivamBorderSubtle),
                modifier = Modifier.testTag("top_team_code_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Groups,
                        contentDescription = stringResource(R.string.cd_team_code),
                        tint = ShivamAccentCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "$joinCode ($memberCount)",
                        style = MaterialTheme.typography.labelMedium,
                        color = ShivamSilverBright
                    )
                }
            }
        }
    }
}

@Composable
private fun shivamNavItemColors() = NavigationBarItemDefaults.colors(
    selectedIconColor = ShivamOnAccent,
    selectedTextColor = ShivamAccentCyan,
    indicatorColor = ShivamAccentCyan,
    unselectedIconColor = ShivamSilverMuted,
    unselectedTextColor = ShivamSilverMuted
)
