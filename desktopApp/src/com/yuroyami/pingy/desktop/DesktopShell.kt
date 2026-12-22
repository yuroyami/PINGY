package com.yuroyami.pingy.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.yuroyami.pingy.state.Cockpit
import com.yuroyami.pingy.state.flushOnExit
import com.yuroyami.pingy.ui.PingyUI
import java.awt.Dimension

private val isMac = System.getProperty("os.name").startsWith("Mac")

/** The desktop app. Closing the window quits, and minimizing it stops the probes. */
fun runDesktopApp(cockpit: Cockpit) {
    cockpit.flushOnExit()
    application {
        val windowState = rememberWindowState(width = 560.dp, height = 940.dp)
        Window(
            onCloseRequest = ::exitApplication,
            title = "Pingy",
            state = windowState,
            onKeyEvent = { event ->
                // macOS has Cmd+Q in the app menu. Ctrl+Q means something else there.
                val quits = !isMac && event.type == KeyEventType.KeyDown && event.key == Key.Q && event.isCtrlPressed
                if (quits) exitApplication()
                quits
            },
        ) {
            // Below this size, the grid and the settings are no longer usable.
            window.minimumSize = Dimension(420, 520)

            LaunchedEffect(windowState.isMinimized) {
                if (windowState.isMinimized) cockpit.leaveForeground() else cockpit.enterForeground()
            }

            PingyUI(cockpit)
        }
    }
}
