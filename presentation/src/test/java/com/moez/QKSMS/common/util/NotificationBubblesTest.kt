package dev.octoshrimpy.quik.common.util

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A bubble only appears if the notification carries bubble metadata, and it disappears if the
 * notification is cancelled while it is open (opening it marks the thread read). Neither failure
 * raises an error. Building NotificationManagerImpl needs ten dependencies, so this reads the source
 * for the wiring; what clearing does is tested for real in BubblesTest (fork issues #165, #187).
 */
class NotificationBubblesTest {

    private val source = File("src/main/java/com/moez/QKSMS/common/util/NotificationManagerImpl.kt").readText()
    private val update = source.substringAfter("override fun update(").substringBefore("\n    }\n")

    @Test
    fun bubbleMetadataIsSetOnlyWhenOnAndSupported() {
        val guard = "if (prefs.bubbles.get() && Bubbles.supported()"
        val call = "setBubbleMetadata(Bubbles.metadata("
        assertTrue("update must set bubble metadata", update.contains(call))
        assertTrue("update must guard the bubble metadata", update.contains(guard))
        assertTrue("bubble metadata must come after the setting/support guard",
            update.indexOf(guard) < update.indexOf(call))
    }

    @Test
    fun nothingUnreadClearsThroughBubblesSoAnOpenBubbleStays() {
        val empty = update.substringAfter("if (messages.isEmpty()) {").substringBefore("}")
        assertTrue(empty.contains("Bubbles.clearThread(context, notificationManager, threadId)"))
        assertTrue("must not cancel directly", !empty.contains("notificationManager.cancel("))
    }
}
