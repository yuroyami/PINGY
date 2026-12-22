package com.yuroyami.pingy.logic

import com.yuroyami.pingy.i18n.Strings

/** What a sample says. A timeout is news about the target, and a local fault is news about this device. */
enum class PingKind {
    /** A probe was sent and no verdict has arrived yet. Resolved in place. */
    PENDING,

    /** A probe was sent and its reply came back. */
    REPLY,

    /** A probe was sent and never answered within the timeout. Counts as loss. */
    TIMEOUT,

    /**
     * A probe was sent, then the local socket died before its deadline. We
     * stopped being able to observe it, so nothing is known about the target.
     * Never counts as loss.
     */
    INTERRUPTED,

    /**
     * No probe left this device: DNS failed, the socket would not open, the
     * send failed, or the platform has no ICMP transport. Never counts as
     * loss, because nothing was ever measured.
     */
    LOCAL_FAULT,

    /**
     * A marker written when monitoring stops. The stretch from here to the
     * next send was never watched, so it is neither healthy nor lost.
     */
    UNOBSERVED,
}

/** What went wrong locally, so the UI can explain it instead of drawing a gap. */
enum class LocalFault {
    RESOLVE_FAILED,
    SOCKET_OPEN_FAILED,
    SEND_FAILED,
    SOCKET_LOST,
    UNSUPPORTED_PLATFORM;

    /** The localized sentence to show for this fault. */
    fun message(s: Strings): String = when (this) {
        RESOLVE_FAILED -> s.faultResolveFailed
        SOCKET_OPEN_FAILED -> s.faultSocketOpenFailed
        SEND_FAILED -> s.faultSendFailed
        SOCKET_LOST -> s.faultSocketLost
        UNSUPPORTED_PLATFORM -> s.faultUnsupportedPlatform
    }
}
