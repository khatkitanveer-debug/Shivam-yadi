package com.example.core

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

private const val TTS_TAG = "VoiceTTS"

/**
 * SMART text-to-speech. Three tricks make it read names "perfectly" and sound friendly:
 *
 * 1. SCRIPT SEGMENTATION — mixed text ("Crazy Cat ના 20 Box Mitali પાસે") is split into
 *    Gujarati / Devanagari / Latin runs and each run is spoken with the matching voice
 *    (gu-IN / hi-IN / en-IN). English brand names keep English pronunciation instead of
 *    being mangled by an Indic voice.
 * 2. SEQUENTIAL SPEAKING — the engine's language is global, so switching language while
 *    utterances are queued makes later segments use the wrong voice. Each segment is
 *    therefore spoken one at a time, and the next language is set only after the previous
 *    utterance finishes.
 * 3. SPEAKABLE EXPANSION — written shortcuts are rewritten first ("PIN No. 1" →
 *    "PIN number 1", "20 Pcs" → "20 pieces", "BP" → "B P", "₹" → "rupees").
 *
 * A slightly lower speech rate and a touch of pitch make the voice calmer. Every path is
 * guarded: TTS failures must stay silent, never crash.
 */
class VoiceTTSManager(private val context: Context) {

    private var tts: TextToSpeech? = null
    private var engineReady = false
    private val utteranceCounter = AtomicLong(0)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingAfterInit = mutableListOf<() -> Unit>()

    // Resolved voices per script (null = this script has no dedicated voice on this device)
    private var guVoice: Locale? = null
    private var hiVoice: Locale? = null
    private var enVoice: Locale? = null

    private data class SegmentTask(val text: String, val script: Int)

    private val queue = ArrayDeque<SegmentTask>()
    private var groupDone: (() -> Unit)? = null
    private var currentUtteranceId: String? = null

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
                    resolveVoices()
                    runCatching { tts?.setPitch(1.05f) }
                    runCatching { tts?.setSpeechRate(0.95f) }
                    tts?.setOnUtteranceProgressListener(progressListener)
                    Log.i(TTS_TAG, "TTS ready gu=$guVoice hi=$hiVoice en=$enVoice")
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

    /** Best available voice per script with graceful fallbacks (gu → hi → en → default). */
    private fun resolveVoices() {
        val engine = tts ?: return

        fun tryLocale(vararg locales: Locale): Locale? {
            for (locale in locales) {
                try {
                    if (engine.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) {
                        return locale
                    }
                } catch (_: Throwable) {
                }
            }
            return null
        }

        guVoice = tryLocale(Locale("gu", "IN"))
        hiVoice = tryLocale(Locale("hi", "IN"))
        enVoice = tryLocale(Locale("en", "IN"), Locale("en", "GB"), Locale.US)
    }

    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit
        override fun onDone(utteranceId: String?) = onSegmentFinished(utteranceId)
        override fun onError(utteranceId: String?) = onSegmentFinished(utteranceId)
        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?, errorCode: Int) = onSegmentFinished(utteranceId)
    }

    private fun onSegmentFinished(utteranceId: String?) {
        if (utteranceId == null || utteranceId != currentUtteranceId) return
        mainHandler.post {
            if (utteranceId == currentUtteranceId) {
                currentUtteranceId = null
                drain()
            }
        }
    }

    /**
     * Speaks [text]; [onDone] fires (on main thread) when the whole message finishes, or
     * immediately if TTS is unavailable. A new message interrupts the previous one.
     */
    fun speak(text: String, onDone: (() -> Unit)? = null) {
        if (!isEnabled || text.isBlank()) {
            onDone?.let { cb -> mainHandler.post { runCatching { cb() } } }
            return
        }
        if (tts == null) start()
        if (!engineReady || tts == null) {
            // Engine still initializing: queue the speech for when init completes.
            pendingAfterInit.add { speak(text, onDone) }
            return
        }
        runCatching {
            val segments = SpeechText.splitByScript(SpeechText.expandForSpeech(text))
            if (segments.isEmpty()) {
                onDone?.let { cb -> mainHandler.post { runCatching { cb() } } }
                return
            }
            stopInternal(clearCallbacks = false)
            queue.clear()
            segments.forEach { queue.addLast(SegmentTask(it.text, it.script)) }
            groupDone = onDone
            drain()
        }.onFailure {
            Log.e(TTS_TAG, "speak failed", it)
            onDone?.let { cb -> mainHandler.post { runCatching { cb() } } }
        }
    }

    private fun drain() {
        val engine = tts
        if (!engineReady || engine == null) return
        if (queue.isEmpty()) {
            val cb = groupDone
            groupDone = null
            cb?.let { mainHandler.post { runCatching { it() } } }
            return
        }
        val task = queue.removeFirst()
        val chosen = when (task.script) {
            SpeechText.SCRIPT_GUJARATI -> guVoice ?: hiVoice ?: enVoice
            SpeechText.SCRIPT_DEVANAGARI -> hiVoice ?: guVoice ?: enVoice
            else -> enVoice ?: hiVoice ?: guVoice
        }
        try {
            if (chosen != null) engine.setLanguage(chosen)
        } catch (_: Throwable) {
        }
        val utteranceId = "shivam_tts_${utteranceCounter.incrementAndGet()}"
        currentUtteranceId = utteranceId
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
        }
        val result = engine.speak(task.text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (result != TextToSpeech.SUCCESS) {
            currentUtteranceId = null
            mainHandler.post { drain() }
        }
    }

    private fun stopInternal(clearCallbacks: Boolean) {
        queue.clear()
        if (clearCallbacks) groupDone = null
        currentUtteranceId = null
        runCatching { tts?.stop() }
    }

    fun stop() {
        stopInternal(clearCallbacks = true)
    }

    fun shutdown() {
        stopInternal(clearCallbacks = true)
        runCatching { tts?.shutdown() }
        tts = null
        engineReady = false
        pendingAfterInit.clear()
    }

    companion object {
        private const val PREFS = "voice_prefs"
        private const val KEY_TTS_ENABLED = "tts_enabled"
    }
}
