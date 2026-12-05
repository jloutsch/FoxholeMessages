package dev.octoshrimpy.quik.feature.twopane

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.window.embedding.ActivityFilter
import androidx.window.embedding.ActivityRule
import androidx.window.embedding.EmbeddingRule
import androidx.window.embedding.RuleController
import androidx.window.embedding.SplitAttributes
import androidx.window.embedding.SplitPairFilter
import androidx.window.embedding.SplitPairRule
import androidx.window.embedding.SplitPlaceholderRule
import androidx.window.embedding.SplitRule
import dev.octoshrimpy.quik.feature.compose.BubbleActivity
import dev.octoshrimpy.quik.feature.compose.ComposeActivity
import dev.octoshrimpy.quik.feature.main.MainActivity
import dev.octoshrimpy.quik.feature.qkreply.QkReplyActivity

/**
 * On a wide window the inbox sits on the left (40%) and the open conversation on the right (#166).
 * Every other screen fills the window. A bubble and the QRF Reply popup are in no rule, so they stay
 * floating windows. Devices without Activity Embedding ignore the rules.
 */
object TwoPane {

    fun rules(context: Context): Set<EmbeddingRule> {
        val inbox = ComponentName(context, MainActivity::class.java)
        val conversation = ComponentName(context, ComposeActivity::class.java)
        val placeholder = ComponentName(context, SplitPlaceholderActivity::class.java)

        val attributes = SplitAttributes.Builder().setSplitType(SplitAttributes.SplitType.ratio(0.4f)).build()

        val split = SplitPairRule.Builder(setOf(SplitPairFilter(inbox, conversation, null)))
            .setDefaultSplitAttributes(attributes)
            .setClearTop(true)
            .setFinishPrimaryWithSecondary(SplitRule.FinishBehavior.NEVER)
            .setFinishSecondaryWithPrimary(SplitRule.FinishBehavior.ALWAYS)
            .build()

        val placeholderRule = SplitPlaceholderRule.Builder(
            setOf(ActivityFilter(inbox, null)),
            Intent().setComponent(placeholder)
        ).setDefaultSplitAttributes(attributes).build()

        val untouched = setOf(
            MainActivity::class.java, ComposeActivity::class.java, SplitPlaceholderActivity::class.java,
            BubbleActivity::class.java, QkReplyActivity::class.java
        ).map { it.name }.toSet()
        @Suppress("DEPRECATION")
        val others = context.packageManager
            .getPackageInfo(context.packageName, PackageManager.GET_ACTIVITIES)
            .activities.orEmpty()
            .map { it.name }
            .filter { it !in untouched }
            .map { ActivityFilter(ComponentName(context.packageName, it), null) }
            .toSet()
        val expand = ActivityRule.Builder(others).setAlwaysExpand(true).build()

        return setOf(split, placeholderRule, expand)
    }

    fun install(context: Context) {
        RuleController.getInstance(context).setRules(rules(context))
    }
}
