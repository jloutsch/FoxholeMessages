package dev.octoshrimpy.quik.util

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types

/**
 * Finds emoji by name or keyword for the ＋ reaction sheet (#218).
 *
 * The data is `assets/emoji/search-en.json`, made from Unicode's emoji list and CLDR's English names
 * by `scripts/emoji/build_search_data.py`: one `[emoji, name, [keywords]]` per emoji, in Unicode's
 * order, without skin-tone variants.
 */
class EmojiSearch(val entries: List<Entry>) {

    data class Entry(val emoji: String, val name: String, val keywords: List<String>)

    private val byEmoji = entries.associateBy { it.emoji.replace(VS16, "") }

    /**
     * Matches for [query], best first: entries where a word of the name or a keyword starts with it,
     * then those where it appears inside the name or a keyword, each in Unicode's order. A query that
     * is itself one emoji returns just that emoji, so pasting one still works.
     */
    fun search(query: String): List<Entry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        if (ReactionText.firstEmoji(q) == q) return listOf(byEmoji[q.replace(VS16, "")]?.takeIf { it.emoji == q } ?: Entry(q, "", emptyList()))

        val wordStart = mutableListOf<Entry>()
        val inside = mutableListOf<Entry>()
        for (entry in entries) {
            val texts = listOf(entry.name.lowercase()) + entry.keywords.map { it.lowercase() }
            when {
                texts.any { text -> text.startsWith(q) || text.split(*SEPARATORS).any { it.startsWith(q) } } -> wordStart += entry
                texts.any { it.contains(q) } -> inside += entry
            }
        }
        return wordStart + inside
    }

    /** The English name of [emoji], for TalkBack; null if it isn't in the list. */
    fun nameOf(emoji: String): String? = byEmoji[emoji.replace(VS16, "")]?.name

    companion object {
        private const val VS16 = "\uFE0F"
        private val SEPARATORS = charArrayOf(' ', '-', ':', ',')

        fun parse(json: String): EmojiSearch {
            val type = Types.newParameterizedType(List::class.java, Types.newParameterizedType(List::class.java, Any::class.java))
            val rows = Moshi.Builder().build().adapter<List<List<Any>>>(type).fromJson(json).orEmpty()
            return EmojiSearch(rows.mapNotNull { row ->
                val emoji = row.getOrNull(0) as? String ?: return@mapNotNull null
                val name = row.getOrNull(1) as? String ?: return@mapNotNull null
                val keywords = (row.getOrNull(2) as? List<*>)?.filterIsInstance<String>().orEmpty()
                Entry(emoji, name, keywords)
            })
        }
    }
}
