package dev.octoshrimpy.quik.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Searching emoji by name in the ＋ reaction sheet (#218), on the shipped English data. */
class EmojiSearchTest {

    private val search = EmojiSearch.parse(File("src/main/assets/emoji/search-en.json").readText())

    private fun emoji(query: String) = search.search(query).map { it.emoji }

    @Test
    fun checkFindsCheckMarks() {
        assertTrue(emoji("check").containsAll(listOf("✅", "☑️", "✔️")))
    }

    @Test
    fun thumbsPutsThumbsUpFirst() {
        assertEquals("👍", emoji("thumbs").first())
    }

    @Test
    fun wordStartBeatsInsideWord() {
        val results = search.search("thu")
        val thumbsUp = results.indexOfFirst { it.emoji == "👍" }
        val firstInsideWord = results.indexOfFirst { entry ->
            (listOf(entry.name) + entry.keywords).flatMap { it.split(' ', '-', ':', ',') }.none { it.startsWith("thu") }
        }
        assertTrue(thumbsUp >= 0)
        assertTrue(firstInsideWord == -1 || thumbsUp < firstInsideWord)
    }

    @Test
    fun heartAndLaugh() {
        assertTrue(emoji("heart").containsAll(listOf("❤️", "🧡")))
        assertTrue(emoji("laugh").contains("😂"))
    }

    @Test
    fun queryIsTrimmedAndCaseFolded() {
        assertEquals(emoji("heart"), emoji("  Heart "))
    }

    @Test
    fun noMatchIsEmpty() {
        assertTrue(emoji("zzzz").isEmpty())
        assertTrue(emoji("").isEmpty())
        assertTrue(emoji("   ").isEmpty())
    }

    @Test
    fun pastedEmojiIsItsOwnResult() {
        assertEquals(listOf("👍🏽"), emoji("👍🏽"))
        assertEquals(listOf("👩‍💻"), emoji("👩‍💻"))
        assertEquals(listOf("❤️"), emoji(" ❤️ "))
    }

    @Test
    fun namesAreFoundForTalkBack() {
        assertEquals("thumbs up", search.nameOf("👍"))
        assertEquals(null, search.nameOf("x"))
    }

    @Test
    fun everyEntryIsAnEmojiFirstEmojiAccepts() {
        assertTrue(search.entries.size > 1800)
        for (entry in search.entries) {
            assertEquals(entry.emoji, ReactionText.firstEmoji(entry.emoji))
            assertFalse(entry.name.isBlank())
        }
    }

    // Found in QA: exact and whole-word matches used to sit behind longer names (❤️ was 17th for "heart")
    @Test
    fun exactAndWholeWordMatchesComeFirst() {
        assertEquals("🔥", emoji("fire").first())
        assertEquals("☀️", emoji("sun").first())
        assertEquals("👀", emoji("eyes").first())
        assertEquals("👌", emoji("ok").first())
        assertEquals("❤️", emoji("heart").first())
        assertTrue(emoji("check").take(3).containsAll(listOf("✅", "☑️", "✔️")))
    }

    // Found in QA: any query of two words found nothing unless typed exactly as the name
    @Test
    fun everyWordOfTheQueryMustMatch() {
        assertTrue(emoji("heart eyes").contains("😍"))
        assertEquals("🇩🇪", emoji("flag germany").first())
        assertTrue(emoji("germany flag").contains("🇩🇪"))
        assertEquals("👍", emoji("thumbs-up").first())
        assertEquals("❤️", emoji("red heart").first())
        assertTrue(emoji("heart zzzz").isEmpty())
    }
}
