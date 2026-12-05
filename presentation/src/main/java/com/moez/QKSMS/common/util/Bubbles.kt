package dev.octoshrimpy.quik.common.util

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import dev.octoshrimpy.quik.R
import dev.octoshrimpy.quik.feature.compose.BubbleActivity

/** Decisions for conversation bubbles (#165). */
object Bubbles {

    /** Bubbles need Android 11 (API 30). */
    fun supported(sdk: Int = Build.VERSION.SDK_INT): Boolean = sdk >= Build.VERSION_CODES.R

    /**
     * True when Android's own bubble setting for this app is "None". Android starts every app there and
     * then ignores its bubble requests without a word, and One UI doesn't list the setting on the app's
     * notification page (#180).
     */
    fun blockedByAndroid(sdk: Int, bubblePreference: Int): Boolean =
        supported(sdk) && bubblePreference == NotificationManager.BUBBLE_PREFERENCE_NONE

    fun blockedByAndroid(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false // plain check so lint sees it
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val preference = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) manager.bubblePreference
        // Android 11 has only the yes/no form, which may say no for "Selected" too; there it can open
        // the bubble screen for someone who already chose Selected. Harmless, and the only API there.
        else @Suppress("DEPRECATION")
            if (manager.areBubblesAllowed()) NotificationManager.BUBBLE_PREFERENCE_ALL
            else NotificationManager.BUBBLE_PREFERENCE_NONE
        return blockedByAndroid(Build.VERSION.SDK_INT, preference)
    }

    /** Keep a conversation's notification while it is shown as a bubble, even if the setting was turned off since. */
    fun keepNotification(activeFlags: Int?): Boolean =
        activeFlags != null && activeFlags and Notification.FLAG_BUBBLE != 0

    /**
     * Takes a thread's notifications out of the shade once nothing is unread. Opening a bubble marks the
     * thread read, and cancelling its notification would close the bubble, so a notification shown as a
     * bubble is re-posted silently with the notification hidden instead.
     */
    fun clearThread(context: Context, manager: NotificationManager, threadId: Long) {
        manager.cancel(threadId.toInt() + 100000) // its failed-send notification

        val shown = manager.activeNotifications.firstOrNull { it.id == threadId.toInt() }
        if (shown != null && keepNotification(shown.notification.flags)) {
            quietBubble(context, shown.notification)?.let { manager.notify(shown.tag, shown.id, it) }
            return
        }

        manager.cancel(threadId.toInt())
    }

    /** What Android needs to show a conversation's notification as a bubble. */
    fun metadata(context: Context, threadId: Long): NotificationCompat.BubbleMetadata {
        val intent = Intent(context, BubbleActivity::class.java).putExtra("threadId", threadId)
        // A bubble's intent must be mutable; it is explicit, so Android 14's implicit-intent rule doesn't apply.
        val pending = PendingIntent.getActivity(
            context, threadId.toInt(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        // Android 11+ draws the conversation shortcut's avatar instead of this icon.
        return NotificationCompat.BubbleMetadata.Builder(pending, IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setDesiredHeight(600)
            .setAutoExpandBubble(false)
            .setSuppressNotification(false)
            .build()
    }

    /**
     * The shown notification rebuilt so the bubble stays but the notification is hidden from the shade,
     * and the re-post is silent. Null when it has no bubble metadata, or below Android 11.
     */
    fun quietBubble(context: Context, shown: Notification): Notification? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val old = shown.bubbleMetadata ?: return null
        val oldIntent = old.intent ?: return null
        val oldIcon = old.icon ?: return null
        val quiet = Notification.BubbleMetadata.Builder(oldIntent, oldIcon)
            .setDesiredHeight(old.desiredHeight)
            .setAutoExpandBubble(false)
            .setSuppressNotification(true)
            .build()
        return Notification.Builder.recoverBuilder(context, shown)
            .setBubbleMetadata(quiet)
            .setOnlyAlertOnce(true)
            .build()
    }
}
