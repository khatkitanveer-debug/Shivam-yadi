package com.example.core

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

private const val TTS_TAG = "VoiceTTS"

/**
 * SMART text-to-speech. Two tricks make it sound like it "reads names perfectly":
 *
 * 1. SCRIPT SEGMENTATION — mixed text ("Crazy Cat ના 20 Box Mitali પાસે") is split into
 *    Gujarati / Devanagari / Latin runs and each run is spoken with the matching voice
 *    (gu-IN / hi-IN / en-IN). English brand names keep English pronunciation instead of
 *    being mangled by an Indic voice.
 * 2. SPEAKABLE EXPANSION — written shortcuts are rewritten first ("PIN No. 1" →
 *    "PIN number 1", "20 Pcs" → "20 pieces", "BP" → "B P").
 *
 * Every path is guarded: TTS failures must stay silent, never crash.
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

    /** Speaks [text]; [onDone] fires (on main thread) when the whole message finishes, or immediately if TTS is unavailable. */
    fun speak(text: String, onDone: (() -> Unit)? = null) {
        if (!isEnabled || text.isBlank()) {
            onDone?.let { cb -> mainHandler.post { runCatching { cb() } } }
            return
        }
        if (tts == null) start()
        val engine = tts
        if (!engineReady || engine == null) {
            // Engine still initializing: queue the speech for when init completes.
            onDone?.let { pendingAfterInit.add { speak(text, it) } }
            if (onDone == null) pendingAfterInit.add { speak(text, null) }
            return
        }
        runCatching {
            val segments = SpeechText.splitByScript(SpeechText.expandForSpeech(text))
            if (segments.isEmpty()) {
                onDone?.let { cb -> mainHandler.post { runCatching { cb() } } }
                return
            }
            val groupTag = "shivam_tts_${utteranceCounter.incrementAndGet()}"
            val remaining = AtomicInteger(segments.size)
            val listenerDone = Runnable {
                if (remaining.decrementAndGet() <= 0) {
                    onDone?.let { cb -> mainHandler.post { runCatching { cb() } } }
                }
            }
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) = listenerDone.run()
                override fun onError(utteranceId: String?) = listenerDone.run()
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?, errorCode: Int) = listenerDone.run()
            })

            segments.forEachIndexed { index, segment ->
                val chosen = when (segment.script) {
                    SpeechText.SCRIPT_GUJARATI -> guVoice ?: hiVoice ?: enVoice
                    SpeechText.SCRIPT_DEVANAGARI -> hiVoice ?: guVoice ?: enVoice
                    else -> enVoice ?: hiVoice ?: guVoice
                }
                try {
                    if (chosen != null) engine.setLanguage(chosen)
                } catch (_: Throwable) {
                }
                val utteranceId = "${groupTag}_$index"
                val params = android.os.Bundle().apply {
                    putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
                }
                val mode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                val result = engine.speak(segment.text, mode, params, utteranceId)
                if (result != TextToSpeech.SUCCESS) {
                    listenerDone.run()
                }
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
