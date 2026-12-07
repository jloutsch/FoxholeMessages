package dev.octoshrimpy.quik.repository

import android.provider.Telephony.Sms
import androidx.test.core.app.ApplicationProvider
import com.squareup.moshi.Moshi
import dev.octoshrimpy.quik.db.Relations
import dev.octoshrimpy.quik.db.inMemoryDatabase
import dev.octoshrimpy.quik.db.message
import dev.octoshrimpy.quik.manager.KeyManagerImpl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The full reparse (every full sync and restore) reads each conversation's messages once and reuses
 * them for its other reactions; each reaction must still land on a message in its own conversation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReparseReactionsTest {

    private val db = inMemoryDatabase()
    private val repo = EmojiReactionRepositoryImpl(
        ApplicationProvider.getApplicationContext(), KeyManagerImpl(db), Moshi.Builder().build(), db, Relations(db)
    )

    @After fun close() = db.close()

    private fun save(id: Long, threadId: Long, body: String) = db.messageDao().upsert(
        message(id, threadId = threadId, body = body).apply { boxId = Sms.MESSAGE_TYPE_INBOX; address = "555$threadId" }
    )

    private fun reactionMessagesOn(targetId: Long) =
        db.emojiReactionDao().forTargets(listOf(targetId)).map { it.reactionMessageId }

    @Test
    fun eachReactionLandsInItsOwnConversation() {
        save(1, threadId = 1, body = "ok")
        save(2, threadId = 2, body = "ok")
        save(3, threadId = 1, body = "Liked “ok”")
        save(4, threadId = 2, body = "Liked “ok”")
        save(5, threadId = 1, body = "fine")
        save(6, threadId = 1, body = "Loved “fine”")

        repo.deleteAndReparseAllEmojiReactions(onProgress = {})

        assertEquals(listOf(3L), reactionMessagesOn(1))
        assertEquals(listOf(4L), reactionMessagesOn(2))
        assertEquals(listOf(6L), reactionMessagesOn(5))
    }
}
