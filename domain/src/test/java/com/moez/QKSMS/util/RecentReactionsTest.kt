package dev.octoshrimpy.quik.util

import org.junit.Assert.assertEquals
import org.junit.Test

/** The recently used row of the ＋ reaction sheet (#218). */
class RecentReactionsTest {

    private fun addAll(vararg emoji: String) = emoji.fold("") { stored, e -> RecentReactions.add(stored, e) }

    @Test
    fun newestFirst() = assertEquals(listOf("😂", "😀"), RecentReactions.decode(addAll("😀", "😂")))

    @Test
    fun noDuplicates() = assertEquals(listOf("😀", "😂"), RecentReactions.decode(addAll("😀", "😂", "😀")))

    @Test
    fun cappedAt16() {
        val twenty = (0 until 20).map { String(Character.toChars(0x1F600 + it)) }
        val recent = RecentReactions.decode(addAll(*twenty.toTypedArray()))
        assertEquals(RecentReactions.MAX, recent.size)
        assertEquals(twenty.reversed().take(16), recent)
    }

    @Test
    fun blankLinesIgnored() = assertEquals(listOf("😀"), RecentReactions.decode("\n😀\n\n"))

    @Test
    fun joinedEmojiStayWhole() = assertEquals(listOf("👩‍💻", "👍🏽"), RecentReactions.decode(addAll("👍🏽", "👩‍💻")))
}
