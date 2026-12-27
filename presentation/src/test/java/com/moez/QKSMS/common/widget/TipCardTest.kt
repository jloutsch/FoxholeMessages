package dev.octoshrimpy.quik.common.widget

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The one-time tip card (#223), as TalkBack meets it */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TipCardTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val root = FrameLayout(context).apply { visibility = View.GONE }
    private val message = TextView(context)
    private val dismiss = TextView(context)

    @Test
    fun gotItIsAnnouncedAsAButton() {
        TipCard.show(root, message, dismiss, "Long-press a message") {}
        val info = dismiss.createAccessibilityNodeInfo()
        assertEquals(android.widget.Button::class.java.name, info.className)
    }

    // A pane title makes TalkBack announce the card when it appears
    @Test
    fun theCardIsAnnouncedWhenItAppears() {
        TipCard.show(root, message, dismiss, "Long-press a message") {}
        assertEquals("Tip", ViewCompat.getAccessibilityPaneTitle(root))
        assertTrue(root.isShown || root.visibility == View.VISIBLE)
        assertEquals("Long-press a message", message.text.toString())
    }

    @Test
    fun gotItHidesTheCardAfterSaving() {
        var saved = false
        TipCard.show(root, message, dismiss, "x") { saved = true; assertEquals(View.VISIBLE, root.visibility) }
        dismiss.performClick()
        assertTrue(saved)
        assertEquals(View.GONE, root.visibility)
    }
}
