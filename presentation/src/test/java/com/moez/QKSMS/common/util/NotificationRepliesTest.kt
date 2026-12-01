package dev.octoshrimpy.quik.common.util

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Android and Wear OS (e.g. a Galaxy Watch) only offer suggested replies on a message notification
 * when its reply action allows them (fork issue #169). Nothing fails if the flag is missing; the
 * suggestions just never appear, so this reads the source.
 */
class NotificationRepliesTest {

    private val source = File("src/main/java/com/moez/QKSMS/common/util/NotificationManagerImpl.kt").readText()

    @Test
    fun replyActionAllowsSuggestedReplies() {
        val replyAction = source.substringAfter("fun getReplyAction(").substringBefore("\n    }\n")
        assertTrue("the reply action must call setAllowGeneratedReplies(true)",
            replyAction.contains(".setAllowGeneratedReplies(true)"))
    }
}
