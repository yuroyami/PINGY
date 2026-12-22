package com.yuroyami.pingy.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** Every text style of the app, built on one font. Colours stay with the caller. */
@Immutable
class PingyType(val family: FontFamily) {

    /** 10 sp: the address line of the settings deck. */
    val tiny: TextStyle = onMaterial(10.sp)

    /** 11 sp: names and values of the deck controls. */
    val label: TextStyle = onMaterial(11.sp)

    /** 12 sp: text buttons, notices and list rows. */
    val small: TextStyle = onMaterial(12.sp)

    /** 13 sp: explanations. */
    val body: TextStyle = onMaterial(13.sp)

    /** 14 sp: lines of the About screen. */
    val medium: TextStyle = onMaterial(14.sp)

    /** 15 sp: rows that a finger picks from. */
    val row: TextStyle = onMaterial(15.sp)

    /** 16 sp: the title of a cockpit without panels. */
    val heading: TextStyle = onMaterial(16.sp)

    /** 22 sp: the title of a legal document. */
    val title: TextStyle = onMaterial(22.sp)

    /** 24 sp: the title of a screen. */
    val screenTitle: TextStyle = onMaterial(24.sp)

    /** 15 sp: the statistics strip. It has the metrics of the font and none of Material. */
    val statsStrip: TextStyle = TextStyle(fontFamily = family, fontSize = 15.sp)

    /** 19 sp: what the user types into the command strip. */
    val field: TextStyle = TextStyle(fontFamily = family, fontSize = 19.sp)

    /** Line height and letter spacing come from the Material body style. */
    private fun onMaterial(size: TextUnit): TextStyle =
        MaterialBody.copy(fontFamily = family, fontSize = size)
}

private val MaterialBody = Typography().bodyLarge

internal val LocalPingyType = staticCompositionLocalOf<PingyType> { error("PingyTheme is missing") }
