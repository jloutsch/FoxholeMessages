package dev.octoshrimpy.quik.feature.extensions

import android.os.Looper
import androidx.emoji2.bundled.BundledEmojiCompatConfig
import androidx.emoji2.text.EmojiCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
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

    // A thread drawn while loading shows emoji-only messages at normal size; it must be redrawn once
    // loading finishes, or they stay that way until scrolled (#187)
    @Test
    fun redrawsOnceEmojiDataFinishesLoading() {
        EmojiCompat.reset(BundledEmojiCompatConfig(ApplicationProvider.getApplicationContext()).setMetadataLoadStrategy(EmojiCompat.LOAD_STRATEGY_MANUAL))
        var redraws = 0
        val callback = redrawWhenEmojiLoads { redraws++ }
        assertNotNull("must wait for the load", callback)
        assertEquals(0, redraws)

        EmojiCompat.get().load()
        val deadline = System.currentTimeMillis() + 10_000
        // The load runs on its own thread, then posts the callbacks to the main thread
        while (redraws == 0 && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }

        assertEquals(EmojiCompat.LOAD_STATE_SUCCEEDED, EmojiCompat.get().loadState)
        assertEquals(1, redraws)
        assertTrue("😀".isEmojiOnly())
    }

    @Test
    fun noRedrawWhenEmojiDataIsAlreadyLoaded() {
        EmojiCompat.reset(BundledEmojiCompatConfig(ApplicationProvider.getApplicationContext()).setMetadataLoadStrategy(EmojiCompat.LOAD_STRATEGY_MANUAL))
        EmojiCompat.get().load()
        val deadline = System.currentTimeMillis() + 10_000
        while (EmojiCompat.get().loadState != EmojiCompat.LOAD_STATE_SUCCEEDED && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }

        assertNull(redrawWhenEmojiLoads { throw AssertionError("no redraw needed") })
    }
}
