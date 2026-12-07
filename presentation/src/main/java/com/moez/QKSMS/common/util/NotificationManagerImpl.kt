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
package dev.octoshrimpy.quik.common.util

import android.os.Bundle
import com.bumptech.glide.Glide
import dev.octoshrimpy.quik.classifier.InboxTab
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.widget.RemoteViews
import android.graphics.Color
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.app.TaskStackBuilder
import androidx.core.content.getSystemService
import dev.octoshrimpy.quik.R
import dev.octoshrimpy.quik.common.util.extensions.dpToPx
import dev.octoshrimpy.quik.common.util.extensions.fromRecipient
import dev.octoshrimpy.quik.common.util.extensions.toPerson
import dev.octoshrimpy.quik.extensions.isImage
import dev.octoshrimpy.quik.feature.compose.ComposeActivity
import dev.octoshrimpy.quik.feature.qkreply.QkReplyActivity
import dev.octoshrimpy.quik.manager.PermissionManager
import dev.octoshrimpy.quik.manager.ShortcutManager
import dev.octoshrimpy.quik.mapper.CursorToPartImpl
import dev.octoshrimpy.quik.receiver.BlockThreadReceiver
import dev.octoshrimpy.quik.receiver.DeleteMessagesReceiver
import dev.octoshrimpy.quik.receiver.MessageMarkReceiver
import dev.octoshrimpy.quik.receiver.RemoteMessagingReceiver
import dev.octoshrimpy.quik.receiver.SpeakThreadsReceiver
import dev.octoshrimpy.quik.repository.ContactRepository
import dev.octoshrimpy.quik.classifier.OtpDetector
import dev.octoshrimpy.quik.receiver.CopyCodeReceiver
import dev.octoshrimpy.quik.repository.ConversationRepository
import dev.octoshrimpy.quik.repository.MessageRepository
import dev.octoshrimpy.quik.util.PhoneNumberUtils
import dev.octoshrimpy.quik.model.Conversation
import dev.octoshrimpy.quik.util.Preferences
import dev.octoshrimpy.quik.util.tryOrNull
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import androidx.core.net.toUri
import dev.octoshrimpy.quik.receiver.ResendMessageReceiver

@Singleton
class NotificationManagerImpl @Inject constructor(
    private val context: Context,
    private val colors: Colors,
    private val conversationRepo: ConversationRepository,
    private val prefs: Preferences,
    private val messageRepo: MessageRepository,
    private val permissions: PermissionManager,
    private val phoneNumberUtils: PhoneNumberUtils,
    private val contactRepo: ContactRepository,
    private val shortcutManager: ShortcutManager,
    private val otpDetector: OtpDetector
) : dev.octoshrimpy.quik.manager.NotificationManager {

    companion object {
        const val DEFAULT_CHANNEL_ID = "notifications_default"
        const val BACKUP_RESTORE_CHANNEL_ID = "notifications_backup_restore"
        const val RECEIVING_WORKER_CHANNEL_ID = "notifications_receiving_worker"
        const val CLASSIFICATION_CHANNEL_ID = "notifications_classification"
        private const val EXTRA_NEWEST_MESSAGE_ID = "dev.octoshrimpy.quik.NEWEST_MESSAGE_ID"

        val MARK_TYPE_COUNT = MessageMarkReceiver.MarkType.values().size

        val VIBRATE_PATTERN = longArrayOf(0, 200, 0, 200)
    }

    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    init {
        // Make sure the default channel has been initialized
        createNotificationChannel()
    }

    /**
     * In order to not have conflicting pending intents for the same receiver,
     * let's generate one for each type of marking action.
     */
    fun MessageMarkReceiver.MarkType.getRequestCode(threadId: Long): Int {
        return threadId.toInt() * MARK_TYPE_COUNT + ordinal
    }

    // Required for running workers on Android 12 and older
    override fun getForegroundNotificationForWorkersOnOlderAndroids() =
        NotificationCompat.Builder(context, RECEIVING_WORKER_CHANNEL_ID)
            .setContentTitle(context.getString(R.string.notification_foreground_worker_title))
            .setContentText(context.getString(R.string.notification_foreground_worker_text))
            .setShowWhen(false)
            .setWhen(System.currentTimeMillis())
            .setSmallIcon(R.drawable.ic_notification_worker)
            .setColor(colors.theme().theme)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setSilent(true)
            .build()

    /**
     * Updates the notification for a particular conversation
     */
    override fun update(threadId: Long) {
        // If notifications are disabled, don't do anything
        if (!prefs.notifications(threadId).get()) {
            return
        }

        if (!permissions.hasNotifications()) {
            Timber.w("Cannot update notification because we don't have the notification permission")
            return
        }

        val messages = messageRepo.getUnreadUnseenMessages(threadId)

        // If there are no messages to be displayed, make sure that the notification is dismissed
        if (messages.isEmpty()) {
            Bubbles.clearThread(context, notificationManager, threadId)
            return
        }

        val conversation = conversationRepo.getConversation(threadId) ?: return

        // Category-level notification settings (Settings > Message Sorting > the per-category
        // notification screens). These were stored but never consulted until now. The more
        // restrictive of the two wins: switching a category off can't be undone by a conversation
        // sitting at its default.
        val category = categoryOf(conversation)
        if (!prefs.categoryNotifications(category).get()) {
            return
        }

        val lastRecipient = conversation.lastMessage?.let { lastMessage ->
            conversation.recipients.find { recipient ->
                phoneNumberUtils.compare(recipient.address, lastMessage.address)
            }
        } ?: conversation.recipients.firstOrNull()

        val contentIntent = Intent(context, ComposeActivity::class.java).putExtra("threadId", threadId)
        val taskStackBuilder = TaskStackBuilder.create(context)
                .addParentStack(ComposeActivity::class.java)
                .addNextIntent(contentIntent)
        val contentPI = taskStackBuilder.getPendingIntent(threadId.toInt(), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val seenIntent = Intent(context, MessageMarkReceiver::class.java)
            .putExtra("threadId", threadId)
            .putExtra("type", MessageMarkReceiver.MarkType.Seen.ordinal)
        val seenPI = PendingIntent.getBroadcast(
            context,
            MessageMarkReceiver.MarkType.Seen.getRequestCode(threadId),
            seenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        // We can't store a null preference, so map it to a null Uri if the pref string is empty
        val ringtone = prefs.ringtone(threadId).get()
                .takeIf { it.isNotEmpty() }
                ?.let(Uri::parse)
                ?.also { uri ->
                    // https://commonsware.com/blog/2016/09/07/notifications-sounds-android-7p0-aggravation.html
                    context.grantUriPermission("com.android.systemui", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }

        // Rebuilding the notification (a deleted message, a read elsewhere) stays quiet, but each new
        // text alerts, even while the previous one is still in the shade. The shown notification
        // remembers the newest message it alerted for.
        val newestId = messages.lastOrNull()?.id ?: 0L
        val shownNewestId = notificationManager.activeNotifications
                .firstOrNull { it.id == threadId.toInt() }
                ?.notification?.extras
                ?.takeIf { it.containsKey(EXTRA_NEWEST_MESSAGE_ID) }
                ?.getLong(EXTRA_NEWEST_MESSAGE_ID)

        val notification = NotificationCompat.Builder(context, getChannelIdForNotification(threadId))
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setColor(colors.theme(lastRecipient).theme)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setSmallIcon(R.drawable.ic_notification)
                .setNumber(messages.size)
                .setAutoCancel(true)
                .setOnlyAlertOnce(!alertsForNewest(shownNewestId, newestId))
                .addExtras(Bundle().apply { putLong(EXTRA_NEWEST_MESSAGE_ID, newestId) })
                .setContentIntent(contentPI)
                .setDeleteIntent(seenPI)
                .setLights(Color.WHITE, 500, 2000)
                .setWhen(conversation.lastMessage?.date ?: System.currentTimeMillis())
                .setVibrate(if (prefs.vibration(threadId).get()) VIBRATE_PATTERN else longArrayOf(0))

        // if preference set to silence notifications if no recipients in contacts
        if (prefs.silentNotContact.get() && run {
            val msgRecipientNumbers = conversation.recipients.map { it.address }

            // true if any message recipients are in device's contacts
            !contactRepo
                .getUnmanagedAllContacts()
                .flatMap { it.numbers }
                .map { it.address }
                .any { contactNumber ->
                    msgRecipientNumbers.any { phoneNumberUtils.compare(contactNumber, it) }
                }
        })
            notification.setSilent(true)
        else
            notification.setSound(ringtone)

    // Tell the notification if it's a group message
        val messagingStyle = NotificationCompat.MessagingStyle(Person.Builder().setName("Me").build())
        if (conversation.recipients.size >= 2) {
            messagingStyle.isGroupConversation = true
            messagingStyle.conversationTitle = conversation.getTitle()
        }

        // Add the messages to the notification. A reaction leads with its emoji, as in the inbox.
        val reactionEmoji = messageRepo.getReactionEmoji(messages.filter { it.isEmojiReaction }.map { it.id })
        messages.forEach { message ->
            val person = Person.Builder()

            if (!message.isMe()) {
                val recipient = conversation.recipients.find { recipient ->
                    phoneNumberUtils.compare(recipient.address, message.address)
                }

                if(recipient != null)
                    person.fromRecipient(recipient, context, colors)
            }

            NotificationCompat.MessagingStyle.Message(message.summaryWithReaction(reactionEmoji[message.id]), message.date, person.build()).apply {
                message.parts.firstOrNull { it.isImage() }?.let { part ->
                    setData(part.type, ContentUris.withAppendedId(CursorToPartImpl.CONTENT_URI, part.id))
                }
                messagingStyle.addMessage(this)
            }
        }

        // remove system generated contextual actions (they're generated from message links) unless
        // the user has explicitly set to allow message links
        notification.setAllowSystemGeneratedContextualActions(
            (prefs.messageLinkHandling.get() == Preferences.MESSAGE_LINK_HANDLING_ALLOW)
        )

        // Set the large icon
        val avatar = conversation.recipients.takeIf { it.size == 1 }
                ?.first()?.contact?.photoUri
                ?.let { photoUri ->
                    Glide.with(context)
                            .asBitmap()
                            .circleCrop()
                            .load(photoUri)
                            .submit(64.dpToPx(context), 64.dpToPx(context))
                }
                ?.let { futureGet -> tryOrNull(false) { futureGet.get() } }

        // Bind the notification contents based on the notification preview mode, with the
        // category's preview setting able to force content off but never back on
        val previewMode = when {
            prefs.categoryPreviews(category).get() -> prefs.notificationPreviews(threadId).get()
            else -> Preferences.NOTIFICATION_PREVIEWS_NONE
        }
        // A one-time code is drawn large instead (Settings > Message Sorting > Code notification
        // size), only when the newest unread message is the code and previews show message text.
        // It is left off a locked phone's lock screen entirely (it still sounds), whatever the phone's
        // lock screen settings. "Private" plus a public version only hides content when the phone is
        // set to hide it, and Android ignores an app's lock screen setting on a channel.
        val newest = messages.last()
        val code = newest?.takeIf { it.isOtp }?.let { otpDetector.extractCode(it.getText()) }
        val codeTextSize = when (prefs.otpNotificationSize.get()) {
            Preferences.OTP_NOTIFICATION_LARGE -> 24f
            Preferences.OTP_NOTIFICATION_LARGER -> 30f
            Preferences.OTP_NOTIFICATION_HUGE -> 36f
            else -> null
        }
        if (code != null && codeTextSize != null && previewMode == Preferences.NOTIFICATION_PREVIEWS_ALL) {
            val codeView = RemoteViews(context.packageName, R.layout.notification_otp_code).apply {
                setTextViewText(R.id.sender, conversation.getTitle())
                setTextViewText(R.id.code, code)
                setTextViewTextSize(R.id.code, TypedValue.COMPLEX_UNIT_SP, codeTextSize)
            }
            val copyIntent = Intent(context, CopyCodeReceiver::class.java)
                    .putExtra(CopyCodeReceiver.EXTRA_CODE, code)
            val copyPI = PendingIntent.getBroadcast(context, threadId.toInt(), copyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            notification
                    .setLargeIcon(avatar)
                    .setContentTitle(conversation.getTitle())
                    .setContentText(newest.getText())
                    .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                    .setCustomContentView(codeView)
                    .setCustomBigContentView(codeView)
                    .setCustomHeadsUpContentView(codeView)
                    .setVisibility(NotificationCompat.VISIBILITY_SECRET)

            // Copy it on arrival, once per message: this also runs whenever the conversation's
            // notification is rebuilt (e.g. after a delete)
            if (prefs.lastAutoCopiedCodeMessageId.get() != newest.id) {
                prefs.lastAutoCopiedCodeMessageId.set(newest.id)
                Handler(Looper.getMainLooper()).post { CopyCodeReceiver.copy(context, code) }
            }
            notification
                    .addAction(NotificationCompat.Action.Builder(R.drawable.ic_content_copy_black_24dp,
                            context.getString(R.string.notification_copy_code), copyPI)
                            .setShowsUserInterface(false)
                            .build())
        } else when (previewMode) {
            Preferences.NOTIFICATION_PREVIEWS_ALL -> {
                notification
                        .setLargeIcon(avatar)
                        .setStyle(messagingStyle)
            }

            Preferences.NOTIFICATION_PREVIEWS_NAME -> {
                notification
                        .setLargeIcon(avatar)
                        .setContentTitle(conversation.getTitle())
                        .setContentText(context.resources.getQuantityString(
                                R.plurals.notification_new_messages, messages.size, messages.size))
            }

            Preferences.NOTIFICATION_PREVIEWS_NONE -> {
                notification
                        .setContentTitle(context.getString(R.string.app_name))
                        .setContentText(context.resources.getQuantityString(
                                R.plurals.notification_new_messages, messages.size, messages.size))
            }
        }

        // Add all of the people from this conversation to the notification, so that the system can
        // appropriately bypass DND mode
        conversation.recipients.forEach { recipient ->
            notification.addPerson(recipient.toPerson(context, colors))
        }

        // Add the action buttons
        val actionLabels = context.resources.getStringArray(R.array.notification_actions)
        listOf(prefs.notifAction1, prefs.notifAction2, prefs.notifAction3)
                .map { preference -> preference.get() }
                .distinct()
                .mapNotNull { action ->
                    when (action) {
                        Preferences.NOTIFICATION_ACTION_ARCHIVE -> {
                            val intent = Intent(context, MessageMarkReceiver::class.java)
                                .putExtra("threadId", threadId)
                                .putExtra("type", MessageMarkReceiver.MarkType.Archived.ordinal)
                            val pi = PendingIntent.getBroadcast(
                                context,
                                MessageMarkReceiver.MarkType.Archived.getRequestCode(threadId),
                                intent,
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                            NotificationCompat.Action.Builder(R.drawable.ic_archive_white_24dp, actionLabels[action], pi)
                                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_ARCHIVE).build()
                        }

                        Preferences.NOTIFICATION_ACTION_DELETE -> {
                            val messageIds = messages.map { it.id }.toLongArray()
                            val intent = Intent(context, DeleteMessagesReceiver::class.java)
                                    .putExtra("threadId", threadId)
                                    .putExtra("messageIds", messageIds)
                            val pi = PendingIntent.getBroadcast(context, threadId.toInt(), intent,
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                            NotificationCompat.Action.Builder(R.drawable.ic_delete_white_24dp, actionLabels[action], pi)
                                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_DELETE).build()
                        }

                        Preferences.NOTIFICATION_ACTION_BLOCK -> {
                            val intent = Intent(context, BlockThreadReceiver::class.java).putExtra("threadId", threadId)
                            val pi = PendingIntent.getBroadcast(context, threadId.toInt(), intent,
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                            NotificationCompat.Action.Builder(R.drawable.ic_block_white_24dp, actionLabels[action], pi)
                                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MUTE).build()
                        }

                        Preferences.NOTIFICATION_ACTION_READ -> {
                            val intent = Intent(context, MessageMarkReceiver::class.java)
                                .putExtra("threadId", threadId)
                                .putExtra("type", MessageMarkReceiver.MarkType.Read.ordinal)
                            val pi = PendingIntent.getBroadcast(
                                context,
                                MessageMarkReceiver.MarkType.Read.getRequestCode(threadId),
                                intent,
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                            // setShowsUserInterface(false): Android Auto's messaging guidelines
                            // call for it on both the mark-as-read and reply actions, since a car
                            // can't show UI. NotificationCompat defaults it to true, which is what
                            // every action here used to get - not confirmed on a car whether that
                            // was actually stopping Auto from using them.
                            NotificationCompat.Action.Builder(R.drawable.ic_check_white_24dp, actionLabels[action], pi)
                                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                                    .setShowsUserInterface(false)
                                    .build()
                        }

                        Preferences.NOTIFICATION_ACTION_REPLY -> {
                            if (Build.VERSION.SDK_INT >= 24) {
                                getReplyAction(threadId)
                            } else {
                                val intent = Intent(context, QkReplyActivity::class.java).putExtra("threadId", threadId)
                                val pi = PendingIntent.getActivity(context, threadId.toInt(), intent,
                                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                                NotificationCompat.Action
                                        .Builder(R.drawable.ic_reply_white_24dp, actionLabels[action], pi)
                                        .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).build()
                            }
                        }

                        Preferences.NOTIFICATION_ACTION_CALL -> {
                            val address = conversation.recipients[0]?.address
                            val intentAction = if (permissions.hasCalling()) Intent.ACTION_CALL else Intent.ACTION_DIAL
                            val intent = Intent(intentAction, "tel:$address".toUri())
                            val pi = PendingIntent.getActivity(context, threadId.toInt(), intent,
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                            NotificationCompat.Action.Builder(R.drawable.ic_call_white_24dp, actionLabels[action], pi)
                                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_CALL).build()
                        }

                        Preferences.NOTIFICATION_ACTION_SPEAK -> {
                            val intent = Intent(context, SpeakThreadsReceiver::class.java).putExtra("threadId", threadId)
                            val pi = PendingIntent.getBroadcast(context, 0, intent,
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                            NotificationCompat.Action.Builder(R.drawable.ic_speaker_black_24dp, actionLabels[action], pi)
                                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_NONE).build()
                        }

                        else -> null
                    }
                }
                .forEach { notification.addAction(it) }

        if (prefs.qkreply.get()) {
            if (OverlayPermission.needed(context)) {
                // Android 10+ blocks (silently) a background app opening the popup unless it may
                // "display over other apps"; the notification below still shows as usual.
                Timber.w("QRF Reply is on but 'Display over other apps' isn't allowed; showing notification only")
            } else {
                notification.priority = NotificationCompat.PRIORITY_DEFAULT

                val intent = Intent(context, QkReplyActivity::class.java)
                        .putExtra("threadId", threadId)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

                context.startActivity(intent)
            }
        }
        val sc = shortcutManager.getOrCreateShortcut(threadId)
        notification.setShortcutInfo(sc)
        // Android won't bubble a notification that has no shortcut
        if (prefs.bubbles.get() && Bubbles.supported() && sc != null) {
            notification.setBubbleMetadata(Bubbles.metadata(context, threadId))
        }
        notificationManager.notify(threadId.toInt(), notification.build())

        // Wake screen
        if (prefs.wakeScreen(threadId).get()) {
            context.getSystemService<PowerManager>()?.let { powerManager ->
                if (!powerManager.isInteractive) {
                    // No replacement lets a notification turn the screen on (Android points to
                    // full-screen activities instead), and these still work
                    @Suppress("DEPRECATION")
                    val flags = PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP
                    val wakeLock = powerManager.newWakeLock(flags, context.packageName)
                    wakeLock.acquire(5000)
                }
            }
        }
    }

    override fun showBubble(threadId: Long): Boolean {
        if (!Bubbles.supported() || !permissions.hasNotifications()) return false
        val conversation = conversationRepo.getConversation(threadId) ?: return false
        // Android won't bubble a notification that has no shortcut
        val shortcut = shortcutManager.getOrCreateShortcut(threadId) ?: return false

        // The notification itself stays hidden, but Android bubbles only conversation notifications,
        // which need a message. The conversation's name stands in, so no message text is copied.
        val style = NotificationCompat.MessagingStyle(Person.Builder().setName("Me").build())
        if (conversation.recipients.size >= 2) {
            style.isGroupConversation = true
            style.conversationTitle = conversation.getTitle()
        }
        val sender = Person.Builder().apply {
            conversation.recipients.firstOrNull()?.let { fromRecipient(it, context, colors) } ?: setName(conversation.getTitle())
        }.build()
        style.addMessage(conversation.getTitle(), conversation.lastMessage?.date ?: System.currentTimeMillis(), sender)

        val contentIntent = Intent(context, ComposeActivity::class.java).putExtra("threadId", threadId)
        val contentPI = PendingIntent.getActivity(context, threadId.toInt(), contentIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val notification = NotificationCompat.Builder(context, getChannelIdForNotification(threadId))
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setSmallIcon(R.drawable.ic_notification)
                .setStyle(style)
                .setContentIntent(contentPI)
                .setShortcutInfo(shortcut)
                .setSilent(true)
                .setBubbleMetadata(Bubbles.metadata(context, threadId, open = true))
                .build()
        return Bubbles.postAndConfirm(notificationManager, threadId.toInt(), notification)
    }

    override fun notifyFailed(msgId: Long) {
        val message = messageRepo.getMessage(msgId)

        if (message == null || !message.isFailedMessage()) {
            return
        }

        val conversation = conversationRepo.getConversation(message.threadId) ?: return
        val lastRecipient = conversation.lastMessage?.let { lastMessage ->
            conversation.recipients.find { recipient ->
                phoneNumberUtils.compare(recipient.address, lastMessage.address)
            }
        } ?: conversation.recipients.firstOrNull()

        val threadId = conversation.id

        val contentIntent = Intent(context, ComposeActivity::class.java).putExtra("threadId", threadId)
        val taskStackBuilder = TaskStackBuilder.create(context)
            .addParentStack(ComposeActivity::class.java)
            .addNextIntent(contentIntent)
        val contentPI = taskStackBuilder.getPendingIntent(threadId.toInt(), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        //Action for resending a failed message
        val resendIntent = Intent(context, ResendMessageReceiver::class.java).apply {
            putExtra("id", message.id)
        }
        val resendPendingIntent = PendingIntent.getBroadcast(
            context,
            message.id.toInt(),
            resendIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val resendAction = NotificationCompat.Action.Builder(
            R.drawable.ic_send_black_24dp,
            context.getString(R.string.notification_message_failed_action),
            resendPendingIntent
        )
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_NONE)
            .build()

        val notification = NotificationCompat.Builder(context, getChannelIdForNotification(threadId))
                .setContentTitle(context.getString(R.string.notification_message_failed_title))
                .setContentText(context.getString(R.string.notification_message_failed_text, conversation.getTitle()))
                .addAction(resendAction)
                .setColor(colors.theme(lastRecipient).theme)
                .setPriority(NotificationManagerCompat.IMPORTANCE_MAX)
                .setSmallIcon(R.drawable.ic_notification_failed)
                .setAutoCancel(true)
                .setContentIntent(contentPI)
                .setSound(Uri.parse(prefs.ringtone(threadId).get()))
                .setLights(Color.WHITE, 500, 2000)
                .setVibrate(if (prefs.vibration(threadId).get()) VIBRATE_PATTERN else longArrayOf(0))

        notificationManager.notify(threadId.toInt() + 100000, notification.build())
    }

    private fun getReplyAction(threadId: Long): NotificationCompat.Action {
        val replyIntent = Intent(context, RemoteMessagingReceiver::class.java).putExtra("threadId", threadId)
        val replyPI = PendingIntent.getBroadcast(context, threadId.toInt(), replyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)

        val title = context.resources.getStringArray(R.array.notification_actions)[
                Preferences.NOTIFICATION_ACTION_REPLY]
        val responseSet = context.resources.getStringArray(R.array.qk_responses)
        val remoteInput = RemoteInput.Builder("body")
                .setLabel(title)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            remoteInput.setChoices(responseSet)
        }

        // See the mark-as-read action above for why this is false. The reply action is how a
        // reply sent from Android Auto reaches RemoteMessagingReceiver.
        return NotificationCompat.Action.Builder(R.drawable.ic_reply_white_24dp, title, replyPI)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .setShowsUserInterface(false)
                // Lets Android and a paired watch offer suggested replies (#169)
                .setAllowGeneratedReplies(true)
                .addRemoteInput(remoteInput.build())
                .build()
    }

    /**
     * Creates a notification channel for the given conversation
     */
    override fun createNotificationChannel(threadId: Long) {

        // Only proceed if the android version supports notification channels
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return
        }

        val channels: List<NotificationChannel> = when (threadId) {
            0L -> listOf(
                NotificationChannel(
                    DEFAULT_CHANNEL_ID,
                    "Default",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    enableLights(true)
                    lightColor = Color.WHITE
                    enableVibration(true)
                    vibrationPattern = VIBRATE_PATTERN
                },
                NotificationChannel(
                    RECEIVING_WORKER_CHANNEL_ID,
                    context.getString(R.string.notification_foreground_worker_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    enableLights(false)
                    enableVibration(false)
                },
            )

            else -> {
                if (getNotificationChannel(threadId) != null) return
                val conversation = conversationRepo.getConversation(threadId) ?: return
                val channelId = buildNotificationChannelId(threadId)
                val title = conversation.getTitle()
                listOf(
                    NotificationChannel(channelId, title, NotificationManager.IMPORTANCE_HIGH).apply {
                        enableLights(true)
                        lightColor = Color.WHITE
                        enableVibration(true)
                        vibrationPattern = VIBRATE_PATTERN
                        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                        setSound(prefs.ringtone().get().let(Uri::parse), AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build())
                    }
                )
            }
        }

        for (channel in channels)
            notificationManager.createNotificationChannel(channel)
    }

    /**
     * Returns the notification channel for the given conversation, or null if it doesn't exist
     */
    private fun getNotificationChannel(threadId: Long): NotificationChannel? {
        val channelId = buildNotificationChannelId(threadId)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return notificationManager.notificationChannels
                    .find { channel -> channel.id == channelId }
        }

        return null
    }

    /**
     * Returns the channel id that should be used for a notification based on the threadId
     *
     * If a notification channel for the conversation exists, use the id for that. Otherwise return
     * the default channel id
     */
    /**
     * Which category a conversation counts as, resolved the same way the inbox tabs do it (see
     * ConversationRepositoryImpl.getConversationsByCategoryBase): a manual override wins, otherwise
     * the last message's category, and anything that isn't transactional or promotional is
     * personal. Kept deliberately identical so a conversation can't sit under one tab while its
     * notifications follow another category's settings.
     */
    private fun categoryOf(conversation: Conversation): String = InboxTab.of(conversation)

    private fun getChannelIdForNotification(threadId: Long): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return getNotificationChannel(threadId)?.id ?: DEFAULT_CHANNEL_ID
        }

        return DEFAULT_CHANNEL_ID
    }

    /**
     * Formats a notification channel id for a given thread id, whether the channel exists or not
     */
    override fun buildNotificationChannelId(threadId: Long): String {
        return when (threadId) {
            0L -> DEFAULT_CHANNEL_ID
            else -> "notifications_$threadId"
        }
    }

    override fun getNotificationForBackup(): NotificationCompat.Builder {
        if (Build.VERSION.SDK_INT >= 26) {
            val name = context.getString(R.string.backup_notification_channel_name)
            val importance = NotificationManager.IMPORTANCE_LOW
            val channel = NotificationChannel(BACKUP_RESTORE_CHANNEL_ID, name, importance)
            val notificationManager = context.getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }

        return NotificationCompat.Builder(context, BACKUP_RESTORE_CHANNEL_ID)
                .setContentTitle(context.getString(R.string.backup_restoring))
                .setShowWhen(false)
                .setWhen(System.currentTimeMillis()) // Set this anyway in case it's shown
                .setSmallIcon(R.drawable.ic_file_download_black_24dp)
                .setColor(colors.theme().theme)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setProgress(0, 0, true)
                .setOngoing(true)
    }

    override fun getNotificationForClassification(): NotificationCompat.Builder {
        if (Build.VERSION.SDK_INT >= 26) {
            val name = context.getString(R.string.message_sorting_notification_channel_name)
            val importance = NotificationManager.IMPORTANCE_LOW
            val channel = NotificationChannel(CLASSIFICATION_CHANNEL_ID, name, importance)
            val notificationManager = context.getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }

        return NotificationCompat.Builder(context, CLASSIFICATION_CHANNEL_ID)
                .setContentTitle(context.getString(R.string.message_sorting_classifying))
                .setShowWhen(false)
                .setWhen(System.currentTimeMillis())
                .setSmallIcon(R.drawable.ic_sync_black_24dp)
                .setColor(colors.theme().theme)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setProgress(0, 0, true)
                .setOngoing(true)
    }

    override fun cancel(i: Int) {
        notificationManager.cancel(i)
    }

}

/** Whether a conversation's rebuilt notification should alert: only for a text newer than the shown one's. */
internal fun alertsForNewest(shownNewestId: Long?, newestId: Long): Boolean =
    shownNewestId == null || newestId > shownNewestId
