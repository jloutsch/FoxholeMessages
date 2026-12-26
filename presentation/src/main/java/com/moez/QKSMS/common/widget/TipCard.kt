package dev.octoshrimpy.quik.common.widget

import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isVisible
import dev.octoshrimpy.quik.R
import dev.octoshrimpy.quik.databinding.TipCardBinding

/** Shows and hides the one-time tip card (`tip_card.xml`, #223) the same way on every screen. */
object TipCard {

    fun show(binding: TipCardBinding, text: CharSequence, onDismiss: () -> Unit) =
        show(binding.root, binding.tipMessage, binding.tipDismiss, text, onDismiss)

    fun hide(binding: TipCardBinding) {
        binding.root.isVisible = false
    }

    /** [onDismiss] runs before the card hides: it saves the tip as seen, so a recreated screen can't show it again. */
    fun show(root: View, message: TextView, dismiss: View, text: CharSequence, onDismiss: () -> Unit) {
        message.text = text
        // TalkBack: announce the card when it appears, and "Got it" as a button rather than plain text
        ViewCompat.setAccessibilityPaneTitle(root, root.context.getString(R.string.tip_title))
        ViewCompat.setAccessibilityDelegate(dismiss, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
            }
        })
        dismiss.setOnClickListener {
            onDismiss()
            root.isVisible = false
        }
        root.isVisible = true
    }
}
