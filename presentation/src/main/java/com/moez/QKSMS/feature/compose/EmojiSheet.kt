package dev.octoshrimpy.quik.feature.compose

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.emoji2.emojipicker.RecentEmojiProvider
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import dev.octoshrimpy.quik.databinding.EmojiSheetBinding
import dev.octoshrimpy.quik.util.EmojiSearch
import dev.octoshrimpy.quik.util.Preferences
import dev.octoshrimpy.quik.util.RecentReactions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * The reaction row's ＋ (#218): a search box over Android's emoji picker. Typing searches emoji by
 * English name and shows the matches instead of the picker; tapping an emoji in either calls [onPick]
 * once and closes the sheet.
 */
class EmojiSheet(
    private val context: Context,
    private val owner: LifecycleOwner,
    private val prefs: Preferences,
    private val onPick: (String) -> Unit,
) {

    private val dialog = BottomSheetDialog(context)
    private val binding = EmojiSheetBinding.inflate(LayoutInflater.from(context))
    private val recents = PrefsRecents(prefs)
    private val results = ResultsAdapter { emoji -> pick(emoji, recordRecent = true) }
    private var search: EmojiSearch? = null
    private var picked = false

    fun show() {
        binding.picker.setRecentEmojiProvider(recents)
        // The picker records its own picks in recents
        binding.picker.setOnEmojiPickedListener { item -> pick(item.emoji, recordRecent = false) }
        binding.results.layoutManager = GridLayoutManager(context, COLUMNS)
        binding.results.adapter = results
        binding.search.doAfterTextChanged { update() }
        binding.search.setOnEditorActionListener { _, _, _ ->
            // The adapter's list is diffed in the background and can still hold the previous query's results
            search?.search(binding.search.text?.toString().orEmpty())?.firstOrNull()?.let { pick(it.emoji, recordRecent = true) }
            true
        }

        dialog.setContentView(binding.root)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        // The sheet takes vertical drags from the picker's category row, so the emoji grid couldn't scroll (#218 QA).
        // Back and a tap outside still close it.
        dialog.behavior.isDraggable = false
        dialog.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.show()
        binding.search.requestFocus()
        fitGridAboveKeyboard()

        owner.lifecycleScope.launch {
            // Without the list, a pasted emoji still works and anything else finds nothing
            search = loaded ?: withContext(Dispatchers.IO) { load(context) } ?: EmojiSearch(emptyList())
            update()
        }
    }

    fun dismiss() = dialog.dismiss()

    // In landscape the keyboard leaves little room, and a full-height grid would sit behind it
    private fun fitGridAboveKeyboard() {
        val coordinator = dialog.findViewById<View>(com.google.android.material.R.id.coordinator) ?: return
        val sheet = binding.root.parent as? View ?: return
        val density = context.resources.displayMetrics.density
        coordinator.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val available = coordinator.height - coordinator.paddingTop - coordinator.paddingBottom
            val height = gridHeight(available, above = sheet.height - binding.grid.height,
                min = (MIN_GRID_DP * density).toInt(), max = (MAX_GRID_DP * density).toInt())
            if (binding.grid.layoutParams.height != height) {
                binding.grid.layoutParams = binding.grid.layoutParams.apply { this.height = height }
            }
        }
    }

    private fun update() {
        val query = binding.search.text?.toString().orEmpty()
        val searching = query.isNotBlank()
        val matches = if (searching) search?.search(query).orEmpty() else emptyList()
        results.submit(matches)
        binding.picker.isVisible = !searching
        binding.results.isVisible = searching && matches.isNotEmpty()
        // Still loading counts as "no results" only once the list is there
        binding.noResults.isVisible = searching && matches.isEmpty() && search != null
    }

    private fun pick(emoji: String, recordRecent: Boolean) {
        if (picked) return
        picked = true
        if (recordRecent) recents.recordSelection(emoji)
        dialog.dismiss()
        onPick(emoji)
    }

    private class PrefsRecents(private val prefs: Preferences) : RecentEmojiProvider {
        override fun recordSelection(emoji: String) =
            prefs.recentReactions.set(RecentReactions.add(prefs.recentReactions.get(), emoji))

        override suspend fun getRecentEmojiList(): List<String> = RecentReactions.decode(prefs.recentReactions.get())
    }

    private class ResultsAdapter(private val onClick: (String) -> Unit) :
        ListAdapter<EmojiSearch.Entry, ResultsAdapter.Holder>(SAME_EMOJI) {

        class Holder(val view: AppCompatTextView) : RecyclerView.ViewHolder(view)

        fun submit(newItems: List<EmojiSearch.Entry>) = submitList(newItems)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val size = (48 * parent.resources.displayMetrics.density).toInt()
            val view = AppCompatTextView(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, size)
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
                val outValue = TypedValue()
                context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValue, true)
                setBackgroundResource(outValue.resourceId)
            }
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val entry = getItem(position)
            holder.view.text = entry.emoji
            holder.view.contentDescription = entry.name.ifEmpty { entry.emoji }
            holder.view.setOnClickListener { onClick(entry.emoji) }
        }
    }

    companion object {
        private const val COLUMNS = 8
        private const val MAX_GRID_DP = 320
        private const val MIN_GRID_DP = 56 // one row

        /** The grid's height: what's left of [available] below the search box ([above]), within [min]..[max]. */
        fun gridHeight(available: Int, above: Int, min: Int, max: Int): Int = (available - above).coerceIn(min, max)
        private val SAME_EMOJI = object : DiffUtil.ItemCallback<EmojiSearch.Entry>() {
            override fun areItemsTheSame(a: EmojiSearch.Entry, b: EmojiSearch.Entry) = a.emoji == b.emoji
            override fun areContentsTheSame(a: EmojiSearch.Entry, b: EmojiSearch.Entry) = a == b
        }
        private const val ASSET = "emoji/search-en.json"

        // Read once per process; about 100 KB
        @Volatile private var loaded: EmojiSearch? = null

        private fun load(context: Context): EmojiSearch? = try {
            EmojiSearch.parse(context.assets.open(ASSET).bufferedReader().use { it.readText() }).also { loaded = it }
        } catch (e: Exception) {
            Timber.e(e, "Couldn't load $ASSET")
            null
        }
    }
}
