package com.yuroyami.pingy.ui

import com.yuroyami.pingy.i18n.EnStrings
import com.yuroyami.pingy.state.ReadResult
import com.yuroyami.pingy.ui.harness.Baseline
import com.yuroyami.pingy.ui.harness.FAST_HOST
import com.yuroyami.pingy.ui.harness.Near
import com.yuroyami.pingy.ui.harness.SceneRun
import com.yuroyami.pingy.ui.harness.SceneSize
import com.yuroyami.pingy.ui.harness.StillCockpit
import com.yuroyami.pingy.ui.harness.TwoPanels
import com.yuroyami.pingy.ui.harness.graphOf
import com.yuroyami.pingy.ui.harness.press
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The whole app as a shell starts it, with the screens behind the wordmark. */
class PingyUiTest {

    private val before = Locale.getDefault()

    @BeforeTest
    fun speakEnglish() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun speakAsBefore() = Locale.setDefault(before)

    @Test
    fun it_opens_with_the_cockpit() = withApp { run ->
        val ridge = Near(run.scene.graphOf(FAST_HOST).boundsInRoot, tolerance = 2)
        Baseline.OfThisMachine.check("main-stack", run.play(16), ridge)
    }

    @Test
    fun the_wordmark_opens_about_and_back_closes_it() = withApp { run ->
        run.scene.press(EnStrings.openAbout)
        run.play(960)
        run.scene.press(EnStrings.legalTitle)
        run.play(960)
        run.scene.press(EnStrings.back)
        run.play(960)
        Baseline.OfThisMachine.check("about", run.play(16))
    }

    @Test
    fun the_switch_for_reduced_motion_reaches_the_cockpit() = withApp { run ->
        run.scene.press(EnStrings.openAbout)
        run.play(960)
        run.scene.press(EnStrings.reduceMotionSetting)
        assertTrue(cockpit.settings.value.reduceMotion)
    }

    /** A screen that redraws for nothing drains the battery. */
    @Test
    fun a_screen_without_a_live_graph_asks_for_no_frame() = StillCockpit(ReadResult.Empty).use { still ->
        SceneRun(SceneSize(360, 780), still.scheduler) { PingyUI(still.cockpit) }.use { run ->
            fun framesAskedFor(): Int {
                run.play(1_600)
                return (1..60).count { run.wantsFrame().also { run.frame() } }
            }
            assertEquals(0, framesAskedFor(), "the first run")
            run.scene.press(EnStrings.openAbout)
            assertEquals(0, framesAskedFor(), "about")
        }
    }

    private fun withApp(test: StillCockpit.(SceneRun) -> Unit) = StillCockpit(TwoPanels).use { still ->
        still.fillTwo()
        SceneRun(SceneSize(360, 780), still.scheduler) { PingyUI(still.cockpit) }.use { run ->
            run.play(960)
            still.test(run)
        }
    }
}
