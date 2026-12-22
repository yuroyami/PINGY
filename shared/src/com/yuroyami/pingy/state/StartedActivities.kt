package com.yuroyami.pingy.state

/**
 * Turns the start and the stop of every activity into one foreground signal.
 *
 * Android can hold two activities of the app, and it starts the new one before it stops the old one.
 */
class StartedActivities(private val cockpit: Cockpit) {
    private var count = 0

    fun started() {
        if (count++ == 0) cockpit.enterForeground()
    }

    /** With [recreating], the next activity starts at once, so the probes keep running. */
    fun stopped(recreating: Boolean) {
        if (--count == 0 && !recreating) cockpit.leaveForeground()
    }
}
