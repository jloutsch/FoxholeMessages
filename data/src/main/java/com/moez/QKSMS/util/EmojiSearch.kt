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

    // Lowercased and split once, not on every keystroke
    private class Indexed(val entry: Entry, val name: String, val nameWords: List<String>, val keywords: List<String>, val keywordWords: List<String>)

    private val indexed = entries.map { entry ->
        val name = entry.name.lowercase()
        val keywords = entry.keywords.map { it.lowercase() }
        Indexed(entry, name, words(name), keywords, keywords.flatMap(::words))
    }

    /**
     * Matches for [query], best first. Every word of the query must match a word of the name or a keyword.
     * Ranked by the weakest word's match: the whole name, a word of the name, the start of one, a keyword
     * or a word of one, the start of a keyword word, then anywhere inside; shorter names first
     * within a rank, then Unicode's order. A query that is itself one emoji returns just that emoji, so
     * pasting one still works.
     */
    fun search(query: String): List<Entry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        if (ReactionText.firstEmoji(q) == q) return listOf(byEmoji[q.replace(VS16, "")]?.takeIf { it.emoji == q } ?: Entry(q, "", emptyList()))

        val words = words(q).ifEmpty { return emptyList() }
        return indexed
            .mapNotNull { item -> rank(item, q, words)?.let { item to it } }
            .sortedWith(compareBy({ it.second }, { it.first.name.length }))
            .map { it.first.entry }
    }

    /** 0 (best) to 5, or null if a word of the query matches nothing. */
    private fun rank(item: Indexed, query: String, words: List<String>): Int? {
        if (item.name == query) return 0
        var weakest = 1
        for (word in words) {
            val rank = when {
                word in item.nameWords -> 1
                item.nameWords.any { it.startsWith(word) } -> 2
                word in item.keywords || word in item.keywordWords -> 3
                item.keywordWords.any { it.startsWith(word) } -> 4
                item.name.contains(word) || item.keywords.any { it.contains(word) } -> 5
                else -> return null
            }
            weakest = maxOf(weakest, rank)
        }
        return weakest
    }

    /** The English name of [emoji], for TalkBack; null if it isn't in the list. */
    fun nameOf(emoji: String): String? = byEmoji[emoji.replace(VS16, "")]?.name

    companion object {
        private const val VS16 = "\uFE0F"
        private val SEPARATORS = charArrayOf(' ', '-', ':', ',', '(', ')', '.', '’', '“', '”')

        private fun words(text: String): List<String> = text.split(*SEPARATORS).filter { it.isNotEmpty() }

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
