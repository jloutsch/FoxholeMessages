package dev.octoshrimpy.quik.feature.extensions

import androidx.emoji2.text.EmojiCompat
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Emoji data loads in the background after the app starts. When Android restarts the app straight
 * into a thread (seen in a conversation bubble after picking a photo, 2026-12-03), the message list
 * can draw before it's loaded; asking EmojiCompat then threw "Not initialized yet" and crashed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EmojiOnlyTest {

    // EmojiCompat is global and Robolectric can reuse it between test classes: don't leave it loading
    @After
    fun forgetEmojiCompat() {
        EmojiCompat.reset(null as EmojiCompat?)
    }

    @Test
    fun isNotEmojiOnlyWhileEmojiDataIsStillLoading() {
        val neverLoads = object : EmojiCompat.Config({ _ -> }) {}
        EmojiCompat.reset(neverLoads.setMetadataLoadStrategy(EmojiCompat.LOAD_STRATEGY_DEFAULT))

        assertFalse("😀".isEmojiOnly())
    }
}
