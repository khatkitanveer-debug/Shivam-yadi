package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.SpeechText
import com.example.core.VoiceProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Each staff member keeps their own speaking language on a shared phone: the locale that
 * worked last time and the language they were answered in.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VoiceProfileTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `locale is remembered per staff member`() {
        assertNull(VoiceProfile.localeFor(context, "staff-a"))
        VoiceProfile.rememberLocale(context, "staff-a", "gu-IN")
        VoiceProfile.rememberLocale(context, "staff-b", "hi-IN")

        assertEquals("gu-IN", VoiceProfile.localeFor(context, "staff-a"))
        assertEquals("hi-IN", VoiceProfile.localeFor(context, "staff-b"))
        assertNull(VoiceProfile.localeFor(context, "staff-c"))
    }

    @Test
    fun `reply language is remembered per staff member`() {
        VoiceProfile.rememberReplyLanguage(context, "staff-a", SpeechText.LANG_GUJARATI)
        VoiceProfile.rememberReplyLanguage(context, "staff-b", SpeechText.LANG_HINDI)

        assertEquals(SpeechText.LANG_GUJARATI, VoiceProfile.replyLanguageFor(context, "staff-a"))
        assertEquals(SpeechText.LANG_HINDI, VoiceProfile.replyLanguageFor(context, "staff-b"))
        assertNull(VoiceProfile.replyLanguageFor(context, "staff-c"))
    }

    @Test
    fun `blank user ids are ignored`() {
        VoiceProfile.rememberLocale(context, "", "gu-IN")
        VoiceProfile.rememberReplyLanguage(context, "  ", SpeechText.LANG_HINDI)
        assertNull(VoiceProfile.localeFor(context, ""))
        assertNull(VoiceProfile.replyLanguageFor(context, "  "))
    }
}
