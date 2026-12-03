package dev.octoshrimpy.quik.feature.notificationprefs

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Bubbles row on the app-wide Notifications screen (fork issue #165). The screen is also used for
 * one conversation's settings, and bubbles need Android 11, so a row shown in the wrong place does
 * nothing and says nothing; this reads the source.
 */
class BubblesToggleTest {

    private val dir = "src/main/java/com/moez/QKSMS/feature/notificationprefs/"
    private val layout = File("src/main/res/layout/notification_prefs_activity.xml").readText()
    private val strings = File("src/main/res/values/strings.xml").readText()
    private val activity = File(dir + "NotificationPrefsActivity.kt").readText()
    private val viewModel = File(dir + "NotificationPrefsViewModel.kt").readText()

    @Test
    fun layoutHasBubblesRowAtTheEndOfTheNotificationsSection() {
        val row = layout.indexOf("@+id/bubbles\"")
        assertTrue("layout needs @+id/bubbles", row >= 0)
        assertTrue(layout.indexOf("@string/settings_bubbles_title") > row)
        assertTrue("row must come after ringtone", row > layout.indexOf("@+id/ringtone\""))
        assertTrue("row must come before the Actions section", row < layout.indexOf("@+id/actionsDivider\""))
    }

    @Test
    fun stringsHaveExactText() {
        assertTrue(strings.contains("<string name=\"settings_bubbles_title\">Bubbles</string>"))
        assertTrue(strings.contains(
            "<string name=\"settings_bubbles_summary\">Show conversations as floating chat bubbles</string>"))
    }

    @Test
    fun rowShownOnlyAppWideOnAndroid11() {
        assertTrue(activity.contains("binding.bubbles.isVisible = state.threadId == 0L && Bubbles.supported()"))
        assertTrue(activity.contains("binding.bubbles.checkbox?.isChecked = state.bubblesEnabled"))
    }

    @Test
    fun viewModelFollowsAndTogglesThePreference() {
        assertTrue(viewModel.contains("prefs.bubbles.asFlow()"))
        assertTrue(viewModel.contains("R.id.bubbles -> prefs.bubbles.set(!prefs.bubbles.get())"))
    }
}
