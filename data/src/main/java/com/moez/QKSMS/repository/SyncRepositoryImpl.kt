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

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import dev.octoshrimpy.quik.worker.ClassifyExistingMessagesWorker
import android.net.Uri
import android.provider.Telephony
import dev.octoshrimpy.quik.util.PreferenceStore
import dev.octoshrimpy.quik.extensions.forEach
import dev.octoshrimpy.quik.extensions.map
import dev.octoshrimpy.quik.manager.KeyManager
import dev.octoshrimpy.quik.mapper.CursorToContact
import dev.octoshrimpy.quik.mapper.CursorToContactGroup
import dev.octoshrimpy.quik.mapper.CursorToContactGroupMember
import dev.octoshrimpy.quik.mapper.CursorToConversation
import dev.octoshrimpy.quik.mapper.CursorToMessage
import dev.octoshrimpy.quik.mapper.CursorToPart
import dev.octoshrimpy.quik.mapper.CursorToRecipient
import dev.octoshrimpy.quik.model.Contact
import dev.octoshrimpy.quik.model.ContactGroup
import dev.octoshrimpy.quik.model.Conversation
import dev.octoshrimpy.quik.model.Message
import dev.octoshrimpy.quik.model.MmsPart
import dev.octoshrimpy.quik.model.PhoneNumber
import dev.octoshrimpy.quik.model.Recipient
import dev.octoshrimpy.quik.model.SyncLog
import dev.octoshrimpy.quik.interactor.DeduplicateMessages
import dev.octoshrimpy.quik.util.PhoneNumberUtils
import dev.octoshrimpy.quik.util.tryOrNull
import dev.octoshrimpy.quik.db.FoxholeDatabase
import dev.octoshrimpy.quik.db.Relations
import dev.octoshrimpy.quik.db.entity.ContactGroupMember
import timber.log.Timber
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

@Singleton
class SyncRepositoryImpl @Inject constructor(
    private val context: Context,
    private val contentResolver: ContentResolver,
    private val conversationRepo: ConversationRepository,
    private val cursorToConversation: CursorToConversation,
    private val cursorToMessage: CursorToMessage,
    private val cursorToPart: CursorToPart,
    private val cursorToRecipient: CursorToRecipient,
    private val cursorToContact: CursorToContact,
    private val cursorToContactGroup: CursorToContactGroup,
    private val cursorToContactGroupMember: CursorToContactGroupMember,
    private val keys: KeyManager,
    private val phoneNumberUtils: PhoneNumberUtils,
    private val messageRepo: Provider<MessageRepository>,
    private val rxPrefs: PreferenceStore,
    // The implementation, not the interface: these call its database-level methods
    private val reactions: EmojiReactionRepositoryImpl,
    private val database: FoxholeDatabase,
    private val relations: Relations,
) : SyncRepository {

    override val syncProgress = MutableStateFlow<SyncRepository.SyncProgress>(SyncRepository.SyncProgress.Idle)

    // Lives as long as the app (a singleton); the background sync runs in it
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val messageDao get() = database.messageDao()
    private val conversationDao get() = database.conversationDao()
    private val contactDao get() = database.contactDao()

    // Fire and forget: runs once in the background for the app's lifetime, nothing to cancel
    override fun syncMessages() {
        // If the sync is already running, don't try to do another one
        if (syncProgress.value is SyncRepository.SyncProgress.Running) return

        scope.launch {
            try {
                syncMessagesNow()
            } catch (e: Exception) {
                Timber.e(e, "syncMessages Failed")
            }
        }
    }

    /** The full sync, on the calling thread (not the main thread); throws if it fails. */
    // the dedupe below is fire and forget, like the sync itself
    private fun syncMessagesNow() {
        val oldBlockedSenders = rxPrefs.getStringSet("pref_key_blocked_senders")

        syncProgress.tryEmit(SyncRepository.SyncProgress.Running(0, 0, true))
        try {
            database.runInTransaction { rebuildFromProvider(oldBlockedSenders.get()) }
        } catch (e: Exception) {
            // The rebuild reset the id counter to 0, but its rollback brought the old rows back:
            // without this, later saves would reuse their ids and overwrite them
            keys.forget()
            throw e
        } finally {
            syncProgress.tryEmit(SyncRepository.SyncProgress.Idle)
        }
        oldBlockedSenders.delete()

        // Only once the sync has committed, so the dedupe's own writes see the new rows
        if (rxPrefs.getBoolean("autoDeduplicateMessages").get()) {
            // Runs on its own, as before: the sync doesn't wait for it
            val deduplicate = DeduplicateMessages(messageRepo.get(), conversationRepo)
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    when (val result = deduplicate.perform(Unit)) {
                        is MessageRepository.DeduplicationResult.NoDuplicates -> Timber.i("No duplicate messages found.")
                        is MessageRepository.DeduplicationResult.Success ->
                            Timber.i("Moved ${result.trashedCount} duplicate messages to Trash")
                        is MessageRepository.DeduplicationResult.Failure -> Timber.e(result.error, "Deduplication failed")
                    }
                } catch (e: Exception) {
                    Timber.e(e, "Deduplication failed")
                }
            }
        }

        // A full sync imports messages that have no category yet (every message, on a
        // fresh install or after clearing data). Sort them now instead of leaving them all
        // in Personal until the user finds "Sort existing messages". Only unsorted messages
        // are touched, unless the sorting rules changed (see MessageCategoryBackfill).
        if (rxPrefs.getBoolean("fh_autoSortEnabled", true).get()) {
            ClassifyExistingMessagesWorker.trigger(context)
        }
    }

    /** Replaces the messages, conversations, recipients and contacts with the provider's. Call inside a transaction. */
    private fun rebuildFromProvider(oldBlockedSenders: Set<String>) {
        // Where the time goes, logged at the end (like the emoji pass, #72)
        var mark = System.nanoTime()
        fun lap(): Long = System.nanoTime().let { now -> ((now - mark) / 1_000_000).also { mark = now } }

        // What only this app knows about each conversation (archived, pinned, drafts, ...). The
        // rebuild re-creates every conversation from the system provider, which doesn't have them.
        val persistedConversations = conversationDao.all()
            .associate { conversation -> conversation.id to AppOnlyConversationFields.of(conversation) }
            .toMutableMap()

        // Message fields only this app keeps (Trash, stars, sorting, OTP tags), carried across by
        // provider identity or they're wiped by every full sync.
        val persistedMessages = messageDao.all()
            .filter { message ->
                message.contentId != 0L &&
                    (message.deletedAt != null || message.isStarred || message.category != null || message.isOtp)
            }
            .associate { message -> AppOnlyMessageFields.key(message) to AppOnlyMessageFields.of(message) }

        // Read before the old numbers are cleared: it keeps each number's "default" choice
        val contacts = getContacts()

        removeOldMessages()

        keys.reset()

        val partsCursor = cursorToPart.getPartsCursor()
        val messageCursor = cursorToMessage.getMessagesCursor()
        val conversationCursor = cursorToConversation.getConversationsCursor()
        val recipientCursor = cursorToRecipient.getRecipientCursor()

        val max = (partsCursor?.count ?: 0) +
                (messageCursor?.count ?: 0) +
                (conversationCursor?.count ?: 0) +
                (recipientCursor?.count ?: 0)

        var progress = 0
        val setupMs = lap()

        // Sync message parts. They link to their message by MmsPart.messageId (the provider's id).
        partsCursor?.use {
            val batch = ArrayList<MmsPart>(BATCH)
            partsCursor.forEach { _ ->
                tryOrNull {
                    batch += cursorToPart.map(partsCursor)
                    progress++
                }
                if (batch.size == BATCH) { database.mmsPartDao().upsert(batch); batch.clear() }
            }
            database.mmsPartDao().upsert(batch)
        }
        val partsMs = lap()

        // Sync messages. A picture message's sender is a provider query of its own, so those are
        // looked up several at a time for each batch.
        var mmsCount = 0
        var senderNs = 0L
        fun saveMessages(batch: List<Message>) {
            val start = System.nanoTime()
            val messages = fillMmsAddresses(batch, MMS_SENDER_LOOKUPS, cursorToMessage::mmsAddress)
            senderNs += System.nanoTime() - start
            messageDao.upsert(messages)
        }
        messageCursor?.use {
            val messageColumns = CursorToMessage.MessageColumns(messageCursor)
            val batch = ArrayList<Message>(BATCH)
            messageCursor.forEach { cursor ->
                tryOrNull {
                    syncProgress.tryEmit(SyncRepository.SyncProgress.Running(max, ++progress, false))
                    batch += cursorToMessage.mapWithoutMmsAddress(Pair(cursor, messageColumns)).apply {
                        if (isMms()) mmsCount++
                        persistedMessages[AppOnlyMessageFields.key(this)]?.applyTo(this)
                    }
                }
                if (batch.size == BATCH) { saveMessages(batch); batch.clear() }
            }
            saveMessages(batch)
        }
        val messagesMs = lap()

        // Migrate blocked conversations from 2.7.3
        oldBlockedSenders
            .map { threadIdString -> threadIdString.toLong() }
            .filter { threadId -> !persistedConversations.contains(threadId) }
            .forEach { threadId ->
                persistedConversations[threadId] = AppOnlyConversationFields.of(Conversation(id = threadId, blocked = true))
            }

        // Sync conversations
        conversationCursor?.use {
            conversationCursor.forEach { cursor ->
                tryOrNull {
                    syncProgress.tryEmit(SyncRepository.SyncProgress.Running(max, ++progress, false))
                    val conversation = cursorToConversation.map(cursor).apply {
                        persistedConversations[id]?.applyTo(this)
                        // Trashed messages are kept above, so skip them here: otherwise a
                        // conversation deleted to Trash would come back with a trashed snippet.
                        lastMessageId = messageDao.latestVisible(id)?.id
                    }
                    relations.saveConversation(conversation)
                }
            }
        }
        val conversationsMs = lap()

        // Sync recipients
        saveContacts(contacts)
        recipientCursor?.use {
            recipientCursor.forEach { cursor ->
                tryOrNull {
                    syncProgress.tryEmit(SyncRepository.SyncProgress.Running(max, ++progress, false))
                    val rec = cursorToRecipient.map(cursor).apply {
                        contact = contacts.firstOrNull { c ->
                            c.numbers.any { num -> phoneNumberUtils.compare(address, num.address) }
                        }
                    }
                    relations.saveRecipients(listOf(rec))
                }
            }
        }
        val recipientsMs = lap()

        syncProgress.tryEmit(SyncRepository.SyncProgress.ParsingEmojis(0, 0, true))

        // Now that we have all the messages, we can scan for emoji reactions
        reactions.deleteAndReparseAllEmojiReactions(onProgress = { syncProgress.value = it })
        val emojiMs = lap()

        database.syncLogDao().insert(SyncLog())
        Timber.i(
            "Full sync: setup ${setupMs}ms, parts ${partsMs}ms, messages ${messagesMs}ms " +
                "(senders of $mmsCount MMS ${senderNs / 1_000_000}ms), " +
                "conversations ${conversationsMs}ms, recipients ${recipientsMs}ms, emoji reactions ${emojiMs}ms"
        )
    }

    override fun syncMessage(uri: Uri, messageId: Long): Message? {

        // If we don't have a valid type, return null
        val type = when {
            uri.toString().contains(Message.TYPE_MMS) -> Message.TYPE_MMS
            uri.toString().contains(Message.TYPE_SMS) -> Message.TYPE_SMS
            else -> return null
        }

        // If we don't have a valid id, return null
        val contentId = tryOrNull(false) { ContentUris.parseId(uri) } ?: return null

        // The uri might be something like content://mms/inbox/id
        // The box might change though, so we should just use the mms/id uri
        val stableUri = when (type) {
            Message.TYPE_MMS -> ContentUris.withAppendedId(Telephony.Mms.CONTENT_URI, contentId)
            else -> ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, contentId)
        }

        return contentResolver.query(stableUri, null, null, null, null)?.use { cursor ->

            // If there are no rows, return null. Otherwise, we've moved to the first row
            if (!cursor.moveToFirst()) return null

            val columnsMap = CursorToMessage.MessageColumns(cursor)
            cursorToMessage.map(Pair(cursor, columnsMap)).apply {
                if (isMms()) {
                    parts = cursorToPart.getPartsCursor(contentId)?.map { cursorToPart.map(it) }.orEmpty()
                }

                conversationRepo.getOrCreateConversation(threadId)
                database.runInTransaction {
                    // If the message is already saved, reuse its id and keep what only this app
                    // stores on it (Trash, star, category, code tag); the row is replaced wholesale.
                    // Reactions on it are rows keyed by its id, so reusing the id keeps them.
                    // Looked up inside the write: Android sends this sync for our own inserts too,
                    // so it runs alongside the receive path, and a lookup made earlier missed a row
                    // or tags saved in between (the message was then stored twice, or its tags were
                    // wiped). saveEmojiReaction below writes this object again, so the fields stay on it.
                    (messageDao.getByProviderId(type, contentId)
                        ?: messageDao.get(messageId)?.takeIf { it.contentId == 0L })
                        ?.let { current ->
                            this.id = current.id
                            AppOnlyMessageFields.of(current).applyTo(this)
                        }
                    relations.saveMessage(this)

                    reactions.parseEmojiReaction(getText(false))?.let { parsedReaction ->
                        val targetMessage = reactions.findTargetMessage(this, parsedReaction)
                        reactions.saveEmojiReaction(this, parsedReaction, targetMessage)
                    }
                }
            }
        }
    }

    override fun getLastSyncDate(): Long = database.syncLogDao().lastSyncDate() ?: 0

    override fun syncContacts() {
        // Load all the contacts
        val contacts = getContacts()

        database.runInTransaction {
            val recipients = database.recipientDao().all()

            contactDao.clear()
            contactDao.clearNumbers()
            contactDao.clearGroups()
            contactDao.clearGroupMembers()

            saveContacts(contacts)
            saveContactGroups(getContactGroups(contacts))

            // Update all the recipients with the new contacts
            recipients.forEach { recipient ->
                recipient.contactLookupKey = contacts.find { contact ->
                    contact.numbers.any { phoneNumberUtils.compare(recipient.address, it.address) }
                }?.lookupKey
            }

            database.recipientDao().upsert(recipients)
        }
    }

    private fun saveContacts(contacts: List<Contact>) {
        contactDao.upsert(contacts)
        contactDao.upsertNumbers(contacts.flatMap { contact -> contact.numbers })
    }

    private fun saveContactGroups(groups: List<ContactGroup>) {
        contactDao.upsertGroups(groups)
        contactDao.insertGroupMembers(groups.flatMap { group ->
            group.contacts.map { contact -> ContactGroupMember(group.id, contact.lookupKey) }
        })
    }

    private fun getContacts(): List<Contact> {
        val defaultNumberIds = contactDao.allNumbers().filter { number -> number.isDefault }.map { number -> number.id }

        return cursorToContact.getContactsCursor()
                ?.map { cursor -> cursorToContact.map(cursor) }
                ?.groupBy { contact -> contact.lookupKey }
                ?.map { contacts ->
                    // Sometimes, contacts providers on the phone will create duplicate phone number entries. This
                    // commonly happens with Whatsapp. Let's try to detect these duplicate entries and filter them out
                    val uniqueNumbers = mutableListOf<PhoneNumber>()
                    contacts.value
                            .flatMap { it.numbers }
                            .forEach { number ->
                                number.isDefault = defaultNumberIds.any { id -> id == number.id }
                                val duplicate = uniqueNumbers.find { other ->
                                    phoneNumberUtils.compare(number.address, other.address)
                                }

                                if (duplicate == null) {
                                    uniqueNumbers += number
                                } else if (!duplicate.isDefault && number.isDefault) {
                                    duplicate.isDefault = true
                                }
                            }

                    contacts.value.first().apply { numbers = uniqueNumbers }
                } ?: listOf()
    }

    private fun getContactGroups(contacts: List<Contact>): List<ContactGroup> {
        val groupMembers = cursorToContactGroupMember.getGroupMembersCursor()
                ?.map(cursorToContactGroupMember::map)
                .orEmpty()

        val groups = cursorToContactGroup.getContactGroupsCursor()
                ?.map(cursorToContactGroup::map)
                .orEmpty()

        groups.forEach { group ->
            group.contacts = groupMembers
                    .filter { member -> member.groupId == group.id }
                    .mapNotNull { member -> contacts.find { contact -> contact.lookupKey == member.lookupKey } }
        }

        return groups
    }

    private fun removeOldMessages() {
        contactDao.clear()
        contactDao.clearNumbers()
        contactDao.clearGroups()
        contactDao.clearGroupMembers()
        conversationDao.clear()
        conversationDao.clearAllRecipientLinks()
        messageDao.clear()
        database.mmsPartDao().clear()
        database.recipientDao().clear()
    }

    private companion object {
        const val BATCH = 500
        // Picture message senders looked up at once during a full sync
        const val MMS_SENDER_LOOKUPS = 16
    }

}

/**
 * Message fields that exist only in this app's database, never in the system SMS/MMS provider.
 * Syncing rebuilds Message rows from the provider, so anything here has to be read before the row is
 * replaced and written back onto the new one, or it is silently lost.
 */
internal class AppOnlyMessageFields(
    val deletedAt: Long?,
    val isStarred: Boolean,
    val category: String?,
    val isOtp: Boolean
) {
    fun applyTo(message: Message) {
        message.deletedAt = deletedAt
        message.isStarred = isStarred
        message.category = category
        message.isOtp = isOtp
    }

    companion object {
        fun of(message: Message) =
            AppOnlyMessageFields(message.deletedAt, message.isStarred, message.category, message.isOtp)

        /** Provider identity. Database ids are reassigned by a full sync, so they can't be the key. */
        fun key(message: Message) = "${message.type}:${message.contentId}"
    }
}

/**
 * Conversation fields only this app stores. A full sync rebuilds every conversation from the
 * provider, so these are read first and written back by conversation id (the provider's thread id).
 * Drafts and "send as group" were lost by every sync before this was kept for all conversations.
 */
internal class AppOnlyConversationFields(
    private val archived: Boolean,
    private val blocked: Boolean,
    private val pinned: Boolean,
    private val name: String,
    private val blockingClient: Int?,
    private val blockReason: String?,
    private val categoryOverride: String?,
    private val sendAsGroup: Boolean,
    private val draft: String,
    private val draftDate: Long
) {
    fun applyTo(conversation: Conversation) {
        conversation.archived = archived
        conversation.blocked = blocked
        conversation.pinned = pinned
        conversation.name = name
        conversation.blockingClient = blockingClient
        conversation.blockReason = blockReason
        conversation.categoryOverride = categoryOverride
        conversation.sendAsGroup = sendAsGroup
        conversation.draft = draft
        conversation.draftDate = draftDate
    }

    companion object {
        fun of(c: Conversation) = AppOnlyConversationFields(
            c.archived, c.blocked, c.pinned, c.name, c.blockingClient, c.blockReason,
            c.categoryOverride, c.sendAsGroup, c.draft, c.draftDate
        )
    }
}

/**
 * Fills in each picture message's sender, [parallel] provider queries at a time (about 6 ms each on
 * an S23+; one at a time they were most of a full sync). A message whose lookup throws is left out,
 * as when reading it fails.
 */
internal fun fillMmsAddresses(messages: List<Message>, parallel: Int, lookup: (Long) -> String): List<Message> {
    val pool = Executors.newFixedThreadPool(parallel)
    try {
        val senders = messages.map { message ->
            if (message.isMms()) pool.submit(Callable { lookup(message.contentId) }) else null
        }
        return messages.zip(senders).mapNotNull { (message, sender) ->
            if (sender == null) message else tryOrNull { message.apply { address = sender.get() } }
        }
    } finally {
        pool.shutdown()
    }
}
