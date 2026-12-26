package dev.octoshrimpy.quik.feature.main

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import dev.octoshrimpy.quik.R
import dev.octoshrimpy.quik.util.Preferences.Companion.SWIPE_ACTION_NONE
import java.util.Locale

/** Wording for the inbox tips (#223) */
object TipText {

    /**
     * What the swipes do, from Settings → Swipe actions. Not called when both are off (FeatureTips skips the tip).
     * Null when a set action has no label, rather than a crash.
     */
    fun swipes(context: Context, right: Int, left: Int): String? {
        val resources = sentenceLanguage(context)
        val labels = resources.getStringArray(R.array.settings_swipe_actions)
        if (listOf(right, left).any { it != SWIPE_ACTION_NONE && labels.getOrNull(it) == null }) return null
        val locale = resources.configuration.locales[0]
        fun label(action: Int) = labels[action].lowercase(locale)
        return when {
            left == SWIPE_ACTION_NONE -> resources.getString(R.string.tip_message_swipes_right, label(right))
            right == SWIPE_ACTION_NONE -> resources.getString(R.string.tip_message_swipes_left, label(left))
            right == left -> resources.getString(R.string.tip_message_swipes_same, label(right))
            else -> resources.getString(R.string.tip_message_swipes_both, label(right), label(left))
        }
    }

    /**
     * The phone's language once the tips are translated into it; English until then, so the action names (which
     * most languages translate) match the English sentence around them.
     */
    // English is the unqualified values/ folder, which every install has, even when Play splits out the languages
    @SuppressLint("AppBundleLocaleChanges")
    private fun sentenceLanguage(context: Context): Resources {
        val english = context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { setLocale(Locale.ENGLISH) }
        ).resources
        val translated = context.getString(R.string.tip_message_swipes_both) != english.getString(R.string.tip_message_swipes_both)
        return if (translated) context.resources else english
    }
}
