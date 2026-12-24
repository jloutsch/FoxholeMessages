package dev.octoshrimpy.quik.feature.main

import android.content.Context
import dev.octoshrimpy.quik.R
import dev.octoshrimpy.quik.util.Preferences.Companion.SWIPE_ACTION_NONE

/** Wording for the inbox tips (#223) */
object TipText {

    /**
     * What the swipes do, from Settings → Swipe actions. Not called when both are off (FeatureTips skips the tip).
     * Null when a set action has no label in this language (most translations lack Speak): no tip, rather than a crash.
     */
    fun swipes(context: Context, right: Int, left: Int): String? {
        val labels = context.resources.getStringArray(R.array.settings_swipe_actions)
        val locale = context.resources.configuration.locales[0]
        if (listOf(right, left).any { it != SWIPE_ACTION_NONE && labels.getOrNull(it) == null }) return null
        fun label(action: Int) = labels[action].lowercase(locale)
        return when {
            left == SWIPE_ACTION_NONE -> context.getString(R.string.tip_message_swipes_right, label(right))
            right == SWIPE_ACTION_NONE -> context.getString(R.string.tip_message_swipes_left, label(left))
            right == left -> context.getString(R.string.tip_message_swipes_same, label(right))
            else -> context.getString(R.string.tip_message_swipes_both, label(right), label(left))
        }
    }
}
