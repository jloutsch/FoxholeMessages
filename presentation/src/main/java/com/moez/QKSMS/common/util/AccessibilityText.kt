package dev.octoshrimpy.quik.common.util

import android.content.Context
import androidx.recyclerview.widget.ItemTouchHelper
import dev.octoshrimpy.quik.R
import dev.octoshrimpy.quik.util.Preferences

/** What TalkBack reads where the screen relies on colour, position or gestures (#171). */
object AccessibilityText {

    /** Read before a message's text: who sent it, when, and anything only an icon shows. */
    fun message(
        context: Context, sender: String?, time: String, isMe: Boolean,
        failed: Boolean = false, sending: Boolean = false, starred: Boolean = false
    ): String = listOfNotNull(
        if (isMe) context.getString(R.string.a11y_message_you) else sender,
        time,
        context.getString(R.string.a11y_message_failed).takeIf { failed },
        context.getString(R.string.a11y_message_sending).takeIf { sending },
        context.getString(R.string.a11y_message_starred).takeIf { starred },
    ).filter { it.isNotBlank() }.joinToString(", ")

    /** An inbox row's state, which the screen shows only as bold text and icons; null when there is none. */
    fun conversationState(context: Context, unreadCount: Int, pinned: Boolean, scheduled: Boolean): String? = listOfNotNull(
        context.resources.getQuantityString(R.plurals.a11y_conversation_unread, unreadCount, unreadCount).takeIf { unreadCount > 0 },
        context.getString(R.string.a11y_conversation_pinned).takeIf { pinned },
        context.getString(R.string.a11y_conversation_scheduled).takeIf { scheduled },
    ).joinToString(", ").ifEmpty { null }

    /** The swipe actions set in Settings, each with its swipe direction, once each (both sides can be the same). */
    fun swipeActions(right: Int, left: Int): List<Pair<Int, Int>> =
        listOf(right to ItemTouchHelper.RIGHT, left to ItemTouchHelper.LEFT)
            .filter { (action, _) -> action != Preferences.SWIPE_ACTION_NONE }
            .distinctBy { (action, _) -> action }
}
