package dev.octoshrimpy.quik.common.util

import android.content.Context
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.test.core.app.ApplicationProvider
import dev.octoshrimpy.quik.util.Preferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What TalkBack reads for messages and conversations (#171). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AccessibilityTextTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    // Bubble colour and side were the only way to tell who sent a message
    @Test fun messageSaysWhoSentItAndWhen() =
        assertEquals("Alex, 12:43 PM", AccessibilityText.message(context, "Alex", "12:43 PM", isMe = false))

    @Test fun ownMessageSaysYou() =
        assertEquals("You, 12:44 PM", AccessibilityText.message(context, "Alex", "12:44 PM", isMe = true))

    // A failed message was shown only by a red icon
    @Test fun messageSaysItFailedOrIsSending() {
        assertEquals("You, 12:44 PM, not sent", AccessibilityText.message(context, null, "12:44 PM", isMe = true, failed = true))
        assertEquals("You, 12:44 PM, sending", AccessibilityText.message(context, null, "12:44 PM", isMe = true, sending = true))
    }

    @Test fun messageSaysItIsStarred() =
        assertEquals("Alex, 9:00 AM, starred", AccessibilityText.message(context, "Alex", "9:00 AM", isMe = false, starred = true))

    // Unread showed only as bold text and a number badge read as a bare "2"
    @Test fun conversationSaysUnreadAndPinned() {
        assertEquals("2 unread, pinned", AccessibilityText.conversationState(context, unreadCount = 2, pinned = true, scheduled = false))
        assertEquals("scheduled message", AccessibilityText.conversationState(context, unreadCount = 0, pinned = false, scheduled = true))
        assertNull(AccessibilityText.conversationState(context, unreadCount = 0, pinned = false, scheduled = false))
    }

    // Swiping is the only way to these actions, and TalkBack can't swipe
    @Test fun swipeActionsAreOfferedOnceEach() {
        assertEquals(
            listOf(Preferences.SWIPE_ACTION_ARCHIVE to ItemTouchHelper.RIGHT, Preferences.SWIPE_ACTION_DELETE to ItemTouchHelper.LEFT),
            AccessibilityText.swipeActions(Preferences.SWIPE_ACTION_ARCHIVE, Preferences.SWIPE_ACTION_DELETE)
        )
        assertEquals(
            listOf(Preferences.SWIPE_ACTION_ARCHIVE to ItemTouchHelper.RIGHT),
            AccessibilityText.swipeActions(Preferences.SWIPE_ACTION_ARCHIVE, Preferences.SWIPE_ACTION_ARCHIVE)
        )
        assertEquals(
            listOf(Preferences.SWIPE_ACTION_READ to ItemTouchHelper.LEFT),
            AccessibilityText.swipeActions(Preferences.SWIPE_ACTION_NONE, Preferences.SWIPE_ACTION_READ)
        )
    }
}
