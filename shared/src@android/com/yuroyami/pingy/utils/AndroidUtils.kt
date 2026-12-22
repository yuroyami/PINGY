package com.yuroyami.pingy.utils

import android.graphics.Color
import android.os.Build
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge

/**
 * Draws the app under the system bars and into the display cutout. Call it before setContent.
 *
 * The screen may still turn off, because a screen that stays on costs battery.
 */
fun ComponentActivity.applyActivityUiProperties() {
    // The default style follows the theme of the phone. Pingy is always dark, so a phone in light
    // mode would get black status icons on black.
    enableEdgeToEdge(
        statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
    )

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        window.attributes.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }
}
