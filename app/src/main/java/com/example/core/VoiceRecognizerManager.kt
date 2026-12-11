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
// never killed early; a silently-stalled OEM service is cut loose after 25s of total
// radio silence (or 2 minutes hard cap for one continuous very long speech).
private const val WATCHDOG_TICK_MS = 4_000L
private const val WATCHDOG_IDLE_MS = 25_000L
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
                if (idleMs > WATCHDOG_IDLE_MS || totalMs > WATCHDOG_TOTAL_MS) {
                    Log.w(VOICE_TAG, "Session watchdog fired: idleMs=$idleMs totalMs=$totalMs")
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

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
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
            recognizer.startListening(intent)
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
