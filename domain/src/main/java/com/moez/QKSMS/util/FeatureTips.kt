package dev.octoshrimpy.quik.util

import dev.octoshrimpy.quik.util.Preferences.Companion.SWIPE_ACTION_NONE

/** A one-time tip for a feature that's hard to find (#223). [id] is what `Preferences.tipsSeen` stores. */
enum class FeatureTip(val id: String) {
    MESSAGE_LONG_PRESS("message_long_press"),
    INBOX_TABS("inbox_tabs"),
    INBOX_SWIPES("inbox_swipes"),
}

/** Which tip a screen shows, if any: each once, one at a time. */
object FeatureTips {

    /**
     * [canReply] is false for no-reply senders, where the message box is hidden and the card would cover its notice.
     * [cramped] (landscape with the keyboard open) hides it until there's room again.
     */
    fun forConversation(
        seen: Set<String>, hasMessages: Boolean, editing: Boolean, selecting: Boolean, inBubble: Boolean,
        canReply: Boolean, cramped: Boolean,
    ): FeatureTip? = FeatureTip.MESSAGE_LONG_PRESS
        .takeIf { it.id !in seen && hasMessages && !editing && !selecting && !inBubble && canReply && !cramped }

    /**
     * The tabs tip first; the swipe tip on a later visit ([closedThisVisit] is true once a tip was closed on this
     * visit), and not when both swipes are off. Nothing while the permission/default-SMS hint shows.
     */
    fun forInbox(
        seen: Set<String>, onInbox: Boolean, hintShowing: Boolean, selecting: Boolean, closedThisVisit: Boolean,
        swipeRight: Int, swipeLeft: Int,
    ): FeatureTip? = when {
        !onInbox || hintShowing || selecting -> null
        FeatureTip.INBOX_TABS.id !in seen -> FeatureTip.INBOX_TABS
        FeatureTip.INBOX_SWIPES.id in seen || closedThisVisit -> null
        swipeRight == SWIPE_ACTION_NONE && swipeLeft == SWIPE_ACTION_NONE -> null
        else -> FeatureTip.INBOX_SWIPES
    }

    fun seen(seen: Set<String>, tip: FeatureTip): Set<String> = seen + tip.id
}
