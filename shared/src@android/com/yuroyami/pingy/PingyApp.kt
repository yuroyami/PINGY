package com.yuroyami.pingy

import android.app.Application
import com.yuroyami.pingy.state.Cockpit
import com.yuroyami.pingy.state.StartedActivities
import com.yuroyami.pingy.state.newCockpit
import com.yuroyami.pingy.utils.pingyAppContext

/** Owns the one [cockpit] of the process. Every activity shows it and reports to [activities]. */
class PingyApp : Application() {

    val cockpit: Cockpit by lazy { newCockpit() }
    val activities by lazy { StartedActivities(cockpit) }

    override fun onCreate() {
        super.onCreate()
        pingyAppContext = this
    }
}
