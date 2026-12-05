package dev.octoshrimpy.quik.feature.compose

import android.os.Build
import androidx.core.app.NotificationManagerCompat

/**
 * The compose screen shown inside a conversation bubble (#165). A separate activity because Android
 * wants a bubble's activity resizeable, embeddable and opened as its own document, which would make
 * every notification, shortcut and share open a new window if it were set on [ComposeActivity].
 */
class BubbleActivity : ComposeActivity() {

    override val offersBubbleButton = false

    /**
     * Finishing the task would dismiss the bubble. Android 13+ (checked on One UI, Android 17) folds
     * it when the task is moved back; stock Android 11 and 12 ignore that and fold it only when Back
     * reaches the system at the task's root (checked on emulators, #188).
     */
    override fun close() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) moveTaskToBack(true)
        else passBackToSystem()
    }

    /**
     * Folding would leave a bubble that folds again each time it's opened (#187). Cancelling its
     * notification removes the bubble; the notification id is the thread id (Bubbles.metadata).
     */
    override fun threadGone() {
        NotificationManagerCompat.from(this).cancel(intent.getLongExtra("threadId", 0L).toInt())
        finish()
    }
}
