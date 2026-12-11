package com.example.ui

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.TextNormalizer
import com.example.core.SpeechText
import com.example.data.CompanyMapping
import com.example.data.CompanyOrderGroup
import com.example.data.CommandParseSource
import com.example.data.OrderActivityLog
import com.example.data.ParsedOrderLine
import com.example.data.ParsedVoiceCommand
import com.example.data.PendingMappingPrompt
import com.example.data.PendingOrderItem
import com.example.data.ProductMemory
import com.example.data.ProductScanAiService
import com.example.data.ShivamOrderRepository
import com.example.data.UserProfile
import com.example.data.VendorOrderSummary
import com.example.data.VoiceCommandParseResult
import com.example.data.VoiceCommandAiService
import com.example.data.VoiceIntent
import com.example.data.Workspace
import com.example.core.ImageCompressor
import com.example.core.LocalVoiceCommandParser
import com.example.core.VoiceProfile
import com.example.core.VoiceVocabulary
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

private const val VM_TAG = "ShivamYadiVM"
private const val STOP_TIMEOUT_MS = 5000L
private const val DUPLICATE_WINDOW_MS = 8000L

// FAST RESPONSE GUARANTEE: Firestore Task.await() can stay pending for MINUTES on a
// weak network. A single hung write used to keep the mic spinner spinning forever AND
// left commandInFlight=true, so every later command was dismissed as a "duplicate" —
// the whole voice pipeline felt dead. Every repository call below is therefore time-
// bounded, and the whole command coroutine carries a hard deadline. After the deadline
// the app ALWAYS answers out loud and returns to Idle, in every situation.
// Budgets are sized so the user's loader NEVER spins past ~10 seconds end-to-end:
// AI worst case ~5.5s (2.5s + 3s) + one bounded write ~7s = inside the 10s total.
private const val REPO_TIMEOUT_MS = 7_000L
private const val SCAN_PERSIST_TIMEOUT_MS = 10_000L
private const val VOICE_COMMAND_TOTAL_MS = 10_000L
private const val SCAN_FLOW_TOTAL_MS = 16_000L

enum class HomeTab {
    ORDERS,
    MAPPINGS,
    ACTIVITY
}

enum class SearchScope(val label: String) {
    ALL("બધા"),
    VENDOR("વેન્ડર"),
    COMPANY("કંપની"),
    PRODUCT("પ્રોડક્ટ")
}

sealed interface VoiceUiStatus {
    data object Idle : VoiceUiStatus
    data class Listening(val partialText: String = "", val amplitude: Float = 0f) : VoiceUiStatus
    data class Processing(val utterance: String) : VoiceUiStatus
}

/** Camera scan pipeline states: ready -> scanning -> rejected / ask-vendor / saved / error. */
sealed interface ScanUiStatus {
    data object Ready : ScanUiStatus
    data object Scanning : ScanUiStatus
    data class Rejected(
        val rejection: String,
        val message: String
    ) : ScanUiStatus
    data class AskVendor(
        val imageBase64: String,
        val brandName: String,
        val productName: String,
        val productType: String,
        /** True when the AI scan failed — staff types the product name + vendor by hand. */
        val aiFailed: Boolean = false,
        /** The REAL reason the AI scan failed (quota / network / slow) — never hidden from staff. */
        val aiErrorHint: String = ""
    ) : ScanUiStatus
    data class Saved(
        val imageBase64: String,
        val brandName: String,
        val productName: String,
        val productType: String,
        val vendorName: String,
        val isNewVendor: Boolean
    ) : ScanUiStatus
    data class Error(val message: String) : ScanUiStatus
}

/**
 * Translates an AI-scan failure into one short human line shown on the scan card.
 * Silent failures are forbidden — staff must SEE why the scan fell back to manual entry
 * (quota / network / app-check / server) instead of a dead "સ્કેન થઈ નથી" with no clue.
 */
object ScanUiErrorReason {
    fun shortReason(e: Throwable): String {
        val raw = generateSequence(e as Throwable?) { it.cause }
            .take(4)
            .mapNotNull { it?.message }
            .joinToString(" ")
            .lowercase()
        return when {
            "app check" in raw || "appcheck" in raw -> "App Check blocked (Firebase)"
            "quota" in raw || "429" in raw || "resource exhausted" in raw -> "AI quota પૂરો થયો (થોડી વારમાં ફરી પ્રયાસ કરો)"
            "timeout" in raw || "timed out" in raw || "deadline" in raw -> "AI ધીમો હતો (નેટવર્ક)"
            "unavailable" in raw || "503" in raw || "overloaded" in raw -> "AI busy છે, ફરી પ્રયાસ કરો"
            "401" in raw || "403" in raw || "permission" in raw -> "AI access blocked (permission)"
            "network" in raw || "unable to resolve" in raw || "econn" in raw || "offline" in raw -> "નેટવર્ક નથી"
            else -> "AI ઉપલબ્ધ નથી — મેન્યુઅલ સેવ કરો"
        }
    }
}

data class ShivamUiState(
    val selectedTab: HomeTab = HomeTab.ORDERS,
    val selectedVendorKey: String? = null,
    val highlightedCompanyKey: String? = null,
    val searchQuery: String = "",
    val searchScope: SearchScope = SearchScope.ALL,
    val voiceStatus: VoiceUiStatus = VoiceUiStatus.Idle,
    val preferredLocale: String = "hi-IN",
    val pendingMappingQueue: List<PendingMappingPrompt> = emptyList(),
    val isSubmitting: Boolean = false,
    val bannerMessage: String? = null,
    val errorMessage: String? = null,
    val showMicSettingsAction: Boolean = false,
    val lastSpokenTranscript: String = "",
    val ttsSpeak: String? = null,
    /** Language the user last spoke ("gu"/"hi"/"en") — the app replies in the SAME language. */
    val replyLanguage: String = SpeechText.LANG_GUJARATI,
    val scanStatus: ScanUiStatus = ScanUiStatus.Ready
)

data class WorkspaceDataBundle(
    val isLoading: Boolean = true,
    val profile: UserProfile? = null,
    val workspaces: List<Workspace> = emptyList(),
    val activeWorkspace: Workspace? = null,
    val mappings: List<CompanyMapping> = emptyList(),
    val orderItems: List<PendingOrderItem> = emptyList(),
    val activityLogs: List<OrderActivityLog> = emptyList(),
    val productMemories: List<ProductMemory> = emptyList(),
    val streamError: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class ShivamYadiViewModel(
    private val appContext: Context,
    private val repository: ShivamOrderRepository,
    private val aiService: VoiceCommandAiService,
    private val productScanService: ProductScanAiService,
    val currentUserId: String,
    val currentUserName: String
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ShivamUiState(
            // Each staff member is answered in the language they last used on this phone.
            replyLanguage = VoiceProfile.replyLanguageFor(appContext, currentUserId)
                ?: SpeechText.LANG_GUJARATI
        )
    )
    val uiState: StateFlow<ShivamUiState> = _uiState.asStateFlow()

    // Duplicate submission protection: normalized utterance window + in-flight command lock + prompt dedupe.
    private var lastProcessedUtterance: String = ""
    private var lastProcessedAtMs: Long = 0L
    private var lastProcessedFingerprint: String = ""
    @Volatile private var commandInFlight: Boolean = false

    private fun markCommandStarted(normalized: String, fingerprint: String): Boolean {
        synchronized(this) {
            val now = System.currentTimeMillis()
            val duplicateWindow = normalized.isNotBlank() && normalized == lastProcessedUtterance && (now - lastProcessedAtMs) < DUPLICATE_WINDOW_MS
            val duplicateFingerprint = fingerprint.isNotBlank() && fingerprint == lastProcessedFingerprint && (now - lastProcessedAtMs) < DUPLICATE_WINDOW_MS
            if (commandInFlight || duplicateWindow || duplicateFingerprint) return false
            commandInFlight = true
            lastProcessedUtterance = normalized
            lastProcessedFingerprint = fingerprint
            lastProcessedAtMs = now
            return true
        }
    }

    private fun clearCommandInFlight() {
        synchronized(this) { commandInFlight = false }
    }

    private fun enqueueMappingPromptsDeduped(prompts: List<PendingMappingPrompt>) {
        if (prompts.isEmpty()) return
        _uiState.update { state ->
            val existing = state.pendingMappingQueue.map { "${it.companyKey}|${it.submissionId}" }.toSet()
            val merged = state.pendingMappingQueue + prompts.filter { "${it.companyKey}|${it.submissionId}" !in existing }
            state.copy(pendingMappingQueue = merged)
        }
    }

    /**
     * Runs a repository call under a hard deadline. Firestore writes are eventually-
     * consistent and idempotent (submissionId guard), so a client-side timeout is safe:
     * the write may still commit later and the snapshot listener will show it.
     * A timed-out call NEVER hangs the UI — the caller gets an instant friendly failure.
     */
    private suspend fun <T> boundedRepoCall(
        timeoutMs: Long = REPO_TIMEOUT_MS,
        failMsg: String,
        block: suspend () -> Result<T>
    ): Result<T> {
        return withTimeoutOrNull(timeoutMs) { block() }
            ?: Result.failure(java.io.IOException(failMsg))
    }

    private fun unwrapFirestoreError(error: Throwable): Throwable {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        return firestoreError ?: error
    }

    private fun isTransientStreamError(error: Throwable): Boolean {
        val root = unwrapFirestoreError(error)
        if (root is java.io.IOException) return true
        val fs = root as? FirebaseFirestoreException ?: return false
        return when (fs.code) {
            FirebaseFirestoreException.Code.UNAVAILABLE,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED,
            FirebaseFirestoreException.Code.ABORTED,
            FirebaseFirestoreException.Code.INTERNAL,
            FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED,
            FirebaseFirestoreException.Code.CANCELLED -> true
            else -> false
        }
    }

    private val profileFlow: StateFlow<Result<UserProfile?>> =
        repository.observeUserProfile(currentUserId)
            .map { Result.success(it) }
            .catch { error ->
                val root = unwrapFirestoreError(error)
                val transient = isTransientStreamError(root)
                Log.w(VM_TAG, "Profile stream error transient=$transient", root)
                emit(Result.failure(root))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), Result.success(null))

    private val workspacesFlow: StateFlow<Result<List<Workspace>>> =
        repository.observeWorkspaces(currentUserId)
            .map { Result.success(it) }
            .catch { error ->
                val root = unwrapFirestoreError(error)
                val transient = isTransientStreamError(root)
                Log.w(VM_TAG, "Workspaces stream error transient=$transient", root)
                emit(Result.failure(root))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), Result.success(emptyList()))

    private val workspacesLoaded = MutableStateFlow(false)

    val workspaceBundle: StateFlow<WorkspaceDataBundle> =
        combine(profileFlow, workspacesFlow, workspacesLoaded) { profileRes, wsRes, loaded ->
            val profile = profileRes.getOrNull()
            val workspaces = wsRes.getOrNull().orEmpty()
            val streamErr = profileRes.exceptionOrNull()?.message ?: wsRes.exceptionOrNull()?.message
            val active = workspaces.firstOrNull { it.id == profile?.activeWorkspaceId }
                ?: workspaces.firstOrNull()
            Triple(Triple(profile, workspaces, active), loaded, streamErr)
        }.flatMapLatest { (header, loaded, headerErr) ->
            val (profile, workspaces, active) = header
            if (active == null) {
                flowOf(
                    WorkspaceDataBundle(
                        isLoading = !loaded && headerErr == null,
                        profile = profile,
                        workspaces = workspaces,
                        activeWorkspace = null,
                        streamError = headerErr
                    )
                )
            } else {
                combine(
                    repository.observeCompanyMappings(active.id, currentUserId)
                        .map { Result.success(it) }
                        .catch { error ->
                            val root = unwrapFirestoreError(error)
                            emit(Result.failure(root))
                        },
                    repository.observePendingOrderItems(active.id, currentUserId)
                        .map { Result.success(it) }
                        .catch { error ->
                            val root = unwrapFirestoreError(error)
                            emit(Result.failure(root))
                        },
                    repository.observeActivityLogs(active.id, currentUserId)
                        .map { Result.success(it) }
                        .catch { error ->
                            val root = unwrapFirestoreError(error)
                            emit(Result.failure(root))
                        },
                    repository.observeProductMemory(active.id, currentUserId)
                        .map { Result.success(it) }
                        .catch { error ->
                            val root = unwrapFirestoreError(error)
                            emit(Result.failure(root))
                        }
                ) { mappingsRes, ordersRes, logsRes, memoriesRes ->
                    val err = headerErr
                        ?: mappingsRes.exceptionOrNull()?.message
                        ?: ordersRes.exceptionOrNull()?.message
                        ?: logsRes.exceptionOrNull()?.message
                        ?: memoriesRes.exceptionOrNull()?.message
                    WorkspaceDataBundle(
                        isLoading = false,
                        profile = profile,
                        workspaces = workspaces,
                        activeWorkspace = active,
                        mappings = mappingsRes.getOrNull().orEmpty(),
                        orderItems = ordersRes.getOrNull().orEmpty(),
                        activityLogs = logsRes.getOrNull().orEmpty(),
                        productMemories = memoriesRes.getOrNull().orEmpty(),
                        streamError = err
                    )
                }
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = WorkspaceDataBundle(isLoading = true)
        )

    val vendorSummaries: StateFlow<List<VendorOrderSummary>> =
        combine(workspaceBundle, uiState) { bundle, state ->
            val query = state.searchQuery.trim().lowercase()
            val filteredItems = if (query.isBlank()) {
                bundle.orderItems
            } else {
                bundle.orderItems.filter { item ->
                    when (state.searchScope) {
                        SearchScope.ALL ->
                            item.vendorName.lowercase().contains(query) ||
                                item.companyName.lowercase().contains(query) ||
                                item.productName.lowercase().contains(query)
                        SearchScope.VENDOR -> item.vendorName.lowercase().contains(query)
                        SearchScope.COMPANY -> item.companyName.lowercase().contains(query)
                        SearchScope.PRODUCT -> item.productName.lowercase().contains(query)
                    }
                }
            }
            groupItemsByVendor(filteredItems)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val allVendorSummaries: StateFlow<List<VendorOrderSummary>> =
        workspaceBundle.map { bundle -> groupItemsByVendor(bundle.orderItems) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val knownVendors: StateFlow<List<String>> =
        workspaceBundle.map { bundle ->
            (bundle.mappings.map { it.vendorName } + bundle.orderItems.map { it.vendorName })
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase() }
                .sortedBy { it.lowercase() }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    init {
        viewModelScope.launch {
            repository.ensureUserProfile(currentUserName)
            workspacesLoaded.value = true
        }
        // Keep preferredLocale synced with user profile
        viewModelScope.launch {
            profileFlow.collect { res ->
                val savedLocale = res.getOrNull()?.preferredLocale
                if (!savedLocale.isNullOrBlank()) {
                    _uiState.update { it.copy(preferredLocale = savedLocale) }
                }
            }
        }
        // Automatically sync memberUids onto existing subcollection docs whenever a new staff member joins
        viewModelScope.launch {
            workspaceBundle
                .map { bundle ->
                    val ws = bundle.activeWorkspace
                    val needsSync = ws != null && (
                        bundle.mappings.any { !it.memberUids.containsAll(ws.memberUids) } ||
                            bundle.orderItems.any { !it.memberUids.containsAll(ws.memberUids) } ||
                            bundle.activityLogs.any { !it.memberUids.containsAll(ws.memberUids) }
                        )
                    Pair(needsSync, bundle)
                }
                .distinctUntilChanged { old, new ->
                    old.first == new.first &&
                        old.second.activeWorkspace?.memberUids == new.second.activeWorkspace?.memberUids
                }
                .collect { (needsSync, bundle) ->
                    val ws = bundle.activeWorkspace
                    if (needsSync && ws != null) {
                        repository.syncMemberUidsAcrossSubcollections(
                            workspace = ws,
                            mappings = bundle.mappings,
                            orders = bundle.orderItems,
                            logs = bundle.activityLogs
                        )
                    }
                }
        }
    }

    private suspend fun parseCommandLocalFirstAsync(
        utterance: String,
        knownCompanies: List<String>,
        knownVendors: List<String>
    ): VoiceCommandParseResult {
        val wsId = workspaceBundle.value.activeWorkspace?.id.orEmpty()
        val companyAliases = if (wsId.isNotBlank()) VoiceVocabulary.companyAliases(appContext, wsId) else emptyMap()
        val vendorAliases = if (wsId.isNotBlank()) VoiceVocabulary.vendorAliases(appContext, wsId) else emptyMap()
        val local = LocalVoiceCommandParser.parse(utterance, knownCompanies, knownVendors, companyAliases, vendorAliases)
        if (local.intent != VoiceIntent.UNKNOWN) return VoiceCommandParseResult(local, CommandParseSource.Local)

        // FAST HYBRID lane: a bare brand/product mention ("beauty people nail") never waits
        // for the network. Route it straight into the order/vendor-ask flow — the AI is
        // reserved for commands the deterministic paths genuinely cannot read, and even then
        // it runs under a tight deadline (see VoiceCommandAiService).
        val mention = LocalVoiceCommandParser.extractOrderMention(utterance)
        if (mention.isNotBlank()) {
            val mentionLines = LocalVoiceCommandParser.bareMentionOrderLines(
                mention,
                knownCompanies,
                companyAliases
            )
            if (mentionLines.isNotEmpty()) {
                return VoiceCommandParseResult(
                    ParsedVoiceCommand(
                        intent = VoiceIntent.ADD_ORDER,
                        searchQuery = "",
                        items = mentionLines,
                        assistantNote = ""
                    ),
                    CommandParseSource.Local
                )
            }
        }

        return try {
            val ai = aiService.parseVoiceCommand(utterance, knownCompanies, knownVendors)
            if (ai.intent == VoiceIntent.UNKNOWN) VoiceCommandParseResult(local, CommandParseSource.Local)
            else VoiceCommandParseResult(ai, CommandParseSource.Ai)
        } catch (e: TimeoutCancellationException) {
            // NEVER swallow the caller's deadline token (it extends CancellationException,
            // so a generic catch would absorb the outer hard deadline). Let it propagate.
            throw e
        } catch (e: Exception) {
            Log.w(VM_TAG, "AI fallback unavailable, using local parser result", e)
            VoiceCommandParseResult(local, CommandParseSource.Local)
        }
    }

    private fun groupItemsByVendor(items: List<PendingOrderItem>): List<VendorOrderSummary> {
        return items.groupBy { it.vendorKey }
            .map { (vendorKey, vendorItems) ->
                val vendorName = vendorItems.first().vendorName
                val companyGroups = vendorItems
                    .groupBy { it.companyKey }
                    .map { (cKey, cItems) ->
                        CompanyOrderGroup(
                            companyKey = cKey,
                            companyName = cItems.first().companyName,
                            items = cItems.sortedBy { it.productName.lowercase() }
                        )
                    }
                    .sortedBy { it.companyName.lowercase() }

                val unitTotals = vendorItems.groupBy { it.unit }
                    .entries
                    .sortedByDescending { it.value.sumOf { item -> item.quantity } }
                    .joinToString(" • ") { (unit, list) -> "${list.sumOf { it.quantity }} $unit" }

                val latestItem = vendorItems.maxByOrNull { it.updatedAt?.seconds ?: 0L }

                VendorOrderSummary(
                    vendorKey = vendorKey,
                    vendorName = vendorName,
                    companyGroups = companyGroups,
                    totalItemCount = vendorItems.size,
                    totalQuantity = vendorItems.sumOf { it.quantity },
                    unitSummary = unitTotals,
                    lastUpdatedByName = latestItem?.lastUpdatedByName.orEmpty(),
                    lastUpdatedAt = latestItem?.updatedAt ?: latestItem?.createdAt
                )
            }
            .sortedByDescending { it.lastUpdatedAt?.seconds ?: 0L }
    }

    fun selectTab(tab: HomeTab) {
        _uiState.update { it.copy(selectedTab = tab, selectedVendorKey = null, highlightedCompanyKey = null) }
    }

    fun openVendorDetail(vendorKey: String, highlightCompanyKey: String? = null) {
        _uiState.update {
            it.copy(
                selectedVendorKey = vendorKey,
                highlightedCompanyKey = highlightCompanyKey
            )
        }
    }

    fun closeVendorDetail() {
        _uiState.update { it.copy(selectedVendorKey = null, highlightedCompanyKey = null) }
    }

    fun updateSearch(query: String, scope: SearchScope = _uiState.value.searchScope) {
        _uiState.update { it.copy(searchQuery = query, searchScope = scope) }
    }

    fun setVoiceLocale(locale: String) {
        _uiState.update { it.copy(preferredLocale = locale) }
        viewModelScope.launch {
            repository.updatePreferredLocale(locale)
        }
    }

    fun onVoiceListeningChanged(listening: Boolean) {
        _uiState.update { state ->
            if (listening) {
                state.copy(voiceStatus = VoiceUiStatus.Listening(), errorMessage = null)
            } else if (state.voiceStatus is VoiceUiStatus.Listening) {
                state.copy(voiceStatus = VoiceUiStatus.Idle)
            } else {
                state
            }
        }
    }

    fun onVoicePartialResult(partial: String) {
        _uiState.update { state ->
            val currentAmp = (state.voiceStatus as? VoiceUiStatus.Listening)?.amplitude ?: 0f
            state.copy(voiceStatus = VoiceUiStatus.Listening(partialText = partial, amplitude = currentAmp))
        }
    }

    fun onVoiceAmplitude(amplitude: Float) {
        _uiState.update { state ->
            val current = state.voiceStatus as? VoiceUiStatus.Listening ?: return@update state
            state.copy(voiceStatus = current.copy(amplitude = amplitude))
        }
    }

    fun onVoiceError(message: String) {
        _uiState.update {
            it.copy(
                voiceStatus = VoiceUiStatus.Idle,
                errorMessage = message,
                showMicSettingsAction = false,
                // Friendly spoken apology in the language the user was speaking.
                ttsSpeak = SpeechText.notUnderstoodReply(it.replyLanguage)
            )
        }
    }

    /** Mic tapped to stop early: show instant "Processing" state while the result finalizes. */
    fun onManualStopRequested() {
        _uiState.update { state ->
            val partial = (state.voiceStatus as? VoiceUiStatus.Listening)?.partialText.orEmpty()
            state.copy(voiceStatus = VoiceUiStatus.Processing(partial))
        }
    }

    /**
     * Mic tapped while the previous command is still being worked on — the user changed
     * their mind ("galati se dab gaya"). Cancel everything cleanly and go back to Idle
     * with NO error popup, so the next tap can start fresh immediately.
     */
    fun cancelVoiceProcessing() {
        clearCommandInFlight()
        _uiState.update { it.copy(voiceStatus = VoiceUiStatus.Idle) }
    }

    fun consumeTtsSpeak() {
        _uiState.update { it.copy(ttsSpeak = null) }
    }

    fun onMicPermissionPermanentlyDenied() {
        _uiState.update {
            it.copy(
                voiceStatus = VoiceUiStatus.Idle,
                errorMessage = "Microphone permission is blocked. Enable it in App Settings to use voice, or type the order below.",
                showMicSettingsAction = true
            )
        }
    }

    fun clearBannerAndError() {
        _uiState.update { it.copy(bannerMessage = null, errorMessage = null, showMicSettingsAction = false) }
    }

    fun createNewWorkspace(shopName: String) {
        if (_uiState.value.isSubmitting) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            val result = repository.createWorkspace(shopName, currentUserName)
            result.fold(
                onSuccess = { ws ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            bannerMessage = "Shop '${ws.name}' ready! Share code ${ws.joinCode} with your staff."
                        )
                    }
                },
                onFailure = { err ->
                    Log.e(VM_TAG, "createWorkspace failed", err)
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            errorMessage = err.localizedMessage ?: "Failed to create shop workspace."
                        )
                    }
                }
            )
        }
    }

    fun joinWorkspace(code: String) {
        if (_uiState.value.isSubmitting) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            val result = repository.joinWorkspaceByCode(code, currentUserName)
            result.fold(
                onSuccess = { shopName ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            bannerMessage = "Joined '$shopName' live shared order list!"
                        )
                    }
                },
                onFailure = { err ->
                    Log.e(VM_TAG, "joinWorkspace failed", err)
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            errorMessage = err.localizedMessage ?: "Could not join shop with that code."
                        )
                    }
                }
            )
        }
    }

    fun switchWorkspace(workspaceId: String) {
        viewModelScope.launch {
            repository.setActiveWorkspace(workspaceId)
            _uiState.update {
                it.copy(selectedVendorKey = null, highlightedCompanyKey = null, searchQuery = "")
            }
        }
    }

    /**
     * Parses a spoken/typed command using local-first deterministic parsing.
     * Cloud AI (Firebase) is optional fallback only when local parsing is unknown.
     */
    fun processVoiceOrTextCommand(rawUtterance: String) {
        val utterance = rawUtterance.trim()
        if (utterance.isBlank()) return
        // NEVER drop a spoken command silently — if the workspace has not loaded yet,
        // tell the staff member instead of swallowing the words ("voice command nahi
        // le raha" — the mic heard them, the app just refused to answer).
        val workspace = workspaceBundle.value.activeWorkspace
        if (workspace == null) {
            _uiState.update {
                it.copy(
                    voiceStatus = VoiceUiStatus.Idle,
                    errorMessage = "શોપ લોડ થઈ નથી. પળવાર રાખીને ફરી બોલો કે લખો.",
                    ttsSpeak = "શોપ લોડ થઈ નથી. ફરી પ્રયાસ કરો."
                )
            }
            return
        }

        // Reply in the language the user just spoke (Gujarati / Hindi / Hinglish).
        val replyLang = SpeechText.detectLanguage(utterance)
        val normalized = utterance.lowercase().replace(Regex("\\s+"), " ").trim()
        if (!markCommandStarted(normalized, fingerprint = "utterance:$normalized")) {
            _uiState.update {
                it.copy(
                    voiceStatus = VoiceUiStatus.Idle,
                    bannerMessage = "Duplicate entry skipped — already submitted or still processing."
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    voiceStatus = VoiceUiStatus.Processing(utterance),
                    lastSpokenTranscript = utterance,
                    replyLanguage = replyLang,
                    errorMessage = null,
                    bannerMessage = null
                )
            }

            try {
                // HARD DEADLINE: no matter what happens below (slow AI, hung Firestore,
                // OEM recognizer stall), the spinner NEVER lives past this limit — the
                // user always gets a spoken reply and a responsive mic again.
                withTimeout(VOICE_COMMAND_TOTAL_MS) {
                    handleParsedCommand(utterance, workspace)
                }
            } catch (e: TimeoutCancellationException) {
                clearCommandInFlight()
                Log.e(VM_TAG, "Voice command timed out", e)
                _uiState.update {
                    it.copy(
                        voiceStatus = VoiceUiStatus.Idle,
                        errorMessage = "નેટવર્ક ધીમો છે. કમાન્ડ ફરી બોલો કે નીચે ટાઇપ કરીને મોકલો.",
                        ttsSpeak = "નેટવર્ક ધીમો છે. કમાન્ડ ફરી બોલો."
                    )
                }
            } catch (e: CancellationException) {
                clearCommandInFlight()
                throw e
            } catch (e: Exception) {
                clearCommandInFlight()
                Log.e(VM_TAG, "Voice command failed", e)
                _uiState.update {
                    it.copy(
                        voiceStatus = VoiceUiStatus.Idle,
                        errorMessage = e.localizedMessage ?: "Failed to understand command.",
                        ttsSpeak = SpeechText.notUnderstoodReply(_uiState.value.replyLanguage)
                    )
                }
            }
        }
    }

    /** Parses + routes one utterance. Always terminates; caller owns the deadline. */
    private suspend fun handleParsedCommand(utterance: String, workspace: Workspace) {
        run {
                val mappings = workspaceBundle.value.mappings
                val knownCompanies = mappings.map { it.companyName }
                val vendors = knownVendors.value

                val parseResult = parseCommandLocalFirstAsync(utterance, knownCompanies, vendors)
                val parsed = parseResult.command

                when (parsed.intent) {
                    VoiceIntent.ADD_ORDER -> {
                        if (parsed.items.isEmpty()) {
                            clearCommandInFlight()
                            val note = parsed.assistantNote.ifBlank {
                                SpeechText.couldNotParseReply(_uiState.value.replyLanguage)
                            }
                            _uiState.update {
                                it.copy(
                                    voiceStatus = VoiceUiStatus.Idle,
                                    errorMessage = note,
                                    // Ask out loud like an assistant, then listen again.
                                    ttsSpeak = note
                                )
                            }
                            return
                        }
                        // Strengthen idempotency with parsed-content fingerprint.
                        val contentFingerprint = "add:" + parsed.items.joinToString("|") {
                            "${TextNormalizer.toFirestoreKey(it.companyName,80)}:${TextNormalizer.toFirestoreKey(it.productName,120)}:${it.quantity}:${TextNormalizer.normalizeUnit(it.unit)}"
                        }
                        synchronized(this@ShivamYadiViewModel) { lastProcessedFingerprint = contentFingerprint }
                        routeParsedOrderLines(workspace, parsed.items)
                    }

                    VoiceIntent.SEARCH_COMPANY -> { clearCommandInFlight(); handleVoiceCompanySearch(parsed.searchQuery, mappings) }
                    VoiceIntent.SEARCH_VENDOR -> { clearCommandInFlight(); handleVoiceVendorSearch(parsed.searchQuery) }
                    VoiceIntent.SEARCH_PRODUCT -> {
                        clearCommandInFlight()
                        _uiState.update {
                            it.copy(
                                voiceStatus = VoiceUiStatus.Idle,
                                selectedTab = HomeTab.ORDERS,
                                selectedVendorKey = null,
                                searchQuery = parsed.searchQuery,
                                searchScope = SearchScope.PRODUCT,
                                bannerMessage = "Showing orders matching product '${parsed.searchQuery}'"
                            )
                        }
                    }
                    VoiceIntent.SHOW_ALL -> {
                        clearCommandInFlight()
                        _uiState.update {
                            it.copy(
                                voiceStatus = VoiceUiStatus.Idle,
                                selectedTab = HomeTab.ORDERS,
                                selectedVendorKey = null,
                                highlightedCompanyKey = null,
                                searchQuery = "",
                                searchScope = SearchScope.ALL,
                                bannerMessage = "Showing all vendor pending orders"
                            )
                        }
                    }
                    VoiceIntent.UNKNOWN -> {
                        // NEVER dead-end with an error. If the spoken words look like a
                        // brand/product mention ("beauty people nail"), route them through
                        // the normal order flow — an unmapped brand opens the vendor-ask
                        // dialog where staff says the vendor once and the app learns it.
                        val mention = LocalVoiceCommandParser.extractOrderMention(utterance)
                        val lines = if (mention.isNotBlank()) {
                            LocalVoiceCommandParser.bareMentionOrderLines(
                                mention,
                                knownCompanies,
                                (if (workspace.id.isNotBlank()) VoiceVocabulary.companyAliases(appContext, workspace.id) else emptyMap())
                            )
                        } else {
                            emptyList()
                        }
                        if (lines.isNotEmpty()) {
                            routeParsedOrderLines(workspace, lines)
                        } else {
                            clearCommandInFlight()
                            val note = parsed.assistantNote.ifBlank {
                                SpeechText.couldNotParseReply(_uiState.value.replyLanguage)
                            }
                            _uiState.update {
                                it.copy(
                                    voiceStatus = VoiceUiStatus.Idle,
                                    errorMessage = note,
                                    // Speak the question so staff hears the app asking again.
                                    ttsSpeak = note
                                )
                            }
                        }
                    }
                }
        }
    }

    private fun handleVoiceCompanySearch(query: String, mappings: List<CompanyMapping>) {
        val cleanQuery = query.trim()
        val queryKey = TextNormalizer.toFirestoreKey(cleanQuery, 80)
        val matchedMapping = mappings.firstOrNull {
            it.companyKey == queryKey || it.companyName.equals(cleanQuery, ignoreCase = true) ||
                it.companyName.contains(cleanQuery, ignoreCase = true)
        }
        val matchingSummary = allVendorSummaries.value.firstOrNull { summary ->
            (matchedMapping != null && summary.vendorKey == matchedMapping.vendorKey) ||
                summary.companyGroups.any {
                    it.companyKey == queryKey || it.companyName.contains(cleanQuery, ignoreCase = true)
                } ||
                summary.vendorName.contains(cleanQuery, ignoreCase = true)
        }

        if (matchingSummary != null) {
            _uiState.update {
                it.copy(
                    voiceStatus = VoiceUiStatus.Idle,
                    selectedTab = HomeTab.ORDERS,
                    selectedVendorKey = matchingSummary.vendorKey,
                    highlightedCompanyKey = matchedMapping?.companyKey ?: queryKey,
                    searchQuery = "",
                    bannerMessage = "Showing pending order for ${matchingSummary.vendorName} ($cleanQuery)"
                )
            }
        } else if (matchedMapping != null) {
            _uiState.update {
                it.copy(
                    voiceStatus = VoiceUiStatus.Idle,
                    selectedTab = HomeTab.ORDERS,
                    selectedVendorKey = null,
                    searchQuery = "",
                    bannerMessage = "No pending items right now for ${matchedMapping.vendorName} ($cleanQuery)."
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    voiceStatus = VoiceUiStatus.Idle,
                    selectedTab = HomeTab.ORDERS,
                    selectedVendorKey = null,
                    searchQuery = cleanQuery,
                    searchScope = SearchScope.COMPANY,
                    bannerMessage = "Filtered pending orders for '$cleanQuery'"
                )
            }
        }
    }

    private fun handleVoiceVendorSearch(query: String) {
        val cleanQuery = query.trim()
        val queryKey = TextNormalizer.toFirestoreKey(cleanQuery, 80)
        val matched = allVendorSummaries.value.firstOrNull {
            it.vendorKey == queryKey || it.vendorName.equals(cleanQuery, ignoreCase = true) ||
                it.vendorName.contains(cleanQuery, ignoreCase = true)
        }
        if (matched != null) {
            _uiState.update {
                it.copy(
                    voiceStatus = VoiceUiStatus.Idle,
                    selectedTab = HomeTab.ORDERS,
                    selectedVendorKey = matched.vendorKey,
                    highlightedCompanyKey = null,
                    searchQuery = "",
                    bannerMessage = "Showing complete pending order for ${matched.vendorName}"
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    voiceStatus = VoiceUiStatus.Idle,
                    selectedTab = HomeTab.ORDERS,
                    selectedVendorKey = null,
                    searchQuery = cleanQuery,
                    searchScope = SearchScope.VENDOR,
                    bannerMessage = "No pending items found for vendor '$cleanQuery'"
                )
            }
        }
    }

    private suspend fun routeParsedOrderLines(
        workspace: Workspace,
        lines: List<ParsedOrderLine>
    ) {
        val mappingsByKey = workspaceBundle.value.mappings.associateBy { it.companyKey }
        val groupedByCompany = lines.groupBy { TextNormalizer.toFirestoreKey(it.companyName, 80) }

        val unmappedPrompts = mutableListOf<PendingMappingPrompt>()
        val addedSummaries = mutableListOf<String>()
        val submissionId = TextNormalizer.generateSubmissionId()

        _uiState.update { it.copy(isSubmitting = true) }

        for ((companyKey, companyLines) in groupedByCompany) {
            val mapping = mappingsByKey[companyKey]
                ?: workspaceBundle.value.mappings.firstOrNull {
                    it.companyName.equals(companyLines.first().companyName, ignoreCase = true)
                }

            if (mapping != null) {
                // Time-bounded: a hung Firestore write must NEVER keep the mic spinner
                // alive. The write is idempotent (submissionId), so if it commits late
                // the snapshot listener still shows it.
                val res = boundedRepoCall(failMsg = "Network slow — order save nathi thayu. Internet check kari ne retry karo.") {
                    repository.addOrAggregateOrderItems(
                        workspace = workspace,
                        vendorName = mapping.vendorName,
                        lines = companyLines.map { it.copy(companyName = mapping.companyName) },
                        submissionId = submissionId,
                        actorName = currentUserName
                    )
                }
                res.fold(
                    onSuccess = { count ->
                        if (count > 0) {
                            addedSummaries.add("${mapping.companyName} ($count) → ${mapping.vendorName}")
                        }
                    },
                    onFailure = { err ->
                        clearCommandInFlight()
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                voiceStatus = VoiceUiStatus.Idle,
                                errorMessage = err.localizedMessage ?: "Failed to save order items."
                            )
                        }
                        return
                    }
                )
            } else {
                unmappedPrompts.add(
                    PendingMappingPrompt(
                        companyName = companyLines.first().companyName,
                        companyKey = companyKey,
                        queuedItems = companyLines,
                        submissionId = submissionId
                    )
                )
            }
        }

        // Self-learning: remember how each spoken company name sounded so mispronunciations
        // ("Buti pipal") and abbreviations ("BP") resolve next time.
        if (workspace.id.isNotBlank() && addedSummaries.isNotEmpty()) {
            VoiceVocabulary.learnCompaniesFromUtterance(
                appContext,
                workspace.id,
                _uiState.value.lastSpokenTranscript,
                groupedByCompany.values.map { it.first().companyName }
            )
        }

        // Friendly spoken reply: when a vendor must be asked, the QUESTION is spoken
        // ("Crazy Cat — કયા વેન્ડર પાસેથી આવે છે?"); otherwise the add is confirmed.
        val replyLang = _uiState.value.replyLanguage
        val spokenSummary = if (addedSummaries.isNotEmpty()) addedSummaries.joinToString(", ") else ""
        _uiState.update { state ->
            val question = unmappedPrompts.firstOrNull()?.let { prompt ->
                SpeechText.vendorQuestionReply(replyLang, prompt.effectiveCompanyName)
            }
            state.copy(
                isSubmitting = false,
                voiceStatus = VoiceUiStatus.Idle,
                bannerMessage = if (addedSummaries.isNotEmpty()) {
                    "Added: ${addedSummaries.joinToString(" | ")}"
                } else state.bannerMessage,
                ttsSpeak = when {
                    question != null -> question
                    spokenSummary.isNotBlank() -> SpeechText.orderAddedReply(replyLang, spokenSummary)
                    else -> state.ttsSpeak
                }
            )
        }
        enqueueMappingPromptsDeduped(unmappedPrompts)
        clearCommandInFlight()
    }

    /**
     * Saves the newly provided Company -> Vendor mapping permanently and commits all queued
     * items for that company into the vendor's shared pending order list.
     *
     * Uses the STAFF-CORRECTED brand/product from the ask dialog (effectiveCompanyName /
     * effectiveItems) and self-learns: the original spoken guess is remembered as an alias
     * for the corrected brand, so mispronunciations ("Buti pipal" → "Beauty People")
     * resolve instantly next time. A vendor name that doesn't exist yet is created here.
     */
    fun confirmVendorForQueuedCompany(vendorName: String) {
        val workspace = workspaceBundle.value.activeWorkspace ?: return
        val currentPrompt = _uiState.value.pendingMappingQueue.firstOrNull() ?: return
        val cleanVendor = TextNormalizer.normalizeDisplay(vendorName, 80)
        if (cleanVendor.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Please enter or choose a vendor name.") }
            return
        }
        if (_uiState.value.isSubmitting) return

        val correctedCompany = currentPrompt.effectiveCompanyName
        val linesToCommit = currentPrompt.effectiveItems.map { it.copy(companyName = correctedCompany) }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            val mapRes = boundedRepoCall(failMsg = "Network slow — vendor mapping save nathi thayu. Retry karo.") {
                repository.saveCompanyMapping(
                    workspace = workspace,
                    companyName = correctedCompany,
                    vendorName = cleanVendor,
                    actorName = currentUserName
                )
            }
            if (mapRes.isFailure) {
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        errorMessage = mapRes.exceptionOrNull()?.localizedMessage ?: "Failed to save vendor mapping."
                    )
                }
                return@launch
            }

            val addRes = boundedRepoCall(failMsg = "Network slow — items add nathi thayu. Tap Save again to retry.") {
                repository.addOrAggregateOrderItems(
                    workspace = workspace,
                    vendorName = cleanVendor,
                    lines = linesToCommit,
                    submissionId = currentPrompt.submissionId,
                    actorName = currentUserName
                )
            }
            addRes.fold(
                onSuccess = { count ->
                    // Self-learning: remember the spoken guess → corrected brand mapping.
                    if (workspace.id.isNotBlank()) {
                        VoiceVocabulary.learnCompany(appContext, workspace.id, currentPrompt.companyName, correctedCompany)
                        VoiceVocabulary.learnCompaniesFromUtterance(
                            appContext,
                            workspace.id,
                            _uiState.value.lastSpokenTranscript,
                            listOf(correctedCompany)
                        )
                    }
                    _uiState.update { state ->
                        val remaining = state.pendingMappingQueue.drop(1)
                            .filterNot { it.companyKey == currentPrompt.companyKey && it.submissionId == currentPrompt.submissionId }
                        val isNewVendor = knownVendors.value.none { it.equals(cleanVendor, ignoreCase = true) }
                        state.copy(
                            isSubmitting = false,
                            pendingMappingQueue = remaining,
                            bannerMessage = "Mapped $correctedCompany → $cleanVendor & added $count item(s)!",
                            ttsSpeak = state.ttsSpeak ?: SpeechText.vendorMappedReply(
                                state.replyLanguage,
                                correctedCompany,
                                cleanVendor,
                                isNewVendor
                            )
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            errorMessage = (err.localizedMessage ?: "Mapping saved, but failed to add items.") + " Tap Save again to retry safely."
                        )
                    }
                }
            )
        }
    }

    /**
     * Staff edited the brand/product fields inside the vendor-ask dialog (the automatic
     * brand/product split is only a best guess for a brand the shop has never ordered).
     * The correction is stored on the pending prompt — confirming later (typed Save or a
     * spoken vendor name) commits it and teaches the vocabulary. Prompt identity keys stay
     * stable so the TTS question is not repeated while staff is typing.
     */
    fun editCurrentMappingPrompt(editedCompany: String, editedProduct: String) {
        _uiState.update { state ->
            val first = state.pendingMappingQueue.firstOrNull() ?: return@update state
            val cleanCompany = TextNormalizer.normalizeDisplay(editedCompany, 80)
            val items = if (first.queuedItems.size == 1 && editedProduct.isNotBlank()) {
                first.queuedItems.map {
                    it.copy(companyName = cleanCompany, productName = TextNormalizer.normalizeDisplay(editedProduct, 120))
                }
            } else {
                first.queuedItems.map { it.copy(companyName = cleanCompany) }
            }
            val edited = first.copy(
                editedCompanyName = cleanCompany,
                editedItems = items
            )
            state.copy(pendingMappingQueue = listOf(edited) + state.pendingMappingQueue.drop(1))
        }
    }

    /**
     * Voice answer to the vendor prompt: the app asked "<Company> કયા વેન્ડર પાસેથી આવે છે?"
     * and staff replied by speaking. HYBRID resolution: local fuzzy/alias match first (instant,
     * free), then the free-quota AI as a second opinion for heavily-garbled names
     * ("beauty berry" → "Beauty People"). Every resolution is LEARNED as an alias so next
     * time the local match resolves instantly — this is how the app keeps training itself.
     * An unknown spoken name becomes a NEW vendor automatically.
     */
    fun answerVendorPromptWithVoice(spoken: String) {
        val raw = spoken.trim()
        if (raw.isBlank()) return
        val prompt = _uiState.value.pendingMappingQueue.firstOrNull() ?: run {
            processVoiceOrTextCommand(spoken)
            return
        }
        val workspace = workspaceBundle.value.activeWorkspace ?: return
        if (_uiState.value.isSubmitting) return

        // The answer's language may differ from the order command; reply in the answer's language.
        _uiState.update {
            it.copy(replyLanguage = SpeechText.detectLanguage(raw), voiceStatus = VoiceUiStatus.Processing(raw))
        }

        viewModelScope.launch {
            val vendors = knownVendors.value
            val vendorAliases = if (workspace.id.isNotBlank()) VoiceVocabulary.vendorAliases(appContext, workspace.id) else emptyMap()
            val localMatch = VoiceVocabulary.matchTerm(raw, vendors, vendorAliases)

            val chosen: String
            val isNewVendor: Boolean
            if (localMatch != null) {
                chosen = localMatch
                isNewVendor = false
            } else {
                // Free-quota AI second opinion before creating a new vendor (5-10 cmds/day → quota is plenty).
                // A TIMEOUT is not a failure: fall back to the spoken name immediately so
                // the answer never leaves the dialog hanging on a spinner.
                val ai = if (vendors.isNotEmpty()) {
                    try {
                        aiService.resolveVendorAnswer(raw, vendors)
                    } catch (e: TimeoutCancellationException) {
                        Log.w(VM_TAG, "vendor AI resolve timed out — using spoken name", e)
                        null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(VM_TAG, "vendor AI resolve unavailable — using spoken name", e)
                        null
                    }
                } else null
                val aiExisting = ai?.takeIf { it.decision == "EXISTING" }?.vendorName
                    ?.takeIf { aiName -> vendors.any { it.equals(aiName, ignoreCase = true) } }
                if (aiExisting != null) {
                    chosen = aiExisting
                    isNewVendor = false
                } else {
                    chosen = TextNormalizer.normalizeDisplay(ai?.vendorName ?: raw, 80)
                    isNewVendor = true
                }
            }
            if (chosen.isBlank()) {
                _uiState.update { it.copy(voiceStatus = VoiceUiStatus.Idle) }
                return@launch
            }

            // Learn: this spoken vendor form → canonical vendor name (self-training memory).
            if (workspace.id.isNotBlank()) {
                VoiceVocabulary.learnVendor(appContext, workspace.id, raw, chosen)
                VoiceVocabulary.learnCompaniesFromUtterance(
                    appContext,
                    workspace.id,
                    _uiState.value.lastSpokenTranscript,
                    listOf(prompt.effectiveCompanyName)
                )
            }

            _uiState.update {
                it.copy(
                    ttsSpeak = SpeechText.vendorMappedReply(
                        _uiState.value.replyLanguage,
                        prompt.effectiveCompanyName,
                        chosen,
                        isNewVendor
                    )
                )
            }
            confirmVendorForQueuedCompany(chosen)
        }
    }

    fun dismissCurrentMappingPrompt() {
        _uiState.update { state ->
            // Dismissing must never leave the UI stuck in a submitting state (back button fix).
            state.copy(
                pendingMappingQueue = state.pendingMappingQueue.drop(1),
                isSubmitting = false
            )
        }
    }

    // ------------------------------------------------------------------
    // CAMERA SCAN FLOW (product -> vendor linking)
    // ------------------------------------------------------------------

    /**
     * A photo was captured in the scan overlay. Compress it to a KB-size payload, run the
     * AI vision guard (wall / person rejection) + product identification, then either:
     *  - auto-link the vendor when the brand is already mapped (zero friction), or
     *  - ask staff for the vendor (typed or spoken) and register a NEW vendor + mapping.
     */
    fun onScanCaptured(jpegBytes: ByteArray) {
        // A captured photo must NEVER be silently dropped — without a workspace the scan
        // overlay would just sit there dead with no error ("scanner nahi chalra, koi
        // error aa raha hai"). Staff get a clear message instead.
        val workspace = workspaceBundle.value.activeWorkspace
        if (workspace == null) {
            _uiState.update {
                it.copy(
                    scanStatus = ScanUiStatus.Error("શોપ લોડ થઈ નથી — સ્કેન સાચવવા શોપ જરૂરી છે. પહેલા શોપ ખોલો."),
                    ttsSpeak = "શોપ લોડ થઈ નથી. પહેલા શોપ ખોલો."
                )
            }
            return
        }
        if (_uiState.value.scanStatus is ScanUiStatus.Scanning) return

        viewModelScope.launch {
            try {
                // Total deadline for the whole scan flow: the "Scanning" spinner can
                // NEVER spin forever (compression + AI + persistence are all bounded).
                withTimeout(SCAN_FLOW_TOTAL_MS) {
                    runScanFlow(workspace, jpegBytes)
                }
            } catch (e: TimeoutCancellationException) {
                Log.w(VM_TAG, "scan flow timed out", e)
                _uiState.update {
                    it.copy(
                        scanStatus = ScanUiStatus.Error("સ્કેન ધીમો છે. ફરી ખેંચો કે નેટવર્ક જોઈને પ્રયાસ કરો."),
                        ttsSpeak = "સ્કેન ધીમો છે. ફરી પ્રયાસ કરો."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(VM_TAG, "scan flow failed", e)
                _uiState.update {
                    it.copy(
                        scanStatus = ScanUiStatus.Error("સ્કેન થઈ નથી. ફરી ખેંચો."),
                        ttsSpeak = "સ્કેન થઈ નથી. ફરી ખેંચો."
                    )
                }
            }
        }
    }

    private suspend fun runScanFlow(workspace: Workspace, jpegBytes: ByteArray) {
        _uiState.update { it.copy(scanStatus = ScanUiStatus.Scanning) }

        // 1. KB-size compression (fast, keeps Firestore doc + AI upload light).
        val compressed = withContext(Dispatchers.Default) {
            runCatching { ImageCompressor.compress(jpegBytes) }.getOrNull()
        }
        if (compressed == null) {
            _uiState.update {
                it.copy(
                    scanStatus = ScanUiStatus.Error("ફોટો તૈયાર નથી. ફરી ખેંચો."),
                    ttsSpeak = "ફોટો તૈયાર નથી. ફરી ખેંચો."
                )
            }
            return
        }

        // 2. AI vision inspection (bounded timeouts + lite-model retry inside the service).
        //    If the AI is unreachable or slow, the scan does NOT dead-end: staff names the
        //    product by hand and the photo + vendor are still saved (manual fallback) —
        //    WITH the real failure reason shown so "koi error aa raha hai" never happens.
        //    NOTE: TimeoutCancellationException extends CancellationException — it must be
        //    caught FIRST or the timeout would silently cancel this coroutine and leave
        //    the "Scanning" spinner spinning forever.
        val scan = try {
            productScanService.scanProductImage(compressed.base64)
        } catch (e: TimeoutCancellationException) {
            Log.w(VM_TAG, "product scan timed out — manual entry fallback", e)
            enterManualScanFallback(compressed.base64, "AI ધીમો હતો (નેટવર્ક)")
            return
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(VM_TAG, "product scan unavailable — manual entry fallback", e)
            enterManualScanFallback(compressed.base64, ScanUiErrorReason.shortReason(e))
            return
        }

        // 3. Non-product guard: wall / person / unusable photo never becomes a product.
        if (!scan.isProduct) {
            val msg = SpeechText.scanRejectedReply(_uiState.value.replyLanguage, scan.rejection)
            _uiState.update {
                it.copy(
                    scanStatus = ScanUiStatus.Rejected(scan.rejection, msg),
                    ttsSpeak = msg
                )
            }
            return
        }

        // 3b. Client-side second line of defence: the model itself was unsure (LOW) AND
        //     could not even name a product type — treat it like a bad/unusable photo so
        //     bare hands / bedsheets / cluttered frames never slip through as "products".
        if (scan.confidence == "LOW" && scan.productType.isBlank() && scan.brandName.isBlank()) {
            val msg = SpeechText.scanRejectedReply(_uiState.value.replyLanguage, "NOT_PRODUCT")
            _uiState.update {
                it.copy(
                    scanStatus = ScanUiStatus.Rejected("NOT_PRODUCT", msg),
                    ttsSpeak = msg
                )
            }
            return
        }

        val brand = scan.brandName.ifBlank { scan.productType.ifBlank { "Unknown Brand" } }
        val product = scan.productName.ifBlank { scan.productType.ifBlank { brand } }

        // 4. Smart vendor match: brand already mapped to a vendor? Link instantly.
        val matchedVendor = findVendorForBrand(brand)
        if (matchedVendor != null) {
            val saved = persistScanRecord(workspace, brand, product, scan.productType, matchedVendor, compressed.base64)
            if (saved.isFailure) {
                val err = saved.exceptionOrNull()?.localizedMessage ?: "સાચવવામાં નિષ્ફળ. ફરી પ્રયાસ કરો."
                _uiState.update {
                    it.copy(
                        scanStatus = ScanUiStatus.Error(err),
                        ttsSpeak = err
                    )
                }
                return
            }
            _uiState.update { state ->
                ScanUiStatus.Saved(
                    imageBase64 = compressed.base64,
                    brandName = brand,
                    productName = product,
                    productType = scan.productType.ifBlank { product },
                    vendorName = matchedVendor,
                    isNewVendor = false
                ).let { savedStatus ->
                    state.copy(
                        scanStatus = savedStatus,
                        ttsSpeak = SpeechText.scanSavedReply(
                            state.replyLanguage,
                            savedStatus.productType,
                            matchedVendor,
                            false
                        )
                    )
                }
            }
        } else {
            // 5. Unknown item: ask which vendor — the question is spoken like an assistant.
            val question = SpeechText.scanAskVendorReply(_uiState.value.replyLanguage, scan.productType.ifBlank { product })
            _uiState.update {
                it.copy(
                    scanStatus = ScanUiStatus.AskVendor(
                        imageBase64 = compressed.base64,
                        brandName = brand,
                        productName = product,
                        productType = scan.productType.ifBlank { product }
                    ),
                    ttsSpeak = question
                )
            }
        }
    }

    /**
     * AI scan is unavailable (offline / quota / slow) — the scan flow must STILL complete.
     * Staff types the product name + vendor manually; the compressed photo is saved with
     * them, exactly like a normal scan result. Nothing is lost. The REAL failure reason
     * ([hint]) is shown on the card and spoken — silent failures are forbidden.
     */
    private fun enterManualScanFallback(imageBase64: String, hint: String) {
        _uiState.update {
            it.copy(
                scanStatus = ScanUiStatus.AskVendor(
                    imageBase64 = imageBase64,
                    brandName = "",
                    productName = "",
                    productType = "પ્રોડક્ટ",
                    aiFailed = true,
                    aiErrorHint = hint
                ),
                ttsSpeak = SpeechText.scanManualFallbackReply(_uiState.value.replyLanguage)
            )
        }
    }

    /** Exact key match first, then learned-alias/fuzzy match over known brand names. */
    private fun findVendorForBrand(brand: String): String? {
        val mappings = workspaceBundle.value.mappings
        if (mappings.isEmpty() || brand.isBlank()) return null
        val key = TextNormalizer.toFirestoreKey(brand, 80)
        mappings.firstOrNull { it.companyKey == key }?.let { return it.vendorName }
        val wsId = workspaceBundle.value.activeWorkspace?.id.orEmpty()
        val aliases = if (wsId.isNotBlank()) VoiceVocabulary.companyAliases(appContext, wsId) else emptyMap()
        val fuzzy = VoiceVocabulary.matchTerm(brand, mappings.map { it.companyName }, aliases) ?: return null
        return mappings.firstOrNull { it.companyName.equals(fuzzy, ignoreCase = true) }?.vendorName
    }

    /**
     * Staff answered the vendor question (typed or spoken). Registers the vendor mapping
     * (creates the vendor when new), saves the compressed photo + product type against the
     * vendor record, and self-learns the brand so voice commands resolve it next time.
     */
    fun confirmScanVendor(
        vendorName: String,
        productNameOverride: String? = null
    ) {
        val workspace = workspaceBundle.value.activeWorkspace ?: return
        val current = _uiState.value.scanStatus as? ScanUiStatus.AskVendor ?: return
        if (_uiState.value.isSubmitting) return
        val cleanVendor = TextNormalizer.normalizeDisplay(vendorName, 80)
        if (cleanVendor.isBlank()) {
            _uiState.update { it.copy(errorMessage = "વેન્ડરનું નામ લખો કે બોલો.") }
            return
        }
        // Staff-corrected product name (manual fallback / fixing the AI guess).
        val typedProduct = TextNormalizer.normalizeDisplay(productNameOverride.orEmpty(), 120)
        val finalProduct = typedProduct.ifBlank { current.productName.ifBlank { current.productType } }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            val isNewVendor = knownVendors.value.none { it.equals(cleanVendor, ignoreCase = true) }
            val saved = persistScanRecord(
                workspace = workspace,
                brand = current.brandName.ifBlank { finalProduct },
                product = finalProduct,
                productType = current.productType.ifBlank { finalProduct },
                vendor = cleanVendor,
                imageBase64 = current.imageBase64
            )
            saved.fold(
                onSuccess = {
                    if (workspace.id.isNotBlank()) {
                        VoiceVocabulary.learnCompany(appContext, workspace.id, current.brandName.ifBlank { finalProduct }, current.brandName.ifBlank { finalProduct })
                    }
                    _uiState.update { state ->
                        state.copy(
                            isSubmitting = false,
                            scanStatus = ScanUiStatus.Saved(
                                imageBase64 = current.imageBase64,
                                brandName = current.brandName.ifBlank { finalProduct },
                                productName = finalProduct,
                                productType = current.productType.ifBlank { finalProduct },
                                vendorName = cleanVendor,
                                isNewVendor = isNewVendor
                            ),
                            ttsSpeak = SpeechText.scanSavedReply(
                                state.replyLanguage,
                                current.productType.ifBlank { finalProduct },
                                cleanVendor,
                                isNewVendor
                            )
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            errorMessage = err.localizedMessage ?: "સાચવવામાં નિષ્ફળ. ફરી પ્રયાસ કરો."
                        )
                    }
                }
            )
        }
    }

    /**
     * Spoken answer to the scan vendor question — same hybrid resolution as the order
     * vendor-ask: instant local/alias match, free-quota AI second opinion, otherwise a
     * brand-new vendor is registered.
     */
    fun answerScanVendorWithVoice(spoken: String) {
        val raw = spoken.trim()
        if (raw.isBlank()) return
        val current = _uiState.value.scanStatus as? ScanUiStatus.AskVendor ?: run {
            processVoiceOrTextCommand(spoken)
            return
        }
        if (_uiState.value.isSubmitting) return
        val workspace = workspaceBundle.value.activeWorkspace ?: return

        viewModelScope.launch {
            val vendors = knownVendors.value
            val vendorAliases = if (workspace.id.isNotBlank()) VoiceVocabulary.vendorAliases(appContext, workspace.id) else emptyMap()
            val localMatch = VoiceVocabulary.matchTerm(raw, vendors, vendorAliases)

            val chosen: String
            if (localMatch != null) {
                chosen = localMatch
            } else {
                // Same timeout-safety as the order vendor-ask: a slow AI never blocks the
                // scan flow — the spoken name becomes the vendor instantly.
                val ai = if (vendors.isNotEmpty()) {
                    try {
                        aiService.resolveVendorAnswer(raw, vendors)
                    } catch (e: TimeoutCancellationException) {
                        Log.w(VM_TAG, "scan vendor AI resolve timed out — using spoken name", e)
                        null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(VM_TAG, "scan vendor AI resolve unavailable — using spoken name", e)
                        null
                    }
                } else null
                val aiExisting = ai?.takeIf { it.decision == "EXISTING" }?.vendorName
                    ?.takeIf { aiName -> vendors.any { it.equals(aiName, ignoreCase = true) } }
                chosen = aiExisting ?: TextNormalizer.normalizeDisplay(ai?.vendorName ?: raw, 80)
            }
            if (chosen.isBlank()) return@launch

            if (workspace.id.isNotBlank()) {
                VoiceVocabulary.learnVendor(appContext, workspace.id, raw, chosen)
            }
            _uiState.update { it.copy(isSubmitting = false) }
            confirmScanVendor(chosen)
        }
    }

    private suspend fun persistScanRecord(
        workspace: Workspace,
        brand: String,
        product: String,
        productType: String,
        vendor: String,
        imageBase64: String
    ): Result<ProductMemory> {
        // Brand -> vendor mapping first so voice orders for this brand route automatically.
        // Soft failure: the product memory itself is what must survive.
        boundedRepoCall(timeoutMs = SCAN_PERSIST_TIMEOUT_MS, failMsg = "Mapping save slow") {
            repository.saveCompanyMapping(
                workspace = workspace,
                companyName = brand,
                vendorName = vendor,
                actorName = currentUserName
            )
        }
        return boundedRepoCall(timeoutMs = SCAN_PERSIST_TIMEOUT_MS, failMsg = "નેટવર્ક ધીમો છે. ફોટો સાચવવામાં નિષ્ફળ — ફરી પ્રયાસ કરો.") {
            repository.saveProductMemory(
                workspace = workspace,
                companyName = brand,
                productName = product,
                productType = productType,
                vendorName = vendor,
                imageBase64 = imageBase64,
                actorName = currentUserName
            )
        }
    }

    /** Retake: back to the live camera view after a rejected/saved/failed scan. */
    fun resetScanToReady() {
        _uiState.update { it.copy(scanStatus = ScanUiStatus.Ready) }
    }

    /** Scan overlay closed — drop any transient scan result (kept data lives in product memory). */
    fun closeScanOverlay() {
        _uiState.update { it.copy(scanStatus = ScanUiStatus.Ready) }
    }

    fun submitManualOrderEntry(
        companyName: String,
        vendorNameOverride: String?,
        productName: String,
        quantity: Long,
        unit: String
    ) {
        val workspace = workspaceBundle.value.activeWorkspace ?: return
        val cleanCompany = TextNormalizer.normalizeDisplay(companyName, 80)
        val cleanProduct = TextNormalizer.normalizeDisplay(productName, 120)
        val cleanUnit = TextNormalizer.normalizeUnit(unit)
        if (cleanCompany.isBlank() || cleanProduct.isBlank() || quantity < 1L) {
            _uiState.update { it.copy(errorMessage = "Please fill company, product, and valid quantity.") }
            return
        }
        if (_uiState.value.isSubmitting) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            val companyKey = TextNormalizer.toFirestoreKey(cleanCompany, 80)
            val existingMap = workspaceBundle.value.mappings.firstOrNull {
                it.companyKey == companyKey || it.companyName.equals(cleanCompany, ignoreCase = true)
            }
            val resolvedVendor = existingMap?.vendorName
                ?: TextNormalizer.normalizeDisplay(vendorNameOverride.orEmpty(), 80)

            val line = ParsedOrderLine(
                companyName = existingMap?.companyName ?: cleanCompany,
                productName = cleanProduct,
                quantity = quantity,
                unit = cleanUnit
            )
            val submissionId = TextNormalizer.generateSubmissionId()

            if (resolvedVendor.isBlank()) {
                _uiState.update { state ->
                    state.copy(
                        isSubmitting = false,
                        ttsSpeak = SpeechText.vendorQuestionReply(state.replyLanguage, cleanCompany)
                    )
                }
                enqueueMappingPromptsDeduped(
                    listOf(
                        PendingMappingPrompt(
                            companyName = cleanCompany,
                            companyKey = companyKey,
                            queuedItems = listOf(line),
                            submissionId = submissionId
                        )
                    )
                )
                return@launch
            }

            // Permanently save mapping if company wasn't mapped yet
            if (existingMap == null) {
                boundedRepoCall(failMsg = "Network slow — mapping save nathi thayu.") {
                    repository.saveCompanyMapping(
                        workspace = workspace,
                        companyName = cleanCompany,
                        vendorName = resolvedVendor,
                        actorName = currentUserName
                    )
                }
            }

            val res = boundedRepoCall(failMsg = "Network slow — order save nathi thayu. Retry karo.") {
                repository.addOrAggregateOrderItems(
                    workspace = workspace,
                    vendorName = resolvedVendor,
                    lines = listOf(line),
                    submissionId = submissionId,
                    actorName = currentUserName
                )
            }
            res.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            bannerMessage = "Added $cleanProduct ($quantity $cleanUnit) → $resolvedVendor"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            errorMessage = err.localizedMessage ?: "Failed to add order item."
                        )
                    }
                }
            )
        }
    }

    fun updateOrderItem(item: PendingOrderItem, productName: String, quantity: Long, unit: String) {
        val workspace = workspaceBundle.value.activeWorkspace ?: return
        if (_uiState.value.isSubmitting) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            val res = repository.updateOrderItem(
                workspace = workspace,
                item = item,
                newProductName = productName,
                newQuantity = quantity,
                newUnit = unit,
                actorName = currentUserName
            )
            res.fold(
                onSuccess = {
                    _uiState.update { it.copy(isSubmitting = false, bannerMessage = "Updated $productName → $quantity $unit") }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isSubmitting = false, errorMessage = err.localizedMessage ?: "Failed to update item.") }
                }
            )
        }
    }

    fun adjustItemQuantity(item: PendingOrderItem, delta: Long) {
        val nextQty = (item.quantity + delta).coerceAtLeast(1L)
        if (nextQty == item.quantity) return
        updateOrderItem(item, item.productName, nextQty, item.unit)
    }

    fun deleteOrderItem(item: PendingOrderItem) {
        val workspace = workspaceBundle.value.activeWorkspace ?: return
        viewModelScope.launch {
            val res = repository.deleteOrderItem(workspace, item, currentUserName)
            res.fold(
                onSuccess = {
                    _uiState.update { it.copy(bannerMessage = "Removed ${item.productName}") }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Failed to delete item.") }
                }
            )
        }
    }

    fun clearVendorOrdersConfirmed(vendorKey: String, vendorName: String) {
        val workspace = workspaceBundle.value.activeWorkspace ?: return
        val vendorItems = workspaceBundle.value.orderItems.filter { it.vendorKey == vendorKey }
        if (vendorItems.isEmpty() || _uiState.value.isSubmitting) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            val res = repository.clearVendorOrders(
                workspace = workspace,
                vendorName = vendorName,
                vendorItems = vendorItems,
                actorName = currentUserName
            )
            res.fold(
                onSuccess = { result ->
                    _uiState.update {
                        when {
                            result.deletedCount == 0 -> it.copy(
                                isSubmitting = false,
                                errorMessage = "Could not clear ${vendorName}'s list. Please check connection and retry."
                            )
                            result.isPartial -> it.copy(
                                isSubmitting = false,
                                selectedVendorKey = vendorKey,
                                bannerMessage = "Partially cleared ${result.deletedCount}/${result.requestedCount} item(s) for $vendorName. ${result.failedIds.size} failed; please retry."
                            )
                            else -> it.copy(
                                isSubmitting = false,
                                selectedVendorKey = null,
                                highlightedCompanyKey = null,
                                bannerMessage = "ORDER GIVEN — Cleared ${result.deletedCount} item(s) for $vendorName. Other vendors untouched."
                            )
                        }
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            errorMessage = err.localizedMessage ?: "Failed to clear vendor list."
                        )
                    }
                }
            )
        }
    }

    fun saveOrEditMapping(companyName: String, vendorName: String) {
        val workspace = workspaceBundle.value.activeWorkspace ?: return
        if (_uiState.value.isSubmitting) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
            val res = repository.saveCompanyMapping(
                workspace = workspace,
                companyName = companyName,
                vendorName = vendorName,
                actorName = currentUserName
            )
            res.fold(
                onSuccess = { mapping ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            bannerMessage = "Saved mapping: ${mapping.companyName} → ${mapping.vendorName}"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            errorMessage = err.localizedMessage ?: "Failed to save company mapping."
                        )
                    }
                }
            )
        }
    }

    fun deleteMapping(mapping: CompanyMapping) {
        val workspace = workspaceBundle.value.activeWorkspace ?: return
        viewModelScope.launch {
            val res = repository.deleteCompanyMapping(workspace.id, mapping.id)
            res.fold(
                onSuccess = {
                    _uiState.update { it.copy(bannerMessage = "Deleted mapping for ${mapping.companyName}") }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Failed to delete mapping.") }
                }
            )
        }
    }
}
