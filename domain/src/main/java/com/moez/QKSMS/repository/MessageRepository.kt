/*
 * Copyright (C) 2017 Moez Bhatti <moez.bhatti@gmail.com>
 *
 * This file is part of QKSMS.
 *
 * QKSMS is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * QKSMS is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with QKSMS.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.octoshrimpy.quik.repository

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.Flow
import android.net.Uri
import dev.octoshrimpy.quik.model.Attachment
import dev.octoshrimpy.quik.model.Message
import dev.octoshrimpy.quik.model.MmsPart

interface MessageRepository {
    sealed class DeduplicationProgress {
        object Idle : DeduplicationProgress()
        data class Running(val max: Int, val progress: Int, val indeterminate: Boolean) : DeduplicationProgress()
    }

    sealed class DeduplicationResult {
        /** Duplicates were moved to Trash (recoverable for 30 days), from the given conversations. */
        data class Success(val trashedCount: Int, val threadIds: Set<Long>) : DeduplicationResult()
        object NoDuplicates : DeduplicationResult()
        data class Failure(val error: Throwable) : DeduplicationResult()
    }

    val deduplicationProgress: StateFlow<DeduplicationProgress>

    fun getMessages(threadId: Long, query: String = ""): Flow<List<Message>>

    fun getMessagesSync(threadId: Long, query: String = ""): List<Message>

    fun getMessage(messageId: Long): Message?

    /** The emoji of each of these messages that is a reaction, by message id. */
    fun getReactionEmoji(messageIds: List<Long>): Map<Long, String>

    fun getUnmanagedMessage(messageId: Long): Message?

    fun getMessages(messageIds: Collection<Long>): List<Message>

    fun getMessageForPart(id: Long): Message?

    fun getLastIncomingMessage(threadId: Long): Flow<List<Message>>

    fun getUnreadCount(): Long

    fun getPart(id: Long): MmsPart?

    fun getPartsForConversation(threadId: Long): Flow<List<MmsPart>>

    /**
     * The image/video parts of a single message, oldest id first - i.e. the order the attachments
     * were actually added. Used by the full-screen viewer, which pages through exactly the tapped
     * message's attachments and no further; [getPartsForConversation] spans the whole thread and
     * sorts newest-first, which is right for the Conversation Details grid but would otherwise let
     * the viewer swipe off into unrelated messages, backwards.
     *
     * Takes both ids because the two ways a part links back to its message use different ones, and
     * neither is reliable alone: MmsPart.messageId holds the *provider's* message id (Mms.Part
     * .MSG_ID), which is Message.contentId rather than Message.id, while the parts relationship
     * has been seen coming back empty for a message whose MmsPart row provably existed. Matching
     * on either covers both.
     */
    fun getMediaPartsForMessage(messageId: Long, contentId: Long): List<MmsPart>

    /**
     * Every part of a single message - unlike [getMediaPartsForMessage], which keeps only the
     * image/video ones. Callers deciding what a message *is* need the text and SMIL parts too.
     *
     * Takes both ids for the same reason [getMediaPartsForMessage] does: MmsPart.messageId holds
     * the provider's message id, which is Message.contentId and not Message.id, while the parts
     * relationship has been seen empty for a message whose MmsPart row provably existed. Passing
     * Message.id alone here silently matched nothing.
     */
    fun getPartsForMessage(messageId: Long, contentId: Long): List<MmsPart>

    fun savePart(id: Long): Uri?

    fun getUnreadUnseenMessages(threadId: Long): List<Message>

    fun getUnreadMessages(threadId: Long): List<Message>

    /** Live, for QRF Reply. */
    fun observeUnreadMessages(threadId: Long): Flow<List<Message>>

    fun markAllSeen(): Int

    fun markSeen(threadIds: Collection<Long>): Int

    fun markRead(threadIds: Collection<Long>): Int

    fun markUnread(threadIds: Collection<Long>): Int

    fun markSent(messageId: Long)

    fun markFailed(messageId: Long, resultCode: Int): Boolean

    fun markDelivered(messageId: Long)

    fun markDeliveryFailed(messageId: Long, resultCode: Int)

    fun sendNewMessages(
        subId: Int, toAddresses: Collection<String>, body: String,
        attachments: Collection<Attachment>, sendAsGroup: Boolean, delayMs: Int = 0,
        // A reaction (#162): sent without the signature (after "Loved “…”" it would stop the text
        // being read as a reaction) and saved hidden from the thread from the start
        asReaction: Boolean = false
    ): Collection<Message>

    fun sendMessage(message: Message): Collection<Message>

    fun sendMessage(messageId: Long): Collection<Message>

    fun cancelDelayedSmsAlarm(messageId: Long)

    fun insertReceivedSms(subId: Int, address: String, body: String, sentTime: Long): Message

    fun deleteMessages(messageIds: Collection<Long>)

    fun trashMessages(messageIds: Collection<Long>)

    fun restoreMessages(messageIds: Collection<Long>)

    fun getDeletedMessages(): Flow<List<Message>>

    fun purgeTrash(maxAgeDays: Int)

    fun emptyTrash()

    fun getOldMessageCounts(maxAgeDays: Int): Map<Long, Int>

    fun deleteOldMessages(maxAgeDays: Int)

    fun getOldOtpCounts(maxAgeDays: Int): Map<Long, Int>

    fun deleteOldOtps(maxAgeDays: Int)

    /** Blocking: call off the main thread */
    fun deduplicateMessages(): DeduplicationResult

    fun markAsSendingNow(messageId: Long)

    /**
     * Runs [categorize] over every *received* message that has no category yet (or over every
     * received message, if [includeAlreadyCategorized] - used when the sorting rules change), writing
     * the result back, and returns how many were processed. Messages the user sent are skipped: they
     * take their category from the conversation instead, see [inheritReplyCategories]. Like
     * [tagOtpMessages] this is one pass on a single Realm instance: re-syncing messages clears every
     * category at once, so the pending set is the whole message history and a per-message lookup
     * never finishes.
     */
    fun categorizeUnclassifiedMessages(
        categorize: (address: String, body: String, threadId: Long) -> String,
        includeAlreadyCategorized: Boolean = false,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> }
    ): Int

    /**
     * Gives every message the user sent the category of the most recent *received* message before
     * it in the same conversation (none, if there isn't one yet), and returns how many changed.
     *
     * A conversation's inbox tab follows its latest message, and sent messages were either never
     * categorized (so replying moved a bank or delivery conversation to Personal) or categorized by
     * their own wording (so "I paid $20" moved a friend's conversation to Transactions). Inheriting
     * keeps a conversation in its tab whoever spoke last. Limited to [threadIds] if given.
     */
    fun inheritReplyCategories(threadIds: Collection<Long>? = null): Int

    /**
     * Ids of the conversations (among [threadIds], or all) in which the user has sent at least one
     * message - sent, sending, queued or failed, but not just a draft. Used by sorting to tell a
     * conversation the user takes part in from an unanswered blast.
     */
    fun getThreadIdsWithSentMessages(threadIds: Collection<Long>? = null): Set<Long>

    /**
     * Re-runs [categorize] on the latest received message of each conversation in [threadIds] and
     * stores the result if it changed. Called after the user sends, because replying is itself a
     * sorting signal: an unknown number's conversation moves back to Personal once answered.
     */
    fun recategorizeLatestReceived(
        threadIds: Collection<Long>,
        categorize: (address: String, body: String, threadId: Long) -> String
    )

    /**
     * Runs [isOtp] over the body of every message not already tagged as an OTP, tagging the ones
     * that match, and returns how many were tagged. Done in one pass on a single Realm instance
     * rather than by handing back ids for the caller to re-fetch one at a time - the untagged set
     * is effectively the whole message history, so a per-message lookup never finishes.
     */
    fun tagOtpMessages(isOtp: (String) -> Boolean): Int

    /** Stores what sorting found for a newly received message: its [category] (if any) and whether it holds a code. */
    fun updateReceivedSorting(messageId: Long, category: String?, isOtp: Boolean)

    fun setStarred(messageId: Long, starred: Boolean)

    /**
     * The starred messages themselves, newest first, for the Starred inbox tab. Deliberately
     * messages rather than the conversations holding them: starring is a per-message action, so
     * surfacing the whole thread would defeat the point of it.
     */
    fun getStarredMessages(): Flow<List<Message>>

    /** All starred messages outside Trash, read or not, for the Starred tab's count (#77). */
    fun getStarredCount(): Long
}
