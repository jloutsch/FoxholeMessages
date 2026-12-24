package dev.octoshrimpy.quik.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The text the app sends for a reaction (fork issue #162), in the form iPhones and Google Messages read. */
class ReactionTextTest {

    @Test
    fun fixedWording() {
        assertEquals("Loved “hi”", ReactionText.build("❤️", "hi", null))
        assertEquals("Liked “hi”", ReactionText.build("👍", "hi", null))
        assertEquals("Disliked “hi”", ReactionText.build("👎", "hi", null))
        assertEquals("Laughed at “hi”", ReactionText.build("😂", "hi", null))
        assertEquals("Emphasized “hi”", ReactionText.build("‼️", "hi", null))
        assertEquals("Questioned “hi”", ReactionText.build("❓", "hi", null))
    }

    @Test
    fun keyboardFormsOfTheFixedEmojiGetTheFixedWording() {
        // Many keyboards send ❤ and ‼ without the emoji-style marker (U+FE0F)
        assertEquals("Loved “hi”", ReactionText.build("❤", "hi", null))
        assertEquals("Emphasized “hi”", ReactionText.build("‼", "hi", null))
    }

    @Test
    fun genericWording() = assertEquals("Reacted 🎉 to “hi”", ReactionText.build("🎉", "hi", null))

    @Test
    fun trimsTarget() = assertEquals("Liked “hi”", ReactionText.build("👍", "  hi \n", null))

    @Test
    fun cutsLongQuote() =
        assertEquals("Loved “${"a".repeat(99)}…”", ReactionText.build("❤️", "a".repeat(300), null))

    @Test
    fun exactlyMaxIsNotCut() =
        assertEquals("Loved “${"a".repeat(100)}”", ReactionText.build("❤️", "a".repeat(100), null))

    @Test
    fun neverSplitsAnEmoji() {
        // The 99th and 100th characters fall inside 👍🏽 (four UTF-16 units)
        val result = ReactionText.build("❤️", "a".repeat(98) + "👍🏽" + "b".repeat(50), null)
        val quote = result.removePrefix("Loved “").removeSuffix("”")
        assertTrue(quote, quote == "a".repeat(98) + "…" || quote == "a".repeat(98) + "👍🏽…")
        val roundTrip = String(quote.codePoints().toArray(), 0, quote.codePointCount(0, quote.length))
        assertEquals(quote, roundTrip)
        assertTrue("lone surrogate in $quote", quote.codePoints().noneMatch { Character.isSurrogate(it.toChar()) && it < 0x10000 })
    }

    @Test
    fun attachmentPhrases() {
        assertEquals("Loved an image", ReactionText.build("❤️", "", "image/jpeg"))
        assertEquals("Loved a movie", ReactionText.build("❤️", "", "video/mp4"))
        assertEquals("Loved an audio message", ReactionText.build("❤️", "", "audio/amr"))
        assertEquals("Loved a contact", ReactionText.build("❤️", "", "text/x-vcard"))
        assertEquals("Loved a contact", ReactionText.build("❤️", "", "text/vcard"))
        assertEquals("Loved an attachment", ReactionText.build("❤️", "", "application/pdf"))
        assertEquals("Reacted 🎉 to an image", ReactionText.build("🎉", "", "image/png"))
    }

    @Test
    fun textWinsOverAttachment() = assertEquals("Loved “look”", ReactionText.build("❤️", "look", "image/jpeg"))

    @Test
    fun firstEmoji() {
        assertEquals("😀", ReactionText.firstEmoji("😀"))
        assertEquals("👍🏽", ReactionText.firstEmoji("👍🏽 ok"))
        assertEquals("❤️", ReactionText.firstEmoji("❤️"))
        assertNull(ReactionText.firstEmoji("abc"))
        assertNull(ReactionText.firstEmoji(""))
    }

    @Test
    fun squaresThatDisplayAsEmojiAreEmoji() {
        // Unicode files these under maths symbols, but they display as emoji with no marker (#218)
        assertEquals("◾", ReactionText.firstEmoji("◾"))
        assertEquals("◽", ReactionText.firstEmoji("◽"))
        assertNull(ReactionText.firstEmoji("+"))
        assertNull(ReactionText.firstEmoji("∑"))
    }

    @Test
    fun subdivisionFlagsKeepTheirTags() {
        // England, Scotland, Wales: a black flag followed by invisible tag letters (#218)
        val england = "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC65\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F"
        assertEquals(england, ReactionText.firstEmoji("$england ok"))
        assertEquals("\uD83C\uDFF4", ReactionText.firstEmoji("\uD83C\uDFF4 ok"))
    }
}
