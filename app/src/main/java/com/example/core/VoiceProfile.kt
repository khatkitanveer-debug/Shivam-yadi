package com.example.core

import android.content.Context
import android.util.Log

/**
 * Per-staff voice profile. True voice-print identification is not available through the
 * Android SpeechRecognizer, but every staff member gets their own remembered speaking
 * language on this phone: the locale that last worked for them and the language they
 * were answered in. So two staff sharing a device are each understood in their own
 * language (Gujarati / Hindi / Hinglish) without a language selector.
 */
object VoiceProfile {

    private const val TAG = "VoiceProfile"
    private const val PREFS = "voice_profile"

    fun localeFor(context: Context, userId: String): String? {
        val key = userId.trim()
        if (key.isBlank()) return null
        return try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("locale_$key", null)
                ?.takeIf { it.isNotBlank() }
        } catch (t: Throwable) {
            Log.w(TAG, "localeFor failed", t)
            null
        }
    }

    fun rememberLocale(context: Context, userId: String, localeTag: String) {
        val key = userId.trim()
        if (key.isBlank() || localeTag.isBlank()) return
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("locale_$key", localeTag)
                .apply()
        } catch (t: Throwable) {
            Log.w(TAG, "rememberLocale failed", t)
        }
    }

    /** Language the staff member was last answered in ("gu"/"hi"/"en"). */
    fun replyLanguageFor(context: Context, userId: String): String? {
        val key = userId.trim()
        if (key.isBlank()) return null
        return try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("reply_$key", null)
                ?.takeIf { it in setOf(SpeechText.LANG_GUJARATI, SpeechText.LANG_HINDI, SpeechText.LANG_ENGLISH) }
        } catch (t: Throwable) {
            Log.w(TAG, "replyLanguageFor failed", t)
            null
        }
    }

    fun rememberReplyLanguage(context: Context, userId: String, language: String) {
        val key = userId.trim()
        if (key.isBlank() || language.isBlank()) return
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("reply_$key", language)
                .apply()
        } catch (t: Throwable) {
            Log.w(TAG, "rememberReplyLanguage failed", t)
        }
    }
}
