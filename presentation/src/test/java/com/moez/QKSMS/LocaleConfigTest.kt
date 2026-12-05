package dev.octoshrimpy.quik

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Android 13+ lists the app under Settings → Apps → Language only for languages the app declares
 * (#168). The build generates that list from the res/values-<language> folders, so a folder must hold
 * real translations: an empty placeholder would offer a language that shows only English.
 */
class LocaleConfigTest {

    @Test
    fun buildDeclaresTheAppsLanguages() {
        val gradle = File("build.gradle").readText()
        assertTrue("generateLocaleConfig is off", Regex("""generateLocaleConfig\s*=?\s*true""").containsMatchIn(gradle))
        val properties = File("src/main/res/resources.properties").readText()
        assertTrue("default language not set", properties.lines().any { it.trim() == "unqualifiedResLocale=en-US" })
    }

    private val translations = File("src/main/res").listFiles()!!
        .filter { it.name.startsWith("values-") }
        .map { File(it, "strings.xml") }
        .filter { it.exists() }

    @Test
    fun everyTranslationHasStrings() {
        assertTrue("no translations found", translations.size > 10)
        for (file in translations) {
            assertTrue("${file.parentFile.name} has no strings", file.readText().contains("<string "))
        }
    }

    // The tab strip is the first thing the app shows; English tab names stand out in a translated app.
    @Test
    fun everyTranslationNamesTheInboxTabs() {
        for (file in translations) {
            val text = file.readText()
            for (key in listOf("tab_personal", "tab_transactions", "tab_promotions", "tab_starred", "tab_starred_empty", "tab_rename_hint")) {
                assertTrue("${file.parentFile.name} lacks $key", text.contains("name=\"$key\""))
            }
        }
    }
}
