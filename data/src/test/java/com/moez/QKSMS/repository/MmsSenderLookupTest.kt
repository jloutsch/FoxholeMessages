package dev.octoshrimpy.quik.repository

import dev.octoshrimpy.quik.model.Message
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The full sync looks up picture messages' senders several at a time (fillMmsAddresses). */
class MmsSenderLookupTest {

    private fun sms(id: Long) = Message().apply { type = Message.TYPE_SMS; contentId = id; address = "sms$id" }
    private fun mms(id: Long) = Message().apply { type = Message.TYPE_MMS; contentId = id }

    @Test
    fun fillsPictureMessageSendersAndKeepsOrder() {
        val messages = listOf(mms(1), sms(2), mms(3))

        val result = fillMmsAddresses(messages, parallel = 4) { id -> "from$id" }

        assertEquals(listOf(1L, 2L, 3L), result.map { it.contentId })
        assertEquals(listOf("from1", "sms2", "from3"), result.map { it.address })
    }

    @Test
    fun dropsOnlyTheMessageWhoseLookupFails() {
        // As before: reading a message that throws leaves just that message out of the sync
        val result = fillMmsAddresses(listOf(mms(1), mms(2), sms(3)), parallel = 4) { id ->
            if (id == 2L) throw IllegalStateException("provider") else "from$id"
        }

        assertEquals(listOf(1L, 3L), result.map { it.contentId })
    }

    @Test
    fun looksUpSeveralAtOnce() {
        // Each lookup waits for the other: one at a time, both would time out and be dropped
        val bothStarted = CountDownLatch(2)
        val result = fillMmsAddresses(listOf(mms(1), mms(2)), parallel = 2) { id ->
            bothStarted.countDown()
            check(bothStarted.await(5, TimeUnit.SECONDS)) { "ran one at a time" }
            "from$id"
        }

        assertEquals(2, result.size)
    }
}
