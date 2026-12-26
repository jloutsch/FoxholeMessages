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
@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class) // flatMapLatest: stable in practice

package dev.octoshrimpy.quik.feature.compose

import androidx.window.embedding.ActivityEmbeddingController
import dev.octoshrimpy.quik.feature.main.MainActivity
import dev.octoshrimpy.quik.feature.twopane.ShownInbox
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import dev.octoshrimpy.quik.common.util.extensions.textChanges
import dev.octoshrimpy.quik.common.util.extensions.events
import dev.octoshrimpy.quik.common.util.extensions.collectIn
import dev.octoshrimpy.quik.common.util.extensions.clicks
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import android.Manifest
import android.animation.LayoutTransition
import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.format.DateFormat
import android.view.ContextMenu
import android.view.DragEvent.ACTION_DRAG_ENDED
import android.view.DragEvent.ACTION_DRAG_EXITED
import android.view.DragEvent.ACTION_DROP
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.app.ActivityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.flexbox.FlexboxLayoutManager
import com.moez.QKSMS.common.QkMediaPlayer
import dagger.android.AndroidInjection
import dev.octoshrimpy.quik.R
import dev.octoshrimpy.quik.common.ExternalNavigator
import dev.octoshrimpy.quik.common.base.QkThemedActivity
import dev.octoshrimpy.quik.common.util.DateFormatter
import dev.octoshrimpy.quik.common.util.extensions.autoScrollToStart
import dev.octoshrimpy.quik.common.util.extensions.dpToPx
import dev.octoshrimpy.quik.common.util.extensions.hideKeyboard
import dev.octoshrimpy.quik.common.util.extensions.makeToast
import dev.octoshrimpy.quik.common.util.extensions.scrapViews
import dev.octoshrimpy.quik.common.util.extensions.setBackgroundTint
import dev.octoshrimpy.quik.common.util.extensions.setTint
import dev.octoshrimpy.quik.common.util.extensions.setVisible
import dev.octoshrimpy.quik.common.util.extensions.showKeyboard
import dev.octoshrimpy.quik.common.widget.MicInputCloudView
import dev.octoshrimpy.quik.common.widget.QkContextMenuRecyclerView
import dev.octoshrimpy.quik.common.widget.TipCard
import dev.octoshrimpy.quik.extensions.isAudio
import dev.octoshrimpy.quik.feature.compose.editing.ChipsAdapter
import dev.octoshrimpy.quik.feature.contacts.ContactsActivity
import dev.octoshrimpy.quik.model.Attachment
import dev.octoshrimpy.quik.model.MmsPart
import dev.octoshrimpy.quik.model.Recipient
import dev.octoshrimpy.quik.util.FeatureTips
import dev.octoshrimpy.quik.util.tryOrNull
import dev.octoshrimpy.quik.databinding.ComposeActivityBinding
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import androidx.core.content.IntentCompat
import androidx.core.os.BundleCompat
import androidx.emoji2.text.EmojiCompat
import dev.octoshrimpy.quik.feature.extensions.redrawWhenEmojiLoads
import timber.log.Timber

open class ComposeActivity : QkThemedActivity(), ComposeView {

    @Inject lateinit var composeAttachmentAdapter: ComposeAttachmentAdapter
    @Inject lateinit var chipsAdapter: ChipsAdapter
    @Inject lateinit var dateFormatter: DateFormatter
    @Inject lateinit var messageAdapter: MessagesAdapter
    @Inject lateinit var externalNavigator : ExternalNavigator
    @Inject lateinit var viewModelFactory: ViewModelProvider.Factory

    private lateinit var binding: ComposeActivityBinding

    override val bindScope get() = lifecycleScope

    override val activityVisibleIntent = events<Boolean>()
    override val chipsSelectedIntent = events<HashMap<String, String?>>()
    override val chipDeletedIntent by lazy { chipsAdapter.chipDeleted }
    override val menuReadyIntent: Flow<Unit> = menu.map { }
    override val optionsItemIntent = events<Int>()
    override val contextItemIntent = events<MenuItem>()
    override val scheduleAction = events<Boolean>()
    override val sendAsGroupIntent by lazy { binding.sendAsGroupSwitch.clicks() }
    override val messagePartClickIntent by lazy { messageAdapter.partClicks }
    override val messagePartSaveIntent by lazy { messageAdapter.partSaveClicks }
    override val messagePartContextMenuRegistrar by lazy { messageAdapter.partContextMenuRegistrar }
    override val messagesSelectedIntent by lazy { messageAdapter.selectionChanges }
    override val cancelDelayedIntent by lazy { messageAdapter.cancelSendingClicks }
    override val sendDelayedNowIntent by lazy { messageAdapter.sendNowClicks }
    override val resendIntent by lazy { messageAdapter.resendClicks }
    override val attachmentDeletedIntent by lazy { composeAttachmentAdapter.attachmentDeleted }
    override val textChangedIntent by lazy { binding.message.textChanges() }
    override val attachIntent: Flow<Unit> by lazy { merge(binding.attach.clicks(), binding.shadeBackground.clicks()) }
    override val cameraIntent: Flow<Unit> by lazy { merge(binding.camera.clicks(), binding.cameraLabel.clicks()) }
    override val attachImageFileIntent: Flow<Unit> by lazy { merge(binding.gallery.clicks(), binding.galleryLabel.clicks()) }
    override val attachAnyFileIntent: Flow<Unit> by lazy { merge(binding.attachAFileIcon.clicks(), binding.attachAFileLabel.clicks()) }
    override val scheduleIntent: Flow<Unit> by lazy { merge(binding.schedule.clicks(), binding.scheduleLabel.clicks()) }
    override val attachContactIntent: Flow<Unit> by lazy { merge(binding.contact.clicks(), binding.contactLabel.clicks()) }
    override val attachLocationIntent: Flow<Unit> by lazy { merge(binding.location.clicks(), binding.locationLabel.clicks()) }
    override val locationPermissionIntent = events<Boolean>()
    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        locationPermissionIntent.tryEmit(results.values.any { it })
    }
    override val attachAnyFileSelectedIntent = events<Uri>()
    override val contactSelectedIntent = events<Uri>()
    override val inputContentIntent by lazy { binding.message.inputContentSelected }
    override val scheduleSelectedIntent = events<Long>()
    override val changeSimIntent by lazy { binding.sim.clicks() }
    override val scheduleCancelIntent by lazy { binding.scheduledCancel.clicks() }
    override val sendIntent by lazy { merge(binding.send.clicks(), binding.scheduledSend.clicks()) }
    override val backPressedIntent = events<Unit>()
    override val confirmDeleteIntent = events<List<Long>>()
    override val clearCurrentMessageIntent = events<Boolean>()
    override val messageLinkAskIntent by lazy { messageAdapter.messageLinkClicks }
    override val reactionClickIntent by lazy { messageAdapter.reactionClicks }
    override val reactionSelectedIntent = events<Pair<Long, String>>()
    private val reactionPopup by lazy { ReactionPopup(this) }
    private var reactionMessageId: Long? = null
    private var emojiSheet: EmojiSheet? = null
    override val queryChangedIntent by lazy { binding.toolbarSearch.textChanges() }
    override val speechRecogniserIntent by lazy { binding.speechToTextIcon.clicks() }
    override val shadeIntent by lazy { binding.shadeBackground.clicks() }
    override val recordAudioStartStopRecording = events<Boolean>()
    override val recordAnAudioMessage: Flow<Unit> by lazy {
        merge(binding.recordAudioMsg.clicks(),
            binding.attachAnAudioMessageIcon.clicks(),
            binding.attachAnAudioMessageLabel.clicks())
    }
    override val recordAudioAbort by lazy { binding.audioMsgAbort.clicks() }
    override val recordAudioAttach by lazy { binding.audioMsgAttach.clicks() }
    override val recordAudioPlayerPlayPause = events<QkMediaPlayer.PlayingState>()
    override val recordAudioPlayerConfigUI = events<QkMediaPlayer.PlayingState>()
    override val recordAudioPlayerVisible = events<Boolean>()
    override val recordAudioMsgRecordVisible = events<Boolean>()
    override val recordAudioChronometer = events<Boolean>()
    override val recordAudioRecord = events<MicInputCloudView.ViewState>()

    private var seekBarUpdater: Job? = null
    private var emojiRedraw: EmojiCompat.InitCallback? = null

    private val viewModel by lazy { ViewModelProvider(this, viewModelFactory)[ComposeViewModel::class.java] }

    private var cameraDestination: Uri? = null

    private val selectContactLauncher = launcherForResult { data ->
        @Suppress("UNCHECKED_CAST")
        val chips = data?.let { IntentCompat.getSerializableExtra(it, ContactsActivity.CHIPS_KEY, HashMap::class.java) }
                as? HashMap<String, String?>
        chipsSelectedIntent.tryEmit(chips ?: hashMapOf())
    }

    private val takePhotoLauncher = launcherForResult {
        cameraDestination?.let { attachAnyFileSelectedIntent.tryEmit(it) }
    }

    private val attachFileLauncher = launcherForResult { data ->
        data?.clipData?.itemCount
            ?.let { count -> 0 until count }
            ?.mapNotNull { i -> data.clipData?.getItemAt(i)?.uri }
            ?.forEach { attachAnyFileSelectedIntent.tryEmit(it) }
            ?: data?.data?.let { attachAnyFileSelectedIntent.tryEmit(it) }
    }

    // Android's photo picker (#214): opens straight away, with no "which app?" question and no
    // storage permission. Where it's missing, AndroidX opens the system file picker instead.
    private val pickPhotosLauncher = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        uris.forEach { attachAnyFileSelectedIntent.tryEmit(it) }
    }

    private val attachContactLauncher = launcherForResult { data ->
        data?.data?.let { contactSelectedIntent.tryEmit(it) }
    }

    private val speechLauncher = launcherForResult { data ->
        // check returned results are good
        val match = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        if ((match !== null) && (match.size > 0) && (!match[0].isNullOrEmpty())) {
            // populate message box with data returned by STT, set cursor to end, and focus
            binding.message.append(match[0])
            binding.message.setSelection(binding.message.text?.length ?: 0)
            binding.message.requestFocus()
        }
    }

    // Tracked here rather than read off the state each render, so opening/closing the search bar is
    // handled once on the transition instead of on every unrelated state emission
    private var searchBarVisible = false
    private var preSearchScrollPosition: Int? = null

    /** Runs [tick] every 500ms on the main thread until cancelled or the activity is destroyed */
    private fun startSeekBarUpdater(tick: () -> Unit): Job = lifecycleScope.launch {
        while (true) {
            delay(500)
            tick()
        }
    }

    private fun isSpeechRecognitionAvailable(): Boolean {
        return SpeechRecognizer.isRecognitionAvailable(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AndroidInjection.inject(this)
        super.onCreate(savedInstanceState)
        binding = ComposeActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        watchRoomForTip()
        onBack {
            val inbox = ShownInbox.current as? MainActivity
            val splitWithInbox = inbox != null && ActivityEmbeddingController.getInstance(this).isActivityEmbedded(this)
            // The thread's own selection or search closes first, then the inbox's drawer or selection, then the thread
            val inboxFirst = splitWithInbox && !viewModel.backHasWorkHere() && inbox?.consumeBackForSplit() == true
            if (!inboxFirst) backPressedIntent.tryEmit(Unit)
        }
        // A conversation that loses all its messages closes, back to the inbox: deleted from its
        // Details screen, from the inbox beside it (two-pane, #166), or its messages deleted here.
        // Deleting trashes the messages and keeps the conversation, so it never arrives as null
        viewModel.threadEmptiedEvents.collectIn(lifecycleScope) {
            viewModel.skipDraftSave()
            threadGone()
        }
        showBackButton(true)
        viewModel.bindView(this)

        binding.contentView.layoutTransition = LayoutTransition().apply {
            disableTransitionType(LayoutTransition.CHANGING)
        }
            chipsAdapter.view = binding.chips

            binding.chips.itemAnimator = null
            binding.chips.layoutManager = FlexboxLayoutManager(this)

            messageAdapter.autoScrollToStart(binding.messageList)
            messageAdapter.emptyView = binding.messagesEmpty

            binding.messageList.setHasFixedSize(true)
            messageAdapter.openedAt = SystemClock.elapsedRealtime()
            binding.messageList.adapter = messageAdapter
            // Opened straight into the thread at app start, emoji-only messages draw at normal size
            emojiRedraw = redrawWhenEmojiLoads { messageAdapter.notifyDataSetChanged() }

            // Pinch-to-zoom: only active while the Settings toggle is on, so normal scrolling
            // and clicks are unaffected the rest of the time
            val messageTextScaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val newScale = (prefs.messageTextScale.get() * detector.scaleFactor).coerceIn(0.5f, 3f)
                    prefs.messageTextScale.set(newScale)
                    messageAdapter.notifyDataSetChanged()
                    return true
                }
            })
            binding.messageList.addOnItemTouchListener(object : RecyclerView.OnItemTouchListener {
                override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                    if (prefs.pinchToZoom.get()) messageTextScaleDetector.onTouchEvent(e)
                    return false
                }

                override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
                    if (prefs.pinchToZoom.get()) messageTextScaleDetector.onTouchEvent(e)
                }

                override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) = Unit
            })

            binding.messageAttachments.adapter = composeAttachmentAdapter

            binding.message.supportsInputContent = true

            theme.collectIn(lifecycleScope) {
                    binding.loading.setTint(it.accent)

                    // entire attach menu
                    listOf(
                        binding.attach, binding.location, binding.contact, binding.schedule, binding.attachAFileIcon,
                        binding.attachAnAudioMessageIcon, binding.gallery, binding.camera
                    ).forEach { icon -> icon.setBackgroundTint(it.container); icon.setTint(it.onContainer) }
                    listOf(
                        binding.locationLabel, binding.contactLabel, binding.scheduleLabel, binding.attachAFileLabel,
                        binding.attachAnAudioMessageLabel, binding.galleryLabel, binding.cameraLabel
                    ).forEach { label -> label.setBackgroundTint(it.container); label.setTextColor(it.onContainer) }

                    // speech to text floating button
                    binding.speechToTextIconBorder.setBackgroundTint(it.accent)
                    binding.speechToTextIcon.setBackgroundTint(it.onAccent)
                    binding.speechToTextIcon.setTint(it.accent)

                    // audio message recording
                    binding.audioMsgRecord.setColor(it.accent)
                    binding.audioMsgPlayerPlayPause.setTint(it.accent)
                    binding.audioMsgPlayerSeekBar.apply {
                        thumbTintList = ColorStateList.valueOf(it.accent)
                        progressBackgroundTintList = ColorStateList.valueOf(it.accent)
                        progressTintList = ColorStateList.valueOf(it.accent)
                    }

                    messageAdapter.theme = it
            }

            // Show the conversation's custom background image, if one has been set
            threadId // a StateFlow: already skips repeats
                .flatMapLatest { threadId -> prefs.backgroundUri(threadId).asFlow() }
                .collectIn(lifecycleScope) { backgroundUri -> setBackgroundImage(backgroundUri) }

            // context menu registration for message parts
            messagePartContextMenuRegistrar.collectIn(lifecycleScope) { registerForContextMenu(it) }

            // Reaction row over a long-pressed message (#162); it goes away when the selection
            // becomes anything other than that one message, or the thread scrolls
            messageAdapter.reactionRequests.collectIn(lifecycleScope) { request -> showReactionRow(request) }
            messageAdapter.selectionChanges.collectIn(lifecycleScope) { selected ->
                if (selected != listOfNotNull(reactionMessageId)) hideReactionRow()
            }
            binding.messageList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    if (dx != 0 || dy != 0) hideReactionRow()
                }
            })

            // drag drop handlers for speech-to-text icon
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                binding.speechToTextIcon.setOnLongClickListener {
                    it.startDragAndDrop(null, View.DragShadowBuilder(binding.speechToTextFrame), null, 0)
                    binding.speechToTextFrame.isVisible = false

                    binding.contentView.setOnDragListener { _, event ->
                        when (event.action) {
                            ACTION_DROP -> {
                                binding.speechToTextFrame.x = (event.x - (binding.speechToTextFrame.width / 2))
                                binding.speechToTextFrame.y = (event.y - (binding.speechToTextFrame.height / 2))

                                // get offset from root view as a percentage of root view for saving
                                prefs.showSttOffsetX.set((binding.speechToTextFrame.x - binding.contentView.x) / binding.contentView.width)
                                prefs.showSttOffsetY.set((binding.speechToTextFrame.y - binding.contentView.y) / binding.contentView.height)
                            }

                            ACTION_DRAG_ENDED, ACTION_DRAG_EXITED -> {
                                binding.speechToTextFrame.isVisible = true
                            }
                        }
                        true
                    }
                    true
                }
            }

            // start/stop audio message recording
            binding.audioMsgRecord.setOnClickListener {
                recordAudioRecord.tryEmit(binding.audioMsgRecord.getState())
            }

            recordAudioChronometer
                .distinctUntilChanged()
                .collectIn(lifecycleScope) {
                    if (it) {
                        binding.audioMsgDuration.base = SystemClock.elapsedRealtime()
                        binding.audioMsgDuration.start()
                    } else {
                        binding.audioMsgDuration.stop()
                    }
                }

            // audio record playback play/pause button
            binding.audioMsgPlayerPlayPause.setOnClickListener {
                recordAudioPlayerPlayPause.tryEmit(
                    binding.audioMsgPlayerPlayPause.tag as QkMediaPlayer.PlayingState
                )
            }

            recordAudioMsgRecordVisible
                .distinctUntilChanged()
                .collectIn(lifecycleScope) {
                    binding.audioMsgRecord.isVisible = it
                    binding.audioMsgDuration.isVisible =
                        it   // chronometer follows record button visibility
                    binding.audioMsgBluetooth.isVisible = !it
                }

            recordAudioPlayerVisible
                .distinctUntilChanged()
                .collectIn(lifecycleScope) {
                    binding.audioMsgPlayerBackground.isVisible = it
                    recordAudioPlayerConfigUI.tryEmit(QkMediaPlayer.PlayingState.Stopped)
                }

            recordAudioPlayerConfigUI
                .distinctUntilChanged()
                .collectIn(lifecycleScope) {
                    when (it) {
                        QkMediaPlayer.PlayingState.Playing -> {
                            binding.audioMsgPlayerPlayPause.tag = QkMediaPlayer.PlayingState.Playing
                            QkMediaPlayer.start()
                            binding.audioMsgPlayerPlayPause.setImageResource(R.drawable.exo_icon_pause)
                            seekBarUpdater?.cancel()
                            seekBarUpdater = startSeekBarUpdater {
                                binding.audioMsgPlayerSeekBar.progress = QkMediaPlayer.currentPosition
                                binding.audioMsgPlayerSeekBar.max = QkMediaPlayer.duration
                            }
                            binding.audioMsgPlayerSeekBar.isEnabled = true
                        }

                        QkMediaPlayer.PlayingState.Paused -> {
                            binding.audioMsgPlayerPlayPause.tag = QkMediaPlayer.PlayingState.Paused
                            QkMediaPlayer.pause()
                            binding.audioMsgPlayerPlayPause.setImageResource(R.drawable.exo_icon_play)
                            seekBarUpdater?.cancel()
                        }

                        else -> {
                            binding.audioMsgPlayerPlayPause.tag = QkMediaPlayer.PlayingState.Stopped
                            QkMediaPlayer.reset()
                            binding.audioMsgPlayerPlayPause.setImageResource(R.drawable.exo_icon_play)
                            seekBarUpdater?.cancel()
                            binding.audioMsgPlayerSeekBar.progress = 0
                            binding.audioMsgPlayerSeekBar.isEnabled = false
                        }
                    }
                }
            // audio msg player seek bar handler
            binding.audioMsgPlayerSeekBar.setOnSeekBarChangeListener(
                object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(p0: SeekBar?, progress: Int, fromUser: Boolean) {
                        // if seek was initiated by the user and this part is currently playing
                        if (fromUser)
                            QkMediaPlayer.seekTo(progress)
                    }
                    override fun onStartTrackingTouch(p0: SeekBar?) {}
                    override fun onStopTrackingTouch(p0: SeekBar?) {}
                }
            )

            window.callback = ComposeWindowCallback(window.callback, this)
    }

    override fun onStart() {
        super.onStart()
        activityVisibleIntent.tryEmit(true)

        // if first time stt icon is shown (since setting reset), pop up an instruction toast
        if (prefs.showStt.get() &&
            (prefs.showSttOffsetX.get() == Float.MIN_VALUE) &&
            (prefs.showSttOffsetY.get() == Float.MIN_VALUE)) {
            makeToast(R.string.compose_toast_drag_stt, Toast.LENGTH_LONG)
            // reset to new flag value that indicates 'not first time through, but not customised'
            prefs.showSttOffsetX.set(Float.MAX_VALUE)
            prefs.showSttOffsetY.set(Float.MAX_VALUE)
        }
    }

    override fun onPause() {
        super.onPause()
        activityVisibleIntent.tryEmit(false)
        hideReactionRow()
    }

    private fun showReactionRow(request: ReactionRequest) {
        reactionMessageId = request.messageId
        val part = request.part
        val partsList = request.partsList
        reactionPopup.show(
            anchor = request.anchor,
            alignEnd = request.alignEnd,
            showSave = part != null && partsList != null,
            showSelectText = request.hasText,
            onEmoji = { emoji -> sendReaction(request.messageId, emoji) },
            onMore = { askForAnyEmoji(request.messageId) },
            // The part's own Save / Save all menu, which its long-press used to open directly
            onSave = { if (part != null && partsList != null) partsList.showContextMenuForChild(part) },
            onSelectText = {
                clearSelection()
                // Clearing the selection redraws the rows, which would end a text selection started now
                binding.messageList.post { messageAdapter.selectText(binding.messageList, request.messageId) }
            },
        )
    }

    private fun hideReactionRow() {
        reactionMessageId = null
        reactionPopup.dismiss()
    }

    private fun sendReaction(messageId: Long, emoji: String) {
        reactionSelectedIntent.tryEmit(messageId to emoji)
        clearSelection()
    }

    /** The row's ＋: any emoji, searched by name or picked from Android's emoji picker (#218) */
    private fun askForAnyEmoji(messageId: Long) {
        emojiSheet?.dismiss()
        emojiSheet = EmojiSheet(this, this, prefs) { emoji -> sendReaction(messageId, emoji) }.also { it.show() }
    }

    override fun onDestroy() {
        super.onDestroy()
        emojiSheet?.dismiss()
        emojiRedraw?.let { EmojiCompat.get().unregisterInitCallback(it) }

        // stop any playing audio
        QkMediaPlayer.reset()

        seekBarUpdater?.cancel()
        // The voice-message players in the thread have their own timer, owned by the adapter.
        messageAdapter.releaseAudio()
    }


    /**
     * Back and Up end here. A bubble overrides this to collapse instead of finishing, which would
     * dismiss it.
     */
    override fun close() {
        finish()
    }

    /** False inside a bubble, which can't open itself as one (#184). */
    protected open val offersBubbleButton = true

    /** A deleted or unloadable thread (hasError), or a new message whose contact picker was cancelled. */
    protected open fun threadGone() {
        finish()
    }

    // One-time tip above the message box (#223). Reads one preference; cheap enough for every render.
    private var tipState: ComposeState? = null
    private var tipCramped = false

    // Landscape with the keyboard open leaves too little room for the card; redraw the tip when that changes
    private fun watchRoomForTip() {
        binding.root.viewTreeObserver.addOnGlobalLayoutListener {
            val cramped = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
                    ViewCompat.getRootWindowInsets(binding.root)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            if (cramped != tipCramped) {
                tipCramped = cramped
                tipState?.let(::renderTip)
            }
        }
    }

    private fun renderTip(state: ComposeState) {
        tipState = state
        val tip = FeatureTips.forConversation(
            seen = prefs.tipsSeen.get(),
            hasMessages = state.messages?.second?.isNotEmpty() == true,
            editing = state.editingMode,
            selecting = state.selectedMessages > 0,
            inBubble = this is BubbleActivity,
            canReply = state.validRecipientNumbers > 0,
            cramped = tipCramped,
        )
        if (tip == null) return TipCard.hide(binding.tip)
        TipCard.show(binding.tip, getString(R.string.tip_message_long_press)) {
            prefs.tipsSeen.set(FeatureTips.seen(prefs.tipsSeen.get(), tip))
        }
    }

    override fun render(state: ComposeState) {
        if (state.hasError) {
            threadGone()
            return
        }

        threadId.value = state.threadId
        renderTip(state)

        title = when {
            state.selectedMessages > 0 -> getString(R.string.compose_title_selected, state.selectedMessages)
            state.query.isNotEmpty() -> state.query
            else -> state.conversationtitle
        }

        binding.toolbarSubtitle.setVisible(state.query.isNotEmpty())
        binding.toolbarSubtitle.text = getString(R.string.compose_subtitle_results, state.searchSelectionPosition,
            state.searchResults)

        // Opening the search bar remembers where the thread was sitting, so closing it puts the
        // user back there rather than wherever the last match happened to be
        if (state.searching != searchBarVisible) {
            searchBarVisible = state.searching
            if (state.searching) {
                preSearchScrollPosition = (binding.messageList.layoutManager as? LinearLayoutManager)
                        ?.findFirstVisibleItemPosition()
                        ?.takeIf { it != RecyclerView.NO_POSITION }
                binding.toolbarSearch.requestFocus()
                binding.toolbarSearch.showKeyboard()
            } else {
                binding.toolbarSearch.text = null
                binding.toolbarSearch.hideKeyboard()
                preSearchScrollPosition?.let(binding.messageList::scrollToPosition)
                preSearchScrollPosition = null
            }
        }
        binding.toolbarSearch.setVisible(state.searching)

        binding.toolbarTitle.setVisible(!state.editingMode && !state.searching)
        binding.chips.setVisible(state.editingMode)
        binding.composeBar.setVisible(!state.loading)

        // Don't set the adapters unless needed
        if (state.editingMode && binding.chips.adapter == null) binding.chips.adapter = chipsAdapter

        binding.toolbar.menu.findItem(R.id.viewScheduledMessages)?.isVisible = !state.editingMode && state.selectedMessages == 0
                && state.query.isEmpty() && state.hasScheduledMessages
        binding.toolbar.menu.findItem(R.id.select_all)?.isVisible = !state.editingMode && (messageAdapter.itemCount > 1) && state.selectedMessages != 0
        binding.toolbar.menu.findItem(R.id.add)?.isVisible = state.editingMode
        binding.toolbar.menu.findItem(R.id.bubble)?.isVisible = state.bubbleButton && offersBubbleButton
                && !state.editingMode && state.selectedMessages == 0 && state.query.isEmpty()
        binding.toolbar.menu.findItem(R.id.call)?.isVisible = !state.editingMode && state.selectedMessages == 0
                && state.query.isEmpty()
        binding.toolbar.menu.findItem(R.id.info)?.isVisible = !state.editingMode && state.selectedMessages == 0
                && state.query.isEmpty()
        binding.toolbar.menu.findItem(R.id.copy)?.isVisible =
            !state.editingMode && state.selectedMessages > 0 && state.selectedMessagesHaveText
        binding.toolbar.menu.findItem(R.id.share)?.isVisible =
            !state.editingMode && state.selectedMessages > 0 && state.selectedMessagesHaveText
        binding.toolbar.menu.findItem(R.id.details)?.isVisible = !state.editingMode && state.selectedMessages == 1
        binding.toolbar.menu.findItem(R.id.star)?.isVisible = !state.editingMode && state.selectedMessages == 1
        binding.toolbar.menu.findItem(R.id.delete)?.isVisible = !state.editingMode && ((state.selectedMessages > 0) || state.canSend)
        binding.toolbar.menu.findItem(R.id.forward)?.isVisible = !state.editingMode && state.selectedMessages == 1
        binding.toolbar.menu.findItem(R.id.show_status)?.isVisible = !state.editingMode && state.selectedMessages > 0
        binding.toolbar.menu.findItem(R.id.search)?.isVisible = !state.editingMode && state.selectedMessages == 0
                && !state.searching && state.query.isEmpty()
        binding.toolbar.menu.findItem(R.id.previous)?.isVisible = state.selectedMessages == 0 && state.query.isNotEmpty()
        binding.toolbar.menu.findItem(R.id.next)?.isVisible = state.selectedMessages == 0 && state.query.isNotEmpty()
        binding.toolbar.menu.findItem(R.id.clear)?.isVisible = state.selectedMessages == 0 && state.query.isNotEmpty()

        chipsAdapter.data = state.selectedChips

        binding.loading.setVisible(state.loading)

        binding.sendAsGroup.setVisible(state.recipientCount > 1)
        binding.sendAsGroupSwitch.isChecked = state.sendAsGroup
        binding.sendAsGroupSummary.setText(
            if (binding.sendAsGroupSwitch.isChecked) R.string.compose_send_group_summary_on
            else R.string.compose_send_group_summary_off
        )

        binding.messageList.setVisible(!state.editingMode || state.sendAsGroup || state.selectedChips.size == 1)
        messageAdapter.sendAsGroup = state.sendAsGroup
        messageAdapter.threadData = state.messages
        messageAdapter.highlight = state.searchSelectionId

        binding.scheduledGroup.isVisible = state.scheduled != 0L
        binding.scheduledTime.text = dateFormatter.getScheduledTimestamp(state.scheduled)

        // Not in the composeBar group: a Group re-applies its own visibility on every layout pass,
        // which re-showed this list on each keystroke with the last sent picture still in it.
        binding.messageAttachments.setVisible(state.attachments.isNotEmpty() && !state.loading)
        composeAttachmentAdapter.data = state.attachments

        binding.attach.animate().rotation(if (state.attaching) 135f else 0f).start()
        binding.attaching.isVisible = state.attaching

        binding.shadeBackground.apply {
            when {
                state.attaching -> {
                    visibility = View.VISIBLE
                    elevation = 4.dpToPx(context).toFloat() // below attach menu
                }

                state.audioMsgRecording -> {
                    visibility = View.VISIBLE
                    elevation = 5.dpToPx(context).toFloat() // above attach menu
                }

                else-> visibility = View.GONE
            }
        }

        // show or hide audio message recording panel and shade background
        binding.audioMsgBackground.isVisible = state.audioMsgRecording

        binding.counter.text = state.remaining
        binding.counter.setVisible(binding.counter.text.isNotBlank())

        binding.sim.setVisible(state.subscription != null)
        binding.sim.contentDescription = getString(R.string.compose_sim_cd, state.subscription?.displayName)
        binding.simIndex.text = state.subscription?.simSlotIndex?.plus(1)?.toString()

        // show either send, audio msg record, or sendScheduled button
        binding.send.visibility = if (state.canSend && !state.loading && state.scheduled == 0L) View.VISIBLE else View.INVISIBLE
        binding.recordAudioMsg.visibility = if (state.canSend && !state.loading) View.INVISIBLE else View.VISIBLE
        binding.scheduledSend.visibility = if (state.canSend && (state.scheduled != 0L) && !state.loading) View.VISIBLE else View.INVISIBLE

        // if not in editing mode, and there are no non-me participants that can be sent to,
        // hide controls that allow constructing a reply and inform user no valid recipients
        if (!state.editingMode && (state.validRecipientNumbers == 0)) {
            binding.composeBar.visibility = View.GONE
            binding.messageAttachments.visibility = View.GONE
            binding.sim.visibility = View.GONE
            binding.recordAudioMsg.visibility = View.GONE
            binding.noValidRecipients.visibility = View.VISIBLE

            // change constraint of messageList to constrain bottom to top of noValidRecipients
            ConstraintSet().apply {
                clone(binding.contentView)
                connect(
                    R.id.messageList,
                    ConstraintSet.BOTTOM,
                    R.id.noValidRecipients,
                    ConstraintSet.TOP,
                    0
                )
                applyTo(binding.contentView)
            }
        }

        // if scheduling mode is set, show schedule dialog
        if (state.scheduling)
            scheduleAction.tryEmit(true)

        // if stt is available and preference is set to show stt button
        if (isSpeechRecognitionAvailable() && prefs.showStt.get()) {
            binding.speechToTextFrame.isVisible = true

            val xPercent = prefs.showSttOffsetX.get()
            val yPercent = prefs.showSttOffsetY.get()

            // if the stt icon has a custom position, move it
            if ((xPercent != Float.MAX_VALUE) && (yPercent != Float.MAX_VALUE)) {
                binding.speechToTextFrame.x = (binding.contentView.x + (xPercent * binding.contentView.width))
                binding.speechToTextFrame.y = (binding.contentView.y + (yPercent * binding.contentView.height))
            }
        }
    }

    override fun clearSelection() {
        hideReactionRow()
        messageAdapter.clearSelection()
    }

    override fun toggleSelectAll() {
        messageAdapter.toggleSelectAll()
    }

    override fun expandMessages(messageIds: List<Long>, expand: Boolean) {
        messageAdapter.expandMessages(messageIds, expand)
    }

    override fun showDetails(details: String) {
        AlertDialog.Builder(this)
            .setTitle(R.string.compose_details_title)
            .setMessage(details)
            .setCancelable(true)
            .show()
    }

    override fun showMessageLinkAskDialog(uri: Uri) {
        AlertDialog.Builder(this)
            .setTitle(R.string.messageLinkHandling_dialog_title)
            .setMessage(getString(R.string.messageLinkHandling_dialog_body, uri.toString()))
            .setPositiveButton(
                R.string.messageLinkHandling_dialog_positive
            ) { _, _ ->
                startActivity(Intent(Intent.ACTION_VIEW).setData(uri))
            }
            .setNegativeButton(R.string.messageLinkHandling_dialog_negative) { _, _ -> }
            .show()
    }

    override fun requestDefaultSms() {
        externalNavigator.showDefaultSmsDialog(this)
    }

    override fun requestStoragePermission() {
        ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 0)
    }

    override fun requestRecordAudioPermission() {
        ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 0)
    }

    override fun requestSmsPermission() {
        ActivityCompat.requestPermissions(this, arrayOf(
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS), 0)
    }

    override fun requestDatePicker() {
        val calendar = Calendar.getInstance()
        DatePickerDialog(this, { _, year, month, day ->
            TimePickerDialog(this, { _, hour, minute ->
                calendar.set(Calendar.YEAR, year)
                calendar.set(Calendar.MONTH, month)
                calendar.set(Calendar.DAY_OF_MONTH, day)
                calendar.set(Calendar.HOUR_OF_DAY, hour)
                calendar.set(Calendar.MINUTE, minute)
                scheduleSelectedIntent.tryEmit(calendar.timeInMillis)
            }, calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), DateFormat.is24HourFormat(this))
                .show()
        }, calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH)).show()

        // On some devices, the keyboard can cover the date picker
        binding.message.hideKeyboard()
    }

    override fun requestLocationPermission() {
        locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    override fun appendToMessage(text: String) {
        val current = binding.message.text?.toString().orEmpty()
        binding.message.append(if (current.isBlank() || current.endsWith(" ") || current.endsWith("\n")) text else " $text")
        binding.message.setSelection(binding.message.text?.length ?: 0)
    }

    override fun requestContact() {
        val intent = Intent(Intent.ACTION_PICK)
            .setType(ContactsContract.Contacts.CONTENT_TYPE)

        launchOrToast(attachContactLauncher, intent)
    }

    override fun showContacts(sharing: Boolean, chips: List<Recipient>) {
        binding.message.hideKeyboard()
        val serialized = HashMap(chips.associate { chip -> chip.address to chip.contact?.lookupKey })
        val intent = Intent(this, ContactsActivity::class.java)
            .putExtra(ContactsActivity.SHARING_KEY, sharing)
            .putExtra(ContactsActivity.CHIPS_KEY, serialized)
        selectContactLauncher.launch(intent)
    }

    override fun startSpeechRecognition() {
        if (isSpeechRecognitionAvailable()) {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            }
            try {
                speechLauncher.launch(intent)
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(this, getString(R.string.error_stt_toast), Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun themeChanged() {
        binding.messageList.scrapViews()
    }

    private fun setBackgroundImage(backgroundUri: String) {
        if (backgroundUri.isEmpty()) {
            binding.backgroundImage.isVisible = false
            binding.backgroundImage.setImageDrawable(null)
            return
        }

        tryOrNull(true) {
            Glide.with(this)
                .load(Uri.parse(backgroundUri))
                .centerCrop()
                .into(binding.backgroundImage)
        }
        binding.backgroundImage.isVisible = true
    }

    override fun showKeyboard() {
        binding.message.postDelayed({
            binding.message.showKeyboard()
        }, 200)
    }

    override fun requestCamera() {
        cameraDestination = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            .let { timestamp -> ContentValues().apply { put(MediaStore.Images.Media.TITLE, timestamp) } }
            .let { cv -> contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) }

        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            .putExtra(MediaStore.EXTRA_OUTPUT, cameraDestination)
        launchOrToast(takePhotoLauncher, intent)
    }

    override fun requestGallery(mimeType: String) {
        if (mimeType == "image/*") {
            pickPhotosLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            return
        }
        // PICK with "*/*" isn't a file request: on Android 17 only the system contacts picker
        // answers it, so "Attach any file" opened that and closed. GET_CONTENT is the file one.
        val intent = (if (mimeType == "*/*") Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
                      else Intent(Intent.ACTION_PICK))
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            .addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            .putExtra(Intent.EXTRA_LOCAL_ONLY, false)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .setType(mimeType)
        launchOrToast(attachFileLauncher, intent)
    }

    // Launched without a chooser (#214), so Android offers Always / Just once and remembers the app
    private fun launchOrToast(launcher: ActivityResultLauncher<Intent>, intent: Intent) {
        try {
            launcher.launch(intent)
        } catch (e: ActivityNotFoundException) {
            Timber.w(e, "No app for ${intent.action}")
            Toast.makeText(this, R.string.compose_no_app_toast, Toast.LENGTH_SHORT).show()
        }
    }

    override fun setDraft(draft: String) {
        binding.message.setText(draft)
        binding.message.setSelection(draft.length)
    }

    override fun scrollToMessage(id: Long) {
        messageAdapter.threadData?.second
            ?.indexOfLast { message -> message.id == id }
            ?.takeIf { position -> position != -1 }
            ?.let(binding.messageList::scrollToPosition)
    }

    override fun showDeleteDialog(messages: List<Long>) {
        val count = messages.size
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_delete_title)
            .setMessage(resources.getQuantityString(R.plurals.dialog_delete_chat, count, count))
            .setPositiveButton(R.string.button_delete) { _, _ -> confirmDeleteIntent.tryEmit(messages) }
            .setNegativeButton(R.string.button_cancel, null)
            .show()
    }

    override fun showClearCurrentMessageDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_clear_compose_title)
            .setMessage(R.string.dialog_clear_compose)
            .setPositiveButton(R.string.button_clear) { _, _ ->
                clearCurrentMessageIntent.tryEmit(true)
            }
            .setNegativeButton(R.string.button_cancel, null)
            .show()
    }

    override fun showReactionsDialog(reactions: List<String>) {
        AlertDialog.Builder(this)
            .setTitle(R.string.compose_reactions_title)
            .setMessage(reactions.joinToString("\n"))
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        menuInflater.inflate(R.menu.compose, menu)
        return super.onCreateOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        optionsItemIntent.tryEmit(item.itemId)
        return true
    }

    override fun getColoredMenuItems(): List<Int> {
        return super.getColoredMenuItems() + R.id.call
    }

    override fun onCreateContextMenu(
        menu: ContextMenu?,
        v: View?,
        menuInfo: ContextMenu.ContextMenuInfo?
    ) {
        super.onCreateContextMenu(menu, v, menuInfo)
        menuInflater.inflate(R.menu.mms_part_menu, menu)

        // "Save to gallery" is wrong for a voice message - audio isn't gallery media and is saved
        // to Downloads instead - so the option names what it actually does for this part.
        val part = (menuInfo as? QkContextMenuRecyclerView.ContextMenuInfo<*, *>)
            ?.viewHolderValue as? MmsPart
        if (part?.isAudio() == true) {
            menu?.findItem(R.id.save)?.setTitle(R.string.audio_save)
        }
    }

    override fun onContextItemSelected(item: MenuItem): Boolean {
        super.onContextItemSelected(item)
        contextItemIntent.tryEmit(item)
        return true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putParcelable(ComposeView.CAMERA_DESTINATION_KEY, cameraDestination)
        super.onSaveInstanceState(outState)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        cameraDestination = BundleCompat.getParcelable(savedInstanceState, ComposeView.CAMERA_DESTINATION_KEY, Uri::class.java)
        super.onRestoreInstanceState(savedInstanceState)
    }

    override fun focusMessage() {
        binding.message.requestFocus()
    }
}
