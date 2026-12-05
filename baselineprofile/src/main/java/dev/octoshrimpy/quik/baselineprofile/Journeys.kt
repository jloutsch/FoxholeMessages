package dev.octoshrimpy.quik.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until

/** The benchmark builds' own app id, so they install next to the real app (presentation/build.gradle). */
const val PACKAGE = "com.foxhole.messages.benchmark"

private const val WAIT_MS = 10_000L

/**
 * The permissions the inbox needs. On an emulator it is also made the default SMS app, so texts
 * sent there arrive in it; on a phone the default stays as the owner set it.
 */
fun MacrobenchmarkScope.grantPermissions() {
    if (device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        device.executeShellCommand("cmd role add-role-holder android.app.role.SMS $PACKAGE")
    listOf("READ_SMS", "SEND_SMS", "RECEIVE_SMS", "RECEIVE_MMS", "READ_CONTACTS", "READ_PHONE_STATE", "POST_NOTIFICATIONS")
        .forEach { device.executeShellCommand("pm grant $PACKAGE android.permission.$it") }
}

/**
 * Scrolls the inbox, opens the first conversation and scrolls it: the screens people use right
 * after starting the app. Needs a few conversations in the Personal tab, which the app opens on.
 * Texts from numbers that aren't contacts sort into Promotions, so on an emulator add contacts
 * first, then send texts from their numbers with `adb emu sms send <number> "<text>"`.
 */
fun MacrobenchmarkScope.inboxAndThread() {
    val inbox = device.wait(Until.findObject(By.res(PACKAGE, "recyclerView").hasChild(By.depth(1))), WAIT_MS)
        ?: error("No conversations in the inbox: send the device a few texts first")
    inbox.setGestureMargin(device.displayWidth / 5)
    inbox.fling(Direction.DOWN)
    inbox.fling(Direction.UP)
    device.waitForIdle()

    inbox.children.first().click()
    val thread = device.wait(Until.findObject(By.res(PACKAGE, "messageList")), WAIT_MS)
        ?: error("The conversation didn't open")
    thread.setGestureMargin(device.displayWidth / 5)
    thread.fling(Direction.UP) // the thread opens at the newest message
    thread.fling(Direction.DOWN)
    device.waitForIdle()
    device.pressBack()
}
