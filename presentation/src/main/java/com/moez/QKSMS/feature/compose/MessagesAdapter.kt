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

import dev.octoshrimpy.quik.common.util.AccessibilityText
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.ViewCompat
import androidx.core.view.AccessibilityDelegateCompat
import kotlinx.coroutines.launch
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import dev.octoshrimpy.quik.common.util.extensions.events
import android.os.SystemClock
import com.bumptech.glide.Glide
import android.animation.ObjectAnimator
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Layout
import android.text.Spannable
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.StyleSpan
import android.text.style.URLSpan
import android.text.util.Linkify
import android.annotation.SuppressLint
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.TextView
import androidx.core.net.toUri
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.moez.QKSMS.common.QkMediaPlayer
import dev.octoshrimpy.quik.R
import dev.octoshrimpy.quik.common.base.QkListAdapter
import dev.octoshrimpy.quik.common.base.QkViewHolder
import dev.octoshrimpy.quik.common.util.Colors
import dev.octoshrimpy.quik.common.util.DateFormatter
import dev.octoshrimpy.quik.common.util.LinkPreviewRepository
import dev.octoshrimpy.quik.common.util.TextViewStyler
import dev.octoshrimpy.quik.common.util.extensions.dpToPx
import dev.octoshrimpy.quik.common.util.extensions.setBackgroundTint
import dev.octoshrimpy.quik.common.util.extensions.setPadding
import dev.octoshrimpy.quik.common.util.extensions.setTint
import dev.octoshrimpy.quik.common.util.extensions.setVisible
import dev.octoshrimpy.quik.common.util.extensions.withAlpha
import dev.octoshrimpy.quik.compat.SubscriptionManagerCompat
import dev.octoshrimpy.quik.extensions.isSmil
import dev.octoshrimpy.quik.extensions.isText
import dev.octoshrimpy.quik.extensions.joinTo
import dev.octoshrimpy.quik.extensions.millisecondsToMinutes
import dev.octoshrimpy.quik.extensions.truncateWithEllipses
import dev.octoshrimpy.quik.feature.compose.BubbleUtils.canGroup
import dev.octoshrimpy.quik.feature.compose.BubbleUtils.getBubble
import dev.octoshrimpy.quik.feature.compose.part.PartsAdapter
import dev.octoshrimpy.quik.feature.extensions.isEmojiOnly
import dev.octoshrimpy.quik.model.Conversation
import dev.octoshrimpy.quik.model.Message
import dev.octoshrimpy.quik.model.Recipient
import dev.octoshrimpy.quik.databinding.MessageListItemInBinding
import dev.octoshrimpy.quik.databinding.MessageListItemOutBinding
import dev.octoshrimpy.quik.util.PhoneNumberUtils
import dev.octoshrimpy.quik.util.Preferences
import dev.octoshrimpy.quik.util.ReactionEligibility
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import timber.log.Timber
import java.util.*
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Provider

class MessagesAdapter @Inject constructor(
    subscriptionManager: SubscriptionManagerCompat,
    private val context: Context,
    private val colors: Colors,
    private val dateFormatter: DateFormatter,
    private val linkPreviewRepository: LinkPreviewRepository,
    private val partsAdapterProvider: Provider<PartsAdapter>,
    private val phoneNumberUtils: PhoneNumberUtils,
    private val prefs: Preferences,
    private val textViewStyler: TextViewStyler,
) : QkListAdapter<Message, QkViewHolder>(itemId = { it.id }) {
    class AudioState(
        var partId: Long = -1,
        var state: QkMediaPlayer.PlayingState = QkMediaPlayer.PlayingState.Stopped,
        var seekBarUpdater: Job? = null,
        var viewHolder: QkViewHolder? = null
    )

    companion object {
        private const val VIEW_TYPE_MESSAGE_IN = 0
        private const val VIEW_TYPE_MESSAGE_OUT = 1

        private const val MAX_MESSAGE_DISPLAY_LENGTH = 5000
    }

    // click events passed back to compose view model
    val partClicks = events<Long>()
    val partSaveClicks = events<Long>()
    val messageLinkClicks = events<Uri>()
    val cancelSendingClicks = events<Long>()
    val sendNowClicks = events<Long>()
    val resendClicks = events<Long>()
    val partContextMenuRegistrar = events<View>()
    val reactionClicks = events<Long>()

    /** A long-press that left exactly one message selected, on a message that can be reacted to (#162). */
    val reactionRequests = events<ReactionRequest>()

    /** Whether this conversation sends to a group as one message; groups sent as separate texts get no reactions. */
    var sendAsGroup = true

    var threadData: Pair<Conversation, List<Message>>? = null
        set(value) {
            if (field === value) return

            val sameMessages = field?.second === value?.second
            field = value
            contactCache.clear()

            // Only the conversation changed (a contact renamed, #81): redraw the rows so they show
            // the new name; giving the list the same messages again wouldn't redraw anything
            if (sameMessages) notifyItemRangeChanged(0, itemCount)
            else updateData(value?.second)
        }

    /**
     * Safely return the conversation, if available
     */
    private val conversation: Conversation?
        get() = threadData?.first

    private val contactCache = ContactCache()
    private val expanded = HashMap<Long, Boolean>()
    private val subs = subscriptionManager.activeSubscriptionInfoList

    var theme: Colors.Theme = colors.theme()

    private val audioState = AudioState()

    /** Stops the voice-message progress timer; call when the screen goes away. */
    fun releaseAudio() {
        audioState.seekBarUpdater?.cancel()
        audioState.seekBarUpdater = null
        audioState.viewHolder = null
    }

    // The text's touch listener only watches for double-taps and returns false, so the text's own
    // click handling (and performClick) still runs
    @SuppressLint("ClickableViewAccessibility")
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): QkViewHolder {
        // Use the parent's context to inflate the layout, otherwise link clicks will crash the app
        val inflater = LayoutInflater.from(parent.context)

        val view: View
        val body: TextView
        val parts: View
        val status: View

        if (viewType == VIEW_TYPE_MESSAGE_OUT) {
            val binding = MessageListItemOutBinding.inflate(inflater, parent, false)
            view = binding.root
            body = binding.body
            parts = binding.parts
            status = binding.status
            binding.cancelIcon.setTint(theme.accent)
            binding.cancel.setTint(theme.accent)
            binding.sendNowIcon.setTint(theme.accent)
            binding.resendIcon.setTint(theme.accent)
        } else {
            val binding = MessageListItemInBinding.inflate(inflater, parent, false)
            view = binding.root
            body = binding.body
            parts = binding.parts
            status = binding.status
        }

        body.hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE

        // TalkBack reads who sent the message, when and its state before the text (#171). Set on the
        // node's text, not a description, so links in the text stay reachable.
        ViewCompat.setAccessibilityDelegate(body, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                val label = host.getTag(R.id.accessibility_label) as? String ?: return
                info.text = SpannableStringBuilder(label).append(": ").append((host as TextView).text)
            }
        })

        // register recycler view with compose activity for context menus
        partContextMenuRegistrar.tryEmit(parts)

        return QkViewHolder(view).apply {
            view.setOnClickListener {
                getItem(bindingAdapterPosition)?.let {
                    when (toggleSelection(it.id, false)) {
                        true -> view.isActivated = isSelected(it.id)
                        false -> {
                            expanded[it.id] = status.visibility != View.VISIBLE
                            notifyItemChanged(bindingAdapterPosition)
                        }
                    }
                }
            }
            // The row sits over the bubble: the text when there is some, else the attachments
            fun bubble() = if (body.isVisible) body else parts
            view.setOnLongClickListener {
                getItem(bindingAdapterPosition)?.let { message ->
                    longPressed(message, view, anchor = bubble(), partsList = null, part = null)
                }
                true
            }
            // Long-press on the text itself selects the message too (it used to start text
            // selection). Double-tap selects text instead: it asks the text for a long-press,
            // which this listener then leaves to Android's own word selection.
            var selectTextNext = false
            body.setOnLongClickListener {
                if (selectTextNext) {
                    selectTextNext = false
                    return@setOnLongClickListener false
                }
                getItem(bindingAdapterPosition)?.let { message ->
                    longPressed(message, view, anchor = body, partsList = null, part = null)
                }
                true
            }
            val doubleTaps = GestureDetector(body.context, object : GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    selectTextNext = true
                    body.performLongClick(e.x, e.y)
                    return true
                }
            })
            // Only watches: the text still gets every touch, so links and selection handles work
            body.setOnTouchListener { _, event -> doubleTaps.onTouchEvent(event); false }
        }
    }

    /**
     * Long-press on a message or one of its attachments: toggles its selection as before, and asks
     * for the reaction row when that leaves just this message selected.
     */
    private fun longPressed(message: Message, row: View, anchor: View, partsList: RecyclerView?, part: View?) {
        // On an attachment the row can't be shown for (or while other messages are selected), keep
        // the old long-press: its Save / Save all menu, the only way to save a voice message
        if (part != null && partsList != null &&
            (selectionSize > 0 || !ReactionEligibility.canReact(message, conversation?.recipients?.size ?: 1, sendAsGroup))) {
            partsList.showContextMenuForChild(part)
            return
        }
        toggleSelection(message.id)
        row.isActivated = isSelected(message.id)
        val recipients = conversation?.recipients?.size ?: 1
        if (selectionSize == 1 && isSelected(message.id) && ReactionEligibility.canReact(message, recipients, sendAsGroup)) {
            reactionRequests.tryEmit(ReactionRequest(
                message.id, anchor, partsList, part, alignEnd = message.isMe(),
                hasText = message.getText(false).isNotBlank(),
            ))
        }
    }

    /** Starts Android's text selection on [messageId]'s text, if its row is on screen (#213). */
    fun selectText(list: RecyclerView, messageId: Long) {
        val position = (0 until itemCount).firstOrNull { getItem(it)?.id == messageId } ?: return
        val body = list.findViewHolderForAdapterPosition(position)?.itemView?.findViewById<TextView>(R.id.body) ?: return
        // The whole text, ready to narrow down. The accessibility action is how TextView starts a
        // selection with its handles and Copy toolbar from code; a long-press from code (what
        // double-tap uses) waits for a finger to lift before showing them.
        body.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, body.text.length)
        })
    }

    /** When the thread was opened (elapsedRealtime), for the "first shown" log; 0 = don't log. */
    var openedAt = 0L

    override fun onBindViewHolder(holder: QkViewHolder, position: Int) {
        if (openedAt != 0L) {
            Timber.i("Thread first shown: $itemCount messages, ${SystemClock.elapsedRealtime() - openedAt} ms after opening")
            openedAt = 0L
        }
        val message = getItem(position) ?: return
        val previous = if (position == 0) null else getItem(position - 1)
        val next = if (position == itemCount - 1) null else getItem(position + 1)

        val theme = when (message.isOutgoingMessage()) {
            true -> colors.theme()
            false -> colors.theme(contactCache[message.address])
        }

        // Update the selected state
        holder.itemView.isActivated = isSelected(message.id) || highlight == message.id

        // Get views based on message type
        val isOutgoing = message.isMe()
        val timestamp: TextView
        val simIndex: TextView
        val sim: ImageView
        val star: ImageView
        val body: TextView
        val parts: androidx.recyclerview.widget.RecyclerView
        val reactions: View
        val reactionText: TextView
        val status: TextView
        val linkPreview: View
        val linkPreviewThumbnail: ImageView
        val linkPreviewTitle: TextView
        val linkPreviewDescription: TextView
        val linkPreviewFavicon: ImageView
        val linkPreviewHost: TextView

        if (isOutgoing) {
            val binding = MessageListItemOutBinding.bind(holder.itemView)
            timestamp = binding.timestamp
            simIndex = binding.simIndex
            sim = binding.sim
            star = binding.star
            body = binding.body
            parts = binding.parts
            reactions = binding.reactions
            reactionText = binding.reactionText
            status = binding.status
            linkPreview = binding.linkPreview
            linkPreviewThumbnail = binding.linkPreviewThumbnail
            linkPreviewTitle = binding.linkPreviewTitle
            linkPreviewDescription = binding.linkPreviewDescription
            linkPreviewFavicon = binding.linkPreviewFavicon
            linkPreviewHost = binding.linkPreviewHost

            // bind the cancelFrame (cancel button) and send now button
            val isCancellable = message.isSending() && message.date > System.currentTimeMillis()

            if (isCancellable) {
                binding.cancelFrame.visibility = View.VISIBLE
                binding.sendNowIcon.visibility = View.VISIBLE

                binding.cancelFrame.setOnClickListener { cancelSendingClicks.tryEmit(message.id) }
                binding.sendNowIcon.setOnClickListener { sendNowClicks.tryEmit(message.id) }

                binding.cancel.progress = 2

                val delay = when (prefs.sendDelay.get()) {
                    Preferences.SEND_DELAY_SHORT -> 3000
                    Preferences.SEND_DELAY_MEDIUM -> 5000
                    Preferences.SEND_DELAY_LONG -> 10000
                    else -> 0
                }
                val progress =
                    (1 - (message.date - System.currentTimeMillis()) / delay.toFloat()) * 100

                ObjectAnimator.ofInt(binding.cancel, "progress", progress.toInt(), 100)
                    .setDuration(message.date - System.currentTimeMillis())
                    .start()
            } else {
                binding.cancelFrame.visibility = View.GONE
                binding.sendNowIcon.visibility = View.GONE

                binding.cancelFrame.setOnClickListener(null)
                binding.sendNowIcon.setOnClickListener(null)
            }

            // bind the resend icon view
            if (message.isFailedMessage()) {
                binding.resendIcon.visibility = View.VISIBLE
                // A listener replaces the previous one; clicks().subscribe() added one more each bind
                binding.resendIcon.setOnClickListener {
                    resendClicks.tryEmit(message.id)
                    binding.resendIcon.visibility = View.GONE
                }
            } else {
                binding.resendIcon.visibility = View.GONE
            }

            body.apply {
                highlightColor = theme.accent.withAlpha(0x5d)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    textSelectHandle?.setTint(theme.accent.withAlpha(0xad))
                    textSelectHandleLeft?.setTint(theme.accent.withAlpha(0xad))
                    textSelectHandleRight?.setTint(theme.accent.withAlpha(0xad))
                }
            }
        } else {
            val binding = MessageListItemInBinding.bind(holder.itemView)
            timestamp = binding.timestamp
            simIndex = binding.simIndex
            sim = binding.sim
            star = binding.star
            body = binding.body
            parts = binding.parts
            reactions = binding.reactions
            reactionText = binding.reactionText
            status = binding.status
            linkPreview = binding.linkPreview
            linkPreviewThumbnail = binding.linkPreviewThumbnail
            linkPreviewTitle = binding.linkPreviewTitle
            linkPreviewDescription = binding.linkPreviewDescription
            linkPreviewFavicon = binding.linkPreviewFavicon
            linkPreviewHost = binding.linkPreviewHost

            // Bind the avatar and bubble colour
            binding.avatar.apply {
                setRecipient(contactCache[message.address])
                setVisible(!canGroup(message, next), View.INVISIBLE)
            }

            body.apply {
                setTextColor(theme.onContainer)
                setBackgroundTint(theme.container)
                highlightColor = theme.onContainer.withAlpha(0x5d)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    textSelectHandle?.setTint(theme.onContainer.withAlpha(0x7d))
                    textSelectHandleLeft?.setTint(theme.onContainer.withAlpha(0x7d))
                    textSelectHandleRight?.setTint(theme.onContainer.withAlpha(0x7d))
                }
            }
        }

        val subject = message.getCleansedSubject()

        var isMsgTextTruncated: Boolean

        // get message text to display, which may need to be truncated
        val displayText = subject.joinTo(message.getText(false), "\n").let {
            isMsgTextTruncated = (it.length > MAX_MESSAGE_DISPLAY_LENGTH)

            // make subject sub-string bold, if subject is not blank
            if (subject.isNotBlank())
                SpannableString(it.truncateWithEllipses(MAX_MESSAGE_DISPLAY_LENGTH)).apply {
                    setSpan(
                        StyleSpan(Typeface.BOLD),
                        0,
                        subject.length,
                        Spannable.SPAN_INCLUSIVE_EXCLUSIVE
                    )
                }
            else
                it.truncateWithEllipses(MAX_MESSAGE_DISPLAY_LENGTH)
        }

        // Bind the star. Starring is per-message, so the indicator belongs on the bubble itself -
        // without it the only evidence a message is starred is the Starred tab.
        star.setVisible(message.isStarred)

        // Bind the message status
        bindStatus(status, isMsgTextTruncated, message, next)

        // Bind the timestamp
        val subscription = subs.find { it.subscriptionId == message.subId }

        timestamp.apply {
            text = dateFormatter.getMessageTimestamp(message.date)
            setVisible(
                    ((message.date - (previous?.date ?: 0))
                        .millisecondsToMinutes() >= BubbleUtils.TIMESTAMP_THRESHOLD) ||
                            (message.subId != previous?.subId) &&
                            (subscription != null)
            )
        }

        simIndex.text = subscription?.simSlotIndex?.plus(1)?.toString()

        ((message.subId != previous?.subId) && (subscription != null) && (subs.size > 1)).also {
            sim.setVisible(it)
            simIndex.setVisible(it)
        }

        // Bind the grouping
        holder.itemView.setPadding(
            bottom = if (canGroup(message, next)) 0 else 16.dpToPx(context)
        )

        // Bind the body text
        val emojiOnly = displayText.isEmojiOnly()
        if (prefs.pinchToZoom.get()) {
            // Pinch-to-zoom replaces the fixed Font size setting for the thread entirely
            val baseSize = if (emojiOnly) TextViewStyler.PINCH_ZOOM_BASE_EMOJI else TextViewStyler.PINCH_ZOOM_BASE_PRIMARY
            body.textSize = baseSize * prefs.messageTextScale.get()
        } else {
            textViewStyler.setTextSize(
                body,
                when (emojiOnly) {
                    true -> TextViewStyler.SIZE_EMOJI
                    false -> TextViewStyler.SIZE_PRIMARY
                }
            )
        }

        val spanString = SpannableStringBuilder(displayText)

        when (prefs.messageLinkHandling.get()) {
            Preferences.MESSAGE_LINK_HANDLING_BLOCK -> body.autoLinkMask = 0
            Preferences.MESSAGE_LINK_HANDLING_ASK -> {
                //  manually handle link clicks if user has set to ask before opening links
                body.apply {
                    isClickable = false
                    linksClickable = false
                    movementMethod = LinkMovementMethod.getInstance()

                    Linkify.addLinks(spanString, autoLinkMask)
                }

                spanString.apply {
                    for (span in getSpans(0, length, URLSpan::class.java)) {
                        // set handler for when user touches a link into new span
                        setSpan(
                            object : ClickableSpan() {
                                override fun onClick(widget: View) {
                                    messageLinkClicks.tryEmit(span.url.toUri())
                                }
                            },
                            getSpanStart(span),
                            getSpanEnd(span),
                            getSpanFlags(span)
                        )

                        // remove original span
                        removeSpan(span)
                    }
                }
            }
            else -> body.movementMethod = LinkMovementMethod.getInstance()
        }

        body.apply {
            text = spanString
            setVisible(message.isSms() || spanString.isNotBlank())

            setBackgroundResource(
                getBubble(
                    emojiOnly = emojiOnly,
                    canGroupWithPrevious = canGroup(message, previous) ||
                            message.parts.any { !it.isSmil() && !it.isText() },
                    canGroupWithNext = canGroup(message, next),
                    isMe = message.isMe()
                )
            )
        }

        // What TalkBack reads (#171). With text, the text is the message's one stop; without, the row
        // is, and each attachment is its own stop after it.
        val label = AccessibilityText.message(
            context,
            sender = contactCache[message.address]?.getDisplayName() ?: message.address,
            time = dateFormatter.getMessageTimestamp(message.date),
            isMe = isOutgoing,
            failed = message.isFailedMessage(),
            sending = message.isSending(),
            starred = message.isStarred
        )
        body.setTag(R.id.accessibility_label, label)
        holder.itemView.importantForAccessibility =
            if (body.isVisible) View.IMPORTANT_FOR_ACCESSIBILITY_NO else View.IMPORTANT_FOR_ACCESSIBILITY_YES
        holder.itemView.contentDescription =
            if (body.isVisible) null else "$label, ${context.getString(R.string.a11y_message_attachment)}"

        // Bind the parts
        parts.adapter = partsAdapterProvider.get().apply {
            this.theme = theme
            setData(message, previous, next, holder, audioState)
            contextMenuValue = message.id
            // part clicks get passed back to compose view model
            setPartListeners(onClick = { partClicks.tryEmit(it) }, onSave = { partSaveClicks.tryEmit(it) })
            onLongPress = { partView -> longPressed(message, holder.itemView, anchor = partView, partsList = parts, part = partView) }
        }

        showEmojiReactions(reactions, reactionText, message)

        bindLinkPreview(
            message = message,
            text = displayText,
            linkPreview = linkPreview,
            thumbnail = linkPreviewThumbnail,
            title = linkPreviewTitle,
            description = linkPreviewDescription,
            favicon = linkPreviewFavicon,
            host = linkPreviewHost
        )
    }

    /**
     * Fetch and display an Open Graph/Twitter Card preview for the first URL in [text], unless
     * the user has disabled link handling entirely (they've already told us they don't want this
     * app reaching out to links in their messages). Any previous in-flight request for this view
     * is cancelled first, and the [message]'s id is stashed as the view's tag so that a result
     * which arrives after the holder has been recycled for a different message is ignored.
     */
    private fun bindLinkPreview(
        message: Message,
        text: CharSequence,
        linkPreview: View,
        thumbnail: ImageView,
        title: TextView,
        description: TextView,
        favicon: ImageView,
        host: TextView
    ) {
        (linkPreview.tag as? LinkPreviewBinding)?.job?.cancel()
        linkPreview.tag = LinkPreviewBinding(message.id, null)
        linkPreview.setVisible(false)
        linkPreview.setOnClickListener(null)

        if (prefs.messageLinkHandling.get() == Preferences.MESSAGE_LINK_HANDLING_BLOCK) return

        val url = extractFirstUrl(text) ?: return

        val job = MainScope().launch {
                    val preview = try {
                        linkPreviewRepository.unfurl(url)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.w(e, "Failed to bind link preview for $url")
                        null
                    } ?: return@launch
                    if ((linkPreview.tag as? LinkPreviewBinding)?.messageId != message.id) return@launch

                    title.text = preview.title
                    title.setVisible(preview.title != null)

                    description.text = preview.description
                    description.setVisible(preview.description != null)

                    thumbnail.setVisible(preview.thumbnailUrl != null)
                    if (preview.thumbnailUrl != null) {
                        Glide.with(context)
                                .load(preview.thumbnailUrl)
                                .transform(CenterCrop(), RoundedCorners(8.dpToPx(context)))
                                .into(thumbnail)
                    }

                    val displayHost = Uri.parse(preview.url).host
                    host.text = displayHost
                    favicon.setVisible(preview.faviconUrl != null && displayHost != null)
                    host.setVisible(displayHost != null)
                    if (preview.faviconUrl != null) {
                        Glide.with(context).load(preview.faviconUrl).into(favicon)
                    }

                    linkPreview.setOnClickListener {
                        when (prefs.messageLinkHandling.get()) {
                            Preferences.MESSAGE_LINK_HANDLING_ASK -> messageLinkClicks.tryEmit(url.toUri())
                            else -> try {
                                linkPreview.context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                            } catch (e: ActivityNotFoundException) {
                                Timber.w(e, "No activity to open $url")
                            }
                        }
                    }
                    linkPreview.setVisible(true)
                }

        linkPreview.tag = LinkPreviewBinding(message.id, job)
    }

    override fun onViewRecycled(holder: QkViewHolder) {
        super.onViewRecycled(holder)
        val linkPreview = holder.itemView.findViewById<View>(R.id.linkPreview)
        (linkPreview?.tag as? LinkPreviewBinding)?.job?.cancel()
    }

    private fun extractFirstUrl(text: CharSequence): String? {
        val spannable = SpannableString(text)
        Linkify.addLinks(spannable, Linkify.WEB_URLS)
        return spannable.getSpans(0, spannable.length, URLSpan::class.java).firstOrNull()?.url
    }

    private data class LinkPreviewBinding(val messageId: Long, val job: Job?)

    private fun showEmojiReactions(reactionsContainer: View, reactionTextView: TextView, message: Message) {
        val reactions = message.emojiReactions
        val hasReactions = reactions.isNotEmpty()

        if (hasReactions) {
            val uniqueEmojis = reactions.map { it.emoji }.distinct()
            val totalCount = reactions.size

            // Show unique emojis followed by total count
            val reactionText = if (totalCount == 1) {
                uniqueEmojis.first()
            } else {
                "${uniqueEmojis.joinToString("")}\u00A0$totalCount"
            }

            reactionTextView.text = reactionText
            reactionTextView.setOnClickListener { reactionClicks.tryEmit(message.id) }
            reactionsContainer.setVisible(true)
        } else {
            reactionsContainer.setVisible(false)
            reactionTextView.setOnClickListener(null)
        }
    }


    private fun bindStatus(
        statusView: TextView,
        bodyTextTruncated: Boolean,
        message: Message,
        next: Message?
    ) {
        statusView.apply {
            text = when {
                message.isSending() -> context.getString(R.string.message_status_sending)
                message.isDelivered() -> context.getString(
                    R.string.message_status_delivered,
                    dateFormatter.getTimestamp(message.dateSent)
                )
                message.isFailedMessage() -> context.getString(R.string.message_status_failed)
                bodyTextTruncated -> context.getString(R.string.message_body_too_long_to_display)
                (!message.isMe() && (conversation?.recipients?.size ?: 0) > 1) ->
                    // incoming group message
                    "${contactCache[message.address]?.getDisplayName()} • ${
                        dateFormatter.getTimestamp(message.date)}"
                else -> dateFormatter.getTimestamp(message.date)
            }

            val age = TimeUnit.MILLISECONDS.toMinutes(
                System.currentTimeMillis() - message.date
            )

            setVisible(
                when {
                    expanded[message.id] == true -> true
                    message.isSending() -> true
                    message.isFailedMessage() -> true
                    bodyTextTruncated -> true
                    expanded[message.id] == false -> false
                    ((conversation?.recipients?.size ?: 0) > 1) &&
                            !message.isMe() && next?.compareSender(message) != true -> true
                    (message.isDelivered() &&
                            (next?.isDelivered() != true) &&
                            (age <= BubbleUtils.TIMESTAMP_THRESHOLD)) -> true

                    else -> false
                }
            )
        }
    }

    override fun getItemId(position: Int): Long {
        return getItem(position)?.id ?: -1
    }

    override fun getItemViewType(position: Int): Int {
        val message = getItem(position) ?: return -1
        return when (message.isMe()) {
            true -> VIEW_TYPE_MESSAGE_OUT
            false -> VIEW_TYPE_MESSAGE_IN
        }
    }

    fun expandMessages(messageIds: List<Long>, expand: Boolean) {
        messageIds.forEach { expanded[it] = expand }
        notifyDataSetChanged()
    }

    /**
     * Cache the contacts in a map by the address, because the messages we're binding don't have
     * a reference to the contact.
     */
    private inner class ContactCache : HashMap<String, Recipient?>() {
        override fun get(key: String): Recipient? {
            if (super.get(key) == null)
                set(
                    key,
                    conversation?.recipients?.firstOrNull {
                        phoneNumberUtils.compare(it.address, key)
                    }
                )

            return super.get(key)
        }

    }
}
