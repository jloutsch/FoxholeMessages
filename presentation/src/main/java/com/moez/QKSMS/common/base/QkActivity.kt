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
package dev.octoshrimpy.quik.common.base

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.channels.BufferOverflow
import android.annotation.SuppressLint
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import dev.octoshrimpy.quik.R
import dev.octoshrimpy.quik.util.Preferences
import javax.inject.Inject
import android.content.Intent
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import com.bluelinelabs.conductor.Router

abstract class QkActivity : AppCompatActivity() {
    @Inject lateinit var prefs: Preferences

    // Re-emits the same Menu object after invalidateOptionsMenu(), which a StateFlow would skip
    protected val menu = MutableSharedFlow<Menu>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    protected val toolbar: Toolbar? get() = findViewById(R.id.toolbar)
    protected val toolbarTitle: TextView? get() = findViewById(R.id.toolbarTitle)

    /**
     * Screens want their content padded away from the status/navigation bars (and the keyboard)
     * so nothing draws underneath them - see [setContentView]. A screen can override this to
     * false to instead pad just its overlaid toolbar and leave the rest of the content genuinely
     * edge-to-edge, but be careful doing so if the content has its own interactive controls near
     * the bottom edge (eg. video playback controls) - they can end up unreachable under the
     * navigation bar.
     */
    protected open val applyContentInsets: Boolean = true

    @SuppressLint("InlinedApi")
    override fun onCreate(savedInstanceState: Bundle?) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        super.onCreate(savedInstanceState)
        onNewIntent(intent)
    }

    /**
     * Pads either the whole content view or just the toolbar away from the status/navigation
     * bars and the keyboard, since API 36 removed the `windowOptOutEdgeToEdgeEnforcement` opt-out
     * this app relied on - see CLAUDE.md's "targetSdk 36" notes for the full background.
     */
    private fun applyEdgeToEdgeInsets() {
        val content = findViewById<View>(android.R.id.content) ?: return
        ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
            // Left/right and the camera cutout matter in landscape: with 3-button navigation the nav
            // bar sits on the side and used to cover the end of the compose bar, Send included.
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime()
            )
            if (applyContentInsets) {
                view.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            } else {
                toolbar?.updatePadding(top = bars.top)
            }
            insets
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                onBackPressedDispatcher.onBackPressed()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    /** Runs [action] on Back (gesture, button or the toolbar arrow) instead of closing the screen. */
    private var backCallback: OnBackPressedCallback? = null

    protected fun onBack(action: () -> Unit) {
        backCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = action()
        }.also { onBackPressedDispatcher.addCallback(this, it) }
    }

    /** Lets this Back press reach the system's own handling, past the [onBack] action. */
    protected fun passBackToSystem() {
        val callback = backCallback
        callback?.isEnabled = false
        onBackPressedDispatcher.onBackPressed()
        callback?.isEnabled = true
    }

    /** Back steps through [router]'s screens first, then closes this one as it always has. */
    protected fun routeBackTo(router: Router) {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (router.handleBack()) return
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
                isEnabled = true
            }
        })
    }

    /** Starts another app's screen for a result; [onOk] gets its data unless the user cancelled. */
    protected fun launcherForResult(onOk: (Intent?) -> Unit): ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) onOk(result.data)
        }

    override fun setContentView(layoutResID: Int) {
        super.setContentView(layoutResID)
        setSupportActionBar(toolbar)
        applyEdgeToEdgeInsets()
        title = title // The title may have been set before layout inflation
    }

    override fun setContentView(view: View?) {
        super.setContentView(view)
        setSupportActionBar(toolbar)
        applyEdgeToEdgeInsets()
        title = title // The title may have been set before layout inflation
    }

    override fun setTitle(titleId: Int) {
        title = getString(titleId)
    }

    override fun setTitle(title: CharSequence?) {
        super.setTitle(title)
        toolbarTitle?.text = title
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        val result = super.onCreateOptionsMenu(menu)
        if (menu != null) {
            this.menu.tryEmit(menu)
        }
        return result
    }

    protected open fun showBackButton(show: Boolean) {
        supportActionBar?.setDisplayHomeAsUpEnabled(show)
    }

}