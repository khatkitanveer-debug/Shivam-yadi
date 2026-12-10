package com.example.core

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

private const val VOICE_TAG = "VoiceRecognizer"

class VoiceRecognizerManager(
    private val context: Context,
    private val onListeningChanged: (Boolean) -> Unit,
    private val onPartialResult: (String) -> Unit,
    private val onFinalResult: (String) -> Unit,
    private val onRmsChanged: (Float) -> Unit,
    private val onError: (String) -> Unit
) {
    private var speechRecognizer: SpeechRecognizer? = null
    @Volatile private var activeListening = false
    @Volatile private var terminalHandled = false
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

    fun startListening(localeTag: String) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastStartMs < 700L) return // prevent double-tap trigger
        lastStartMs = now
        if (!isAvailable()) {
            runCatching { onError("Voice recognition service is unavailable on this device. You can type your command below.") }
            return
        }
        if (!isLocaleSupported(localeTag)) {
            runCatching { onError("Selected language is not available on this device. Please switch language or type below.") }
            return
        }
        stopListeningInternal(notify = false)
        terminalHandled = false
        try {
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            recognizer.setRecognitionListener(object : RecognitionListener {
                // Every callback runs on the main thread: ANY exception here would crash the
                // app even though the tap itself was guarded. Wrap all of them in runCatching.
                override fun onReadyForSpeech(params: Bundle?) {
                    runCatching {
                        activeListening = true
                        onListeningChanged(true)
                    }.onFailure { Log.e(VOICE_TAG, "onReadyForSpeech callback failed", it) }
                }

                override fun onBeginningOfSpeech() = Unit

                override fun onRmsChanged(rmsdB: Float) {
                    runCatching {
                        val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                        onRmsChanged(normalized)
                    }.onFailure { /* amplitude is cosmetic; never crash for it */ }
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    // Some devices fire onEndOfSpeech before onResults/onError; don't emit terminal state twice.
                    runCatching {
                        activeListening = false
                        onListeningChanged(false)
                        onRmsChanged(0f)
                    }.onFailure { Log.e(VOICE_TAG, "onEndOfSpeech callback failed", it) }
                }

                override fun onError(error: Int) {
                    if (terminalHandled) return
                    terminalHandled = true
                    activeListening = false
                    runCatching { onListeningChanged(false) }
                    runCatching { onRmsChanged(0f) }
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
                    Log.w(VOICE_TAG, "SpeechRecognizer error code=$error: $message")
                    runCatching { onError(message) }
                        .onFailure { Log.e(VOICE_TAG, "onError callback dispatch failed", it) }
                }

                override fun onResults(results: Bundle?) {
                    if (terminalHandled) return
                    terminalHandled = true
                    activeListening = false
                    runCatching { onListeningChanged(false) }
                    runCatching { onRmsChanged(0f) }
                    val spoken = try {
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        matches?.firstOrNull()?.trim().orEmpty()
                    } catch (t: Throwable) {
                        Log.e(VOICE_TAG, "Failed to read recognition results", t)
                        ""
                    }
                    if (spoken.isNotBlank()) {
                        runCatching { onFinalResult(spoken) }
                            .onFailure { Log.e(VOICE_TAG, "onFinalResult dispatch failed", it) }
                    } else {
                        runCatching { onError("No speech recognized. Please try again.") }
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (terminalHandled) return
                    runCatching {
                        val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val partial = matches?.firstOrNull()?.trim().orEmpty()
                        if (partial.isNotBlank()) {
                            onPartialResult(partial)
                        }
                    }.onFailure { /* partial text is cosmetic; never crash for it */ }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            speechRecognizer = recognizer

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
                // Hint for on-device/low-latency recognition when supported by the service.
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            recognizer.startListening(intent)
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

    private fun stopListeningInternal(notify: Boolean) {
        activeListening = false
        if (notify) {
            onListeningChanged(false)
            onRmsChanged(0f)
        }
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Throwable) {
        } finally {
            speechRecognizer = null
        }
    }

    fun stopListening() {
        terminalHandled = true
        stopListeningInternal(notify = true)
    }

    fun release() {
        stopListening()
    }
}
