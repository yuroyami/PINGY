package com.yuroyami.pingy.ui.graph

import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.logic.LocalFault
import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.oldgraph.OldPing
import com.yuroyami.pingy.oldgraph.oldFoldColumns
import com.yuroyami.pingy.oldgraph.oldGatherVisible
import com.yuroyami.pingy.oldgraph.oldPingY
import com.yuroyami.pingy.ui.theme.CockpitColors
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class GraphProjectorTest {

    private val table = PingColorTable(CockpitColors)
    private val bars = GraphConfig(GraphStyle.PINGLETTES, roofMs = 1_000, curve = 15f, timeframeMs = 5_000)

    private fun project(
        history: TestHistory,
        config: GraphConfig = bars,
        rules: GraphRules = GraphRules(),
        widthPx: Float = 500f,
        viewUs: Long = history.endUs,
        out: GraphFrame = GraphFrame(),
    ): GraphFrame {
        val scale = GraphScale(config, widthPx, 200f)
        GraphProjector(table, rules).project(history.window(), viewUs, scale, minHeightPx = 5f, births = false, out)
        return out
    }

    @Test
    fun pixel_columns_match_the_reference_on_random_histories() {
        val columns = GraphRules(timeBuckets = false, floatLevel = false, exactAges = false)
        for (seed in 1..60) {
            val random = Random(seed)
            val history = TestHistory.mixed(seed, everyMs = 1 + random.nextInt(300))
            val width = 100f + random.nextInt(1_500)
            val viewMs = random.nextInt(1_000)

            val expected = ArrayList<OldPing>()
            val now = history.endMark + viewMs.milliseconds
            oldGatherVisible(history.old, now, 0, 5_000, expected)
            val pxPerMs = width / 5_000f
            fun age(ping: OldPing) = (now - ping.timestamp).inWholeMilliseconds
            oldFoldColumns(expected) { (width - age(it) * pxPerMs).toInt() }

            val frame = project(history, rules = columns, widthPx = width, viewUs = history.endUs + viewMs * 1_000L)
            assertEquals(expected.size, frame.count, "slots with seed $seed")
            for (slot in 0 until frame.count) {
                val ping = expected[slot]
                assertEquals(age(ping).toFloat(), frame.ageMs[slot], "age of slot $slot with seed $seed")
                assertEquals(width - age(ping) * pxPerMs, frame.startX[slot], "start of slot $slot with seed $seed")
                val value = ping.value ?: continue
                assertEquals(value, frame.levelMs[slot])
                assertEquals(oldPingY(value, 200f, 1_000f, 15f).coerceAtLeast(5f), frame.height[slot])
            }
        }
    }

    @Test
    fun a_slot_ends_where_the_next_one_starts() {
        val frame = project(TestHistory.mixed(seed = 3, everyMs = 40))
        for (slot in 0 until frame.count - 1) assertEquals(frame.startX[slot + 1], frame.endX[slot])
        assertEquals(500f, frame.endX[frame.count - 1])
    }

    @Test
    fun a_loss_wins_the_slot_and_then_the_slowest_reply() {
        fun kept(vararg samples: TestSample) = project(TestHistory(samples.toList())).let {
            assertEquals(1, it.count)
            it.sample[0]
        }
        val fast = TestSample(1_000_400, PingKind.REPLY, 5_000)
        val slow = TestSample(1_000_300, PingKind.REPLY, 9_000)
        val waiting = TestSample(1_000_200, PingKind.PENDING)
        val lost = TestSample(1_000_100, PingKind.TIMEOUT)
        assertEquals(1, kept(fast, slow))
        assertEquals(2, kept(fast, slow, waiting))
        assertEquals(3, kept(fast, slow, waiting, lost))
    }

    @Test
    fun only_a_probe_without_an_answer_is_lost() {
        for (kind in PingKind.entries) {
            val fault = LocalFault.SEND_FAILED.takeIf { kind == PingKind.LOCAL_FAULT }
            val frame = project(TestHistory(listOf(TestSample(1_000_000, kind, rttUs = 20_000, fault = fault))))
            assertEquals(kind == PingKind.TIMEOUT, frame.lost[0], "$kind")
        }
    }

    /** With pixel columns a group changes as it scrolls, so a spike can come and go. */
    @Test
    fun time_buckets_keep_their_groups_while_the_graph_scrolls() {
        val history = TestHistory.mixed(seed = 11, everyMs = 4)
        fun kept(rules: GraphRules, viewUs: Long): Set<Int> {
            val frame = project(history, rules = rules, viewUs = viewUs)
            // The slots at both edges can hold a part of their group.
            return (2 until frame.count - 2).map { frame.sample[it] }.toSet()
        }
        fun changes(rules: GraphRules): Int {
            val before = kept(rules, history.endUs)
            val after = kept(rules, history.endUs + 7_000)
            val shared = maxOf(before.min(), after.min())..minOf(before.max(), after.max())
            return before.count { it in shared && it !in after } + after.count { it in shared && it !in before }
        }
        assertEquals(0, changes(GraphRules()))
        assertTrue(changes(GraphRules(timeBuckets = false)) > 0, "the test does not show the problem that buckets solve")
    }

    @Test
    fun a_spike_next_to_a_loss_stays_visible_as_the_window_moves() {
        // A ten millisecond bucket ends between the spike and the loss. A moving pixel can hold both.
        val history = TestHistory(
            listOf(
                TestSample(19_000, PingKind.REPLY, 5_000),
                TestSample(11_000, PingKind.REPLY, 700_000),
                TestSample(9_000, PingKind.TIMEOUT),
            ),
        )
        for (offsetMs in -9..4_989 step 37) {
            val frame = project(history, viewUs = history.endUs + offsetMs * 1_000L)
            assertEquals(2, frame.count, "offset $offsetMs ms")
            assertEquals(700, frame.levelMs[0])
            assertTrue(frame.lost[1])
        }
    }

    @Test
    fun the_newest_sample_always_gets_a_slot() {
        val history = TestHistory.mixed(seed = 12, everyMs = 1)
        for (buckets in listOf(false, true)) for (width in 50..2_000 step 53) {
            val frame = project(history, rules = GraphRules(timeBuckets = buckets), widthPx = width.toFloat())
            val slotMs = 5_000f / width
            assertTrue(frame.ageMs[frame.count - 1] <= slotMs + 3f, "width $width, buckets $buckets")
        }
    }

    // One reply in each one-second bucket, with two just before the left edge.
    private val fullWindow = listOf(
        TestSample(61_500_000, PingKind.REPLY, 1_000),
        TestSample(60_000_500, PingKind.REPLY, 1_000),
    ) + (59 downTo 0).map { TestSample(it * 1_000_000L + 500_000, PingKind.REPLY, 1_000) }

    @Test
    fun half_a_millisecond_before_the_left_edge_does_not_cost_the_newest_bucket() {
        val history = TestHistory(fullWindow + TestSample(0, PingKind.PENDING))
        val frame = project(history, bars.copy(timeframeMs = 60_000), widthPx = 60f)
        assertEquals(1, frame.sample[0], "only the last sample before the window comes along")
        assertTrue(frame.waiting[frame.count - 1])
    }

    @Test
    fun a_pause_inside_the_last_bucket_does_not_erase_its_reply() {
        val history = TestHistory(fullWindow + TestSample(1_000, PingKind.UNOBSERVED))
        val frame = project(history, bars.copy(timeframeMs = 60_000), widthPx = 60f, viewUs = history.endUs - 1_000)
        assertEquals(fullWindow.size + 1, frame.count)
        assertTrue(frame.height[frame.count - 2] > 0f)
        assertEquals(0f, frame.height[frame.count - 1])
        assertEquals(60f, frame.startX[frame.count - 1])
    }

    @Test
    fun float_level_tells_two_fast_replies_apart() {
        val history = TestHistory(listOf(TestSample(900_000, PingKind.REPLY, 6_600), TestSample(500_000, PingKind.REPLY, 7_400)))
        val whole = project(history, rules = GraphRules(floatLevel = false))
        assertEquals(whole.height[0], whole.height[1])
        val exact = project(history)
        assertTrue(exact.height[0] < exact.height[1])
        assertEquals(whole.argb[0], exact.argb[0], "the colour keeps whole milliseconds")
    }

    @Test
    fun exact_ages_move_a_slot_by_less_than_a_millisecond() {
        val history = TestHistory(listOf(TestSample(1_000_999, PingKind.REPLY, 20_000)))
        assertEquals(400f, project(history, rules = GraphRules(exactAges = false)).startX[0])
        assertEquals(399.9001f, project(history).startX[0], 0.0001f)
    }

    @Test
    fun a_waiting_probe_fades_before_its_deadline() {
        fun presence(ageMs: Long) =
            project(TestHistory(listOf(TestSample(ageMs * 1_000, PingKind.PENDING)))).presence[0]
        assertEquals(0.75f, presence(0))
        assertEquals(0.75f, presence(2_000))
        assertEquals(0.375f, presence(2_500), 0.001f)
        assertEquals(0f, presence(3_000))
    }

    /** A stop writes this sample at its own moment, and a paused graph ends there. */
    @Test
    fun the_sample_at_the_end_of_a_pause_draws_nothing_and_moves_nothing() {
        for (style in GraphStyle.entries) for (seed in 1..20) {
            val samples = samplesBeforeTheEnd(seed)
            val before = project(TestHistory(samples), bars.copy(style = style))
            val paused = project(
                TestHistory(samples + TestSample(ageUs = 0, PingKind.UNOBSERVED)), bars.copy(style = style),
            )
            val last = before.count
            assertEquals(last + 1, paused.count)
            assertEquals(0f, paused.height[last])
            assertEquals(500f, paused.startX[last])
            for (slot in 0 until last) {
                assertEquals(before.startX[slot] to before.endX[slot], paused.startX[slot] to paused.endX[slot])
                assertEquals(before.height[slot] to before.presence[slot], paused.height[slot] to paused.presence[slot])
                assertEquals(before.argb[slot] to before.slopes(slot), paused.argb[slot] to paused.slopes(slot))
            }
            assertEquals(before.peak to before.newest, paused.peak to paused.newest)
        }
    }

    private fun samplesBeforeTheEnd(seed: Int): List<TestSample> {
        val random = Random(seed)
        return (6_000 downTo 20 step 40).map { ageMs ->
            val kind = if (random.nextInt(6) == 0) PingKind.TIMEOUT else PingKind.REPLY
            TestSample(ageMs * 1_000L, kind, rttUs = random.nextInt(1_000, 900_000))
        } + TestSample(ageUs = 10_000, PingKind.PENDING)
    }

    @Test
    fun a_window_shorter_than_the_deadline_is_widened() {
        assertEquals(3_000L, bars.copy(timeframeMs = 1_000).windowMs)
        assertEquals(5_000L, bars.windowMs)
    }

    // ---- pick

    private val threeBars = TestHistory(
        listOf(
            TestSample(4_000_000, PingKind.REPLY, 20_000),
            TestSample(2_000_000, PingKind.REPLY, 40_000),
            TestSample(1_000_000, PingKind.TIMEOUT),
        ),
    )

    /** Slots start at 100, 300 and 400 px. */
    @Test
    fun the_finger_picks_the_bar_under_it() {
        val frame = project(threeBars)
        assertEquals(-1, frame.pick(50f), "left of the first sample")
        assertEquals(0, frame.pick(100f))
        assertEquals(0, frame.pick(299f), "still inside the first bar")
        assertEquals(1, frame.pick(300f))
        assertEquals(2, frame.pick(500f))
        assertEquals(1, frame.pickNearest(((500f - 299f) / 0.1f).toLong()), "the nearest start is the wrong bar")
        assertEquals(-1, project(TestHistory.empty()).pick(10f))
    }

    @Test
    fun on_a_slope_the_nearer_reply_is_picked() {
        val frame = project(threeBars, bars.copy(style = GraphStyle.MOUNTAIN_SLOPES))
        assertEquals(0, frame.pick(199f))
        assertEquals(1, frame.pick(201f))
        assertEquals(1, frame.pick(399f), "a level line belongs to the reply before it")
    }
}
