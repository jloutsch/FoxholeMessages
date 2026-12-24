/*
 * Copyright (C) 2017 Moez Bhatti <moez.bhatti@gmail.com>
 *
 * This file is part of QKSMS.
 *
 * QKSMS is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * QKSMS is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with QKSMS.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.octoshrimpy.quik.feature.compose

import dev.octoshrimpy.quik.common.util.InternalIntent
import dev.octoshrimpy.quik.common.util.mayAttachFromShare
import android.widget.Toast
import dev.octoshrimpy.quik.R
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.lifecycle.ViewModel
import dagger.Module
import dagger.Provides
import dagger.multibindings.IntoMap
import dev.octoshrimpy.quik.injection.ViewModelKey
import dev.octoshrimpy.quik.model.Attachment
import timber.log.Timber
import javax.inject.Named
import androidx.core.content.IntentCompat

@Module
class ComposeActivityModule {

    @Provides
    @Named("query")
    fun provideQuery(activity: ComposeActivity): String = activity.intent.extras?.getString("query") ?: ""

    @Provides
    @Named("threadId")
    fun provideThreadId(activity: ComposeActivity): Long =
        activity.intent.extras?.getLong("threadId")?.takeIf { it != 0L }
            // Direct share: the conversation picked in the share sheet is a shortcut whose id is the thread id
            ?: activity.intent.getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID)?.toLongOrNull()
            ?: 0L

    @Provides
    @Named("addresses")
    fun provideAddresses(activity: ComposeActivity): List<String> =
        if ((activity.intent?.data?.scheme == "sms") || (activity.intent?.data?.scheme == "smsto"))
            activity.intent?.data
                ?.schemeSpecificPart
                ?.removeSuffix("?${activity.intent?.data?.query}")
                ?.split(",", ";")
                ?.filter { it.isNotEmpty() }
                ?: listOf()
        else
            listOf()

    @Provides
    @Named("text")
    fun provideSharedText(activity: ComposeActivity): String {
        val retVal = StringBuilder()

        // from subject, if passed in intent
        retVal.append(activity.intent?.getStringExtra(Intent.EXTRA_SUBJECT) ?: "")
        if (retVal.isNotEmpty())
            retVal.append("\n")

        // from extra_text or sms_body extras, if passed in intent
        retVal.append(
            activity.intent?.extras?.getString(Intent.EXTRA_TEXT)
                ?: activity.intent?.extras?.getString("sms_body")
                ?: "")

        // from body param value(s) if intent data uri is like
        // sms:12345678?body=hello%20there&body=goodbye
        if ((activity.intent?.data?.scheme == "sms") || (activity.intent?.data?.scheme == "smsto"))
            retVal.append(
                activity.intent?.data?.query
                    ?.split("&")
                    ?.filter { it.startsWith("body=") }
                    ?.joinToString("\n") { it.removePrefix("body=") }
                    ?: ""
            )

        return retVal.toString()
    }

    @Provides
    @Named("attachments")
    fun provideSharedAttachments(activity: ComposeActivity): List<Attachment> {
        val uris = mutableListOf<Uri>()
        val internal = InternalIntent.isInternal(activity.intent)
        when {
            activity.intent.action == Intent.ACTION_SEND -> {
                IntentCompat.getParcelableExtra(activity.intent, Intent.EXTRA_STREAM, Uri::class.java)?.run(uris::add)
            }
            activity.intent.action == Intent.ACTION_SEND_MULTIPLE -> {
                IntentCompat.getParcelableArrayListExtra(activity.intent, Intent.EXTRA_STREAM, Uri::class.java)?.run(uris::addAll)
            }
            // Forward and "edit scheduled message" pass attachments without a share action. They
            // used to be ignored here, so forwarding a picture sent only its text (fork issue #1).
            internal -> {
                IntentCompat.getParcelableArrayListExtra(activity.intent, Intent.EXTRA_STREAM, Uri::class.java)?.run(uris::addAll)
            }
        }
        // Our own links point at this app's data by design; only outside shares are checked. A link
        // this app shared a moment ago comes back as an outside share when the user picks this app
        // in the share sheet, so the links it shared itself are let through too (#215).
        val (safe, refused) = if (internal) uris to emptyList() else uris.partition { it.mayAttachFromShare(activity) }
        if (refused.isNotEmpty()) {
            Timber.w("Refused ${refused.size} shared attachment(s) pointing at this app's private data or other conversations")
            Toast.makeText(activity, activity.resources.getQuantityString(R.plurals.compose_attachments_refused, refused.size, refused.size), Toast.LENGTH_LONG).show()
        }
        return safe.map { Attachment(activity, it) }
    }

    @Provides
    @Named("mode")
    fun provideSharedAction(activity: ComposeActivity): String =
        // Only this app opens Compose in scheduling mode; another app could otherwise turn the
        // user's next Send into a scheduled send
        activity.intent.takeIf(InternalIntent::isInternal)?.getStringExtra("mode") ?: ""

    @Provides
    @Named("subscriptionId")
    fun provideSubscriptionId(activity: ComposeActivity): Int =
        activity.intent.getIntExtra("subscriptionId", -1)

    @Provides
    @Named("sendAsGroup")
    fun provideSendAsGroup(activity: ComposeActivity): Boolean? =
        if (!activity.intent.hasExtra("sendAsGroup")) null
        else activity.intent.getBooleanExtra("sendAsGroup", false)

    @Provides
    @Named("scheduleDateTime")
    fun provideSharedScheduleDateTime(activity: ComposeActivity): Long =
        activity.intent.takeIf(InternalIntent::isInternal)?.getLongExtra("scheduleDateTime", 0L) ?: 0L

    @Provides
    @IntoMap
    @ViewModelKey(ComposeViewModel::class)
    fun provideComposeViewModel(viewModel: ComposeViewModel): ViewModel = viewModel

}
