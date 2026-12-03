package dev.octoshrimpy.quik.feature.compose

import android.os.Build

/**
 * The compose screen shown inside a conversation bubble (#165). A separate activity because Android
 * wants a bubble's activity resizeable, embeddable and opened as its own document, which would make
 * every notification, shortcut and share open a new window if it were set on [ComposeActivity].
 */
class BubbleActivity : ComposeActivity() {

    /**
     * Finishing the task would dismiss the bubble. Android 13+ (checked on One UI, Android 17) folds
     * it when the task is moved back; stock Android 11 and 12 ignore that and fold it only when Back
     * reaches the system at the task's root (checked on emulators, #188).
     */
    override fun close() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) moveTaskToBack(true)
        else passBackToSystem()
    }
}
