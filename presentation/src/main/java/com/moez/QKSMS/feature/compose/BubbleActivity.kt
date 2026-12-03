package dev.octoshrimpy.quik.feature.compose

/**
 * The compose screen shown inside a conversation bubble (#165). A separate activity because Android
 * wants a bubble's activity resizeable, embeddable and opened as its own document, which would make
 * every notification, shortcut and share open a new window if it were set on [ComposeActivity].
 */
class BubbleActivity : ComposeActivity() {

    /** Finishing the task would dismiss the bubble; moving it back collapses it and keeps the thread. */
    override fun close() {
        moveTaskToBack(true)
    }
}
