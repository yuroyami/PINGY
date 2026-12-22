package com.yuroyami.pingy.ui.graph

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.yuroyami.pingy.oldgraph.oldPendingColor
import com.yuroyami.pingy.oldgraph.oldPingColor
import com.yuroyami.pingy.oldgraph.oldReadableColor
import com.yuroyami.pingy.ui.theme.CockpitColors
import kotlin.test.Test
import kotlin.test.assertEquals

class PingColorTableTest {

    private val table = PingColorTable(CockpitColors)

    @Test
    fun every_latency_keeps_its_colours() {
        for (ms in 0..2_500) {
            assertEquals(oldPingColor(ms).toArgb(), table.replyArgb(ms), "reply of $ms ms")
            assertEquals(oldPendingColor(ms).toArgb(), table.waitingArgb(ms), "probe that waits for $ms ms")
            assertEquals(lerp(oldPingColor(ms), Color.White, 0.45f).toArgb(), table.tipArgb(ms), "tip of $ms ms")
            assertEquals(oldReadableColor(ms), table.readable(ms), "number of $ms ms")
        }
    }
}
