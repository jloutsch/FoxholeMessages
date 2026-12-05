package dev.octoshrimpy.quik.feature.compose

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Android only bubbles an activity that is resizeable, embeddable and opens in its own document.
 * That can't go on ComposeActivity, or every notification, shortcut and share would open a new window.
 */
class BubbleActivityTest {

    private val manifest = File("src/main/AndroidManifest.xml").readText()

    private fun element(name: String): String =
        Regex("""<activity\s[^>]*android:name="\.feature\.compose\.$name"[\s\S]*?(?:/>|</activity>)""")
            .find(manifest)!!.value

    @Test
    fun bubbleActivityCanBeBubbled() {
        val e = element("BubbleActivity").substringBefore(">")
        for (attr in listOf(
            """android:resizeableActivity="true"""",
            """android:allowEmbedded="true"""",
            """android:documentLaunchMode="always"""",
            """android:exported="false"""",
        )) assertTrue("BubbleActivity lacks $attr", e.contains(attr))
        assertFalse("BubbleActivity must have no intent filters", element("BubbleActivity").contains("<intent-filter"))
    }

    @Test
    fun composeActivityIsUnchanged() {
        val e = element("ComposeActivity")
        assertFalse(e.contains("documentLaunchMode"))
        assertFalse(e.contains("allowEmbedded"))
    }

    @Test
    fun bubbleKeepsComposeKeyboardBehaviour() {
        fun mode(name: String) = Regex("""android:windowSoftInputMode="([^"]*)"""").find(element(name))!!.groupValues[1]
        org.junit.Assert.assertEquals(mode("ComposeActivity"), mode("BubbleActivity"))
    }

    @Test
    fun backCollapsesTheBubbleInsteadOfFinishing() {
        val compose = File("src/main/java/com/moez/QKSMS/feature/compose/ComposeActivity.kt").readText()
        val render = compose.substringAfter("override fun render(state: ComposeState)")
        val block = render.substringAfter("if (state.hasError) {").substringBefore("}")
        assertTrue("render must call threadGone() on hasError", block.contains("threadGone()"))
        assertFalse("render must not finish() directly on hasError", block.contains("finish()"))
        assertTrue(compose.contains("override fun close() {\n        finish()"))
        assertTrue(compose.contains("protected open fun threadGone() {\n        finish()"))
        val bubble = File("src/main/java/com/moez/QKSMS/feature/compose/BubbleActivity.kt").readText()
        assertTrue(bubble.contains("override fun close()"))
        assertTrue(bubble.contains("moveTaskToBack(true)"))
    }

    /**
     * A bubble whose thread is gone used to fold, and the leftover error folded it again on every open
     * until it was dragged away (#187). It removes itself instead: cancelling a bubble's notification
     * removes the bubble.
     */
    @Test
    fun bubbleForAThreadThatIsGoneRemovesItself() {
        val bubble = File("src/main/java/com/moez/QKSMS/feature/compose/BubbleActivity.kt").readText()
        val gone = bubble.substringAfter("override fun threadGone()").substringBefore("\n    }\n")
        assertTrue(gone.contains("NotificationManagerCompat.from(this).cancel(intent.getLongExtra(\"threadId\", 0L).toInt())"))
        assertTrue(gone.contains("finish()"))
        assertFalse("must not fold", gone.contains("close()") || gone.contains("moveTaskToBack"))
    }

    /**
     * Stock Android 11 and 12 don't fold a bubble whose task is moved back (checked on emulators,
     * 2026-12-03, #188); they fold it when Back reaches the system at the task's root. Android 17 on
     * One UI folds it on moveTaskToBack (checked on the S23+).
     */
    @Test
    fun androidTwelveAndOlderFoldTheBubbleThroughSystemBack() {
        val bubble = File("src/main/java/com/moez/QKSMS/feature/compose/BubbleActivity.kt").readText()
        val close = bubble.substringAfter("override fun close()").substringBefore("\n    }\n")
        assertTrue(close.contains("Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU"))
        assertTrue(close.contains("passBackToSystem()"))
        val base = File("src/main/java/com/moez/QKSMS/common/base/QkActivity.kt").readText()
        val pass = base.substringAfter("fun passBackToSystem()").substringBefore("\n    }\n")
        assertTrue("must step aside so Back reaches the system", pass.contains("isEnabled = false"))
        assertTrue(pass.contains("onBackPressedDispatcher.onBackPressed()"))
    }

    /**
     * Back used to set hasError, which stays in the view model. A bubble folds instead of finishing and
     * is shown again later, so the leftover flag folded it again on the next render and, after Android
     * rebuilt the screen (a Font size change), left it blank (seen on the S23+, 2026-12-03).
     */
    @Test
    fun backClosesTheScreenWithoutLeavingAFlagBehind() {
        val viewModel = File("src/main/java/com/moez/QKSMS/feature/compose/ComposeViewModel.kt").readText()
        val back = viewModel.substringAfter("// Navigate back").substringBefore("// Delete the message")
        assertTrue("Back must call view.close()", back.contains("view.close()"))
        assertFalse("Back must not set hasError", back.contains("hasError"))
        val view = File("src/main/java/com/moez/QKSMS/feature/compose/ComposeView.kt").readText()
        assertTrue("ComposeView must declare close()", view.contains("fun close()"))
    }
}
