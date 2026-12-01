package dev.octoshrimpy.quik.repository

import android.provider.Telephony.Sms
import androidx.test.core.app.ApplicationProvider
import com.squareup.moshi.Moshi
import dev.octoshrimpy.quik.db.Relations
import dev.octoshrimpy.quik.db.inMemoryDatabase
import dev.octoshrimpy.quik.db.message
import dev.octoshrimpy.quik.manager.KeyManagerImpl
import dev.octoshrimpy.quik.model.Message
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Reactions you send (fork issue #162). A sent message records only who it went to, so a reaction
 * you sent used to be filed under the other person's number: it replaced their own reaction on the
 * same message and was credited to them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SentReactionsTest {

    private val db = inMemoryDatabase()
    private val repo = EmojiReactionRepositoryImpl(
        ApplicationProvider.getApplicationContext(), KeyManagerImpl(db), Moshi.Builder().build(), db, Relations(db)
    )

    @After fun close() = db.close()

    private val targetA = message(1, body = "ok").also { db.messageDao().upsert(it) }
    private val targetB = message(2, body = "ok").also { db.messageDao().upsert(it) }

    private fun sent(id: Long, box: Int = Sms.MESSAGE_TYPE_SENT) =
        message(id, body = "Loved “ok”").apply { boxId = box; address = "5551" }.also { db.messageDao().upsert(it) }

    private fun received(id: Long, body: String = "Liked “ok”") =
        message(id, body = body).apply { boxId = Sms.MESSAGE_TYPE_INBOX; address = "5551" }.also { db.messageDao().upsert(it) }

    private fun reactionsOn(target: Message) = db.emojiReactionDao().forTargets(listOf(target.id))
    private fun visible(id: Long) = db.messageDao().thread(1).any { it.id == id }

    @Test
    fun sentReactionIsCreditedToMe() {
        val r = sent(10)
        repo.saveEmojiReaction(r, ParsedEmojiReaction("❤️", "ok"), targetA)
        assertEquals(listOf(EmojiReactionRepository.ME), reactionsOn(targetA).map { it.senderAddress })
    }

    @Test
    fun myReactionDoesNotReplaceTheirs() {
        repo.saveEmojiReaction(received(11), ParsedEmojiReaction("👍", "ok"), targetA)
        repo.saveEmojiReaction(sent(10), ParsedEmojiReaction("❤️", "ok"), targetA)
        assertEquals(setOf("👍", "❤️"), reactionsOn(targetA).map { it.emoji }.toSet())
    }

    @Test
    fun syncKeepsMyExplicitTarget() {
        val r = sent(10)
        repo.saveSentReaction(r.id, targetA.id, "❤️", "ok")
        repo.saveEmojiReaction(db.messageDao().get(r.id)!!, ParsedEmojiReaction("❤️", "ok"), targetB)
        val rows = db.emojiReactionDao().forReactionMessages(listOf(r.id))
        assertEquals(listOf(targetA.id), rows.map { it.targetMessageId })
    }

    @Test
    fun explicitSaveReplacesASyncRow() {
        // Android announces our own insert to the sync, which can parse the reaction first
        val r = sent(10)
        repo.saveEmojiReaction(r, ParsedEmojiReaction("❤️", "ok"), targetB)
        repo.saveSentReaction(r.id, targetA.id, "❤️", "ok")
        val rows = db.emojiReactionDao().forReactionMessages(listOf(r.id))
        assertEquals(listOf(targetA.id), rows.map { it.targetMessageId })
        assertEquals(listOf(EmojiReactionRepository.ME), rows.map { it.senderAddress })
        assertFalse(visible(r.id))
    }

    @Test
    fun failedReactionIsVisible() {
        val r = sent(10)
        repo.saveSentReaction(r.id, targetA.id, "❤️", "ok")
        db.messageDao().update(db.messageDao().get(r.id)!!.apply { boxId = Sms.MESSAGE_TYPE_FAILED })
        repo.unhideFailedReaction(r.id)
        assertTrue(visible(r.id))
        assertTrue(db.emojiReactionDao().forReactionMessages(listOf(r.id)).isEmpty())
    }

    @Test
    fun syncDoesNotRehideAFailedReaction() {
        val r = sent(10)
        repo.saveSentReaction(r.id, targetA.id, "❤️", "ok")
        db.messageDao().update(db.messageDao().get(r.id)!!.apply { boxId = Sms.MESSAGE_TYPE_FAILED })
        repo.unhideFailedReaction(r.id)
        repo.saveEmojiReaction(db.messageDao().get(r.id)!!, ParsedEmojiReaction("❤️", "ok"), targetA)
        assertTrue(visible(r.id))
        assertTrue(db.emojiReactionDao().forReactionMessages(listOf(r.id)).isEmpty())
    }

    @Test
    fun retryThatSucceedsHidesTheReactionAgain() {
        // The retry path (send → mark sent) never goes through the sync, so marking it sent must re-hide it
        val r = sent(10)
        repo.rehideSentReaction(r.id)
        assertFalse(visible(r.id))
        // Both targets say "ok"; matching by text picks the newer one, which is fine here
        assertEquals(listOf(EmojiReactionRepository.ME),
            db.emojiReactionDao().forReactionMessages(listOf(r.id)).map { it.senderAddress })
    }

    @Test
    fun fastFailureBeforeSaveLeavesItVisible() {
        // The send can fail (and be marked failed) before SendReaction records the reaction
        val r = sent(10, Sms.MESSAGE_TYPE_FAILED)
        repo.saveSentReaction(r.id, targetA.id, "❤️", "ok")
        assertTrue(visible(r.id))
        assertTrue(db.emojiReactionDao().forReactionMessages(listOf(r.id)).isEmpty())
    }

    @Test
    fun blankAddressSenderIsNotMe() {
        // Incoming picture messages often have no address; their reactions aren't yours
        val theirs = message(11, body = "Liked “ok”", type = "mms").apply {
            boxId = android.provider.Telephony.Mms.MESSAGE_BOX_INBOX; address = ""
        }.also { db.messageDao().upsert(it) }
        repo.saveSentReaction(sent(10).id, targetA.id, "❤️", "ok")
        repo.saveEmojiReaction(theirs, ParsedEmojiReaction("👍", "ok"), targetA)
        assertEquals(setOf("👍", "❤️"), reactionsOn(targetA).map { it.emoji }.toSet())
        assertEquals(1, reactionsOn(targetA).count { it.senderAddress == EmojiReactionRepository.ME })
    }

    @Test
    fun retrySucceedsHidesItAgain() {
        val r = sent(10, Sms.MESSAGE_TYPE_FAILED)
        db.messageDao().update(db.messageDao().get(r.id)!!.apply { boxId = Sms.MESSAGE_TYPE_SENT })
        repo.saveEmojiReaction(db.messageDao().get(r.id)!!, ParsedEmojiReaction("❤️", "ok"), targetA)
        assertFalse(visible(r.id))
        assertEquals(listOf(EmojiReactionRepository.ME), reactionsOn(targetA).map { it.senderAddress })
    }
}
