/*
 * Copyright (C) 2025
 *
 * This file is part of QUIK.
 *
 * QUIK is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * QUIK is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with QUIK.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.octoshrimpy.quik.repository


/**
 * [targetsAttachment] is set when the reaction was to a picture, video or similar rather than to
 * text - iOS sends those as "Loved an image" with no quoted message to match on, so the target has
 * to be found a different way and [originalMessage] is empty.
 */
data class ParsedEmojiReaction(
    val emoji: String,
    val originalMessage: String,
    val isRemoval: Boolean = false,
    val targetsAttachment: Boolean = false
)

interface EmojiReactionRepository {
    fun parseEmojiReaction(body: String): ParsedEmojiReaction?

    /** Re-parses every reaction if a schema migration asked for it (an EmojiSyncNeeded row). Runs in the background. */
    fun reparseIfFlagged()

    /** Re-parses every reaction in the background, then calls [onDone] or [onError]. */
    fun reparseAll(onDone: () -> Unit, onError: (Throwable) -> Unit)

    /**
     * Records a reaction you just sent against the message you picked, replacing whatever the sync
     * may already have saved for [reactionMessageId], and hides the reaction message from the thread.
     */
    fun saveSentReaction(reactionMessageId: Long, targetMessageId: Long, emoji: String, quotedText: String)

    /** A reaction that failed to send goes back into the thread as an ordinary failed message, so it can be retried or deleted. */
    fun unhideFailedReaction(messageId: Long)

    /** A message you sent was marked sent (e.g. a retry): if it's a reaction, hide it and record it again. */
    fun rehideSentReaction(messageId: Long)

    companion object {
        /**
         * The sender of reactions you send: a sent message only records who it went to. Not blank,
         * since incoming picture messages often have no address.
         */
        const val ME = "foxhole:you"
    }
}
