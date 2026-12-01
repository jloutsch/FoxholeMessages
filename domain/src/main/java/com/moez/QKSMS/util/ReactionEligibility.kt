package dev.octoshrimpy.quik.util

import dev.octoshrimpy.quik.model.Message

/** Which messages can be reacted to from the long-press row (fork issue #162). */
object ReactionEligibility {

    // An MMS that hasn't been downloaded yet is only a notification of one
    private const val MMS_NOTIFICATION_IND = 130

    /**
     * Not for reactions themselves, messages still sending or failed, undownloaded MMS, Trash, or
     * messages with nothing to quote or name. Not in a group sent as separate texts either: each
     * person's copy would land in their own one-to-one thread and match the wrong message there.
     */
    fun canReact(message: Message, recipientCount: Int, sendAsGroup: Boolean): Boolean = when {
        message.isEmojiReaction -> false
        message.isSending() || message.isFailedMessage() -> false
        message.isMms() && message.messageType == MMS_NOTIFICATION_IND -> false
        message.deletedAt != null -> false
        recipientCount > 1 && !sendAsGroup -> false
        else -> message.getText(false).isNotBlank() || attachmentType(message) != null
    }

    /** The content type of the message's first attachment (not its text or layout part), or null. */
    fun attachmentType(message: Message): String? =
        if (!message.isMms()) null
        else message.parts.map { it.type.lowercase() }
            .firstOrNull { it != "text/plain" && it != "application/smil" }
}
