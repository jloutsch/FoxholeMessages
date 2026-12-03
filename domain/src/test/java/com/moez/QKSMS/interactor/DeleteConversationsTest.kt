package dev.octoshrimpy.quik.interactor

import dev.octoshrimpy.quik.manager.NotificationManager
import dev.octoshrimpy.quik.manager.ShortcutManager
import dev.octoshrimpy.quik.manager.WidgetManager
import dev.octoshrimpy.quik.repository.ConversationRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * A thread shown as a bubble keeps its notification when update() finds nothing unread (#165), so
 * deleting the thread has to cancel the notification itself, or the bubble stays and opens on an
 * empty thread (found in QA of PR #185).
 */
class DeleteConversationsTest {

    private val calls = mutableListOf<String>()

    private inline fun <reified T> recorder(): T = Proxy.newProxyInstance(
        T::class.java.classLoader, arrayOf(T::class.java)
    ) { _, method, args ->
        calls += "${method.name}:${args?.joinToString(",") { if (it is LongArray) it.joinToString(",") else "$it" }}"
        null
    } as T

    @Test
    fun deletingAThreadCancelsItsNotification() = runTest {
        DeleteConversations(recorder<ConversationRepository>(), recorder<NotificationManager>(),
            UpdateBadge(recorder<ShortcutManager>(), recorder<WidgetManager>()))
            .perform(listOf(42L))

        assertTrue("expected cancel(42) in $calls", calls.contains("cancel:42"))
    }
}
