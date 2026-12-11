package com.example.core

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

private const val VOICE_TAG = "VoiceRecognizer"

// Watchdog bounds: a healthy session keeps receiving RMS/partial callbacks so it is
// never killed early; a silently-stalled OEM service is cut loose fast. No-speech idle
// is cut at 9s (the OEM's own SPEECH_TIMEOUT normally fires at ~5-6s anyway) and an
// active speech is allowed long natural pauses (20s of radio silence) with a 2-minute
// hard cap for one continuous very long speech. The mic spinner must NEVER outlive
// these bounds ("mic loader ghumta hi rehta hai" bug).
private const val WATCHDOG_TICK_MS = 2_000L
private const val WATCHDOG_IDLE_NO_SPEECH_MS = 9_000L
private const val WATCHDOG_IDLE_SPEAKING_MS = 20_000L
private const val WATCHDOG_TOTAL_MS = 120_000L

class VoiceRecognizerManager(
    private val context: Context,
    private val onListeningChanged: (Boolean) -> Unit,
    private val onPartialResult: (String) -> Unit,
    private val onFinalResult: (String) -> Unit,
    private val onRmsChanged: (Float) -> Unit,
    private val onError: (String) -> Unit
) {
    private var speechRecognizer: SpeechRecognizer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var manualStopWatchdog: Runnable? = null

    // ---- Session watchdog ----
    // Some OEM speech services stall silently: no onResults, no onError, no callbacks at
    // all — the mic used to pulse forever with zero response ("loader ghumta hi rehta
    // hai, koi response nahi"). Every listener callback refreshes lastActivityMs; if NO
    // callback arrives for WATCHDOG_IDLE_MS the session is force-finished with a friendly
    // message, so the mic always becomes responsive again.
    private var sessionWatchdog: Runnable? = null
    @Volatile private var sessionStartMs = 0L
    @Volatile private var lastActivityMs = 0L

    private fun touchActivity() {
        lastActivityMs = android.os.SystemClock.elapsedRealtime()
    }

    private fun armSessionWatchdog() {
        val now = android.os.SystemClock.elapsedRealtime()
        sessionStartMs = now
        lastActivityMs = now
        sessionWatchdog?.let { mainHandler.removeCallbacks(it) }
        val watchdog = object : Runnable {
            override fun run() {
                if (terminalHandled) return
                val current = android.os.SystemClock.elapsedRealtime()
                val idleMs = current - lastActivityMs
                val totalMs = current - sessionStartMs
                val idleLimit = if (hasSpeechBegun) WATCHDOG_IDLE_SPEAKING_MS else WATCHDOG_IDLE_NO_SPEECH_MS
                if (idleMs > idleLimit || totalMs > WATCHDOG_TOTAL_MS) {
                    Log.w(VOICE_TAG, "Session watchdog fired: idleMs=$idleMs limit=$idleLimit totalMs=$totalMs")
                    finishSession(
                        notifyError = true,
                        message = if (hasSpeechBegun) {
                            "Could not hear clearly. Please speak again or type below."
                        } else {
                            "No speech detected. Tap the mic and speak clearly."
                        }
                    )
                    return
                }
                mainHandler.postDelayed(this, WATCHDOG_TICK_MS)
            }
        }
        sessionWatchdog = watchdog
        mainHandler.postDelayed(watchdog, WATCHDOG_TICK_MS)
    }

    private fun disarmSessionWatchdog() {
        sessionWatchdog?.let { mainHandler.removeCallbacks(it) }
        sessionWatchdog = null
    }

    @Volatile private var activeListening = false
    @Volatile private var terminalHandled = true
    @Volatile private var awaitingManualResult = false
    @Volatile private var hasSpeechBegun = false
    @Volatile private var lastStartMs = 0L
    /** One automatic retry per session for flaky OEM recognizer starts (busy/client/audio). */
    private var sessionRetryUsed = false
    private var lastSessionLocale: String? = null

    fun isAvailable(): Boolean = try {
        SpeechRecognizer.isRecognitionAvailable(context)
    } catch (t: Throwable) {
        Log.w(VOICE_TAG, "isRecognitionAvailable threw", t)
        false
    }

    fun isLocaleSupported(localeTag: String): Boolean {
        // Lightweight check: Android speech may still handle it even if package query is unavailable.
        // We keep this permissive and rely on recognizer error callbacks for unsupported locales.
        return localeTag.isNotBlank()
    }

    /**
     * User tapped the mic to STOP early — this must feel instant ("wapis dabane par ruk
     * jana chahiye"):
     *
     * - Speech never started (accidental tap): hard-cancel immediately. No stopListening
     *   round-trip, no watchdog, no error popup — the mic goes idle the same moment.
     * - Speech already started: stopListening() (NOT cancel) so the service finalizes and
     *   delivers onResults for what was already spoken. cancel() would silently discard
     *   the speech — that was the "jo bolte hai wo type nahi hota" bug. A short watchdog
     *   guarantees a terminal callback even if the OEM service stalls.
     */
    fun requestManualStop() {
        if (!activeListening || terminalHandled) {
            if (activeListening) {
                activeListening = false
                runCatching { onListeningChanged(false) }
            }
            return
        }
        if (!hasSpeechBegun) {
            // Accidental tap with nothing spoken: cancel instantly and silently.
            finishSession(notifyError = false)
            return
        }
        activeListening = false
        runCatching { onListeningChanged(false) }
        runCatching { onRmsChanged(0f) }
        awaitingManualResult = true
        val recognizer = speechRecognizer
        try {
            recognizer?.stopListening()
        } catch (t: Throwable) {
            Log.e(VOICE_TAG, "manual stopListening threw", t)
            finishSession(notifyError = true, message = "Voice input was interrupted. Please tap mic and try again.")
            return
        }
        manualStopWatchdog?.let { mainHandler.removeCallbacks(it) }
        manualStopWatchdog = Runnable {
            if (awaitingManualResult && !terminalHandled) {
                Log.w(VOICE_TAG, "Manual stop watchdog fired; no result arrived")
                finishSession(notifyError = true, message = "Could not hear clearly. Please speak again or type below.")
            }
        }.also { mainHandler.postDelayed(it, 3000L) }
    }

    fun startListening(localeTag: String) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastStartMs < 500L) return // debounce double-tap
        lastStartMs = now
        if (awaitingManualResult) return // a result is still pending; ignore tap
        if (!isAvailable()) {
            runCatching { onError("Voice recognition service is unavailable on this device. You can type your command below.") }
            return
        }
        if (!isLocaleSupported(localeTag)) {
            runCatching { onError("Selected language is not available on this device. Please switch language or type below.") }
            return
        }
        cancelSessionInternal()
        terminalHandled = false
        hasSpeechBegun = false
        sessionRetryUsed = false
        lastSessionLocale = localeTag
        // OPTIMISTIC FEEDBACK: the UI must react the instant the mic is tapped, BEFORE the
        // OEM service calls onReadyForSpeech (some devices take 1-3s, and reused recognizer
        // instances on certain builds NEVER fire it — the "tap karo, kuch nahi hota" bug).
        // If the session errors out below, the error path immediately returns the UI to Idle.
        activeListening = true
        runCatching { onListeningChanged(true) }
        try {
            // Reuse the recognizer across sessions when possible: creating one costs
            // 100-300ms per tap on many devices — that was the main "mic delay".
            val recognizer = speechRecognizer ?: try {
                SpeechRecognizer.createSpeechRecognizer(context).also { speechRecognizer = it }
            } catch (t: Throwable) {
                Log.e(VOICE_TAG, "createSpeechRecognizer failed; retrying once", t)
                speechRecognizer?.destroy()
                speechRecognizer = null
                SpeechRecognizer.createSpeechRecognizer(context).also { speechRecognizer = it }
            }
            // Kept for the public API path: build the intent and delegate to the shared
            // internal bootstrap so first attempts and retries behave identically.
            attachSessionListener(recognizer)
            recognizer.startListening(buildRecognitionIntent(localeTag))
            // Mic must NEVER hang: if the OEM service stalls with no callbacks, the
            // watchdog force-finishes the session and the user gets a clear message.
            armSessionWatchdog()
        } catch (t: Throwable) {
            // SpeechRecognizer can throw framework-level errors (Error/RuntimeException subclasses)
            // on some OEM builds; never let a mic tap crash the app.
            Log.e(VOICE_TAG, "Failed to start SpeechRecognizer", t)
            terminalHandled = true
            activeListening = false
            runCatching { onListeningChanged(false) }
            runCatching { onError("Could not start microphone. You can type your command directly below.") }
        }
    }

    /**
     * Rebuilds and restarts the SAME session after a transient OEM failure. Used exactly
     * once per user tap: many devices throw ERROR_CLIENT / ERROR_RECOGNIZER_BUSY / drop
     * ERROR_SERVER_DISCONNECTED on the first attempt right after TTS spoke or another app
     * released the mic — a single retry recovers it, and without it voice felt broken
     * ("voice command nahi le raha") on every second tap.
     */
    private fun retrySessionAfterTransientFailure(error: Int) {
        val locale = lastSessionLocale
        if (locale == null || sessionRetryUsed) {
            finishSession(notifyError = true, message = "Voice input was interrupted. Please tap mic and try again.")
            return
        }
        sessionRetryUsed = true
        Log.w(VOICE_TAG, "Transient recognizer error=$error — retrying the session once")
        // Quiet internal cleanup (no user-facing error) then restart the same locale.
        terminalHandled = true
        activeListening = false
        hasSpeechBegun = false
        disarmSessionWatchdog()
        manualStopWatchdog?.let { mainHandler.removeCallbacks(it) }
        manualStopWatchdog = null
        try {
            // A dead/stale instance is the most common cause; destroy so a fresh one is built.
            speechRecognizer?.destroy()
        } catch (_: Throwable) {
        }
        speechRecognizer = null
        terminalHandled = false
        activeListening = true
        runCatching { onListeningChanged(true) }
        mainHandler.post {
            if (terminalHandled) return@post
            try {
                startListeningInternal(locale)
            } catch (t: Throwable) {
                Log.e(VOICE_TAG, "retry startListening failed", t)
                finishSession(notifyError = true, message = "Voice input was interrupted. Please tap mic and try again.")
            }
        }
    }

    /** Full session bootstrap shared by the first attempt and the single retry. */
    private fun startListeningInternal(localeTag: String) {
        if (!isAvailable()) {
            runCatching { onError("Voice recognition service is unavailable on this device. You can type your command below.") }
            return
        }
        cancelSessionInternal()
        terminalHandled = false
        hasSpeechBegun = false
        try {
            val recognizer = try {
                speechRecognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { speechRecognizer = it }
            } catch (t: Throwable) {
                Log.e(VOICE_TAG, "createSpeechRecognizer failed; retrying once", t)
                speechRecognizer?.destroy()
                speechRecognizer = null
                SpeechRecognizer.createSpeechRecognizer(context).also { speechRecognizer = it }
            }
            attachSessionListener(recognizer)
            recognizer.startListening(buildRecognitionIntent(localeTag))
            armSessionWatchdog()
        } catch (t: Throwable) {
            Log.e(VOICE_TAG, "Failed to start SpeechRecognizer (internal)", t)
            terminalHandled = true
            activeListening = false
            runCatching { onListeningChanged(false) }
            runCatching { onError("Could not start microphone. You can type your command directly below.") }
        }
    }

    private fun buildRecognitionIntent(localeTag: String): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            // Understand words spoken in ANY language (English/Gujarati/Hindi mixed):
            // newer Google speech services auto-switch languages mid-sentence; older
            // builds simply ignore these extras.
            putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
            // Extra is a plain string key: newer Google speech builds honor it, older ones ignore it.
            putExtra("android.speech.extra.LANGUAGE_SWITCH_MAX_SWITCH_TIME_MS", 30_000L)
            // Longer silences let long speeches with natural pauses finish fully
            // ("lambi baat poori sune"), while still ending reasonably fast after the
            // speaker truly stops. (1400/1000 cut people off mid-sentence; 2200/1800
            // made stop feel like a hang — this is the balance.)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            // Cloud recognizer: far more accurate for Gujarati/Hindi/Hinglish and usually
            // faster than the on-device fallback; PREFER_OFFLINE=true made many devices
            // return ERROR_CLIENT / drop partial results.
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
        }

    private fun attachSessionListener(recognizer: SpeechRecognizer) {
        recognizer.setRecognitionListener(object : RecognitionListener {
            // Every callback runs on the main thread: ANY exception here would crash the
            // app even though the tap itself was guarded. Wrap all of them in runCatching.
            override fun onReadyForSpeech(params: Bundle?) {
                runCatching {
                    touchActivity()
                    activeListening = true
                    onListeningChanged(true)
                }.onFailure { Log.e(VOICE_TAG, "onReadyForSpeech callback failed", it) }
            }

            override fun onBeginningOfSpeech() {
                runCatching {
                    touchActivity()
                    hasSpeechBegun = true
                }
            }

            override fun onRmsChanged(rmsdB: Float) {
                // RMS fires constantly while the mic is healthy: it keeps the watchdog
                // fed so a genuinely long speech is never cut.
                touchActivity()
                runCatching {
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    onRmsChanged(normalized)
                }.onFailure { /* amplitude is cosmetic; never crash for it */ }
            }

            override fun onBufferReceived(buffer: ByteArray?) {
                touchActivity()
            }

            override fun onEndOfSpeech() {
                // Some devices fire onEndOfSpeech before onResults/onError; don't emit terminal state twice.
                runCatching {
                    touchActivity()
                    activeListening = false
                    onListeningChanged(false)
                    onRmsChanged(0f)
                }.onFailure { Log.e(VOICE_TAG, "onEndOfSpeech callback failed", it) }
            }

            override fun onError(error: Int) {
                if (terminalHandled) return
                touchActivity()
                // Transient OEM failures (recognizer busy right after TTS, client error from
                // a stale instance, dropped server connection, brief audio clash): retry the
                // session ONCE silently instead of dead-ending — voice felt broken otherwise.
                val transient = error == SpeechRecognizer.ERROR_CLIENT ||
                    error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                    error == SpeechRecognizer.ERROR_AUDIO ||
                    error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED
                if (transient && !sessionRetryUsed) {
                    retrySessionAfterTransientFailure(error)
                    return
                }
                val message = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "Microphone audio error. Please try again."
                    SpeechRecognizer.ERROR_CLIENT -> "Voice input was interrupted. Please tap mic and try again."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required for voice entry."
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error while recognizing speech. Try again or type below."
                    SpeechRecognizer.ERROR_NO_MATCH -> "Could not hear clearly. Please speak again or type below."
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Voice recognizer is busy. Tap again in a moment."
                    SpeechRecognizer.ERROR_SERVER,
                    SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "Speech service is unavailable right now. Try again or type below."
                    SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "Too many voice requests. Please wait a moment and try again."
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected. Tap the mic and speak clearly."
                    else -> "Voice input unavailable right now. You can type your order below."
                }
                finishSession(notifyError = true, message = message)
                Log.w(VOICE_TAG, "SpeechRecognizer error code=$error: $message")
            }

            override fun onResults(results: Bundle?) {
                if (terminalHandled) return
                touchActivity()
                val spoken = try {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    matches?.firstOrNull()?.trim().orEmpty()
                } catch (t: Throwable) {
                    Log.e(VOICE_TAG, "Failed to read recognition results", t)
                    ""
                }
                finishSession(notifyError = false)
                if (spoken.isNotBlank()) {
                    runCatching { onFinalResult(spoken) }
                        .onFailure { Log.e(VOICE_TAG, "onFinalResult dispatch failed", it) }
                } else {
                    runCatching { onError("No speech recognized. Please try again.") }
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (terminalHandled) return
                touchActivity()
                runCatching {
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val partial = matches?.firstOrNull()?.trim().orEmpty()
                    if (partial.isNotBlank()) {
                        onPartialResult(partial)
                    }
                }.onFailure { /* partial text is cosmetic; never crash for it */ }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {
                touchActivity()
            }
        })
    }

    /** Terminal bookkeeping shared by onError/onResults/watchdog. Cancels (not destroys) so the instance can be reused. */
    private fun finishSession(notifyError: Boolean, message: String? = null) {
        terminalHandled = true
        activeListening = false
        awaitingManualResult = false
        hasSpeechBegun = false
        disarmSessionWatchdog()
        manualStopWatchdog?.let { mainHandler.removeCallbacks(it) }
        manualStopWatchdog = null
        runCatching { onListeningChanged(false) }
        runCatching { onRmsChanged(0f) }
        try {
            speechRecognizer?.cancel()
        } catch (_: Throwable) {
        }
        if (notifyError && message != null) {
            runCatching { onError(message) }
        }
    }

    /** Hard-cancel an in-flight session before starting a new one (no destroy: keeps instance warm). */
    private fun cancelSessionInternal() {
        disarmSessionWatchdog()
        manualStopWatchdog?.let { mainHandler.removeCallbacks(it) }
        manualStopWatchdog = null
        activeListening = false
        awaitingManualResult = false
        hasSpeechBegun = false
        try {
            speechRecognizer?.cancel()
        } catch (_: Throwable) {
        }
    }

    fun stopListening() {
        // Hard stop used on lifecycle events (sign-out, dispose): discard any pending result.
        terminalHandled = true
        activeListening = false
        awaitingManualResult = false
        hasSpeechBegun = false
        disarmSessionWatchdog()
        manualStopWatchdog?.let { mainHandler.removeCallbacks(it) }
        manualStopWatchdog = null
        runCatching {
            onListeningChanged(false)
            onRmsChanged(0f)
        }
        try {
            speechRecognizer?.cancel()
        } catch (_: Throwable) {
        }
    }

    fun release() {
        stopListening()
        try {
            speechRecognizer?.destroy()
        } catch (_: Throwable) {
        }
        speechRecognizer = null
    }
}
