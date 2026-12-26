package dev.octoshrimpy.quik.feature.main

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.octoshrimpy.quik.util.Preferences.Companion.SWIPE_ACTION_ARCHIVE
import dev.octoshrimpy.quik.util.Preferences.Companion.SWIPE_ACTION_DELETE
import dev.octoshrimpy.quik.util.Preferences.Companion.SWIPE_ACTION_NONE
import dev.octoshrimpy.quik.util.Preferences.Companion.SWIPE_ACTION_READ
import dev.octoshrimpy.quik.util.Preferences.Companion.SWIPE_ACTION_SPEAK
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The inbox swipe tip names the swipes as they're set (#223) */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TipTextTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun bothSides() {
        assertEquals(
            "Swipe a conversation right to archive, or left to delete.",
            TipText.swipes(context, SWIPE_ACTION_ARCHIVE, SWIPE_ACTION_DELETE),
        )
    }

    // Both swipes archive by default
    @Test
    fun sameOnBothSides() {
        assertEquals(
            "Swipe a conversation left or right to archive.",
            TipText.swipes(context, SWIPE_ACTION_ARCHIVE, SWIPE_ACTION_ARCHIVE),
        )
    }

    @Test
    fun oneSide() {
        assertEquals("Swipe a conversation left to mark read.", TipText.swipes(context, SWIPE_ACTION_NONE, SWIPE_ACTION_READ))
        assertEquals("Swipe a conversation right to archive.", TipText.swipes(context, SWIPE_ACTION_ARCHIVE, SWIPE_ACTION_NONE))
    }

    // The tip sentences aren't translated yet, so the action names stay English too, not "archivieren"
    @Test
    @Config(qualifiers = "de")
    fun actionNamesMatchTheSentencesLanguage() {
        assertEquals(
            "Swipe a conversation left or right to archive.",
            TipText.swipes(context, SWIPE_ACTION_ARCHIVE, SWIPE_ACTION_ARCHIVE),
        )
        // 39 translations list only 7 actions (no Speak); the English list has it, so no crash and no gap
        assertEquals("Swipe a conversation right to speak.", TipText.swipes(context, SWIPE_ACTION_SPEAK, SWIPE_ACTION_NONE))
    }

    // A label missing from the language the sentence is in: no tip rather than a crash on every inbox open
    @Test
    fun noTipWhenTheActionHasNoLabel() {
        assertNull(TipText.swipes(context, 99, SWIPE_ACTION_NONE))
    }
}
