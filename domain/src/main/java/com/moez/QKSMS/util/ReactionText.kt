package dev.octoshrimpy.quik.util

/**
 * The text sent for a reaction (fork issue #162). iPhones and Google Messages turn these exact
 * English forms into reactions, and the app's own patterns (assets/emojis/en.json) read them back,
 * so the wording, the curly quotes and the attachment phrases must match that file.
 */
object ReactionText {

    /** The reactions offered on long-press, in order. Same strings as EmojiReactionPatterns uses. */
    val ROW: List<String> = listOf("❤️", "👍", "👎", "😂", "‼️", "❓")

    /** Longer quotes are cut to MAX_QUOTE - 1 characters plus "…", so a long message isn't sent back in full. */
    const val MAX_QUOTE = 100

    private val VERBS = mapOf(
        "❤️" to "Loved", "👍" to "Liked", "👎" to "Disliked",
        "😂" to "Laughed at", "‼️" to "Emphasized", "❓" to "Questioned",
    )

    /**
     * [targetText] is the target's text without subject; [attachmentType] is the content type of
     * its first attachment, used only when there is no text.
     */
    fun build(emoji: String, targetText: String, attachmentType: String?): String {
        val text = targetText.trim()
        val target = if (text.isNotEmpty()) "“${quote(text)}”" else attachmentPhrase(attachmentType)
        return VERBS[canonical(emoji)]?.let { verb -> "$verb $target" } ?: "Reacted $emoji to $target"
    }

    /** [emoji] as written in [ROW] when it's one of those without the emoji-style marker (U+FE0F), as keyboards often send ❤ and ‼. */
    fun canonical(emoji: String): String =
        ROW.firstOrNull { it.replace("\uFE0F", "") == emoji.replace("\uFE0F", "") } ?: emoji

    /** The first emoji in [input], with its skin tone, variation selector or joined parts; null if it doesn't start with one. */
    fun firstEmoji(input: String): String? {
        if (input.isEmpty()) return null
        val cluster = clusterAt(input, 0)
        return cluster.takeIf { isEmoji(it) }
    }

    private fun quote(text: String): String {
        if (text.length <= MAX_QUOTE) return text
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val cluster = clusterAt(text, i)
            if (out.length + cluster.length > MAX_QUOTE - 1) break
            out.append(cluster)
            i += cluster.length
        }
        return "$out…"
    }

    private fun attachmentPhrase(type: String?): String {
        val t = type?.lowercase().orEmpty()
        return when {
            t.startsWith("image/") -> "an image"
            t.startsWith("video/") -> "a movie"
            t.startsWith("audio/") -> "an audio message"
            t == "text/x-vcard" || t == "text/vcard" -> "a contact"
            else -> "an attachment"
        }
    }

    // One user-visible character: a code point plus anything that attaches to it (variation
    // selector, skin tone, keycap, zero-width-joined parts, the second half of a flag, the tag
    // letters of England's, Scotland's and Wales's flags). Done by
    // hand rather than with BreakIterator, whose emoji handling differs between the JVM the tests
    // run on and Android.
    private fun clusterAt(s: String, start: Int): String {
        var i = start
        val first = s.codePointAt(i)
        i += Character.charCount(first)
        if (isRegionalIndicator(first) && i < s.length && isRegionalIndicator(s.codePointAt(i))) {
            i += Character.charCount(s.codePointAt(i))
        }
        while (i < s.length) {
            val cp = s.codePointAt(i)
            when {
                cp == 0xFE0F || cp == 0x20E3 || cp in 0x1F3FB..0x1F3FF || cp in 0xE0020..0xE007F ||
                    Character.getType(cp) == Character.NON_SPACING_MARK.toInt() ->
                    i += Character.charCount(cp)
                cp == 0x200D && i + 1 < s.length -> {
                    i += 1
                    i += Character.charCount(s.codePointAt(i))
                }
                else -> break
            }
        }
        return s.substring(start, i)
    }

    private fun isRegionalIndicator(cp: Int) = cp in 0x1F1E6..0x1F1FF

    private fun isEmoji(cluster: String): Boolean {
        val first = cluster.codePointAt(0)
        return first >= 0x1F000 || Character.getType(first) == Character.OTHER_SYMBOL.toInt() ||
            cluster.contains('️') ||
            // ◽ ◾: maths symbols to Unicode, but drawn as emoji without the marker (#218)
            first == 0x25FD || first == 0x25FE
    }
}
