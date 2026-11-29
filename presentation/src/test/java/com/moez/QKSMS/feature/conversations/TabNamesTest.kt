package dev.octoshrimpy.quik.feature.conversations

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.octoshrimpy.quik.R
import dev.octoshrimpy.quik.classifier.Category
import dev.octoshrimpy.quik.util.PreferenceStore
import dev.octoshrimpy.quik.util.Preferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Categories are named after their inbox tabs everywhere, including names the user gave the tabs.
 * The inbox's "Move to…" dialog, the per-category notification settings and the sender rules list
 * used fixed names ("Personal", "Transactional", "Promotional", or the stored value itself) that
 * didn't match a renamed tab strip.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TabNamesTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val raw = context.getSharedPreferences("tab_names_test", Context.MODE_PRIVATE)
    private val prefs = Preferences(context, PreferenceStore(raw), raw)

    @Before
    fun clear() {
        raw.edit().clear().commit()
    }

    @Test
    fun moveToUsesTheNamesTheUserGaveTheTabs() {
        prefs.tabTitle(Tab.PERSONAL.name).set("Friends")
        prefs.tabTitle(Tab.PROMOTIONS.name).set("Spam")

        val labels = moveToChoices(context, prefs).toMap()

        assertEquals("Friends", labels[Category.PERSONAL.name])
        assertEquals(context.getString(R.string.tab_transactions), labels[Category.TRANSACTIONAL.name])
        assertEquals("Spam", labels[Category.PROMOTIONAL.name])
    }

    @Test
    fun moveToMatchesTheTabStripLabels() {
        prefs.tabTitle(Tab.TRANSACTIONS.name).set("Bills")

        val expected = Tab.values().filter { it.category != null }.map { it.displayName(context, prefs) }

        assertEquals(expected, moveToChoices(context, prefs).map { it.second })
    }

    @Test
    fun moveToOffersEveryCategoryAndNotStarred() {
        prefs.tabTitle(Tab.STARRED.name).set("Saved")

        val choices = moveToChoices(context, prefs)

        assertEquals(
            Category.values().filter { it != Category.UNCLASSIFIED }.map { it.name }.sorted(),
            choices.map { it.first }.sorted()
        )
        assertFalse(choices.any { it.second == "Saved" })
    }

    @Test
    fun blankNameFallsBackToTheDefault() {
        prefs.tabTitle(Tab.PERSONAL.name).set("  ")

        assertEquals(context.getString(R.string.tab_personal), Tab.PERSONAL.displayName(context, prefs))
    }

    @Test
    fun categoryNamesFollowRenamedTabs() {
        prefs.tabTitle(Tab.PROMOTIONS.name).set("Spam")

        assertEquals("Spam", categoryDisplayName(context, prefs, Category.PROMOTIONAL.name))
        assertEquals(
            context.getString(R.string.tab_transactions),
            categoryDisplayName(context, prefs, Category.TRANSACTIONAL.name)
        )
    }

    @Test
    fun everyCategoryWithATabIsNamedLikeItsTab() {
        prefs.tabTitle(Tab.PERSONAL.name).set("Friends")
        prefs.tabTitle(Tab.TRANSACTIONS.name).set("Bills")
        prefs.tabTitle(Tab.PROMOTIONS.name).set("Spam")

        for (tab in Tab.values()) {
            val category = tab.category ?: continue
            assertEquals(tab.displayName(context, prefs), categoryDisplayName(context, prefs, category))
        }
    }

    @Test
    fun unclassifiedKeepsItsOwnName() {
        prefs.tabTitle(Tab.PERSONAL.name).set("Friends")

        assertEquals(
            context.getString(R.string.message_sorting_category_unclassified),
            categoryDisplayName(context, prefs, Category.UNCLASSIFIED.name)
        )
    }
}
