package com.yuroyami.pingy.state

import com.yuroyami.pingy.i18n.Strings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What a tap on a notice does. */
class NoticeAction(val label: (Strings) -> String, val run: () -> Unit)

/** One status line. [id] keys the timer that dismisses it. The UI picks the language. */
class Notice internal constructor(
    val id: Long,
    val text: (Strings) -> String,
    val action: NoticeAction?,
    internal val rank: NoticeRank,
)

/** A notice waits while one of a higher rank is on screen. */
internal enum class NoticeRank { INFO, ACTION, UNDO }

/** The one status line of the cockpit. Use it on the main thread only. */
class Notices {
    val current: StateFlow<Notice?>
        field = MutableStateFlow<Notice?>(null)

    /** At most one notice of each rank, the newest. */
    private val waiting = mutableListOf<Notice>()
    private var lastId = 0L

    fun post(text: (Strings) -> String) {
        show(text, null, NoticeRank.INFO)
    }

    /** Returns the id for [withdraw]. */
    fun postAction(text: (Strings) -> String, label: (Strings) -> String, run: () -> Unit): Long =
        show(text, NoticeAction(label, run), NoticeRank.ACTION)

    /** Undo is offered once, so only the next Undo may take its place. */
    fun postUndo(text: (Strings) -> String, undo: () -> Unit) {
        show(text, NoticeAction({ it.undo }, undo), NoticeRank.UNDO)
    }

    /** Does nothing when [id] is no longer on screen. */
    fun dismiss(id: Long) {
        if (current.value?.id != id) return
        val next = waiting.maxByOrNull { it.rank }
        if (next != null) waiting -= next
        current.value = next
    }

    /** Takes back a notice that is no longer true, on screen or waiting. */
    fun withdraw(id: Long) {
        waiting.removeAll { it.id == id }
        dismiss(id)
    }

    private fun show(text: (Strings) -> String, action: NoticeAction?, rank: NoticeRank): Long {
        val notice = Notice(++lastId, text, action, rank)
        val shown = current.value
        if (shown != null && shown.rank > rank) {
            hold(notice)
            return notice.id
        }
        // A failed save is still true after an Undo, so it comes back later.
        if (shown != null && shown.rank == NoticeRank.ACTION && rank == NoticeRank.UNDO) hold(shown)
        current.value = notice
        return notice.id
    }

    private fun hold(notice: Notice) {
        waiting.removeAll { it.rank == notice.rank }
        waiting += notice
    }
}
