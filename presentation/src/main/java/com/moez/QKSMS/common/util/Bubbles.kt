package dev.octoshrimpy.quik.common.util

import android.app.Notification
import android.os.Build

/** Decisions for conversation bubbles (#165). */
object Bubbles {

    /** Bubbles need Android 11 (API 30). */
    fun supported(sdk: Int = Build.VERSION.SDK_INT): Boolean = sdk >= Build.VERSION_CODES.R

    /** Keep a conversation's notification only if it is shown as a bubble and the setting is on. */
    fun keepNotification(bubblesOn: Boolean, activeFlags: Int?): Boolean =
        bubblesOn && activeFlags != null && activeFlags and Notification.FLAG_BUBBLE != 0
}
