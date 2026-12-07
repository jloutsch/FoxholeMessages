package dev.octoshrimpy.quik.feature.notificationprefs

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.ComponentName
import android.content.IntentFilter
import android.net.Uri
import android.os.Looper
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import dev.octoshrimpy.quik.R
import dev.octoshrimpy.quik.common.ExternalNavigator
import android.view.View
import dev.octoshrimpy.quik.manager.NotificationManager
import dev.octoshrimpy.quik.manager.PermissionManager
import dev.octoshrimpy.quik.repository.ConversationRepository
import dev.octoshrimpy.quik.util.PreferenceStore
import dev.octoshrimpy.quik.util.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/**
 * Tapping the Bubbles row on the app-wide Notifications screen, run through the real view model
 * (#180, #187). Robolectric reports Android's bubble setting as "None", the setting every app
 * starts with, so turning Bubbles on must open Android's bubble screen for this app.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BubblesToggleBehaviourTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val raw = context.getSharedPreferences("${context.packageName}_preferences", Context.MODE_PRIVATE)
    private val prefs = Preferences(context, PreferenceStore(raw), raw)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val clicks = MutableSharedFlow<View>(extraBufferCapacity = 8)

    @After fun tearDown() {
        scope.cancel()
        raw.edit().clear().commit()
    }

    private inline fun <reified T> nothing(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, _, _ -> null } as T

    private val view = object : NotificationPrefsView {
        override val bindScope = scope
        override val preferenceClickIntent: Flow<View> = clicks
        override val previewModeSelectedIntent: Flow<Int> = emptyFlow()
        override val ringtoneSelectedIntent: Flow<String> = emptyFlow()
        override val actionsSelectedIntent: Flow<Int> = emptyFlow()
        override fun render(state: NotificationPrefsState) = Unit
        override fun showPreviewModeDialog() = Unit
        override fun showRingtonePicker(default: Uri?) = Unit
        override fun showActionDialog(selected: Int) = Unit
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun tapBubbles() {
        val viewModel = NotificationPrefsViewModel(0L, context, nothing<ConversationRepository>(),
            ExternalNavigator(context, nothing<PermissionManager>(), nothing<NotificationManager>()), prefs)
        viewModel.bindView(view)
        idle()
        val row = View(context).apply { id = R.id.bubbles }
        clicks.tryEmit(row)
        idle()
    }

    @Test
    fun turningBubblesOnOpensAndroidsBubbleScreen() {
        val settings = ComponentName("com.android.settings", "Bubbles")
        shadowOf(context.packageManager).apply {
            addActivityIfNotPresent(settings)
            addIntentFilterForActivity(settings, IntentFilter(Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS)
                .apply { addCategory(Intent.CATEGORY_DEFAULT) })
        }

        tapBubbles()

        assertTrue(prefs.bubbles.get())
        val opened = shadowOf(context as Application).nextStartedActivity
        assertEquals(Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS, opened.action)
        assertEquals(context.packageName, opened.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }

    @Test
    fun aPhoneWithoutTheBubbleScreenGetsTheAppsNotificationSettings() {
        tapBubbles()

        val opened = shadowOf(context as Application).nextStartedActivity
        val target = if (opened.action == Intent.ACTION_CHOOSER)
            opened.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!! else opened
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, target.action)
    }

    @Test
    fun turningBubblesOffOpensNothing() {
        prefs.bubbles.set(true)

        tapBubbles()

        assertFalse(prefs.bubbles.get())
        assertNull(shadowOf(context as Application).nextStartedActivity)
    }
}
