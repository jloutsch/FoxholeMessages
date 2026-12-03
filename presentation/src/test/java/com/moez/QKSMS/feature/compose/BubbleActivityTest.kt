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
        assertTrue("render must call close() on hasError", block.contains("close()"))
        assertFalse("render must not finish() on hasError", block.contains("finish()"))
        assertTrue(compose.contains("protected open fun close() {\n        finish()"))
        val bubble = File("src/main/java/com/moez/QKSMS/feature/compose/BubbleActivity.kt").readText()
        assertTrue(bubble.contains("override fun close()"))
        assertTrue(bubble.contains("moveTaskToBack(true)"))
    }
}
