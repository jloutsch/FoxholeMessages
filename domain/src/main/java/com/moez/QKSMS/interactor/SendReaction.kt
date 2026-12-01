package dev.octoshrimpy.quik.interactor

import dev.octoshrimpy.quik.repository.ConversationRepository
import dev.octoshrimpy.quik.repository.EmojiReactionRepository
import dev.octoshrimpy.quik.repository.MessageRepository
import dev.octoshrimpy.quik.util.ReactionEligibility
import dev.octoshrimpy.quik.util.ReactionText
import timber.log.Timber
import javax.inject.Inject

/**
 * Sends a reaction to a message (fork issue #162) as the text iPhones and Google Messages turn into
 * one, then records it against that message so this app shows it as a reaction from you.
 */
class SendReaction @Inject constructor(
    private val messageRepo: MessageRepository,
    private val conversationRepo: ConversationRepository,
    private val reactions: EmojiReactionRepository,
    private val markRead: MarkRead,
) : Interactor<SendReaction.Params>() {

    data class Params(val subId: Int, val threadId: Long, val targetMessageId: Long, val emoji: String)

    /** False when nothing was sent (target or conversation gone, or the send didn't start). */
    override suspend fun perform(params: Params): Boolean {
        val target = messageRepo.getMessage(params.targetMessageId)
        val conversation = conversationRepo.getConversation(params.threadId)
        if (target == null || conversation == null) {
            Timber.w("Reaction not sent: target ${params.targetMessageId} or thread ${params.threadId} not found")
            return false
        }

        // ❤ typed without the emoji-style marker is the same reaction as the row's ❤️
        val emoji = ReactionText.canonical(params.emoji)
        val targetText = target.getText(false)
        val text = ReactionText.build(emoji, targetText, ReactionEligibility.attachmentType(target))
        // The quoted part as sent (possibly cut), which is what the recipient's app will match on
        val quoted = text.substringAfter('“', "").substringBeforeLast('”', "")

        // No delay (one deliberate tap) and no signature (it would stop the text being read as a reaction)
        val sent = messageRepo.sendNewMessages(
            params.subId, conversation.recipients.map { it.address }, text, listOf(),
            sendAsGroup = true, delayMs = 0, signature = false
        )
        val reactionMessage = sent.firstOrNull()
        if (reactionMessage == null) {
            Timber.w("Reaction not sent: no message was created for thread ${params.threadId}")
            return false
        }

        reactions.saveSentReaction(reactionMessage.id, target.id, emoji, quoted)

        val threadIds = sent.map { it.threadId }.distinct()
        // The reaction is now the conversation's latest message; give it the conversation's
        // category, or reacting to a bank text would move that thread to Personal
        try {
            messageRepo.inheritReplyCategories(threadIds)
        } catch (e: Exception) {
            Timber.e(e, "re-sorting after reaction failed")
        }
        conversationRepo.updateConversations(threadIds)
        markRead.execute(threadIds)
        Timber.i("Sent reaction $emoji to message ${target.id} as message ${reactionMessage.id} (length ${text.length})")
        return true
    }
}
