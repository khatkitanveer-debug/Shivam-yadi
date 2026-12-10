package com.example.core

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

private const val TTS_TAG = "VoiceTTS"

/**
 * Text-to-speech feedback for the voice flow. Speaks vendor questions, order
 * confirmations and errors so staff get instant spoken replies ("text to speech").
 * Falls back Gujarati → Hindi → English depending on what the device TTS supports.
 * Never throws: every path is guarded because TTS failures must stay silent, not crash.
 */
class VoiceTTSManager(private val context: Context) {

    private var tts: TextToSpeech? = null
    private var engineReady = false
    private var resolvedLocale: Locale? = null
    private val utteranceCounter = AtomicLong(0)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingAfterInit = mutableListOf<() -> Unit>()

    val isEnabled: Boolean
        get() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_TTS_ENABLED, true)

    fun setEnabled(enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_TTS_ENABLED, enabled).apply()
        if (!enabled) stop()
    }

    fun start() {
        if (tts != null || !isEnabled) return
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                engineReady = status == TextToSpeech.SUCCESS
                if (engineReady) {
                    resolvedLocale = resolveBestLocale()
                    Log.i(TTS_TAG, "TTS ready, locale=$resolvedLocale")
                } else {
                    Log.w(TTS_TAG, "TTS init failed status=$status")
                }
                mainHandler.post {
                    val tasks = pendingAfterInit.toList()
                    pendingAfterInit.clear()
                    tasks.forEach { task -> runCatching { task() } }
                }
            }
        }.onFailure { Log.e(TTS_TAG, "TTS create failed", it) }
    }

    private fun resolveBestLocale(): Locale? {
        val engine = tts ?: return null
        val candidates = listOf(
            Locale("gu", "IN"),
            Locale("hi", "IN"),
            Locale("en", "IN"),
            Locale.US
        )
        for (locale in candidates) {
            try {
                val availability = engine.isLanguageAvailable(locale)
                if (availability >= TextToSpeech.LANG_AVAILABLE) {
                    engine.setLanguage(locale)
                    return locale
                }
            } catch (_: Throwable) {
            }
        }
        return null
    }

    /** Speaks [text]; [onDone] fires (on main thread) when the utterance finishes, or immediately if TTS is unavailable. */
    fun speak(text: String, onDone: (() -> Unit)? = null) {
        if (!isEnabled || text.isBlank()) {
            onDone?.let { cb -> mainHandler.post { runCatching { cb() } } }
            return
        }
        if (tts == null) start()
        val engine = tts
        if (!engineReady || engine == null) {
            // Engine still initializing: queue the speech for when init completes.
            onDone?.let { pendingAfterInit.add { speak(text, onDone) } }
            if (onDone == null) pendingAfterInit.add { speak(text, null) }
            return
        }
        runCatching {
            val utteranceId = "shivam_tts_${utteranceCounter.incrementAndGet()}"
            if (onDone != null) {
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) {
                        mainHandler.post { runCatching { onDone() } }
                    }

                    override fun onError(utteranceId: String?) {
                        mainHandler.post { runCatching { onDone() } }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        mainHandler.post { runCatching { onDone() } }
                    }
                })
            }
            val params = android.os.Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
            }
            // QUEUE_FLUSH: a new message replaces the old one (no stacked backlog).
            val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                mainHandler.post { runCatching { onDone?.invoke() } }
            }
        }.onFailure {
            Log.e(TTS_TAG, "speak failed", it)
            onDone?.let { cb -> mainHandler.post { runCatching { cb() } } }
        }
    }

    fun stop() {
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        engineReady = false
    }

    companion object {
        private const val PREFS = "voice_prefs"
        private const val KEY_TTS_ENABLED = "tts_enabled"
    }
}
