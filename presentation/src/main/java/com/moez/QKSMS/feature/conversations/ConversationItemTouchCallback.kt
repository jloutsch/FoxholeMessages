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
package dev.octoshrimpy.quik.feature.conversations

import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.AccessibilityDelegateCompat
import android.os.Bundle
import dev.octoshrimpy.quik.common.util.AccessibilityText
import androidx.core.view.ViewCompat
import android.view.View
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import dev.octoshrimpy.quik.common.util.extensions.events
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.core.graphics.drawable.toBitmap
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import dev.octoshrimpy.quik.R
import dev.octoshrimpy.quik.common.util.Colors
import dev.octoshrimpy.quik.common.util.extensions.dpToPx
import dev.octoshrimpy.quik.util.Preferences
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.min
import androidx.core.content.ContextCompat

class ConversationItemTouchCallback @Inject constructor(
    colors: Colors,
    scope: CoroutineScope,
    private val prefs: Preferences,
    private val context: Context
) : ItemTouchHelper.SimpleCallback(0, 0) {

    val swipes = events<Pair<Long, Int>>()

    /**
     * Setting the adapter allows us to animate back to the original position
     */
    var adapter: RecyclerView.Adapter<*>? = null

    private val backgroundPaint = Paint()
    private var rightAction = 0
    private var swipeRightIcon: Bitmap? = null
    private var leftAction = 0
    private var swipeLeftIcon: Bitmap? = null

    private val iconLength = 24.dpToPx(context)

    init {
        // Both run until the activity's scope ends
        colors.themeChanges()
                .onEach { theme -> backgroundPaint.color = theme.container }
                .flowOn(Dispatchers.IO)
                .launchIn(scope)

        combine(prefs.swipeRight.asFlow(), prefs.swipeLeft.asFlow(), colors.themeChanges()
                ) { right, left, theme ->
                    rightAction = right
                    swipeRightIcon = iconForAction(right, theme.onContainer)
                    leftAction = left
                    swipeLeftIcon = iconForAction(left, theme.onContainer)
                    setDefaultSwipeDirs((if (right == Preferences.SWIPE_ACTION_NONE) 0 else ItemTouchHelper.RIGHT)
                            or (if (left == Preferences.SWIPE_ACTION_NONE) 0 else ItemTouchHelper.LEFT))
                }
                .flowOn(Dispatchers.IO)
                .launchIn(scope)
    }

    override fun onMove(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        target: RecyclerView.ViewHolder
    ): Boolean {
        return false
    }

    override fun onChildDraw(
        c: Canvas,
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        dX: Float,
        dY: Float,
        actionState: Int,
        isCurrentlyActive: Boolean
    ) {
        if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE) {
            val itemView = viewHolder.itemView

            if (dX > 0) {
                c.drawRect(itemView.left.toFloat(), itemView.top.toFloat(),
                        dX, itemView.bottom.toFloat(), backgroundPaint)

                swipeRightIcon?.let { icon ->
                    val availablePx = dX.toInt() - iconLength
                    if (availablePx > 0) {
                        val src = Rect(0, 0, min(availablePx, icon.width), icon.height)
                        val dstTop = itemView.top + (itemView.bottom - itemView.top - icon.height) / 2
                        val dst = Rect(iconLength, dstTop, iconLength + src.width(), dstTop + src.height())
                        c.drawBitmap(icon, src, dst, null)
                    }
                }
            } else if (dX < 0) {
                c.drawRect(itemView.right.toFloat() + dX, itemView.top.toFloat(),
                        itemView.right.toFloat(), itemView.bottom.toFloat(), backgroundPaint)

                swipeLeftIcon?.let { icon ->
                    val availablePx = -dX.toInt() - iconLength
                    if (availablePx > 0) {
                        val src = Rect(max(0, icon.width - availablePx), 0, icon.width, icon.height)
                        val dstTop = itemView.top + (itemView.bottom - itemView.top - icon.height) / 2
                        val dst = Rect(itemView.right - iconLength - src.width(), dstTop,
                                itemView.right - iconLength, dstTop + src.height())
                        c.drawBitmap(icon, src, dst, null)
                    }
                }
            }

            super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
        }
    }

    /**
     * TalkBack can't swipe, so [row] offers the swipe actions set in Settings in TalkBack's actions menu
     * (#171). Read from the settings each time TalkBack asks, so a row drawn before a change never names
     * one action and does another.
     */
    fun offerSwipesToAccessibility(row: View, threadId: () -> Long?) {
        ViewCompat.setAccessibilityDelegate(row, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                val names = context.resources.getStringArray(R.array.settings_swipe_actions)
                currentSwipes().forEach { (action, _) ->
                    info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat(swipeActionIds[action], names[action]))
                }
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                val direction = currentSwipes().firstOrNull { (swipe, _) -> swipeActionIds[swipe] == action }?.second
                    ?: return super.performAccessibilityAction(host, action, args)
                val id = threadId() ?: return false
                return swipes.tryEmit(id to direction)
            }
        })
    }

    private fun currentSwipes() = AccessibilityText.swipeActions(prefs.swipeRight.get(), prefs.swipeLeft.get())

    // Indexed by Preferences.SWIPE_ACTION_*; NONE (0) is never offered
    private val swipeActionIds = listOf(View.NO_ID, R.id.a11y_swipe_archive, R.id.a11y_swipe_delete, R.id.a11y_swipe_block,
            R.id.a11y_swipe_call, R.id.a11y_swipe_read, R.id.a11y_swipe_unread, R.id.a11y_swipe_speak)

    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
        swipes.tryEmit(Pair(viewHolder.itemId, direction))

        // This will trigger the animation back to neutral state. Archive is normally exempt
        // since the swiped-away conversation disappears from the list on its own once actually
        // archived (via the underlying Realm query, not this animation) - but when "Confirm
        // before archiving" is on, the archive doesn't happen immediately (the confirmation
        // dialog decides that), so the row needs to snap back like every other swipe action does
        // while that dialog is showing.
        val action = if (direction == ItemTouchHelper.RIGHT) rightAction else leftAction
        val archivingImmediately = action == Preferences.SWIPE_ACTION_ARCHIVE && !prefs.confirmArchive.get()
        if (!archivingImmediately) {
            adapter?.notifyItemChanged(viewHolder.bindingAdapterPosition)
        }
    }

    private fun iconForAction(action: Int, tint: Int): Bitmap? {
        val res = when (action) {
            Preferences.SWIPE_ACTION_ARCHIVE -> R.drawable.ic_archive_white_24dp
            Preferences.SWIPE_ACTION_DELETE -> R.drawable.ic_delete_white_24dp
            Preferences.SWIPE_ACTION_BLOCK -> R.drawable.ic_block_white_24dp
            Preferences.SWIPE_ACTION_CALL -> R.drawable.ic_call_white_24dp
            Preferences.SWIPE_ACTION_READ -> R.drawable.ic_check_white_24dp
            Preferences.SWIPE_ACTION_UNREAD -> R.drawable.ic_markunread_black_24dp
            Preferences.SWIPE_ACTION_SPEAK -> R.drawable.ic_speaker_black_24dp
            else -> null
        }

        return res?.let { ContextCompat.getDrawable(context, it) }
                ?.apply { setTint(tint) }
                ?.toBitmap(iconLength, iconLength)
    }

}