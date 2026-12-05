package dev.octoshrimpy.quik.feature.twopane

import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import dagger.android.AndroidInjection
import dev.octoshrimpy.quik.common.base.QkThemedActivity
import dev.octoshrimpy.quik.feature.main.MainActivity

/** The right side of the split while no conversation is open (#166). */
class SplitPlaceholderActivity : QkThemedActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        AndroidInjection.inject(this)
        super.onCreate(savedInstanceState)
        setContentView(dev.octoshrimpy.quik.R.layout.split_placeholder_activity)

        // Android sends Back here, not to the inbox beside it. Let the inbox close its drawer,
        // search or selection first; otherwise leave the app as Back on the inbox would.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if ((ShownInbox.current as? MainActivity)?.consumeBackForSplit(includePages = true) == true) return
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
            }
        })
    }
}
