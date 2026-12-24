package dev.octoshrimpy.quik.feature.compose

import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupWindow
import android.widget.TextView
import androidx.appcompat.widget.TooltipCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.recyclerview.widget.RecyclerView
import dev.octoshrimpy.quik.databinding.ReactionPopupBinding
import dev.octoshrimpy.quik.util.ReactionText

/**
 * A long-press asking for the reaction row: [anchor] is the bubble or the pressed attachment; for
 * an attachment, [partsList] and [part] let the row's Save button open that part's Save menu.
 */
data class ReactionRequest(
    val messageId: Long, val anchor: View, val partsList: RecyclerView?, val part: View?,
    /** Your messages sit on the right, so the row lines up with the bubble's right edge */
    val alignEnd: Boolean,
    /** The message has text to select: the row gets a Select text button (#213) */
    val hasText: Boolean,
)

/** The row of reactions shown over a long-pressed message (fork issue #162). */
class ReactionPopup(private val context: Context) {

    private var window: PopupWindow? = null

    val isShowing: Boolean get() = window?.isShowing == true

    /**
     * Shows the row above [anchor], or below it when there's no room above. [showSave] adds the ⤓
     * button for attachments, whose long-press used to open the Save menu directly. [showSelectText]
     * adds Select text, the findable way to what a double-tap on the text does (#213).
     */
    fun show(
        anchor: View, alignEnd: Boolean, showSave: Boolean, showSelectText: Boolean,
        onEmoji: (String) -> Unit, onMore: () -> Unit, onSave: () -> Unit, onSelectText: () -> Unit,
    ) {
        dismiss()
        val binding = ReactionPopupBinding.inflate(LayoutInflater.from(context))

        ReactionText.ROW.forEach { emoji ->
            binding.emojis.addView(TextView(context).apply {
                text = emoji
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                gravity = Gravity.CENTER
                val size = dp(44)
                layoutParams = ViewGroup.LayoutParams(size, size)
                setBackgroundResource(selectableBackground())
                contentDescription = emoji
                setOnClickListener { dismiss(); onEmoji(emoji) }
            })
        }
        binding.more.setOnClickListener { dismiss(); onMore() }
        binding.selectTextDivider.visibility = if (showSelectText) View.VISIBLE else View.GONE
        binding.selectText.visibility = if (showSelectText) View.VISIBLE else View.GONE
        binding.selectText.setOnClickListener { dismiss(); onSelectText() }
        // The icon (T with a cursor) can be unclear; a long-press names it. TooltipCompat also works below API 26.
        TooltipCompat.setTooltipText(binding.selectText, binding.selectText.contentDescription)
        binding.saveDivider.visibility = if (showSave) View.VISIBLE else View.GONE
        binding.save.visibility = if (showSave) View.VISIBLE else View.GONE
        binding.save.setOnClickListener { dismiss(); onSave() }

        val content = binding.root
        content.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val popup = PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false).apply {
            // Needed for the elevation shadow and for outside touches to reach the thread
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            isOutsideTouchable = false
            elevation = dp(6).toFloat()
        }

        val location = IntArray(2).also(anchor::getLocationInWindow)
        val gap = dp(8)
        val above = location[1] - content.measuredHeight - gap
        val y = if (above > statusBarAllowance()) above else location[1] + anchor.height + gap
        // Line the row up with the bubble's side: incoming messages are on the left, yours on the right
        val screenWidth = context.resources.displayMetrics.widthPixels
        val x = (if (alignEnd) location[0] + anchor.width - content.measuredWidth else location[0])
            .coerceIn(dp(8), (screenWidth - content.measuredWidth - dp(8)).coerceAtLeast(dp(8)))
        popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
        window = popup
    }

    fun dismiss() {
        window?.dismiss()
        window = null
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    // Room for the status bar and toolbar, so the row isn't drawn under them
    private fun statusBarAllowance() = dp(120)

    private fun selectableBackground(): Int {
        val out = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, out, true)
        return out.resourceId
    }
}
