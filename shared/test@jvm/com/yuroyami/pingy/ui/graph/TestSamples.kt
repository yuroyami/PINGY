package com.yuroyami.pingy.ui.graph

import com.yuroyami.pingy.i18n.EnStrings
import com.yuroyami.pingy.logic.LocalFault
import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.oldgraph.OldPing
import com.yuroyami.pingy.oldgraph.OldPingKind
import com.yuroyami.pingy.oldgraph.OldRing
import com.yuroyami.pingy.probe.Outcome
import com.yuroyami.pingy.probe.PingHistory
import com.yuroyami.pingy.probe.SampleWindow
import kotlin.random.Random
import kotlin.time.Duration.Companion.microseconds
import kotlin.time.TimeSource

/** One probe, sent [ageUs] before the end of the recording. A negative age is after the end. */
class TestSample(val ageUs: Long, val kind: PingKind, val rttUs: Int = 0, val fault: LocalFault? = null)

/** The same samples in both models, so that the reference renderer and the new one draw the same data. */
class TestHistory(private val samples: List<TestSample>) {
    /** The end of the recording on both clocks. The new clock stands on a whole second there. */
    val endMark = TimeSource.Monotonic.markNow()
    val endUs = 86_400_000_000L

    val old: OldRing<OldPing> = OldRing<OldPing>(samples.size + 2).also { ring ->
        for (sample in samples) {
            ring.add(
                OldPing(
                    rttMs = if (sample.kind == PingKind.REPLY) sample.rttUs / 1_000.0 else null,
                    kind = OldPingKind.valueOf(sample.kind.name),
                    timestamp = endMark - sample.ageUs.microseconds,
                    fault = sample.fault?.message(EnStrings),
                ),
            )
        }
    }

    val new = PingHistory().also { history ->
        for (sample in samples) {
            history.append(
                endUs - sample.ageUs,
                when (sample.kind) {
                    PingKind.PENDING -> Outcome.PENDING
                    PingKind.REPLY -> Outcome.reply(sample.rttUs.toLong())
                    PingKind.TIMEOUT -> Outcome.TIMEOUT
                    PingKind.INTERRUPTED -> Outcome.INTERRUPTED
                    PingKind.UNOBSERVED -> Outcome.UNOBSERVED
                    PingKind.LOCAL_FAULT -> Outcome.fault(sample.fault!!, errno = 0)
                },
            )
        }
    }

    /** Everything in the new model. */
    fun window(): SampleWindow = SampleWindow().also { new.window(0, Long.MAX_VALUE, it) }

    companion object {
        /**
         * Replies with some losses, faults and waiting probes, from [fromMs] before the end to one
         * second after it. The spacing is uneven, in microseconds before the end and in whole
         * milliseconds after it: the reference shows a sample up to a millisecond too early.
         */
        fun mixed(seed: Int, everyMs: Int, fromMs: Int = 7_000, typicalMs: Double = 90.0): TestHistory {
            val random = Random(seed)
            val samples = ArrayList<TestSample>()
            var nextAgeUs = fromMs * 1_000L
            while (nextAgeUs > -1_000_000L) {
                val ageUs = if (nextAgeUs < 0) nextAgeUs / 1_000 * 1_000 else nextAgeUs
                val slow = if (random.nextInt(15) == 0) 12.0 else 1.0
                val rttUs = (typicalMs * slow * (0.4 + random.nextDouble()) * 1_000).toInt().coerceAtMost(2_999_000)
                samples += when (random.nextInt(40)) {
                    0, 1 -> TestSample(ageUs, PingKind.TIMEOUT)
                    2 -> TestSample(ageUs, PingKind.INTERRUPTED)
                    3 -> TestSample(ageUs, PingKind.LOCAL_FAULT, fault = LocalFault.SEND_FAILED)
                    4 -> TestSample(ageUs, PingKind.UNOBSERVED)
                    in 5..9 -> TestSample(ageUs, PingKind.PENDING)
                    else -> TestSample(ageUs, PingKind.REPLY, rttUs)
                }
                nextAgeUs -= everyMs * 500L + random.nextLong(everyMs * 1_000L)
            }
            return TestHistory(samples)
        }

        fun empty() = TestHistory(emptyList())

        fun allLost() = TestHistory((70 downTo -10).map { TestSample(it * 100_000L, PingKind.TIMEOUT) })
    }
}
