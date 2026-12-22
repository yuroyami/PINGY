/*
 * The ICMP echo transport of Pingy. It needs no root rights.
 *
 * Every platform uses this header, so the packets, the parser and the sockets exist once:
 *   - shared/native/icmp_ping.c          JNI wrapper for Android and the JVM
 *   - shared/cinterop@ios/IcmpPing.def   cinterop wrapper for iOS
 *
 * Everything is `static inline` and free of JNI, because the NDK, the host `cc`
 * and the clang of Kotlin/Native all compile it.
 *
 * One loop serves every target of the app through these functions. ProbeNet in
 * Kotlin mirrors them. A result below 0 is a negative errno.
 *
 * The packet
 * ----------
 *   offset  size  field
 *   0       1     type (8 = echo request, 0 = echo reply; 128 and 129 for IPv6)
 *   1       1     code (0)
 *   2       2     checksum
 *   4       2     identifier: the high 16 bits of the nonce. Darwin keeps it, Linux rewrites it.
 *   6       2     sequence: the low 16 bits of the token
 *   8       4     magic "PGY2"
 *   12      8     nonce of the socket, big endian
 *   20      4     token of the probe, big endian
 *   24..    n     0x07 filler
 *
 * The nonce is random for every socket. Two sockets to the same address both get
 * the replies of that address, so only the nonce tells whose reply it is. The
 * identifier and the sequence name the probe when a router quotes only the first
 * 8 bytes of it.
 */

#ifndef PINGY_ICMP_CORE_H
#define PINGY_ICMP_CORE_H

#include <sys/socket.h>
#include <netinet/in.h>
#include <netinet/ip.h>
#include <netinet/ip_icmp.h>
#include <netdb.h>
#include <arpa/inet.h>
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

/* The size of an echo header on the wire. sizeof(struct icmp) is 28, because it holds a union for errors. */
#define PINGY_ICMP_HDR 8

/* Identity block written at the start of every payload. */
#define PINGY_IDENT_LEN 16
#define PINGY_MIN_PAYLOAD PINGY_IDENT_LEN
#define PINGY_MAX_PAYLOAD 480

/* ---------------------------------------------------------------- checksum */

/*
 * RFC 1071 Internet checksum. It reads single bytes, because a cast to
 * `uint16_t *` is undefined behavior for a buffer at an odd address.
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

/*
 * Writes the local address that a packet to the internet would come from. Returns 1, or 0 without a route.
 * connect() on a UDP socket only asks the routing table. No packet leaves.
 */
static inline int pingy_source_address(int v6, char *out, int size) {
    if (out == NULL || size <= 0) return 0;
    out[0] = 0;
    struct addrinfo hints, *target = NULL;
    memset(&hints, 0, sizeof(hints));
    hints.ai_family = v6 ? AF_INET6 : AF_INET;
    hints.ai_socktype = SOCK_DGRAM;
    hints.ai_flags = AI_NUMERICHOST | AI_NUMERICSERV;
    /* Addresses for documentation. Nobody has them. */
    if (getaddrinfo(v6 ? "2001:db8::1" : "192.0.2.1", "9", &hints, &target) != 0 || target == NULL) return 0;

    int found = 0;
    const int fd = socket(target->ai_family, SOCK_DGRAM, 0);
    if (fd >= 0) {
        struct sockaddr_storage local;
        socklen_t length = sizeof(local);
        found = connect(fd, target->ai_addr, target->ai_addrlen) == 0 &&
                getsockname(fd, (struct sockaddr *)&local, &length) == 0 &&
                getnameinfo((struct sockaddr *)&local, length, out, (socklen_t)size, NULL, 0, NI_NUMERICHOST) == 0;
        close(fd);
    }
    freeaddrinfo(target);
    if (!found) out[0] = 0;
    return found;
}

#endif /* PINGY_ICMP_CORE_H */
