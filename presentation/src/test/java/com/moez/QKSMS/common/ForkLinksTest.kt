package dev.octoshrimpy.quik.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * The app's links to its GitHub repo (About's Source code, Changelog, Contact and License, Rate, Invite)
 * go to the fork that publishes these builds, not upstream.
 */
class ForkLinksTest {

    private val upstream = "curly815/foxholemessages"

    @Test
    fun navigatorLinksGoToTheFork() {
        assertEquals("https://github.com/jloutsch/FoxholeMessages", ExternalNavigator.REPO)
        val source = File("src/main/java/com/moez/QKSMS/common/ExternalNavigator.kt").readText()
        assertFalse(source.contains(upstream, ignoreCase = true))
    }

    // The About rows show the link as their summary
    @Test
    fun aboutSummariesShowTheFork() {
        val strings = File("src/main/res/values/strings.xml").readText()
        assertFalse(strings.contains(upstream, ignoreCase = true))
        for (name in listOf("about_source", "about_changelog", "about_contact")) {
            val value = Regex("""<string name="$name"[^>]*>([^<]*)</string>""").find(strings)!!.groupValues[1]
            assert(value.startsWith(ExternalNavigator.REPO)) { "$name is $value" }
        }
    }
}
