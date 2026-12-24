package dev.octoshrimpy.quik.feature.compose

import android.app.Activity
import android.view.ContextThemeWrapper
import android.view.View
import dev.octoshrimpy.quik.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReactionPopupTest {

    // The Select text button is an icon (T with a cursor); a long-press names it for anyone unsure what it does
    @Test
    fun selectTextButtonHasATooltip() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val anchor = View(activity)
        activity.setContentView(anchor)

        ReactionPopup(ContextThemeWrapper(activity, R.style.AppTheme)).show(
            anchor, alignEnd = false, showSave = false, showSelectText = true,
            onEmoji = {}, onMore = {}, onSave = {}, onSelectText = {},
        )

        val content = shadowOf(activity.application).latestPopupWindow.contentView
        assertEquals("Select text", content.findViewById<View>(R.id.selectText).tooltipText)
    }
}
