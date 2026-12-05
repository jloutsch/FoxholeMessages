package dev.octoshrimpy.quik.feature.twopane

import android.app.Activity
import android.app.Application
import android.os.Bundle
import dev.octoshrimpy.quik.feature.main.MainActivity
import java.lang.ref.WeakReference

/**
 * The inbox activity while it is on screen. Activity Embedding replaces the right-hand pane
 * ("clearTop") only for a launch that comes from the inbox: from the application context, or from
 * the conversation already open on the right, the new conversation stacks on top instead (#166).
 * Next to a conversation both are resumed, so the last resumed activity is not enough; this tracks
 * the inbox alone. Held weakly, and cleared when the inbox pauses.
 */
object ShownInbox {

    private var resumed: WeakReference<Activity>? = null

    val current: Activity? get() = resumed?.get()

    fun register(application: Application) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                if (activity is MainActivity) resumed = WeakReference(activity)
            }

            override fun onActivityPaused(activity: Activity) {
                if (resumed?.get() === activity) resumed = null
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}
