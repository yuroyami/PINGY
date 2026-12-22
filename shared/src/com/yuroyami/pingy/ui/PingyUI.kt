package com.yuroyami.pingy.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.navigation3.ui.defaultPopTransitionSpec
import androidx.navigation3.ui.defaultPredictivePopTransitionSpec
import androidx.navigation3.ui.defaultTransitionSpec
import com.yuroyami.pingy.i18n.LocalStrings
import com.yuroyami.pingy.i18n.PingyLocales
import com.yuroyami.pingy.i18n.RtlLanguageTags
import com.yuroyami.pingy.i18n.languageFor
import com.yuroyami.pingy.state.Cockpit
import com.yuroyami.pingy.state.Navigator
import com.yuroyami.pingy.ui.theme.PingyTheme

val LocalCockpit = staticCompositionLocalOf<Cockpit> { error("PingyUI provides the cockpit") }

val LocalNavigator = staticCompositionLocalOf<Navigator> { error("PingyUI provides the navigator") }

/** A screen change without motion. */
private val cut = EnterTransition.None togetherWith ExitTransition.None

/** The whole app on the [cockpit] of the shell. */
@Composable
fun PingyUI(cockpit: Cockpit) {
    val navigator = rememberSaveable(saver = Navigator.Saver) { Navigator() }
    val settings by cockpit.settings.collectAsState()
    val reduceMotion = settings.reduceMotion || platformReduceMotion()
    val language = languageFor(LocalLocale.current.toLanguageTag())

    CompositionLocalProvider(
        LocalCockpit provides cockpit,
        LocalNavigator provides navigator,
        LocalStrings provides PingyLocales.getValue(language),
        // The language can be the English fallback on an Arabic device, so the device does not decide this.
        LocalLayoutDirection provides if (language in RtlLanguageTags) LayoutDirection.Rtl else LayoutDirection.Ltr,
    ) {
        PingyTheme(reduceMotion) {
            NavDisplay(
                backStack = navigator.stack,
                onBack = navigator::back,
                transitionSpec = if (reduceMotion) ({ cut }) else defaultTransitionSpec(),
                popTransitionSpec = if (reduceMotion) ({ cut }) else defaultPopTransitionSpec(),
                predictivePopTransitionSpec = if (reduceMotion) ({ cut }) else defaultPredictivePopTransitionSpec(),
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
                entryProvider = entryProvider {
                    entry<Screen.Main> { it.UI() }
                    entry<Screen.About> { it.UI() }
                    entry<Screen.Legal> { it.UI() }
                    entry<Screen.Document> { it.UI() }
                },
            )
        }
    }
}
