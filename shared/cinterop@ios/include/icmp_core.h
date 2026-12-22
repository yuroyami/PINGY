/*
 * Single source of truth for Pingy's unprivileged ICMP echo transport.
 *
 * Both back ends include this header, so the wire format, checksum, parser and
 * socket lifecycle exist exactly once:
 *   - shared/native/icmp_ping.c        JNI wrapper for Android and the JVM
 *   - shared/cinterop@ios/IcmpPing.def     cinterop wrapper for iOS
 *
 * Everything is `static inline` and JNI-free on purpose: the header must stay
 * compilable by the NDK, the host `cc`, and Kotlin/Native's cinterop clang.
 *
 * Wire format
 * -----------
 * An Echo request is an 8-byte ICMP header followed by our payload. The header
 * is written as exactly 8 bytes; `sizeof(struct icmp)` is 28 on both Darwin and
 * Linux because of the error-message union, and using it silently prepends 20
 * zero bytes to every "payload".
 *
 *   offset  size  field
 *   0       1     type (8 = echo request, 0 = echo reply)
 *   1       1     code (0)
 *   2       2     checksum
 *   4       2     identifier   (rewritten by the kernel; never matched on)
 *   6       2     sequence
 *   8       4     magic "PGY1"
 *   12      8     session nonce, big endian
 *   20      2     sequence echo
 *   22      2     reserved (0)
 *   24..    n     0x07 filler
 *
 * The session nonce is what makes a reply attributable. Two sockets connected
 * to the same peer both receive that peer's replies, so sequence-only matching
 * lets one panel consume and mis-time another panel's reply. Each engine
 * session draws a random nonce, stamps it into every request, and refuses any
 * reply that does not carry it back.
 */

#ifndef PINGY_ICMP_CORE_H
#define PINGY_ICMP_CORE_H

#include <sys/socket.h>
#include <netinet/in.h>
#include <netinet/ip.h>
#include <netinet/ip_icmp.h>
#include <netdb.h>
#include <arpa/inet.h>
#include <sys/time.h>
#include <time.h>
#include <poll.h>
#include <unistd.h>
#include <fcntl.h>
#include <string.h>
#include <errno.h>
#include <stdint.h>
#include <sys/types.h>
#include <sys/uio.h>
#if defined(__linux__)
#include <linux/errqueue.h>
#elif defined(__APPLE__)
#include <mach/mach_time.h>
#endif

/* Wire-accurate Echo header size. Deliberately not sizeof(struct icmp). */
#define PINGY_ICMP_HDR 8

/* Identity block written at the start of every payload. */
#define PINGY_IDENT_LEN 16
#define PINGY_MIN_PAYLOAD PINGY_IDENT_LEN
#define PINGY_MAX_PAYLOAD 480

/* icmp_await_reply return sentinels. */
#define PINGY_AWAIT_SOCK_ERR (-1)
#define PINGY_AWAIT_NOTHING  (-2)

/* ---------------------------------------------------------------- checksum */

/*
 * RFC 1071 Internet checksum, read one byte at a time.
 *
 * The previous implementation cast the buffer to `uint16_t*` and dereferenced
 * it. That is undefined behaviour for any buffer that is not 2-byte aligned,
 * and UBSan traps on it. Accumulating bytes costs nothing measurable for the
 * <=512-byte packets involved here and is valid for every alignment.
 */
static inline uint16_t pingy_checksum(const uint8_t *data, int len) {
    uint32_t sum = 0;
    int i = 0;
    for (; i + 1 < len; i += 2) {
        sum += (uint32_t)(((uint32_t)data[i] << 8) | (uint32_t)data[i + 1]);
    }
    if (i < len) sum += (uint32_t)data[i] << 8;
    while (sum >> 16) sum = (sum & 0xFFFFu) + (sum >> 16);
    return (uint16_t)(~sum & 0xFFFFu);
}

/* --------------------------------------------------------------- big endian */

static inline void pingy_put_u16(uint8_t *p, uint16_t v) {
    p[0] = (uint8_t)(v >> 8);
    p[1] = (uint8_t)(v & 0xFF);
}

static inline uint16_t pingy_get_u16(const uint8_t *p) {
    return (uint16_t)(((uint16_t)p[0] << 8) | (uint16_t)p[1]);
}

static inline void pingy_put_u64(uint8_t *p, uint64_t v) {
    int i;
    for (i = 0; i < 8; i++) p[i] = (uint8_t)(v >> (56 - 8 * i));
}

static inline uint64_t pingy_get_u64(const uint8_t *p) {
    uint64_t v = 0;
    int i;
    for (i = 0; i < 8; i++) v = (v << 8) | (uint64_t)p[i];
    return v;
}

/* ------------------------------------------------------------------- clock */

/* Monotonic microseconds. CLOCK_MONOTONIC so NTP steps cannot skew an RTT. */
static inline int64_t pingy_now_usec(void) {
#if defined(CLOCK_MONOTONIC)
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) == 0) {
        return (int64_t)ts.tv_sec * 1000000LL + (int64_t)ts.tv_nsec / 1000LL;
    }
#endif
    struct timeval tv;
    gettimeofday(&tv, NULL);
    return (int64_t)tv.tv_sec * 1000000LL + (int64_t)tv.tv_usec;
}

/* ------------------------------------------------------------ build / parse */

/*
 * Write one Echo request into `buf`. Returns the total packet size, or -1 if
 * the buffer is too small or the payload size is out of range.
 */
static inline int pingy_build_request(
    uint8_t *buf, int buf_size, uint64_t session, uint16_t seq, int payload_size
) {
    if (payload_size < PINGY_MIN_PAYLOAD || payload_size > PINGY_MAX_PAYLOAD) return -1;
    const int total = PINGY_ICMP_HDR + payload_size;
    if (buf_size < total) return -1;

    memset(buf, 0, (size_t)total);
    buf[0] = ICMP_ECHO;                 /* type */
    buf[1] = 0;                         /* code */
    pingy_put_u16(buf + 2, 0);          /* checksum, filled in below */
    pingy_put_u16(buf + 4, 0);          /* identifier: the kernel rewrites it */
    pingy_put_u16(buf + 6, seq);

    uint8_t *pl = buf + PINGY_ICMP_HDR;
    pl[0] = 'P'; pl[1] = 'G'; pl[2] = 'Y'; pl[3] = '1';
    pingy_put_u64(pl + 4, session);
    pingy_put_u16(pl + 12, seq);
    pingy_put_u16(pl + 14, 0);
    /* Filler pattern for the remainder. */
    if (payload_size > PINGY_IDENT_LEN) {
        memset(pl + PINGY_IDENT_LEN, 0x07, (size_t)(payload_size - PINGY_IDENT_LEN));
    }

    pingy_put_u16(buf + 2, pingy_checksum(buf, total));
    return total;
}

/*
 * Accept a datagram only if it is an Echo reply that carries our session nonce.
 *
 * Kernels differ in what they hand an unprivileged SOCK_DGRAM+IPPROTO_ICMP
 * socket: Linux delivers the bare ICMP message, Darwin prepends the full IPv4
 * header. Both shapes are handled, rather than one back end assuming each.
 *
 * Returns 0 and fills *out_seq on an accepted reply, or -1 for anything else
 * (too short, wrong type or code, bad checksum, foreign or missing identity).
 * Rejection is never fatal; the caller just keeps waiting.
 */
static inline int pingy_parse_reply(
    const uint8_t *buf, int len, uint64_t session, uint16_t *out_seq
) {
    if (buf == NULL || out_seq == NULL || len < PINGY_ICMP_HDR) return -1;

    const uint8_t *icmp = buf;
    int icmp_len = len;

    /* IPv4 prefix detection: version nibble 4 and IHL >= 5. Echo reply type is
     * 0, so a bare ICMP message can never be mistaken for an IP header here. */
    if ((buf[0] & 0xF0) == 0x40) {
        const int ihl = (buf[0] & 0x0F) << 2;
        if (ihl < 20 || len < ihl + PINGY_ICMP_HDR) return -1;
        icmp = buf + ihl;
        icmp_len = len - ihl;
    }
    if (icmp_len < PINGY_ICMP_HDR + PINGY_IDENT_LEN) return -1;
    if (icmp[0] != ICMP_ECHOREPLY || icmp[1] != 0) return -1;

    /* Checksum over the whole ICMP message with the checksum field zeroed. */
    const uint16_t got = pingy_get_u16(icmp + 2);
    uint32_t sum = 0;
    int i = 0;
    for (; i + 1 < icmp_len; i += 2) {
        uint32_t w = ((uint32_t)icmp[i] << 8) | (uint32_t)icmp[i + 1];
        if (i == 2) w = 0; /* the checksum field itself */
        sum += w;
    }
    if (i < icmp_len) sum += (uint32_t)icmp[i] << 8;
    while (sum >> 16) sum = (sum & 0xFFFFu) + (sum >> 16);
    if ((uint16_t)(~sum & 0xFFFFu) != got) return -1;

    const uint8_t *pl = icmp + PINGY_ICMP_HDR;
    if (pl[0] != 'P' || pl[1] != 'G' || pl[2] != 'Y' || pl[3] != '1') return -1;
    if (pingy_get_u64(pl + 4) != session) return -1;   /* someone else's probe */

    const uint16_t hdr_seq = pingy_get_u16(icmp + 6);
    if (pingy_get_u16(pl + 12) != hdr_seq) return -1;  /* header/payload disagree */

    *out_seq = hdr_seq;
    return 0;
}

/* ---------------------------------------------------------------- lifecycle */

/*
 * Open an unprivileged ICMP socket and connect() it to an IPv4 literal.
 * Hostnames are refused; the Kotlin engine resolves once and caches.
 *
 * connect() pins the 4-tuple, which skips the per-packet route lookup and, on
 * Darwin, also filters out replies from other peers.
 *
 * Returns the descriptor, or a NEGATIVE ERRNO. A caller that only sees -1
 * cannot tell "this device forbids ping sockets" from "there is no route",
 * which are very different things to show a person.
 */
static inline int pingy_open_socket(const char *ipv4) {
    if (ipv4 == NULL) return -EINVAL;

    int fd = socket(AF_INET, SOCK_DGRAM, IPPROTO_ICMP);
    if (fd < 0) return errno > 0 ? -errno : -1;

    /* Close-on-exec: a forked child must not inherit a live probe socket. */
    int flags = fcntl(fd, F_GETFD, 0);
    if (flags >= 0) (void)fcntl(fd, F_SETFD, flags | FD_CLOEXEC);

    /* Non-blocking: a blocking send or recv can park the engine's thread past
     * the poll deadline it advertises, where it cannot notice cancellation. */
    int fl = fcntl(fd, F_GETFL, 0);
    if (fl >= 0) (void)fcntl(fd, F_SETFL, fl | O_NONBLOCK);

    struct sockaddr_in dest;
    memset(&dest, 0, sizeof(dest));
    dest.sin_family = AF_INET;
    if (inet_pton(AF_INET, ipv4, &dest.sin_addr) != 1) { close(fd); return -EINVAL; }
    if (connect(fd, (struct sockaddr *)&dest, sizeof(dest)) < 0) {
        const int err = errno;
        close(fd);
        return err > 0 ? -err : -1;
    }
    return fd;
}

static inline void pingy_close_socket(int fd) {
    if (fd >= 0) close(fd);
}

/* Longest we will wait for a full send buffer to drain. Matches the engine's
 * poll slice, so a send cannot sit outside the stop latency it promises. */
#define PINGY_SEND_BUDGET_MS 250

/*
 * Send one request. Returns its monotonic send time in microseconds, or -1.
 * The timestamp is taken as late as possible, immediately before the send()
 * that actually succeeds.
 *
 * The socket is non-blocking, so a full send buffer surfaces as EAGAIN. We wait
 * for writability against an absolute deadline instead of blocking forever.
 */
static inline int64_t pingy_send_probe(
    int fd, int64_t session, int seq, int payload_size
) {
    if (fd < 0) return -1;

    uint8_t packet[PINGY_ICMP_HDR + PINGY_MAX_PAYLOAD];
    const int n = pingy_build_request(
        packet, (int)sizeof(packet), (uint64_t)session,
        (uint16_t)(seq & 0xFFFF), payload_size
    );
    if (n < 0) return -1;

    const int64_t deadline_us = pingy_now_usec() + PINGY_SEND_BUDGET_MS * 1000LL;
    for (;;) {
        const int64_t send_us = pingy_now_usec();
        const ssize_t w = send(fd, packet, (size_t)n, 0);
        if (w >= 0) return send_us;
        if (errno == EINTR) continue;
        if (errno != EAGAIN && errno != EWOULDBLOCK) return -1;

        const int64_t now_us = pingy_now_usec();
        if (now_us >= deadline_us) return -1;
        int wait_ms = (int)((deadline_us - now_us + 999) / 1000);
        if (wait_ms <= 0) wait_ms = 1;

        struct pollfd pfd;
        pfd.fd = fd;
        pfd.events = POLLOUT;
        pfd.revents = 0;
        const int pr = poll(&pfd, 1, wait_ms);
        if (pr < 0 && errno == EINTR) continue;
        if (pr <= 0) return -1;
        if (pfd.revents & (POLLERR | POLLNVAL)) return -1;
    }
}

/*
 * Wait up to budget_ms for the next reply belonging to this session.
 *
 * Returns PINGY_AWAIT_SOCK_ERR, PINGY_AWAIT_NOTHING, or
 * ((recv_usec & 47-bit) << 16) | seq. The packed form is always non-negative,
 * so it can never collide with either sentinel.
 *
 * Deadline is absolute: EINTR and rejected foreign packets resume the wait on
 * the remaining time instead of restarting or aborting it.
 */
static inline int64_t pingy_await_reply(int fd, int64_t session, int budget_ms) {
    if (fd < 0 || budget_ms <= 0) return PINGY_AWAIT_NOTHING;

    const int64_t deadline_us = pingy_now_usec() + (int64_t)budget_ms * 1000LL;
    uint8_t recv_buf[1024];

    for (;;) {
        const int64_t now_us = pingy_now_usec();
        if (now_us >= deadline_us) return PINGY_AWAIT_NOTHING;
        int wait_ms = (int)((deadline_us - now_us + 999) / 1000);
        if (wait_ms <= 0) wait_ms = 1;

        struct pollfd pfd;
        pfd.fd = fd;
        pfd.events = POLLIN;
        pfd.revents = 0;

        const int pr = poll(&pfd, 1, wait_ms);
        if (pr < 0) {
            if (errno == EINTR) continue;   /* a signal is not a socket failure */
            return PINGY_AWAIT_SOCK_ERR;
        }
        if (pr == 0) return PINGY_AWAIT_NOTHING;

        /* poll() reports error conditions even when they were not requested. */
        if (pfd.revents & (POLLERR | POLLNVAL)) return PINGY_AWAIT_SOCK_ERR;
        if ((pfd.revents & (POLLIN | POLLHUP)) == 0) continue;

        ssize_t n;
        do { n = recv(fd, recv_buf, sizeof(recv_buf), 0); } while (n < 0 && errno == EINTR);
        if (n < 0) {
            if (errno == EAGAIN || errno == EWOULDBLOCK) continue;
            return PINGY_AWAIT_SOCK_ERR;
        }
        if (n == 0) return PINGY_AWAIT_SOCK_ERR;

        uint16_t seq = 0;
        if (pingy_parse_reply(recv_buf, (int)n, (uint64_t)session, &seq) == 0) {
            const int64_t recv_us = pingy_now_usec();
            return (int64_t)(((recv_us & 0x7FFFFFFFFFFFLL) << 16) | (int64_t)seq);
        }
        /* Not ours. Keep waiting on the remaining budget. */
    }
}

/* --------------------------------------------------------------- resolution */

/*
 * Resolve a hostname to an IPv4 dotted string. Returns 0 on success, or a
 * non-zero getaddrinfo code. IPv4 literals bypass DNS entirely.
 */
static inline int pingy_resolve_host(const char *hostname, char *ip_buf, int ip_buf_size) {
    if (hostname == NULL || ip_buf == NULL || ip_buf_size < INET_ADDRSTRLEN) return -1;

    struct in_addr addr4;
    if (inet_pton(AF_INET, hostname, &addr4) == 1) {
        return inet_ntop(AF_INET, &addr4, ip_buf, (socklen_t)ip_buf_size) ? 0 : -1;
    }

    /* ai_socktype and ai_protocol stay 0: Darwin's getaddrinfo rejects
     * (SOCK_DGRAM + IPPROTO_ICMP) when `service` is NULL and fails every
     * lookup, including numeric ones. */
    struct addrinfo hints;
    struct addrinfo *result = NULL;
    memset(&hints, 0, sizeof(hints));
    hints.ai_family = AF_INET;

    const int rc = getaddrinfo(hostname, NULL, &hints, &result);
    if (rc != 0 || result == NULL) return rc != 0 ? rc : -1;

    struct sockaddr_in *a = (struct sockaddr_in *)(void *)result->ai_addr;
    const int ok = inet_ntop(AF_INET, &a->sin_addr, ip_buf, (socklen_t)ip_buf_size) ? 0 : -1;
    freeaddrinfo(result);
    return ok;
}

/* ========================================================== batch contract */

/*
 * One loop serves every target of the app through the functions below. ProbeNet
 * in Kotlin mirrors them. The functions above serve PingEngine.
 *
 * The identity block at the start of the payload:
 *
 *   offset  size  field
 *   8       4     magic "PGY2"
 *   12      8     nonce of the socket, big endian
 *   20      4     token of the probe, big endian
 *
 * The header sequence holds the low 16 bits of the token. The identifier holds
 * the high 16 bits of the nonce, which Darwin keeps and Linux rewrites. They
 * name the probe when a router quotes only the first 8 bytes of it.
 */

#define PINGY_MAX_SOCKETS 64
#define PINGY_EVENT_WORDS 4

/* Apple gives an ICMP socket 8 KB, which drops replies when a burst waits for
 * the reader. This holds more than a second of the fastest probe rate. */
#define PINGY_RECV_BUFFER (256 * 1024)

/* Event kinds. An event is [socket index << 8 | kind, token, arrival us, detail]. */
#define PINGY_EVENT_REPLY 1
#define PINGY_EVENT_UNREACHABLE 2   /* detail: exact << 16 | ICMP type << 8 | ICMP code */
#define PINGY_EVENT_LOST 3          /* detail: errno. The socket is dead: close it. */

/* What an errno means for a probe. */
#define PINGY_ERROR_OTHER 0
#define PINGY_ERROR_BUSY 1          /* a queue is full, the socket is fine */
#define PINGY_ERROR_HOST_DOWN 2     /* nothing answers at that address on the local network */
#define PINGY_ERROR_NO_ROUTE 3      /* this device has no way to the network */
#define PINGY_ERROR_DENIED 4        /* the system refuses */
#define PINGY_ERROR_DEAD 5          /* the socket is gone */

static inline int pingy_errno_class(int err) {
    switch (err) {
        case EAGAIN: case ENOBUFS: case ENOMEM: return PINGY_ERROR_BUSY;
        case EHOSTDOWN: return PINGY_ERROR_HOST_DOWN;
        case ENETDOWN: case ENETUNREACH: case EHOSTUNREACH: case EADDRNOTAVAIL: return PINGY_ERROR_NO_ROUTE;
        case EACCES: case EPERM: return PINGY_ERROR_DENIED;
        case EPIPE: case EBADF: case ENOTCONN: return PINGY_ERROR_DEAD;
        default: return PINGY_ERROR_OTHER;
    }
}

/* Microseconds on a clock that nobody can set and that counts while the device sleeps. */
static inline int64_t pingy_now_us(void) {
    struct timespec t;
#if defined(__linux__)
    clock_gettime(CLOCK_BOOTTIME, &t);
#else
    clock_gettime(CLOCK_MONOTONIC_RAW, &t);
#endif
    return (int64_t)t.tv_sec * 1000000 + (int64_t)t.tv_nsec / 1000;
}

/* Opens an ICMP socket for one numeric IPv4 or IPv6 address. Returns the descriptor or -errno. */
static inline int pingy_open(const char *address) {
    if (address == NULL) return -EINVAL;
    const int v6 = strchr(address, ':') != NULL;
    struct addrinfo hints, *target = NULL;
    memset(&hints, 0, sizeof(hints));
    hints.ai_family = v6 ? AF_INET6 : AF_INET;
    hints.ai_flags = AI_NUMERICHOST;    /* never asks DNS, accepts a zone such as fe80::1%en0 */
    if (getaddrinfo(address, NULL, &hints, &target) != 0 || target == NULL) return -EINVAL;

    const int fd = socket(target->ai_family, SOCK_DGRAM, v6 ? IPPROTO_ICMPV6 : IPPROTO_ICMP);
    if (fd < 0) {
        const int err = errno;
        freeaddrinfo(target);
        return -err;
    }
    (void)fcntl(fd, F_SETFD, FD_CLOEXEC);
    (void)fcntl(fd, F_SETFL, fcntl(fd, F_GETFL, 0) | O_NONBLOCK);

    const int on = 1;
    const int buffer = PINGY_RECV_BUFFER;
    (void)setsockopt(fd, SOL_SOCKET, SO_RCVBUF, &buffer, sizeof(buffer));
#if defined(__APPLE__)
    (void)setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &on, sizeof(on));
    (void)setsockopt(fd, SOL_SOCKET, SO_TIMESTAMP_MONOTONIC, &on, sizeof(on));
#else
    (void)setsockopt(fd, SOL_SOCKET, SO_TIMESTAMPNS, &on, sizeof(on));
    (void)setsockopt(fd, v6 ? IPPROTO_IPV6 : IPPROTO_IP, v6 ? IPV6_RECVERR : IP_RECVERR, &on, sizeof(on));
#endif

    const int rc = connect(fd, target->ai_addr, target->ai_addrlen);
    const int err = errno;
    freeaddrinfo(target);
    if (rc < 0) {
        close(fd);
        return -err;
    }
    return fd;
}

static inline void pingy_close(int fd) {
    if (fd >= 0) close(fd);
}

/* Writes one echo request into `packet`, which holds the header and `payload` bytes. Returns its size. */
static inline int pingy_build_echo(uint8_t *packet, int v6, int64_t nonce, uint32_t token, int payload) {
    const int size = PINGY_ICMP_HDR + payload;
    memset(packet, 0x07, (size_t)size);
    packet[0] = v6 ? 128 : ICMP_ECHO;
    packet[1] = 0;
    pingy_put_u16(packet + 2, 0);
    pingy_put_u16(packet + 4, (uint16_t)((uint64_t)nonce >> 48));
    pingy_put_u16(packet + 6, (uint16_t)token);
    memcpy(packet + 8, "PGY2", 4);
    pingy_put_u64(packet + 12, (uint64_t)nonce);
    pingy_put_u16(packet + 20, (uint16_t)(token >> 16));
    pingy_put_u16(packet + 22, (uint16_t)token);
    /* The kernel fills in the ICMPv6 checksum, which covers the addresses too. */
    if (!v6) pingy_put_u16(packet + 2, pingy_checksum(packet, size));
    return size;
}

/*
 * Sends one probe. Returns the send moment on pingy_now_us, or -errno. It never
 * waits: a full queue is -EAGAIN or -ENOBUFS.
 */
static inline int64_t pingy_send(int fd, int v6, int64_t nonce, uint32_t token, int payload) {
    if (payload < PINGY_MIN_PAYLOAD || payload > PINGY_MAX_PAYLOAD) return -EINVAL;
    uint8_t packet[PINGY_ICMP_HDR + PINGY_MAX_PAYLOAD];
    const int size = pingy_build_echo(packet, v6, nonce, token, payload);
#if defined(__linux__)
    /* send() returns the pending ICMP error of an earlier probe once. The error
     * queue still holds it for pingy_wait, so this probe gets a second try. */
    int retries = 1;
    const int flags = MSG_NOSIGNAL;
#else
    int retries = 0;
    const int flags = 0;                /* SO_NOSIGPIPE does the same here */
#endif
    for (;;) {
        const int64_t at = pingy_now_us();
        if (send(fd, packet, (size_t)size, flags) >= 0) return at;
        const int err = errno;
        if (err == EINTR) continue;
        if (retries-- > 0 && pingy_errno_class(err) != PINGY_ERROR_BUSY) continue;
        return -(int64_t)err;
    }
}

/*
 * The token of an echo message of ours, or -1. *exact is 0 when only the first
 * 8 bytes are there, and then the token has 16 bits.
 */
static inline int64_t pingy_match_echo(const uint8_t *m, int len, int64_t nonce, int type, int *exact) {
    if (len < PINGY_ICMP_HDR || m[0] != type || m[1] != 0) return -1;
    if (len >= PINGY_ICMP_HDR + PINGY_IDENT_LEN) {
        *exact = 1;
        if (memcmp(m + 8, "PGY2", 4) != 0 || pingy_get_u64(m + 12) != (uint64_t)nonce) return -1;
        return ((int64_t)pingy_get_u16(m + 20) << 16) | pingy_get_u16(m + 22);
    }
    *exact = 0;
#if defined(__APPLE__)
    /* Every socket gets every ICMP error here, so the identifier has to be ours. */
    if (pingy_get_u16(m + 4) != (uint16_t)((uint64_t)nonce >> 48)) return -1;
#endif
    return pingy_get_u16(m + 6);
}

/* True when an ICMP error says that the probe cannot arrive. "Fragmentation needed" does not. */
static inline int pingy_is_unreachable(int v6, int type, int code) {
    if (v6) return type == 1 || type == 3;
    return (type == 3 && code != 4) || type == 11;
}

/* The moment the kernel got the packet, or now when it left no usable stamp. */
static inline int64_t pingy_arrival_us(struct msghdr *message) {
    const int64_t now = pingy_now_us();
    struct cmsghdr *c;
    for (c = CMSG_FIRSTHDR(message); c != NULL; c = CMSG_NXTHDR(message, c)) {
        int64_t queued = -1;            /* time between the arrival and this read */
        if (c->cmsg_level != SOL_SOCKET) continue;
#if defined(__APPLE__)
        if (c->cmsg_type == SCM_TIMESTAMP_MONOTONIC) {
            uint64_t stamp;
            mach_timebase_info_data_t base;
            memcpy(&stamp, CMSG_DATA(c), sizeof(stamp));
            mach_timebase_info(&base);
            queued = (int64_t)((mach_absolute_time() - stamp) * base.numer / base.denom / 1000);
        }
#else
        if (c->cmsg_type == SCM_TIMESTAMPNS) {
            struct timespec stamp, wall;
            memcpy(&stamp, CMSG_DATA(c), sizeof(stamp));
            clock_gettime(CLOCK_REALTIME, &wall);
            queued = ((int64_t)wall.tv_sec - (int64_t)stamp.tv_sec) * 1000000
                + ((int64_t)wall.tv_nsec - (int64_t)stamp.tv_nsec) / 1000;
        }
#endif
        /* A wall clock step can make the value negative or huge. */
        if (queued >= 0 && queued < 600 * 1000000LL) return now - queued;
    }
    return now;
}

static inline void pingy_put_event(
    int64_t *events, int *count, int index, int kind, int64_t token, int64_t at, int64_t detail
) {
    int64_t *e = events + (*count)++ * PINGY_EVENT_WORDS;
    e[0] = ((int64_t)index << 8) | kind;
    e[1] = token;
    e[2] = at;
    e[3] = detail;
}

/* Turns one datagram into an event. Another program's reply and noise make none. */
static inline void pingy_read_datagram(
    const uint8_t *m, int len, int v6, int index, int64_t nonce, int64_t at, int64_t *events, int *count
) {
    int exact = 0;
    /* Darwin puts the IPv4 header in front. No ICMP type we read starts with nibble 4. */
    if (!v6 && len > 0 && (m[0] & 0xF0) == 0x40) {
        const int header = (m[0] & 0x0F) * 4;
        if (header < 20 || header > len) return;
        m += header;
        len -= header;
    }
    const int64_t token = pingy_match_echo(m, len, nonce, v6 ? 129 : ICMP_ECHOREPLY, &exact);
    if (token >= 0) {
        /* The kernel checks ICMPv6 itself, and the address part of that sum is not here. */
        if (!exact || (!v6 && pingy_checksum(m, len) != 0)) return;
        pingy_put_event(events, count, index, PINGY_EVENT_REPLY, token, at, 0);
        return;
    }
#if defined(__APPLE__)
    /* An ICMP error arrives as a datagram here: 8 bytes, the IPv4 header of the probe, the probe.
     * Only the target can send one, because a connected socket hears nobody else. The kernel has
     * checked the sum and then swapped the quoted length, so the sum no longer fits. */
    if (!v6 && pingy_is_unreachable(0, m[0], m[1]) && len >= PINGY_ICMP_HDR + 20) {
        const int skip = PINGY_ICMP_HDR + (m[PINGY_ICMP_HDR] & 0x0F) * 4;
        if (skip < PINGY_ICMP_HDR + 20 || len < skip) return;
        const int64_t quoted = pingy_match_echo(m + skip, len - skip, nonce, ICMP_ECHO, &exact);
        if (quoted >= 0) {
            pingy_put_event(events, count, index, PINGY_EVENT_UNREACHABLE, quoted, at,
                            ((int64_t)exact << 16) | (m[0] << 8) | m[1]);
        }
    }
#endif
}

/* Reads everything one socket holds, up to the room that is left in `events`. */
static inline void pingy_drain(int fd, int index, int64_t nonce, int64_t *events, int *count, int max_events) {
    uint8_t buffer[1024];
    union { struct cmsghdr align; uint8_t bytes[512]; } control;
    while (*count < max_events) {
        struct sockaddr_storage from;
        struct iovec data;
        struct msghdr message;
        memset(&message, 0, sizeof(message));
        memset(&from, 0, sizeof(from));
        data.iov_base = buffer;
        data.iov_len = sizeof(buffer);
        message.msg_iov = &data;
        message.msg_iovlen = 1;
        message.msg_control = control.bytes;
        message.msg_controllen = sizeof(control.bytes);
        message.msg_name = &from;
        message.msg_namelen = sizeof(from);

        const ssize_t len = recvmsg(fd, &message, 0);
        if (len > 0) {
            pingy_read_datagram(buffer, (int)len, from.ss_family == AF_INET6, index, nonce,
                                pingy_arrival_us(&message), events, count);
            continue;
        }
        /* A socket that was shut down returns 0 forever. */
        const int err = len == 0 ? EPIPE : errno;
        if (err == EINTR) continue;
#if defined(__linux__)
        /* An ICMP error also comes back from recvmsg. The error queue says which probe it was. */
        memset(&message, 0, sizeof(message));
        message.msg_iov = &data;
        message.msg_iovlen = 1;
        message.msg_control = control.bytes;
        message.msg_controllen = sizeof(control.bytes);
        const ssize_t quote = recvmsg(fd, &message, MSG_ERRQUEUE);
        if (quote >= 0) {
            struct cmsghdr *c;
            for (c = CMSG_FIRSTHDR(&message); c != NULL; c = CMSG_NXTHDR(&message, c)) {
                const int v6 = c->cmsg_level == IPPROTO_IPV6 && c->cmsg_type == IPV6_RECVERR;
                if (!v6 && !(c->cmsg_level == IPPROTO_IP && c->cmsg_type == IP_RECVERR)) continue;
                struct sock_extended_err e;
                int exact = 0;
                memcpy(&e, CMSG_DATA(c), sizeof(e));
                if (e.ee_origin != (v6 ? SO_EE_ORIGIN_ICMP6 : SO_EE_ORIGIN_ICMP)) continue;
                if (!pingy_is_unreachable(v6, e.ee_type, e.ee_code)) continue;
                const int64_t quoted =
                    pingy_match_echo(buffer, (int)quote, nonce, v6 ? 128 : ICMP_ECHO, &exact);
                if (quoted < 0) continue;
                pingy_put_event(events, count, index, PINGY_EVENT_UNREACHABLE, quoted, pingy_now_us(),
                                ((int64_t)exact << 16) | (e.ee_type << 8) | e.ee_code);
            }
            continue;
        }
#endif
        if (err == EAGAIN || err == EWOULDBLOCK) return;
        pingy_put_event(events, count, index, PINGY_EVENT_LOST, 0, pingy_now_us(), err);
        return;
    }
}

/*
 * Waits up to budget_ms for any socket or for pingy_wake, then reads every ready
 * socket until it is empty. Returns the number of events in `events`, or -errno.
 * A result of max_events means that more can be waiting: call again with budget 0.
 */
static inline int pingy_wait(
    const int32_t *fds, const int64_t *nonces, int count, int wake_fd,
    int budget_ms, int64_t *events, int max_events
) {
    struct pollfd polled[PINGY_MAX_SOCKETS + 1];
    int i, written = 0;
    if (count < 0 || count > PINGY_MAX_SOCKETS) return -EINVAL;
    for (i = 0; i <= count; i++) {
        polled[i].fd = i < count ? fds[i] : wake_fd;    /* poll skips a negative descriptor */
        polled[i].events = POLLIN;
        polled[i].revents = 0;
    }
    const int ready = poll(polled, (nfds_t)(count + 1), budget_ms);
    if (ready < 0) return errno == EINTR ? 0 : -errno;
    if (polled[count].revents) {
        uint8_t junk[64];
        while (read(wake_fd, junk, sizeof(junk)) > 0) { }
    }
    for (i = 0; i < count && written < max_events; i++) {
        if (polled[i].revents & POLLNVAL) {
            pingy_put_event(events, &written, i, PINGY_EVENT_LOST, 0, pingy_now_us(), EBADF);
        } else if (polled[i].revents) {
            pingy_drain(fds[i], i, nonces[i], events, &written, max_events);
        }
    }
    return written;
}

/* Opens the pipe that ends a wait from another thread: out[0] is wake_fd, out[1] is for pingy_wake. */
static inline int pingy_wake_open(int32_t out[2]) {
    int ends[2], i;
    if (pipe(ends) < 0) return -errno;
    for (i = 0; i < 2; i++) {
        (void)fcntl(ends[i], F_SETFD, FD_CLOEXEC);
        (void)fcntl(ends[i], F_SETFL, O_NONBLOCK);
        out[i] = ends[i];
    }
    return 0;
}

/* Safe from any thread. A full pipe is fine, because the wait ends anyway. */
static inline void pingy_wake(int fd) {
    const uint8_t byte = 1;
    while (write(fd, &byte, 1) < 0 && errno == EINTR) { }
}

/*
 * Writes the numeric addresses of `host` into `out`, one per line and at most 8.
 * Returns their number, which is 0 when the lookup fails. This blocks on DNS.
 */
static inline int pingy_resolve(const char *host, char *out, int size) {
    if (host == NULL || out == NULL || size <= 0) return 0;
    out[0] = 0;
    struct addrinfo hints, *all = NULL, *a;
    memset(&hints, 0, sizeof(hints));
    hints.ai_family = AF_UNSPEC;
    hints.ai_socktype = SOCK_DGRAM;     /* one entry per address. Darwin refuses an ICMP protocol here. */
    if (getaddrinfo(host, NULL, &hints, &all) != 0) return 0;

    int count = 0, used = 0;
    for (a = all; a != NULL && count < 8; a = a->ai_next) {
        char text[INET6_ADDRSTRLEN + 32];   /* room for a zone name */
        if (a->ai_family != AF_INET && a->ai_family != AF_INET6) continue;
        if (getnameinfo(a->ai_addr, a->ai_addrlen, text, sizeof(text), NULL, 0, NI_NUMERICHOST) != 0) continue;
        const int len = (int)strlen(text);
        if (used + len + 2 > size) break;
        memcpy(out + used, text, (size_t)len);
        used += len;
        out[used++] = '\n';
        out[used] = 0;
        count++;
    }
    freeaddrinfo(all);
    return count;
}

#endif /* PINGY_ICMP_CORE_H */
