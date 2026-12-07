package dev.octoshrimpy.quik.feature.compose

/**
 * Tells when a conversation that had messages has just lost all of them (deleted from the inbox, or its last
 * message trashed), so a pane beside the inbox can give way to the placeholder (#166).
 *
 * It reads `lastMessageId`, which both delete paths set to null, and not the message loaded from it: while a
 * message is being deleted the id can briefly point at a row that is already gone, so the loaded message is null
 * for a moment even though the thread still has messages (cancelling a delayed send).
 */
class ThreadEmptiedTracker {
    private var hadMessages = false
    private var emptied = false

    /** True only on the update where the thread becomes empty; false while it stays empty or has messages. */
    fun update(lastMessageId: Long?): Boolean {
        if (lastMessageId != null) {
            hadMessages = true
            emptied = false
            return false
        }
        if (!hadMessages || emptied) return false
        emptied = true
        return true
    }
}
