package dev.octoshrimpy.quik.util

import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import dev.octoshrimpy.quik.model.Message
import dev.octoshrimpy.quik.model.MmsPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which messages get the reaction row on long-press (fork issue #162). */
class ReactionEligibilityTest {

    private fun sms(body: String = "hi", box: Int = Sms.MESSAGE_TYPE_SENT) =
        Message().apply { type = "sms"; this.body = body; boxId = box }

    private fun mms(vararg partTypes: String, box: Int = Mms.MESSAGE_BOX_INBOX) = Message().apply {
        type = "mms"; boxId = box; messageType = 132
        parts = partTypes.map { t -> MmsPart().apply { type = t; text = if (t == "text/plain") "hello" else null } }
    }

    private fun can(m: Message, recipients: Int = 1, asGroup: Boolean = true) =
        ReactionEligibility.canReact(m, recipients, asGroup)

    @Test fun sentTextCanBeReactedTo() = assertTrue(can(sms()))
    @Test fun receivedPictureOnlyCanBeReactedTo() = assertTrue(can(mms("application/smil", "image/jpeg")))
    @Test fun groupSentAsGroupCanBeReactedTo() = assertTrue(can(sms(), recipients = 3, asGroup = true))

    @Test fun groupNotSentAsGroupCannot() = assertFalse(can(sms(), recipients = 3, asGroup = false))
    @Test fun reactionCannot() = assertFalse(can(sms().apply { isEmojiReaction = true }))
    @Test fun sendingCannot() = assertFalse(can(sms(box = Sms.MESSAGE_TYPE_OUTBOX)))
    @Test fun failedCannot() = assertFalse(can(sms(box = Sms.MESSAGE_TYPE_FAILED)))
    @Test fun notDownloadedMmsCannot() = assertFalse(can(mms("image/jpeg").apply { messageType = 130 }))
    @Test fun trashedCannot() = assertFalse(can(sms().apply { deletedAt = 1L }))
    @Test fun blankTextCannot() = assertFalse(can(sms(body = "  ")))
    @Test fun layoutOnlyMmsCannot() = assertFalse(can(mms("application/smil")))

    @Test
    fun attachmentTypeSkipsLayoutAndText() {
        assertEquals("image/jpeg", ReactionEligibility.attachmentType(mms("application/smil", "text/plain", "image/jpeg")))
        assertNull(ReactionEligibility.attachmentType(mms("application/smil", "text/plain")))
        assertNull(ReactionEligibility.attachmentType(sms()))
    }
}
