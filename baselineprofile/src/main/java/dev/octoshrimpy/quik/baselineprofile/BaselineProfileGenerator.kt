package dev.octoshrimpy.quik.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records the code that runs from a cold start to the inbox, scrolling it, and opening and
 * scrolling a conversation (#170). Run `./gradlew :presentation:generateReleaseBaselineProfile`
 * with an emulator connected, then commit the generated profile.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
        grantPermissions()
        pressHome()
        startActivityAndWait()
        inboxAndThread()
    }
}
