package com.yuroyami.pingy.state

import androidx.compose.runtime.saveable.SaverScope
import com.yuroyami.pingy.ui.Screen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class NavigatorTest {

    @Test
    fun a_double_tap_opens_a_screen_once() {
        val navigator = Navigator()
        repeat(2) { navigator.open(Screen.About) }
        repeat(2) { navigator.open(Screen.Document("files/legal/LICENSE", "License")) }
        assertEquals(listOf(Screen.Main, Screen.About, Screen.Document("files/legal/LICENSE", "License")), navigator.stack.toList())
    }

    @Test
    fun back_never_closes_the_first_screen() {
        val navigator = Navigator()
        navigator.open(Screen.About)
        repeat(3) { navigator.back() }
        assertEquals(listOf<Screen>(Screen.Main), navigator.stack.toList())
    }

    @Test
    fun the_open_screens_survive_a_new_activity() {
        val navigator = Navigator()
        navigator.open(Screen.Legal)
        navigator.open(Screen.Document("files/legal/LICENSE", "License"))
        val saved = with(Navigator.Saver) { assertNotNull(SaverScope { true }.save(navigator)) }
        assertEquals(navigator.stack.toList(), assertNotNull(Navigator.Saver.restore(saved)).stack.toList())
    }
}
