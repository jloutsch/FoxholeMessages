package dev.octoshrimpy.quik.feature.twopane

import android.os.Bundle
import dagger.android.AndroidInjection
import dev.octoshrimpy.quik.common.base.QkThemedActivity

/** The right side of the split while no conversation is open (#166). */
class SplitPlaceholderActivity : QkThemedActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        AndroidInjection.inject(this)
        super.onCreate(savedInstanceState)
        setContentView(dev.octoshrimpy.quik.R.layout.split_placeholder_activity)
    }
}
