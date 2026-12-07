package dev.octoshrimpy.quik.common.util

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import dev.octoshrimpy.quik.R
import dev.octoshrimpy.quik.util.PreferenceStore
import dev.octoshrimpy.quik.util.Preferences
import dev.octoshrimpy.quik.feature.compose.BubbleActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    // Android starts every app at "None" and then ignores its bubble requests without a word; One UI
    // doesn't even list the setting on the app's notification page (#180)
    @Test fun blockedWhenAndroidAllowsNoBubbles() =
        assertTrue(Bubbles.blockedByAndroid(sdk = 31, bubblePreference = NotificationManager.BUBBLE_PREFERENCE_NONE))

    @Test fun notBlockedWhenAndroidAllowsAllOrSelected() {
        assertFalse(Bubbles.blockedByAndroid(sdk = 31, bubblePreference = NotificationManager.BUBBLE_PREFERENCE_ALL))
        assertFalse(Bubbles.blockedByAndroid(sdk = 31, bubblePreference = NotificationManager.BUBBLE_PREFERENCE_SELECTED))
    }

    @Test fun neverBlockedBelowAndroid11() =
        assertFalse(Bubbles.blockedByAndroid(sdk = 29, bubblePreference = NotificationManager.BUBBLE_PREFERENCE_NONE))

    @Test fun keepsANotificationShownAsABubble() =
        assertTrue(Bubbles.keepNotification(Notification.FLAG_BUBBLE))

    @Test fun cancelsWhenNotABubble() {
        assertFalse(Bubbles.keepNotification(0))
        assertFalse(Bubbles.keepNotification(null))
    }

    @Test fun quietBubbleHidesTheNotificationButKeepsTheBubble() {
        val shown = androidx.core.app.NotificationCompat.Builder(context, "c")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setBubbleMetadata(Bubbles.metadata(context, 42L))
            .build()
        val quiet = Bubbles.quietBubble(context, shown)!!
        val m = quiet.bubbleMetadata!!
        assertTrue(m.isNotificationSuppressed)
        assertFalse(m.autoExpandBubble)
        assertEquals(600, m.desiredHeight)
        assertEquals(shown.bubbleMetadata!!.intent, m.intent)
        assertTrue(quiet.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
    }

    @Test fun quietBubbleDoesNothingWithoutBubbleMetadata() {
        val plain = androidx.core.app.NotificationCompat.Builder(context, "c").setSmallIcon(R.mipmap.ic_launcher).build()
        assertNull(Bubbles.quietBubble(context, plain))
    }

    @Test fun metadataOpensTheBubbleScreenForTheThread() {
        val m = Bubbles.metadata(context, 42L)
        assertFalse(m.autoExpandBubble)
        assertFalse(m.isNotificationSuppressed)
        assertEquals(600, m.desiredHeight)
        val intent = shadowOf(m.intent).savedIntent
        assertEquals(BubbleActivity::class.java.name, intent.component?.className)
        assertEquals(42L, intent.getLongExtra("threadId", 0))
    }

    private val manager = context.getSystemService(NotificationManager::class.java)

    private fun post(id: Int, bubble: Boolean) {
        val builder = androidx.core.app.NotificationCompat.Builder(context, "c").setSmallIcon(R.mipmap.ic_launcher)
        if (bubble) builder.setBubbleMetadata(Bubbles.metadata(context, 42L))
        val n = builder.build()
        // Android sets this flag when it shows the notification as a bubble
        if (bubble) n.flags = n.flags or Notification.FLAG_BUBBLE
        manager.notify(id, n)
    }

    private fun shown(id: Int) = manager.activeNotifications.firstOrNull { it.id == id }?.notification

    // Opening a bubble marks the thread read; cancelling its notification then would close the bubble
    @Test fun clearingAThreadKeepsItsOpenBubbleButHidesTheNotification() {
        post(42, bubble = true)
        Bubbles.clearThread(context, manager, 42L)
        val kept = shown(42)
        assertTrue("the bubble's notification must stay", kept != null)
        assertTrue(kept!!.bubbleMetadata!!.isNotificationSuppressed)
    }

    @Test fun clearingAThreadCancelsAPlainNotification() {
        post(42, bubble = false)
        Bubbles.clearThread(context, manager, 42L)
        assertNull(shown(42))
    }

    // The thread's "Show as bubble" button (#184)
    @Test fun buttonNeedsBubblesOnAndAndroid11() {
        assertTrue(Bubbles.offerButton(sdk = 30, bubblesOn = true))
        assertFalse(Bubbles.offerButton(sdk = 30, bubblesOn = false))
        assertFalse(Bubbles.offerButton(sdk = 29, bubblesOn = true))
    }

    @Test fun openingMetadataExpandsTheBubbleWithoutANotification() {
        val m = Bubbles.metadata(context, 42L, open = true)
        assertTrue(m.autoExpandBubble)
        assertTrue(m.isNotificationSuppressed)
    }

    private fun notification(bubbled: Boolean) =
        androidx.core.app.NotificationCompat.Builder(context, "c").setSmallIcon(R.mipmap.ic_launcher).build()
            .apply { if (bubbled) flags = flags or Notification.FLAG_BUBBLE }

    @Test fun postingABubbleAndroidShowsKeepsIt() {
        assertTrue(Bubbles.postAndConfirm(manager, 42, notification(bubbled = true)) {})
        assertTrue(shown(42) != null)
    }

    // Android drops a bubble it won't show without a word ("Selected" and not this conversation), and
    // the hidden notification would then sit in the shade
    @Test fun postingABubbleAndroidRefusesRemovesItsNotification() {
        var waits = 0
        assertFalse(Bubbles.postAndConfirm(manager, 42, notification(bubbled = false)) { waits++ })
        assertNull(shown(42))
        assertTrue("gives Android time to decide", waits > 0)
    }

    @Test fun clearingAThreadCancelsItsFailedSendNotificationEvenWithABubble() {
        post(42, bubble = true)
        post(42 + 100000, bubble = false)
        Bubbles.clearThread(context, manager, 42L)
        assertNull(shown(42 + 100000))
    }
}
