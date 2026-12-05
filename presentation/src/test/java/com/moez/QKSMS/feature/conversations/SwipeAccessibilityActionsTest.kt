package dev.octoshrimpy.quik.feature.conversations

import android.content.Context
import android.content.SharedPreferences
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.test.core.app.ApplicationProvider
import dev.octoshrimpy.quik.common.util.Colors
import dev.octoshrimpy.quik.util.PreferenceStore
import dev.octoshrimpy.quik.util.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TalkBack can't swipe, so an inbox row offers its swipe actions in TalkBack's actions menu (#171). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SwipeAccessibilityActionsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val raw: SharedPreferences = context.getSharedPreferences("${context.packageName}_preferences", Context.MODE_PRIVATE)
    private val prefs = Preferences(context, PreferenceStore(raw), raw)
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val callback = ConversationItemTouchCallback(Colors(context, prefs), scope, prefs, context)
    private val swiped = mutableListOf<Pair<Long, Int>>()
    private val row = View(context)

    init {
        scope.launch { callback.swipes.collect { swiped += it } }
        callback.offerSwipesToAccessibility(row) { 7L }
    }

    @After fun tearDown() = scope.cancel()

    private fun actions(): Map<String, Int> {
        val info = AccessibilityNodeInfoCompat.obtain()
        ViewCompat.onInitializeAccessibilityNodeInfo(row, info)
        return info.actionList.filter { it.label != null }.associate { it.label.toString() to it.id }
    }

    @Test fun rowOffersEachSwipeActionByName() {
        prefs.swipeRight.set(Preferences.SWIPE_ACTION_ARCHIVE)
        prefs.swipeLeft.set(Preferences.SWIPE_ACTION_DELETE)
        assertEquals(setOf("Archive", "Delete"), actions().keys)
    }

    @Test fun choosingAnActionSwipesTheRowThatWay() {
        prefs.swipeRight.set(Preferences.SWIPE_ACTION_ARCHIVE)
        prefs.swipeLeft.set(Preferences.SWIPE_ACTION_DELETE)
        ViewCompat.performAccessibilityAction(row, actions().getValue("Delete"), null)
        assertEquals(listOf(7L to ItemTouchHelper.LEFT), swiped)
    }

    // A row drawn before the setting changed must not say "Archive" and then delete
    @Test fun actionsFollowTheCurrentSettingWithoutRedrawingTheRow() {
        prefs.swipeRight.set(Preferences.SWIPE_ACTION_ARCHIVE)
        prefs.swipeLeft.set(Preferences.SWIPE_ACTION_ARCHIVE)
        val archive = actions().getValue("Archive")
        prefs.swipeRight.set(Preferences.SWIPE_ACTION_DELETE)
        prefs.swipeLeft.set(Preferences.SWIPE_ACTION_NONE)
        assertEquals(setOf("Delete"), actions().keys)
        ViewCompat.performAccessibilityAction(row, actions().getValue("Delete"), null)
        assertEquals(listOf(7L to ItemTouchHelper.RIGHT), swiped)
        swiped.clear()
        // The old "Archive" action, if TalkBack still holds it, now does nothing rather than the new swipe
        assertFalse(ViewCompat.performAccessibilityAction(row, archive, null) && swiped.isNotEmpty())
    }

    @Test fun noActionsWhenSwipingIsOff() {
        prefs.swipeRight.set(Preferences.SWIPE_ACTION_NONE)
        prefs.swipeLeft.set(Preferences.SWIPE_ACTION_NONE)
        assertEquals(emptySet<String>(), actions().keys)
    }
}
