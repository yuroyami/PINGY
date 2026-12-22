package com.yuroyami.pingy.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation3.runtime.NavKey
import com.yuroyami.pingy.ui.about.AboutScreen
import com.yuroyami.pingy.ui.about.DocumentScreen
import com.yuroyami.pingy.ui.about.LegalScreen
import com.yuroyami.pingy.ui.cockpit.CockpitScreen
import kotlinx.serialization.Serializable

@Serializable
sealed interface Screen : NavKey {

    @Composable
    fun UI()

    /**
     * The main screen of the app.
     */
    @Serializable
    data object Main : Screen {
        @Composable
        override fun UI() {
            val navigator = LocalNavigator.current
            CockpitScreen(LocalCockpit.current, onOpenAbout = { navigator.open(About) })
        }
    }

    /** A propos: logo, version, credits. Reached by tapping the wordmark. */
    @Serializable
    data object About : Screen {
        @Composable
        override fun UI() {
            val cockpit = LocalCockpit.current
            val navigator = LocalNavigator.current
            val settings by cockpit.settings.collectAsState()
            AboutScreen(
                reduceMotion = settings.reduceMotion,
                onReduceMotion = cockpit::setReduceMotion,
                onOpenLegal = { navigator.open(Legal) },
                onBack = navigator::back,
            )
        }
    }

    /**
     * License, notices and privacy policy.
     *
     * Store policy expects a privacy route reachable inside the app, and an
     * AGPL binary has to carry its license with it. Neither existed before.
     */
    @Serializable
    data object Legal : Screen {
        @Composable
        override fun UI() {
            val navigator = LocalNavigator.current
            LegalScreen(onOpen = navigator::open, onBack = navigator::back)
        }
    }

    /**
     * One packaged legal document, read from the app itself.
     *
     * [path] addresses the staged copy, so what is shown is the text that
     * shipped with this build rather than whatever the repository says today.
     */
    @Serializable
    data class Document(val path: String, val title: String) : Screen {
        @Composable
        override fun UI() {
            DocumentScreen(this, onBack = LocalNavigator.current::back)
        }
    }
}
