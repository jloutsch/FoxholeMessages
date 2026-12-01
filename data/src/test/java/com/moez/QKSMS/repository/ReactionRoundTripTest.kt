package dev.octoshrimpy.quik.repository

import com.squareup.moshi.Moshi
import dev.octoshrimpy.quik.util.ReactionText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every reaction the app can send must be read back as a reaction by the app's own English
 * patterns (fork issue #162); otherwise your own reaction shows as a "Loved …" bubble.
 */
class ReactionRoundTripTest {

    private val patterns = EmojiReactionPatterns().apply {
        addLocale(EmojiReactionPatterns.parsePatternsJson(Moshi.Builder().build(), File("src/main/assets/emojis/en.json").readText()))
    }

    private val targets = listOf("hi", "two\nlines", "He said “hi”", "ends with 😀", "x".repeat(300))

    // How EmojiReactionRepositoryImpl matches a quote to a message: exact, or the part before "…" as a prefix
    private fun quoteFinds(quote: String, target: String): Boolean {
        val cut = quote.lastIndexOf('…')
        return if (cut == -1) quote.trim() == target.trim() else target.trim().startsWith(quote.take(cut))
    }

    @Test
    fun everyTextReactionParsesBackToItsEmojiAndTarget() {
        (ReactionText.ROW + "🎉").forEach { emoji ->
            targets.forEach { target ->
                val sent = ReactionText.build(emoji, target, null)
                val parsed = patterns.parse(sent)
                assertNotNull("not recognised: emoji $emoji, target length ${target.length}", parsed)
                assertEquals(emoji, parsed!!.emoji)
                assertFalse(parsed.isRemoval)
                assertFalse(parsed.targetsAttachment)
                assertTrue("quote doesn't find target for $emoji / ${target.take(12)}", quoteFinds(parsed.originalMessage, target))
            }
        }
    }

    @Test
    fun everyAttachmentReactionParsesBackAsAnAttachmentReaction() {
        (ReactionText.ROW + "🎉").forEach { emoji ->
            listOf("image/jpeg", "video/mp4", "audio/amr", "text/x-vcard", "application/pdf").forEach { type ->
                val parsed = patterns.parse(ReactionText.build(emoji, "", type))
                assertNotNull("not recognised: $emoji $type", parsed)
                assertEquals(emoji, parsed!!.emoji)
                assertTrue(parsed.targetsAttachment)
            }
        }
    }
}
