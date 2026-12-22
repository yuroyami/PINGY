package com.yuroyami.pingy.state

import com.yuroyami.pingy.i18n.EnStrings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NoticesTest {

    private val notices = Notices()
    private val shown get() = notices.current.value?.text?.invoke(EnStrings)
    private var retries = 0

    private fun dismiss() = notices.dismiss(checkNotNull(notices.current.value).id)
    private fun saveFailed() = notices.postAction({ "save failed" }, { it.retry }) { retries++ }

    @Test
    fun a_failed_save_waits_until_the_undo_is_done_with() {
        notices.postUndo({ "removed" }) {}
        saveFailed()
        assertEquals("removed", shown)
        dismiss()
        assertEquals("save failed", shown)
        checkNotNull(notices.current.value?.action).run()
        assertEquals(1, retries)
    }

    @Test
    fun an_undo_shows_at_once_and_the_failed_save_comes_back_after_it() {
        saveFailed()
        notices.postUndo({ "removed" }) {}
        assertEquals("removed", shown)
        dismiss()
        assertEquals("save failed", shown)
    }

    @Test
    fun a_plain_message_waits_for_the_undo() {
        notices.postUndo({ "removed" }) {}
        notices.post { "layout" }
        assertEquals("removed", shown)
        dismiss()
        assertEquals("layout", shown)
        dismiss()
        assertNull(shown)
    }

    @Test
    fun a_failed_save_that_waits_is_not_pushed_out_by_a_plain_message() {
        notices.postUndo({ "removed" }) {}
        saveFailed()
        notices.post { "layout" }
        dismiss()
        assertEquals("save failed", shown)
        dismiss()
        assertEquals("layout", shown)
    }

    @Test
    fun the_next_undo_replaces_the_last_one() {
        notices.postUndo({ "first" }) {}
        notices.postUndo({ "second" }) {}
        assertEquals("second", shown)
        dismiss()
        assertNull(shown)
    }

    @Test
    fun a_late_timer_of_an_old_notice_dismisses_nothing() {
        notices.post { "first" }
        val old = checkNotNull(notices.current.value).id
        notices.post { "second" }
        notices.dismiss(old)
        assertEquals("second", shown)
    }

    @Test
    fun a_notice_that_is_no_longer_true_goes_away_on_screen_and_while_it_waits() {
        val shownOne = saveFailed()
        notices.withdraw(shownOne)
        assertNull(shown)

        val waitingOne = saveFailed()
        notices.postUndo({ "removed" }) {}
        notices.withdraw(waitingOne)
        assertEquals("removed", shown)
        dismiss()
        assertNull(shown)
    }

    @Test
    fun taking_back_a_notice_leaves_a_newer_one_alone() {
        val old = saveFailed()
        dismiss()
        notices.postAction({ "clear" }, { it.retry }) {}
        notices.withdraw(old)
        assertEquals("clear", shown)
    }
}
