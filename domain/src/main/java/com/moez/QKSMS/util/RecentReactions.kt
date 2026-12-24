package dev.octoshrimpy.quik.util

/**
 * The emoji last sent from the ＋ reaction sheet (#218), newest first, kept in
 * `Preferences.recentReactions` as one emoji per line.
 */
object RecentReactions {

    const val MAX = 16

    fun decode(stored: String): List<String> = stored.split('\n').filter { it.isNotBlank() }

    /** [stored] with [emoji] moved to the front, without duplicates, at most [MAX]. */
    fun add(stored: String, emoji: String): String =
        (listOf(emoji) + decode(stored).filter { it != emoji }).take(MAX).joinToString("\n")
}
