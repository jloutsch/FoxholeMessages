package dev.octoshrimpy.quik.feature.conversations

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.octoshrimpy.quik.R
import dev.octoshrimpy.quik.classifier.Category
import dev.octoshrimpy.quik.util.PreferenceStore
import dev.octoshrimpy.quik.util.Preferences
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The inbox's "Move to…" dialog listed fixed category names ("Personal", "Transactional",
 * "Promotional") even after the user renamed the tabs, so its choices didn't match the tab strip.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MoveToChoicesTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val raw = context.getSharedPreferences("move_to_choices_test", Context.MODE_PRIVATE)
    private val prefs = Preferences(context, PreferenceStore(raw), raw)

    @Before
    fun clear() {
        raw.edit().clear().commit()
    }

    @Test
    fun usesTheNamesTheUserGaveTheTabs() {
        prefs.tabTitle(Tab.PERSONAL.name).set("Friends")
        prefs.tabTitle(Tab.PROMOTIONS.name).set("Spam")

        val labels = moveToChoices(context, prefs).toMap()

        assertEquals("Friends", labels[Category.PERSONAL.name])
        assertEquals(context.getString(R.string.tab_transactions), labels[Category.TRANSACTIONAL.name])
        assertEquals("Spam", labels[Category.PROMOTIONAL.name])
    }

    @Test
    fun matchesTheTabStripLabels() {
        prefs.tabTitle(Tab.TRANSACTIONS.name).set("Bills")

        val expected = Tab.values().filter { it.category != null }.map { it.displayName(context, prefs) }

        assertEquals(expected, moveToChoices(context, prefs).map { it.second })
    }

    @Test
    fun blankNameFallsBackToTheDefault() {
        prefs.tabTitle(Tab.PERSONAL.name).set("  ")

        assertEquals(context.getString(R.string.tab_personal), Tab.PERSONAL.displayName(context, prefs))
    }

    @Test
    fun offersEveryCategoryAndNotStarred() {
        prefs.tabTitle(Tab.STARRED.name).set("Saved")

        val choices = moveToChoices(context, prefs)

        assertEquals(Category.values().filter { it != Category.UNCLASSIFIED }.map { it.name }.sorted(),
            choices.map { it.first }.sorted())
        assertEquals(false, choices.any { it.second == "Saved" })
    }
}
