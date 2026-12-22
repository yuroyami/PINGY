package com.yuroyami.pingy.probe

import com.yuroyami.pingy.utils.PowerState
import com.yuroyami.pingy.utils.loggye
import com.yuroyami.pingy.utils.loggyw
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The probe loop of the app. One coroutine waits on the sockets of every target and writes every history.
 *
 * Other threads never touch a session. They post a command, and the loop runs it at the start of its next turn.
 * While no target probes, the loop is suspended and holds no thread.
 */
class ProbeHub internal constructor(
    private val net: ProbeNet,
    background: (() -> Unit) -> Unit,
) : ProbeRunner {

    private inner class Target(override val host: String, settings: ProbeSettings, var wanted: Boolean) : ProbeHandle {
        override val history = PingHistory()
        val session = ProbeSession(host, settings, history, net)
        private val latestStatus = MutableStateFlow(ProbeStatus(ProbePhase.PAUSED))
        override val status: StateFlow<ProbeStatus> get() = latestStatus

        override fun update(settings: ProbeSettings) {
            post { session.update(settings, power) }
        }

        override fun setActive(active: Boolean) {
            post { nowUs -> wanted = active; follow(nowUs) }
        }

        override fun remove(): Job = post { nowUs ->
            targets.remove(this)
            wanted = false
            follow(nowUs)
        }

        /** Starts or stops the session, so that it matches what the user and the app want. */
        fun follow(nowUs: Long) = guarded(this) {
            if (wanted && foreground && this in targets) session.start(nowUs) else session.stop(nowUs)
            publish()
        }

        fun publish() {
            latestStatus.value = session.status(latestStatus.value)
        }
    }

    override val clock: CoreClock = CoreClock(net::nowUs)

    private val commands = Channel<(nowUs: Long) -> Unit>(Channel.UNLIMITED)

    // Everything below belongs to the loop.
    private val targets = ArrayList<Target>()
    private val resolver = HostResolver(net, background, onLoop = { post(it) }, onAnswer = ::deliverAddresses)

    /** True until the app says otherwise, because the app starts on screen. */
    private var foreground = true
    private var power = PowerState.NORMAL
    private var nextPowerCheckUs = Long.MIN_VALUE

    /** The last moment at which the loop was surely awake. */
    private var awakeUs = 0L

    // The sockets of the running wait. The same position in each array belongs to the same socket.
    private var watched = 0
    private val fds = IntArray(ProbeNet.MAX_SOCKETS)
    private val nonces = LongArray(ProbeNet.MAX_SOCKETS)
    private val owners = arrayOfNulls<Target>(ProbeNet.MAX_SOCKETS)
    private val links = arrayOfNulls<ProbeSession.Link>(ProbeNet.MAX_SOCKETS)
    private val events = LongArray(ProbeNet.MAX_EVENTS * ProbeNet.EVENT_WORDS)

    override fun add(host: String, settings: ProbeSettings, active: Boolean): ProbeHandle {
        val target = Target(host, settings, active)
        post { nowUs ->
            targets.add(target)
            target.follow(nowUs)
        }
        return target
    }

    override fun setForeground(foreground: Boolean): Job = post { nowUs ->
        // The device can move while nothing probes, so a lookup that still runs asked the DNS of an old network.
        if (foreground) resolver.networkChanged()
        this.foreground = foreground
        targets.forEach { it.follow(nowUs) }
    }

    override fun networkChanged() {
        post { nowUs ->
            resolver.networkChanged()
            targets.forEach { guarded(it) { it.session.networkChanged(nowUs) } }
        }
    }

    /** Hands [command] to the loop. The job completes when it ran. */
    private fun post(command: (nowUs: Long) -> Unit): Job {
        val done = Job()
        // The queue has no limit, so this cannot fail.
        commands.trySend { nowUs ->
            try {
                command(nowUs)
            } finally {
                done.complete()
            }
        }.getOrThrow()
        net.wake()
        return done
    }

    // ---------------------------------------------------------------- the loop

    internal suspend fun run() {
        while (currentCoroutineContext().isActive) {
            try {
                val first = if (nextDueUs() == NEVER) commands.receive() else null
                if (!turn(first)) delay(FAILURE_PAUSE_MS)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                loggye("The probe loop failed and goes on", e)
                delay(FAILURE_PAUSE_MS)
            }
        }
    }

    /**
     * One turn: run the commands, wait, read every reply, settle, then send. A probe is only called lost
     * after the sockets are empty. [first] is a command that the caller already took from the queue.
     * Returns false when the system could not wait.
     */
    internal fun turn(first: ((nowUs: Long) -> Unit)? = null): Boolean {
        // Nothing was watched until now, so the time since the last turn is no freeze.
        if (nextDueUs() == NEVER) awakeUs = net.nowUs()
        var command = first ?: commands.tryReceive().getOrNull()
        while (command != null) {
            command(net.nowUs())
            command = commands.tryReceive().getOrNull()
        }
        val dueUs = nextDueUs()
        if (dueUs == NEVER) return true

        val budgetMs = ((dueUs - net.nowUs() + 999) / 1000).coerceIn(0L, MAX_WAIT_MS).toInt()
        val sleptFromUs = awakeUs
        var read = poll(budgetMs)
        val ok = read >= 0
        val frozen = net.nowUs() - sleptFromUs > budgetMs * 1000L + Pacing.FREEZE_US
        // After a freeze, replies can wait in the sockets although the wait has just ended without them.
        if (frozen) read = poll(0)
        while (read == ProbeNet.MAX_EVENTS) read = poll(0)

        val nowUs = net.nowUs()
        awakeUs = nowUs
        if (nowUs >= nextPowerCheckUs) {
            nextPowerCheckUs = nowUs + Pacing.POWER_CHECK_US
            power = runCatching { net.powerState() }.getOrDefault(PowerState.NORMAL)
        }
        for (target in targets) guarded(target) {
            val session = target.session
            if (frozen) session.onFreeze(sleptFromUs, nowUs)
            session.reap(nowUs)
            if (session.takeLookup(nowUs)) resolver.lookUp(session.host)
            session.send(nowUs, power)
            target.publish()
        }
        return ok
    }

    private fun nextDueUs(): Long {
        var due = NEVER
        for (target in targets) due = minOf(due, target.session.nextDueUs())
        return due
    }

    /** Waits up to [budgetMs] and hands every event to its session. Returns the number of events, or a negative errno. */
    private fun poll(budgetMs: Int): Int {
        // The list is new for every wait, so a socket that closed since the last one is not in it.
        watched = 0
        for (target in targets) {
            watch(target, target.session.link)
            watch(target, target.session.oldLink)
        }
        val read = net.wait(fds, nonces, watched, budgetMs, events)
        if (read < 0) loggyw("The wait for replies failed (errno ${-read})")
        val nowUs = net.nowUs()
        for (i in 0 until read) {
            val at = i * ProbeNet.EVENT_WORDS
            val socket = (events[at] shr 8).toInt()
            val target = owners[socket] ?: continue
            val link = links[socket] ?: continue
            val token = events[at + 1].toInt()
            val detail = events[at + 3].toInt()
            guarded(target) {
                when ((events[at] and 0xFF).toInt()) {
                    ProbeNet.REPLY -> target.session.onReply(link, token, events[at + 2], nowUs, power)
                    ProbeNet.UNREACHABLE -> target.session.onUnreachable(link, token, complete = detail and (1 shl 16) != 0)
                    ProbeNet.LOST -> target.session.onLost(link, detail, nowUs)
                }
            }
        }
        return read
    }

    private fun watch(target: Target, link: ProbeSession.Link?) {
        if (link == null || watched == ProbeNet.MAX_SOCKETS) return
        fds[watched] = link.fd
        nonces[watched] = link.nonce
        owners[watched] = target
        links[watched] = link
        watched++
    }

    private fun deliverAddresses(host: String, addresses: List<String>, nowUs: Long) {
        for (target in targets) if (target.host == host) guarded(target) { target.session.onAddresses(addresses, nowUs) }
    }

    /** A bug in one session must not stop the other targets. */
    private inline fun guarded(target: Target, action: () -> Unit) {
        try {
            action()
        } catch (e: Throwable) {
            loggye("Probing ${target.host} failed and starts again", e)
            target.session.onCrash(net.nowUs())
            target.publish()
        }
    }

    private companion object {
        /** Bounds the damage of a missed wake. */
        const val MAX_WAIT_MS = 15_000L
        const val FAILURE_PAUSE_MS = 200L
    }
}

/** The probe loop on the ICMP sockets of this device. The app makes one and keeps it. */
fun systemProbeHub(): ProbeHub {
    val scope = CoroutineScope(SupervisorJob())
    // A lookup can hang, so the lookups get threads of their own: two for each of 24 targets.
    val lookups: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(48)
    val hub = ProbeHub(platformProbeNet(), background = { block -> scope.launch(lookups) { block() } })
    scope.launch(Dispatchers.IO.limitedParallelism(1)) { hub.run() }
    return hub
}
