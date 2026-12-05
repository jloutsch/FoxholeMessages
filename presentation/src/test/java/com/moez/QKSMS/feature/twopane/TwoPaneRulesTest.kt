package dev.octoshrimpy.quik.feature.twopane

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.window.embedding.ActivityRule
import androidx.window.embedding.SplitAttributes
import androidx.window.embedding.SplitPairRule
import androidx.window.embedding.SplitPlaceholderRule
import androidx.window.embedding.SplitRule
import dev.octoshrimpy.quik.feature.compose.BubbleActivity
import dev.octoshrimpy.quik.feature.compose.ComposeActivity
import dev.octoshrimpy.quik.feature.main.MainActivity
import dev.octoshrimpy.quik.feature.qkreply.QkReplyActivity
import dev.octoshrimpy.quik.feature.settings.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The inbox and a conversation share a wide screen (#166). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TwoPaneRulesTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun rules() = TwoPane.rules(context)
    private fun component(cls: Class<*>) = ComponentName(context, cls)

    @Test fun inboxAndConversationSplit40To60() {
        val rule = rules().filterIsInstance<SplitPairRule>().single()
        val f = rule.filters.single()
        assertEquals(component(MainActivity::class.java), f.primaryActivityName)
        assertEquals(component(ComposeActivity::class.java), f.secondaryActivityName)
        assertEquals(SplitAttributes.SplitType.ratio(0.4f), rule.defaultSplitAttributes.splitType)
        assertTrue(rule.clearTop)
        assertEquals(SplitRule.FinishBehavior.NEVER, rule.finishPrimaryWithSecondary)
        assertEquals(SplitRule.FinishBehavior.ALWAYS, rule.finishSecondaryWithPrimary)
    }

    @Test fun splitUsesAndroidsDefaultWidths() {
        val rule = rules().filterIsInstance<SplitPairRule>().single()
        assertEquals(SplitRule.SPLIT_MIN_DIMENSION_DP_DEFAULT, rule.minWidthDp)
        assertEquals(SplitRule.SPLIT_MIN_DIMENSION_DP_DEFAULT, rule.minSmallestWidthDp)
        assertEquals(SplitRule.SPLIT_MAX_ASPECT_RATIO_PORTRAIT_DEFAULT, rule.maxAspectRatioInPortrait)
    }

    @Test fun placeholderBesideALoneInbox() {
        val rule = rules().filterIsInstance<SplitPlaceholderRule>().single()
        assertEquals(component(MainActivity::class.java), rule.filters.single().componentName)
        assertEquals(component(SplitPlaceholderActivity::class.java), rule.placeholderIntent.component)
    }

    @Test fun everyOtherScreenFillsTheWindow() {
        val expanded = rules().filterIsInstance<ActivityRule>().single { it.alwaysExpand }
            .filters.map { it.componentName.className }.toSet()
        val all = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_ACTIVITIES)
            .activities!!.map { it.name }.toSet()
        val untouched = setOf(MainActivity::class.java, ComposeActivity::class.java,
            SplitPlaceholderActivity::class.java, BubbleActivity::class.java, QkReplyActivity::class.java)
            .map { it.name }.toSet()
        assertEquals(all - untouched, expanded)
        assertTrue(expanded.contains(SettingsActivity::class.java.name))
    }

    // A bubble is a ComposeActivity subclass; it must stay a floating window, never the right pane
    @Test fun bubblesAreInNoRule() {
        val named = rules().flatMap { r ->
            when (r) {
                is SplitPairRule -> r.filters.flatMap { listOf(it.primaryActivityName, it.secondaryActivityName) }
                is SplitPlaceholderRule -> r.filters.map { it.componentName } + r.placeholderIntent.component!!
                is ActivityRule -> r.filters.map { it.componentName }
                else -> emptyList()
            }
        }.map { it.className }
        assertFalse(named.contains(BubbleActivity::class.java.name))
        assertFalse(named.contains(QkReplyActivity::class.java.name))
    }

    /** Without this property Window 1.5 reports ERROR_SPLIT_PROPERTY_NOT_DECLARED and splits never form. */
    @Test fun manifestDeclaresSplitsEnabled() {
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        assertTrue(
            Regex("""<property\s+android:name="android\.window\.PROPERTY_ACTIVITY_EMBEDDING_SPLITS_ENABLED"\s+android:value="true"\s*/>""")
                .containsMatchIn(manifest)
        )
    }

    /** The placeholder's split must match the conversation's, or the divider jumps when one opens. */
    @Test fun placeholderUsesSameRatio() {
        val rule = rules().filterIsInstance<SplitPlaceholderRule>().single()
        assertEquals(SplitAttributes.SplitType.ratio(0.4f), rule.defaultSplitAttributes.splitType)
    }
}
