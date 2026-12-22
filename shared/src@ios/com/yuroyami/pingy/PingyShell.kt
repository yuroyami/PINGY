package com.yuroyami.pingy

import androidx.compose.ui.window.ComposeUIViewController
import com.yuroyami.pingy.state.newCockpit
import com.yuroyami.pingy.ui.PingyUI
import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIBackgroundTaskInvalid
import platform.UIKit.UIViewController

/**
 * The iOS app. Swift makes one [PingyShell] and shows its [viewController].
 *
 * The probes follow the app, not a window. The inactive state (Control Center, a call) changes nothing.
 */
class PingyShell {

    private val app = UIApplication.sharedApplication
    private val cockpit = newCockpit()

    init {
        val center = NSNotificationCenter.defaultCenter
        center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, null) { _ -> cockpit.enterForeground() }
        center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, null) { _ -> leaveForeground() }
        // The first notification can come before this shell exists.
        if (app.applicationState != UIApplicationState.UIApplicationStateBackground) cockpit.enterForeground()
    }

    fun viewController(): UIViewController = ComposeUIViewController { PingyUI(cockpit) }

    /** iOS suspends the app soon after this, unless a background task runs. */
    private fun leaveForeground() {
        var task = UIBackgroundTaskInvalid
        fun endTask() {
            if (task == UIBackgroundTaskInvalid) return
            app.endBackgroundTask(task)
            task = UIBackgroundTaskInvalid
        }
        task = app.beginBackgroundTaskWithExpirationHandler { endTask() }
        cockpit.leaveForeground { endTask() }
    }
}
