/*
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

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import dev.octoshrimpy.quik.extensions.isSafeToAttachFromOtherApp

/**
 * Links to this app's own attachments that it handed out through Share in the last few minutes (#215).
 *
 * Sharing a picture and picking this app in the share sheet brings the link back as an outside share,
 * which isSafeToAttachFromOtherApp refuses, since another app could otherwise attach a picture from any
 * conversation. Only the exact links this app shared are let back in. The list is kept in memory, so
 * no other app can add to it, and it is empty after the app restarts.
 */
object SharedLinks {

    const val VALID_MS = 10 * 60 * 1000L

    private val sharedAt = mutableMapOf<String, Long>()

    @Synchronized
    fun remember(uri: Uri, now: Long = SystemClock.elapsedRealtime()) {
        sharedAt.entries.removeAll { now - it.value > VALID_MS }
        sharedAt[uri.toString()] = now
    }

    @Synchronized
    fun wasShared(uri: Uri, now: Long = SystemClock.elapsedRealtime()): Boolean {
        val at = sharedAt[uri.toString()] ?: return false
        return now - at in 0..VALID_MS
    }

    @Synchronized
    internal fun clear() = sharedAt.clear()
}

/** Whether Compose may attach [this] link from an outside share: another app's file, or a link this app just shared. */
fun Uri.mayAttachFromShare(context: Context, now: Long = SystemClock.elapsedRealtime()): Boolean =
    isSafeToAttachFromOtherApp(context) || SharedLinks.wasShared(this, now)
