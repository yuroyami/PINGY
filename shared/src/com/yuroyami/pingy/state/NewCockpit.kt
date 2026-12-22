package com.yuroyami.pingy.state

import com.yuroyami.pingy.probe.changes
import com.yuroyami.pingy.probe.defaultNetworks
import com.yuroyami.pingy.probe.systemProbeHub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** The cockpit of the running app. Each shell calls this once and keeps the result until the process ends. */
fun newCockpit(): Cockpit = Cockpit(
    store = DataStoreSettings(),
    runner = systemProbeHub(),
    networkChanges = defaultNetworks().changes(),
    main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    background = CoroutineScope(SupervisorJob() + Dispatchers.Default),
)
