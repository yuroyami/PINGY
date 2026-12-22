package com.yuroyami.pingy

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.yuroyami.pingy.ui.PingyUI
import com.yuroyami.pingy.utils.applyActivityUiProperties

class AppActivity : ComponentActivity() {

    private val app get() = application as PingyApp

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        /* Tweaking some window UI elements */
        applyActivityUiProperties()

        // The theme already says it. Some MIUI versions read only the flag on the view.
        if (Build.VERSION.SDK_INT >= 29) window.decorView.isForceDarkAllowed = false

        /** Jetpack Compose */
        setContent {
            PingyUI(app.cockpit)
        }
    }

    override fun onStart() {
        super.onStart()
        app.activities.started()
    }

    override fun onStop() {
        super.onStop()
        app.activities.stopped(recreating = isChangingConfigurations)
    }
}
