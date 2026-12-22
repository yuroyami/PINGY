package com.yuroyami.pingy.probe

import com.yuroyami.pingy.logic.LocalFault
import com.yuroyami.pingy.logic.isIpv4Literal
import com.yuroyami.pingy.utils.PowerState
import kotlin.random.Random

/** A moment that never comes. */
internal const val NEVER = Long.MAX_VALUE

/**
 * One target: its addresses, its socket, the probes in the air and its history.
 *
 * It has no thread and no clock. [ProbeHub] calls it from the loop and passes the time.
 */
internal class ProbeSession(
    val host: String,
    private var settings: ProbeSettings,
    val history: PingHistory,
    private val net: ProbeNet,
    firstToken: Int = 1,
) {
    /** An open socket. Its [nonce] is in every probe, so a reply can only match the socket that sent the probe. */
    class Link(val fd: Int, val address: String) {
        val v6 = ':' in address
        val nonce = Random.nextLong()
        var inAir = 0

        /** False when the device left the network of this socket. Then silence says nothing about the target. */
        var silenceIsLoss = true
    }

    var running = false
        private set

    /** The socket that sends. */
    var link: Link? = null
        private set

    /** The socket before [link]. It stays open until its last probe has an outcome. */
    var oldLink: Link? = null
        private set

    private val isName = ':' !in host && !isIpv4Literal(host)

    /** What to try, best first. A working address stays here until a lookup gives a different one. */
    private var addresses: List<String> = if (isName) emptyList() else listOf(host)

    // The probes in the air. Token t lives at t and MASK, and every token below firstInAir has its outcome.
    private val airLink = arrayOfNulls<Link>(SLOTS)
    private val airIndex = LongArray(SLOTS)
    private val airSentUs = LongArray(SLOTS)
    private var firstInAir = firstToken
    private var nextToken = firstToken
    private var inAir = 0

    private var lastSentUs = -Pacing.TIMEOUT_US
    private var nextSendUs = 0L
    private var busySinceUs = NEVER
    private var silentInARow = 0

    /** True after a long silence, until a reply comes. Then the next lookup moves on to another address of the name. */
    private var addressIsSilent = false

    // Trouble on this device. One stretch of trouble is one entry in the history, and it ends when a probe gets an outcome.
    private var fault: ProbeFault? = null
    private var faultRecorded = false
    private var failures = 0
    private var reopenUs = 0L

    private var lookupRunning = false
    private var lookupStartedUs = 0L
    private var lookupDueUs = NEVER
    private var lookupFailures = 0

    // ---------------------------------------------------------------- what the hub asks

    /** The next moment at which this session has something to do. */
    fun nextDueUs(): Long {
        if (!running || !net.available) return NEVER
        var due = when {
            link != null -> nextSendUs
            addresses.isNotEmpty() -> reopenUs
            lookupRunning && fault == null -> lookupStartedUs + Pacing.LOOKUP_PATIENCE_US
            else -> NEVER
        }
        if (inAir > 0) due = minOf(due, airSentUs[slot(firstInAir)] + Pacing.TIMEOUT_US)
        if (isName && !lookupRunning) due = minOf(due, lookupDueUs)
        return due
    }

    val phase: ProbePhase
        get() = when {
            !running -> ProbePhase.PAUSED
            !net.available -> ProbePhase.UNSUPPORTED
            fault != null -> ProbePhase.RETRYING
            addresses.isEmpty() -> ProbePhase.RESOLVING
            else -> ProbePhase.PROBING
        }

    /** [previous] when nothing changed, so a quiet turn allocates nothing. */
    fun status(previous: ProbeStatus): ProbeStatus {
        val address = link?.address ?: addresses.firstOrNull()
        if (previous.phase == phase && previous.address == address && previous.fault == fault) return previous
        return ProbeStatus(phase, address, fault)
    }

    /** True when the hub has to look up [host] now. The answer comes back through [onAddresses]. */
    fun takeLookup(nowUs: Long): Boolean {
        if (!running || !net.available || !isName || lookupRunning || nowUs < lookupDueUs) return false
        lookupRunning = true
        lookupStartedUs = nowUs
        lookupDueUs = NEVER
        return true
    }

    // ---------------------------------------------------------------- commands

    fun start(nowUs: Long) {
        if (running) return
        running = true
        beginAfresh(nowUs)
        silentInARow = 0
        busySinceUs = NEVER
        if (!net.available) fail(LocalFault.UNSUPPORTED_PLATFORM, 0, nowUs)
    }

    /** Closes every socket. A probe that is still in the air was not watched to the end, so it is no loss. */
    fun stop(nowUs: Long) {
        if (!running) return
        running = false
        fault = null
        link?.let(::close)
        oldLink?.let(::close)
        history.append(nowUs, Outcome.UNOBSERVED)
    }

    /** A new interval counts from the last probe, so a drag on the slider cannot send a burst. */
    fun update(settings: ProbeSettings, power: PowerState) {
        if (settings.intervalMs != this.settings.intervalMs) {
            nextSendUs = lastSentUs + Pacing.gapUs(settings.intervalMs, power)
        }
        this.settings = settings
    }

    /** Opens a new socket and asks DNS again. Probing goes on at the known address in the meantime. */
    fun networkChanged(nowUs: Long) {
        if (!running) return
        retireLink(silenceIsLoss = false)
        beginAfresh(nowUs)
    }

    private fun beginAfresh(nowUs: Long) {
        // IPv6 can be in use because an older network had no way to IPv4.
        addresses = addresses.sortedBy { ':' in it }
        fault = null
        faultRecorded = false
        failures = 0
        reopenUs = nowUs
        lookupRunning = false
        lookupFailures = 0
        lookupDueUs = nowUs
        addressIsSilent = false
    }

    // ---------------------------------------------------------------- events

    fun onReply(link: Link, token: Int, arrivedUs: Long, nowUs: Long, power: PowerState) {
        if (!isInAir(link, token)) return
        val sentUs = airSentUs[slot(token)]
        // A stamp before the send is a broken stamp. The read moment is the next best thing.
        val rttUs = (if (arrivedUs >= sentUs) arrivedUs else nowUs) - sentUs
        // Too late to be a measurement. The probe stays in the air until reap or freeze settles it.
        if (rttUs > Pacing.TIMEOUT_US) return
        settle(token, Outcome.reply(rttUs))
        silentInARow = 0
        addressIsSilent = false
        endTrouble(link)
        Pacing.nextAfterReplyUs(nowUs, settings.intervalMs, inAir, power)?.let { nextSendUs = it }
    }

    /** [complete] is false when the router quoted only the low 16 bits of the token. */
    fun onUnreachable(link: Link, token: Int, complete: Boolean) {
        val full = if (complete) token else nextToken - ((nextToken - token) and 0xFFFF)
        if (!isInAir(link, full)) return
        settle(full, Outcome.UNREACHABLE)
        silentInARow++
        endTrouble(link)
    }

    fun onLost(link: Link, errno: Int, nowUs: Long) {
        if (link !== this.link) {
            if (link === oldLink) close(link)
            return
        }
        close(link)
        fail(LocalFault.SOCKET_LOST, errno, nowUs)
        reopenUs = nowUs + reopenWaitUs(errno)
    }

    /** The result of a lookup. An empty list means that it failed, and then a known address stays in use. */
    fun onAddresses(found: List<String>, nowUs: Long) {
        if (!running) return
        lookupRunning = false
        if (found.isEmpty()) {
            lookupFailures++
            if (addresses.isEmpty()) {
                fail(LocalFault.RESOLVE_FAILED, 0, nowUs)
                lookupDueUs = nowUs + Pacing.lookupRetryUs(lookupFailures)
            }
            return
        }
        lookupFailures = 0
        val inUse = link?.address ?: addresses.firstOrNull()
        val best = found.sortedBy { ':' in it }
        val isStillValid = inUse != null && inUse in found
        if (isStillValid && (!addressIsSilent || best.size == 1)) {
            addresses = listOf(inUse) + (best - inUse)
            return
        }
        // The one after the silent address comes first, so every address gets its turn.
        val next = if (isStillValid) best.indexOf(inUse) + 1 else 0
        addresses = best.drop(next) + best.take(next)
        addressIsSilent = false
        retireLink(silenceIsLoss = true)
        // A backoff belongs to the old address.
        reopenUs = nowUs
    }

    /** The device slept or the app was frozen from [fromUs] to [nowUs]. What is still in the air was not watched. */
    fun onFreeze(fromUs: Long, nowUs: Long) {
        if (!running) return
        forEachInAir { token, _ -> settle(token, Outcome.INTERRUPTED) }
        history.append(fromUs, Outcome.UNOBSERVED)
        nextSendUs = nowUs
        busySinceUs = NEVER
    }

    /** After an exception. The session drops everything and tries again after the longest backoff. */
    fun onCrash(nowUs: Long) {
        val open = listOfNotNull(link, oldLink)
        link = null
        oldLink = null
        forEachInAir { token, _ -> settle(token, Outcome.INTERRUPTED) }
        airLink.fill(null)
        firstInAir = nextToken
        inAir = 0
        for (dropped in open) {
            try {
                net.close(dropped.fd)
            } catch (_: Throwable) {
                // The bug that brought us here can be in the network code itself.
            }
        }
        if (!running) return
        failures = MANY
        fail(LocalFault.SOCKET_LOST, 0, nowUs)
        reopenUs = nowUs + Pacing.backoffUs(MANY)
    }

    // ---------------------------------------------------------------- one turn

    /** Settles the probes that waited too long. Call it only when no reply is left to read. */
    fun reap(nowUs: Long) {
        while (inAir > 0) {
            val oldest = slot(firstInAir)
            if (nowUs - airSentUs[oldest] < Pacing.TIMEOUT_US) break
            val owner = airLink[oldest]!!
            if (owner.silenceIsLoss) {
                settle(firstInAir, Outcome.TIMEOUT)
                silentInARow++
                endTrouble(owner)
            } else {
                settle(firstInAir, Outcome.INTERRUPTED)
            }
        }
        // Silence looks the same when the target is down and when it moved to another address.
        if (isName && silentInARow >= Pacing.SILENT_BEFORE_LOOKUP &&
            !lookupRunning && nowUs - lookupStartedUs >= Pacing.LOOKUP_GAP_US
        ) {
            silentInARow = 0
            addressIsSilent = true
            lookupDueUs = nowUs
        }
    }

    /** Opens a socket and sends a probe when it is time. */
    fun send(nowUs: Long, power: PowerState) {
        if (!running || !net.available) return
        if (addresses.isEmpty()) {
            if (lookupRunning && fault == null && nowUs - lookupStartedUs >= Pacing.LOOKUP_PATIENCE_US) {
                fail(LocalFault.RESOLVE_FAILED, 0, nowUs)
            }
            return
        }
        val link = link ?: open(nowUs, power) ?: return
        if (nowUs < nextSendUs) return

        val gapUs = Pacing.gapUs(settings.intervalMs, power)
        nextSendUs = nowUs + gapUs
        val token = nextToken
        val slot = slot(token)
        if (inAir >= Pacing.MAX_IN_AIR || airLink[slot] != null) return

        val sentUs = net.send(link.fd, link.v6, link.nonce, token, Pacing.payloadBytes(settings.payloadBytes))
        if (sentUs < 0) return onSendError((-sentUs).toInt(), nowUs)

        nextToken++
        airLink[slot] = link
        airSentUs[slot] = sentUs
        airIndex[slot] = history.append(sentUs, Outcome.PENDING)
        link.inAir++
        inAir++
        lastSentUs = sentUs
        busySinceUs = NEVER
        fault = null
    }

    private fun onSendError(errno: Int, nowUs: Long) {
        val link = link ?: return
        when (net.errorClass(errno)) {
            // The probe never left and the socket is fine, so this slot is skipped. It is a fault only when it lasts.
            NetError.BUSY -> {
                nextSendUs = minOf(nextSendUs, nowUs + Pacing.BUSY_RETRY_US)
                if (busySinceUs == NEVER) busySinceUs = nowUs
                if (nowUs - busySinceUs >= Pacing.TIMEOUT_US) fail(LocalFault.SEND_FAILED, errno, nowUs)
            }
            // The device works and the target is not there. That is a loss.
            NetError.HOST_DOWN -> {
                history.append(nowUs, Outcome.UNREACHABLE)
                lastSentUs = nowUs
                busySinceUs = NEVER
                silentInARow++
                fault = null
                endTrouble(link)
            }
            NetError.NO_ROUTE, NetError.DENIED -> {
                retireLink(silenceIsLoss = false)
                fail(LocalFault.SEND_FAILED, errno, nowUs)
                reopenUs = nowUs + reopenWaitUs(errno)
            }
            NetError.DEAD, NetError.OTHER -> {
                close(link)
                fail(LocalFault.SEND_FAILED, errno, nowUs)
                reopenUs = nowUs + reopenWaitUs(errno)
            }
        }
    }

    /** Takes the first address that this device has a route to. */
    private fun open(nowUs: Long, power: PowerState): Link? {
        if (nowUs < reopenUs) return null
        var errno = 0
        for (address in addresses) {
            val fd = net.open(address)
            if (fd >= 0) {
                nextSendUs = maxOf(nowUs, lastSentUs + Pacing.floorUs(power))
                return Link(fd, address).also { link = it }
            }
            if (errno == 0) errno = -fd
        }
        fail(LocalFault.SOCKET_OPEN_FAILED, errno, nowUs)
        reopenUs = nowUs + Pacing.backoffUs(failures)
        return null
    }

    // ---------------------------------------------------------------- trouble

    private fun fail(kind: LocalFault, errno: Int, nowUs: Long) {
        failures++
        fault = ProbeFault(kind, errno)
        if (!faultRecorded) history.append(nowUs, Outcome.fault(kind, errno))
        faultRecorded = true
    }

    /** A probe got an outcome. When its socket is the one in use, this device works. */
    private fun endTrouble(proof: Link) {
        if (proof !== link) return
        failures = 0
        faultRecorded = false
    }

    /** A socket that just died can be replaced at once. Everything else needs time. */
    private fun reopenWaitUs(errno: Int): Long =
        if (failures == 1 && net.errorClass(errno) == NetError.DEAD) 0 else Pacing.backoffUs(failures)

    // ---------------------------------------------------------------- sockets and probes

    /** Stops sending on the socket but keeps it open for the probes in the air. */
    private fun retireLink(silenceIsLoss: Boolean) {
        val old = link ?: return
        oldLink?.let(::close)
        link = null
        old.silenceIsLoss = silenceIsLoss
        if (old.inAir > 0) oldLink = old else net.close(old.fd)
    }

    private fun close(closing: Link) {
        if (link === closing) link = null
        if (oldLink === closing) oldLink = null
        forEachInAir { token, owner -> if (owner === closing) settle(token, Outcome.INTERRUPTED) }
        net.close(closing.fd)
    }

    private fun settle(token: Int, outcome: Outcome) {
        val slot = slot(token)
        val owner = airLink[slot] ?: return
        airLink[slot] = null
        inAir--
        owner.inAir--
        history.settle(airIndex[slot], outcome)
        while (firstInAir != nextToken && airLink[slot(firstInAir)] == null) firstInAir++
        if (owner === oldLink && owner.inAir == 0) {
            oldLink = null
            net.close(owner.fd)
        }
    }

    private fun isInAir(link: Link, token: Int): Boolean =
        nextToken - token in 1..(nextToken - firstInAir) && airLink[slot(token)] === link

    private inline fun forEachInAir(action: (token: Int, owner: Link) -> Unit) {
        var token = firstInAir
        while (token != nextToken) {
            airLink[slot(token)]?.let { action(token, it) }
            token++
        }
    }

    private fun slot(token: Int): Int = token and (SLOTS - 1)

    private companion object {
        /** A power of two above the 300 probes that the fastest rate sends within one timeout. */
        const val SLOTS = 512
        const val MANY = 6
    }
}
