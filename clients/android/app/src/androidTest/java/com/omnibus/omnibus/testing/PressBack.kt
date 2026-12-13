package com.omnibus.omnibus.testing

import android.os.Build
import android.view.View
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.annotation.RequiresApi
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.espresso.Espresso
import androidx.test.espresso.action.ViewActions
import androidx.test.espresso.matcher.RootMatchers.withDecorView
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import org.hamcrest.Matchers.sameInstance

/** How long the window on top may take to gain input focus; it takes well under a second on a healthy emulator. */
private const val FOCUS_TIMEOUT_MILLIS = 10_000L

/**
 * Presses the system Back key the way a user does: into the window on top (a dialog, bottom sheet or menu, or else
 * the page), once that window has input focus.
 *
 * Use this, not `Espresso.pressBack()`. A dialog or sheet window gains focus asynchronously, after it first draws,
 * and until then Espresso's default root matcher doesn't admit it: it picks the activity's window instead and waits
 * 10 seconds for that window to take focus, which it can't while the dialog is up. Here the window on top is chosen
 * first, and the press waits for that window's focus.
 */
fun ComposeTestRule.pressBack() {
    waitForIdle()
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        // Without WindowInspector there is no public way to list the windows; fall back to Espresso's choice.
        Espresso.pressBack()
    } else {
        val window = runOnIdle { topFocusableWindow() }
        waitUntil("the window on top ($window) has input focus", FOCUS_TIMEOUT_MILLIS) { window.hasWindowFocus() }
        Espresso.onView(isRoot()).inRoot(withDecorView(sameInstance(window))).perform(ViewActions.pressBack())
    }
    waitForIdle()
}

/** The root view of the most recently added window that can take focus, the one a user's Back press goes to. */
@RequiresApi(Build.VERSION_CODES.Q)
private fun topFocusableWindow(): View {
    val windows = WindowInspector.getGlobalWindowViews().filter { view ->
        val params = view.layoutParams as? WindowManager.LayoutParams
        view.isAttachedToWindow &&
            view.visibility == View.VISIBLE &&
            params != null &&
            params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0
    }
    return checkNotNull(windows.lastOrNull()) { "No focusable window is showing to press Back in" }
}
