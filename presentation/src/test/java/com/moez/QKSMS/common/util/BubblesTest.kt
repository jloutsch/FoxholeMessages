package dev.octoshrimpy.quik.common.util

import android.app.Notification
import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import dev.octoshrimpy.quik.util.PreferenceStore
import dev.octoshrimpy.quik.util.Preferences
import dev.octoshrimpy.quik.feature.compose.BubbleActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BubblesTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val raw: SharedPreferences = context.getSharedPreferences("${context.packageName}_preferences", Context.MODE_PRIVATE)
    private fun prefs() = Preferences(context, PreferenceStore(raw), raw)

    @Test fun bubblesAreOffByDefault() = assertFalse(prefs().bubbles.get())

    @Test fun bubblesNeedAndroid11() {
        assertFalse(Bubbles.supported(29))
        assertTrue(Bubbles.supported(30))
    }

    @Test fun keepsANotificationShownAsABubble() =
        assertTrue(Bubbles.keepNotification(bubblesOn = true, activeFlags = Notification.FLAG_BUBBLE))

    @Test fun cancelsWhenNotABubble() {
        assertFalse(Bubbles.keepNotification(true, 0))
        assertFalse(Bubbles.keepNotification(true, null))
    }

    @Test fun cancelsWhenTheSettingIsOff() =
        assertFalse(Bubbles.keepNotification(false, Notification.FLAG_BUBBLE))

    @Test fun metadataOpensTheBubbleScreenForTheThread() {
        val m = Bubbles.metadata(context, 42L)
        assertFalse(m.autoExpandBubble)
        assertFalse(m.isNotificationSuppressed)
        assertEquals(600, m.desiredHeight)
        val intent = shadowOf(m.intent).savedIntent
        assertEquals(BubbleActivity::class.java.name, intent.component?.className)
        assertEquals(42L, intent.getLongExtra("threadId", 0))
    }
}
