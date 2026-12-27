package dev.octoshrimpy.quik.util

import dev.octoshrimpy.quik.util.Preferences.Companion.SWIPE_ACTION_ARCHIVE
import dev.octoshrimpy.quik.util.Preferences.Companion.SWIPE_ACTION_NONE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which one-time tip a screen shows (#223) */
class FeatureTipsTest {

    private fun conversation(
        seen: Set<String> = emptySet(), hasMessages: Boolean = true, editing: Boolean = false,
        selecting: Boolean = false, inBubble: Boolean = false, canReply: Boolean = true, cramped: Boolean = false,
    ) = FeatureTips.forConversation(seen, hasMessages, editing, selecting, inBubble, canReply, cramped)

    private fun inbox(
        seen: Set<String> = emptySet(), onInbox: Boolean = true, hintShowing: Boolean = false,
        selecting: Boolean = false, closedThisVisit: Boolean = false,
        swipeRight: Int = SWIPE_ACTION_ARCHIVE, swipeLeft: Int = SWIPE_ACTION_ARCHIVE,
    ) = FeatureTips.forInbox(seen, onInbox, hintShowing, selecting, closedThisVisit, swipeRight, swipeLeft)

    private val tabsSeen = setOf("inbox_tabs")

    @Test
    fun conversationShowsLongPressOnce() {
        assertEquals(FeatureTip.MESSAGE_LONG_PRESS, conversation())
        assertNull(conversation(seen = setOf("message_long_press")))
    }

    @Test
    fun noConversationTipWithoutMessagesOrWhileEditingSelectingOrInABubble() {
        assertNull(conversation(hasMessages = false))
        assertNull(conversation(editing = true))
        assertNull(conversation(selecting = true))
        assertNull(conversation(inBubble = true))
    }

    // No-reply senders: the message box is hidden, and the card would cover "no valid recipients"
    @Test
    fun noConversationTipWhenTheThreadCantBeRepliedTo() {
        assertNull(conversation(canReply = false))
    }

    // Landscape with the keyboard open: the card would leave almost no room for the messages
    @Test
    fun noConversationTipWhileCramped() {
        assertNull(conversation(cramped = true))
    }

    @Test
    fun inboxShowsTabsThenSwipes() {
        assertEquals(FeatureTip.INBOX_TABS, inbox())
        assertEquals(FeatureTip.INBOX_SWIPES, inbox(seen = tabsSeen))
        assertNull(inbox(seen = setOf("inbox_tabs", "inbox_swipes")))
    }

    @Test
    fun swipeTipWaitsForTheNextVisit() {
        assertNull(inbox(seen = tabsSeen, closedThisVisit = true))
    }

    @Test
    fun noSwipeTipWhenBothSwipesAreOff() {
        assertNull(inbox(seen = tabsSeen, swipeRight = SWIPE_ACTION_NONE, swipeLeft = SWIPE_ACTION_NONE))
        assertEquals(FeatureTip.INBOX_SWIPES, inbox(seen = tabsSeen, swipeLeft = SWIPE_ACTION_NONE))
    }

    @Test
    fun inboxTipsWaitForTheHintAndOtherPages() {
        assertNull(inbox(hintShowing = true))
        assertNull(inbox(onInbox = false))
        assertNull(inbox(selecting = true))
    }

    @Test
    fun seenAddsTheId() {
        assertEquals(setOf("x", "inbox_tabs"), FeatureTips.seen(setOf("x"), FeatureTip.INBOX_TABS))
    }
}
