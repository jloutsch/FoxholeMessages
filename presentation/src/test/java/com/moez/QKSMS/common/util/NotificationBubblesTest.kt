package dev.octoshrimpy.quik.common.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A bubble only appears if the notification carries bubble metadata, and it disappears if the
 * notification is cancelled while it is open (opening it marks the thread read). Neither failure
 * raises an error, so this reads the source (fork issue #165).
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
    fun openBubbleKeepsItsNotification() {
        val keep = update.indexOf("Bubbles.keepNotification(")
        val cancel = update.indexOf("notificationManager.cancel(threadId.toInt())")
        assertTrue("update must call Bubbles.keepNotification", keep >= 0)
        assertTrue("update must cancel the notification when nothing is unread", cancel >= 0)
        assertTrue("keepNotification must run before the first cancel", keep < cancel)
    }

    @Test
    fun keepBranchHidesTheShownNotificationBeforeReturning() {
        val keep = update.indexOf("Bubbles.keepNotification(")
        val branch = update.substring(update.lastIndexOf("\n", keep) + 1).substringBefore("notificationManager.cancel(threadId.toInt())")
        assertTrue("keep branch must call hideBubbleNotification before returning",
            branch.indexOf("hideBubbleNotification(") in 0 until branch.indexOf("return"))
    }

    @Test
    fun failedSendNotificationIsCancelledBeforeTheKeepCheck() {
        val failed = update.indexOf("notificationManager.cancel(threadId.toInt() + 100000)")
        val keep = update.indexOf("Bubbles.keepNotification(")
        assertTrue("failed-send cancel must exist", failed >= 0)
        assertTrue("failed-send cancel must run before the keep check", failed < keep)
    }

    @Test
    fun keepsAnOpenBubbleWhateverTheSetting() {
        val keep = update.indexOf("Bubbles.keepNotification(")
        val lineStart = update.lastIndexOf("\n", keep)
        val line = update.substring(lineStart, update.indexOf("\n", keep))
        assertFalse("keepNotification line must not mention prefs.bubbles", line.contains("prefs.bubbles"))
        val before = update.substring(0, keep)
        val guardOpen = before.lastIndexOf("if (prefs.bubbles.get()")
        // not inside the guard block: the guard's block must have closed (its metadata call is later in update)
        assertTrue("keepNotification must come before the setting guard", guardOpen < 0)
    }
}
