/*
 * Protocol tests for shared/cinterop@ios/include/icmp_core.h.
 *
 * Built and run by `./kotlin check nativeTest` with ASan and UBSan on, so
 * an alignment or bounds mistake in the packet code fails the build instead of
 * turning into a field report. Everything here is deterministic; the one part
 * that touches a real socket is skipped when the host forbids ping sockets.
 */

#include "icmp_core.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static int failures = 0;

static void check(int ok, const char *what) {
    if (ok) {
        printf("  ok    %s\n", what);
    } else {
        printf("  FAIL  %s\n", what);
        failures++;
    }
}

/* Turn a freshly built request into the reply the kernel would hand back. */
static void make_reply(uint8_t *buf, int len) {
    buf[0] = ICMP_ECHOREPLY;
    pingy_put_u16(buf + 2, 0);
    pingy_put_u16(buf + 2, pingy_checksum(buf, len));
}

static void test_checksum_alignment(void) {
    /* One byte in, so UBSan stops a checksum that reads 16 bits at a time. */
    uint8_t backing[64];
    uint8_t *odd = backing + 1;
    for (int i = 0; i < 41; i++) odd[i] = (uint8_t)(i * 7 + 3);

    uint8_t aligned[41];
    memcpy(aligned, odd, 41);

    check(pingy_checksum(odd, 40) == pingy_checksum(aligned, 40),
          "an odd aligned buffer checksums the same as an aligned one");
    check(pingy_checksum(odd, 41) == pingy_checksum(aligned, 41),
          "an odd byte count checksums the same at either alignment");
    check(pingy_checksum(aligned, 40) != pingy_checksum(aligned, 41),
          "the trailing odd byte actually takes part in the sum");
}

static const int64_t NONCE = 0x1234567890ABCDEFLL;

static int kind_of(const int64_t *event) { return (int)(event[0] & 0xFF); }
static int index_of(const int64_t *event) { return (int)(event[0] >> 8); }

/* One reply as the kernel hands it back, with a valid checksum. Returns its size. */
static int make_echo_reply(uint8_t *m, int64_t nonce, uint32_t token, int payload) {
    const int size = pingy_build_echo(m, 0, nonce, token, payload);
    make_reply(m, size);
    return size;
}

/* Runs one datagram through the parser and returns the number of events. */
static int parse(const uint8_t *m, int len, int v6, int64_t *event) {
    int count = 0;
    pingy_read_datagram(m, len, v6, 5, NONCE, 777, event, &count);
    return count;
}

static void test_echo_format(void) {
    uint8_t m[PINGY_ICMP_HDR + PINGY_MAX_PAYLOAD];
    check(pingy_build_echo(m, 0, NONCE, 0x00012345u, 32) == 40, "a 32 byte probe is 40 bytes on the wire");
    check(m[0] == ICMP_ECHO && pingy_checksum(m, 40) == 0, "an IPv4 probe carries a valid checksum");
    check(pingy_get_u16(m + 4) == 0x1234 && pingy_get_u16(m + 6) == 0x2345,
          "the header holds the top of the nonce and the low half of the token");
    pingy_build_echo(m, 1, NONCE, 1, 32);
    check(m[0] == 128 && pingy_get_u16(m + 2) == 0, "an IPv6 probe leaves the checksum to the kernel");
    check(pingy_send(-1, 0, NONCE, 1, 15) == -EINVAL && pingy_send(-1, 0, NONCE, 1, 481) == -EINVAL,
          "a payload outside the wire range is refused");
}

static void test_reply_parser(void) {
    uint8_t m[PINGY_ICMP_HDR + PINGY_MAX_PAYLOAD], packet[60 + sizeof(m)];
    int64_t e[PINGY_EVENT_WORDS];
    const int n = make_echo_reply(m, NONCE, 0xFFFFFFF0u, 32);

    check(parse(m, n, 0, e) == 1 && kind_of(e) == PINGY_EVENT_REPLY && index_of(e) == 5 &&
              e[1] == 0xFFFFFFF0LL && e[2] == 777,
          "a bare reply gives its full 32 bit token");

    memset(packet, 0, sizeof(packet));
    packet[0] = 0x46;                                   /* IPv4, 24 byte header */
    memcpy(packet + 24, m, (size_t)n);
    check(parse(packet, 24 + n, 0, e) == 1 && e[1] == 0xFFFFFFF0LL, "a reply behind an IPv4 header is accepted");
    packet[0] = 0x4F;                                   /* claims 60 bytes, more than there are */
    check(parse(packet, 40, 0, e) == 0, "an IPv4 header longer than the datagram is refused");

    m[30] ^= 0x01;
    check(parse(m, n, 0, e) == 0, "a corrupted IPv4 reply fails the checksum");
    check(parse(m, n, 1, e) == 0, "an IPv4 reply on an IPv6 socket is refused");
    m[30] ^= 0x01;

    int truncated = 0;
    for (int len = 0; len < n; len++) truncated += parse(m, len, 0, e);
    check(truncated == 0, "every truncation of a valid reply is refused");

    m[1] = 3;
    pingy_put_u16(m + 2, 0);
    pingy_put_u16(m + 2, pingy_checksum(m, n));
    check(parse(m, n, 0, e) == 0, "a reply with a code is refused");

    make_echo_reply(m, NONCE + 1, 1, 32);
    check(parse(m, n, 0, e) == 0, "a reply to another socket is refused");
    pingy_build_echo(m, 0, NONCE, 1, 32);
    check(parse(m, n, 0, e) == 0, "our own request, which loopback also delivers, is refused");

    pingy_build_echo(m, 1, NONCE, 9, 32);
    m[0] = 129;
    pingy_put_u16(m + 2, 0xBEEF);
    check(parse(m, n, 1, e) == 1 && e[1] == 9, "an IPv6 reply is accepted without the pseudo header sum");
}

static void test_quoted_probe(void) {
    uint8_t m[PINGY_ICMP_HDR + PINGY_MAX_PAYLOAD];
    int exact = -1;
    pingy_build_echo(m, 0, NONCE, 70001, 32);
    check(pingy_match_echo(m, 24, NONCE, ICMP_ECHO, &exact) == 70001 && exact == 1, "a full quote gives the token");
    check(pingy_match_echo(m, 8, NONCE, ICMP_ECHO, &exact) == (70001 & 0xFFFF) && exact == 0,
          "a quote of 8 bytes gives 16 bits of the token");
    check(pingy_match_echo(m, 24, NONCE + 1, ICMP_ECHO, &exact) < 0, "a quote of another socket is refused");
    check(pingy_is_unreachable(0, 3, 1) && pingy_is_unreachable(0, 11, 0) && pingy_is_unreachable(1, 1, 3),
          "host unreachable and time exceeded mean that the probe cannot arrive");
    check(!pingy_is_unreachable(0, 3, 4) && !pingy_is_unreachable(0, 0, 0) && !pingy_is_unreachable(1, 2, 0),
          "fragmentation needed and an echo reply do not");
#if defined(__APPLE__)
    /* Darwin delivers the error itself: 8 bytes, the IPv4 header of the probe, the probe. */
    uint8_t error[8 + 20 + 40];
    int64_t e[PINGY_EVENT_WORDS];
    memset(error, 0, sizeof(error));
    error[0] = 3; error[1] = 1; error[8] = 0x45;
    error[11] = 60;
    memcpy(error + 28, m, 40);
    pingy_put_u16(error + 2, pingy_checksum(error, (int)sizeof(error)));
    error[10] = 60; error[11] = 0;                      /* the kernel swaps the quoted length */
    check(parse(error, (int)sizeof(error), 0, e) == 1 && kind_of(e) == PINGY_EVENT_UNREACHABLE &&
              e[1] == 70001 && e[3] == ((1 << 16) | (3 << 8) | 1),
          "a host unreachable datagram names the probe");
    check(pingy_match_echo(m, 8, NONCE + (1LL << 48), ICMP_ECHO, &exact) < 0,
          "a short quote with another identifier is refused");
#endif
}

static void test_errno_classes(void) {
    check(pingy_errno_class(ENOBUFS) == PINGY_ERROR_BUSY && pingy_errno_class(EAGAIN) == PINGY_ERROR_BUSY,
          "a full queue is busy, not dead");
    check(pingy_errno_class(EHOSTDOWN) == PINGY_ERROR_HOST_DOWN, "a silent neighbour is a host that is down");
    check(pingy_errno_class(ENETUNREACH) == PINGY_ERROR_NO_ROUTE &&
              pingy_errno_class(EHOSTUNREACH) == PINGY_ERROR_NO_ROUTE, "no route is a problem of this device");
    check(pingy_errno_class(EPERM) == PINGY_ERROR_DENIED && pingy_errno_class(EPIPE) == PINGY_ERROR_DEAD &&
              pingy_errno_class(EIO) == PINGY_ERROR_OTHER, "denied, dead and unknown stay apart");
}

static void test_addresses(void) {
    char out[512];
    check(pingy_resolve("127.0.0.1", out, (int)sizeof(out)) == 1 && strcmp(out, "127.0.0.1\n") == 0,
          "an IPv4 literal is one line");
    check(pingy_resolve("::1", out, (int)sizeof(out)) == 1 && strcmp(out, "::1\n") == 0, "an IPv6 literal is one line");
    check(pingy_resolve("127.0.0.1", out, 8) == 0 && out[0] == 0, "a buffer that is too small stays empty");
    check(pingy_resolve(NULL, out, (int)sizeof(out)) == 0, "a null host has no address");
    check(pingy_open("not-an-address") == -EINVAL && pingy_open(NULL) == -EINVAL,
          "a name is refused without asking DNS");
}

static void test_source_address(void) {
    char out[64], again[64];
    for (int v6 = 0; v6 <= 1; v6++) {
        const int found = pingy_source_address(v6, out, (int)sizeof(out));
        if (!found) {
            check(out[0] == 0, "without a route there is no source address");
            continue;
        }
        check((strchr(out, ':') != NULL) == (v6 == 1), "the source address is of the family that was asked for");
        check(strcmp(out, "0.0.0.0") != 0 && strcmp(out, "::") != 0, "the source address is a real one");
        check(pingy_source_address(v6, again, (int)sizeof(again)) == 1 && strcmp(out, again) == 0,
              "the same network gives the same source address");
        check(pingy_source_address(v6, out, 2) == 0 && out[0] == 0, "a source address needs room");
    }
    check(pingy_source_address(0, NULL, 64) == 0, "a source address needs a buffer");
}

/*
 * Like pingy_wait, but an empty wait does not end it. Traffic of other sockets wakes a wait without an
 * event, so only the clock can tell that an answer is missing. Returns 0 after two silent seconds.
 */
static int wait_for_events(const int32_t *fds, const int64_t *nonces, int count, int wake_fd, int64_t *events, int max) {
    const int64_t deadline = pingy_now_us() + 2000000;
    for (;;) {
        const int64_t left_us = deadline - pingy_now_us();
        if (left_us <= 0) return 0;
        const int n = pingy_wait(fds, nonces, count, wake_fd, (int)(left_us / 1000) + 1, events, max);
        if (n != 0) return n;
    }
}

/* Waits on one socket until a reply with `token` arrives. Returns its arrival, or -1 when it stays silent. */
static int64_t await_token(int fd, int64_t nonce, int wake_fd, int64_t token) {
    int64_t events[64 * PINGY_EVENT_WORDS];
    const int32_t fds[1] = { fd };
    for (;;) {
        const int n = wait_for_events(fds, &nonce, 1, wake_fd, events, 64);
        if (n <= 0) return -1;
        for (int i = 0; i < n; i++) {
            const int64_t *e = events + i * PINGY_EVENT_WORDS;
            if (kind_of(e) == PINGY_EVENT_REPLY && e[1] == token) return e[2];
        }
    }
}

static void test_one_wait_for_many_sockets(int wake_fd) {
    enum { COUNT = 24 };
    int32_t fds[COUNT];
    int64_t nonces[COUNT], sent[COUNT], events[COUNT * PINGY_EVENT_WORDS];
    const int v6_works = pingy_open("::1");
    pingy_close(v6_works);
    for (int i = 0; i < COUNT; i++) {
        const int v6 = v6_works >= 0 && (i & 1);
        nonces[i] = NONCE + i;
        fds[i] = pingy_open(v6 ? "::1" : "127.0.0.1");
        sent[i] = pingy_send(fds[i], v6, nonces[i], 70000u + (uint32_t)i, 32);
    }
    int replies = 0, right = 0;
    while (replies < COUNT) {
        const int n = wait_for_events(fds, nonces, COUNT, wake_fd, events, COUNT);
        if (n <= 0) break;
        for (int i = 0; i < n; i++) {
            const int64_t *e = events + i * PINGY_EVENT_WORDS;
            replies++;
            right += kind_of(e) == PINGY_EVENT_REPLY && e[1] == 70000 + index_of(e) && e[2] >= sent[index_of(e)];
        }
    }
    printf("  info  IPv6 loopback %s\n", v6_works >= 0 ? "included" : "unavailable here");
    check(replies == COUNT && right == COUNT, "24 sockets share one wait and each reply names its own probe");
    for (int i = 0; i < COUNT; i++) pingy_close(fds[i]);
}

static void test_late_reader(int wake_fd) {
    enum { BURST = 60, LATE_US = 20000 };
    const int fd = pingy_open("127.0.0.1"), barrier = pingy_open("127.0.0.1");
    int64_t sent[BURST], events[128 * PINGY_EVENT_WORDS];
    for (int i = 0; i < BURST; i++) sent[i] = pingy_send(fd, 0, NONCE, (uint32_t)i, PINGY_MAX_PAYLOAD);

    /* Loopback keeps the order, so an answer on the second socket means that the burst has arrived. */
    uint32_t token = 1;
    int barrier_works = 1;
    do {
        pingy_send(barrier, 0, NONCE + 1, token, 16);
        barrier_works = await_token(barrier, NONCE + 1, wake_fd, token) >= 0;
        token++;
    } while (barrier_works && pingy_now_us() - sent[BURST - 1] < LATE_US);
    check(barrier_works, "the second socket answers");

    const int32_t fds[1] = { fd };
    const int64_t nonce = NONCE, read_at = pingy_now_us();
    const int n = pingy_wait(fds, &nonce, 1, wake_fd, 0, events, 128);
    check(n == BURST, "a burst of 60 large replies waits in the socket for a late reader");
    int honest = 0;
    for (int i = 0; i < n; i++) {
        const int64_t *e = events + i * PINGY_EVENT_WORDS;
        honest += e[2] >= sent[e[1]] && e[2] < read_at - LATE_US / 2;
    }
    check(honest == n, "the arrival is the moment of the kernel, not of the late read");

    for (int i = 0; i < 4; i++) pingy_send(fd, 0, NONCE, (uint32_t)i, 16);
    await_token(barrier, NONCE + 1, wake_fd, (pingy_send(barrier, 0, NONCE + 1, token, 16), token));
    check(pingy_wait(fds, &nonce, 1, wake_fd, 0, events, 3) == 3, "a wait stops at the room in the event buffer");
    check(pingy_wait(fds, &nonce, 1, wake_fd, 0, events, 3) == 1, "the next wait returns the rest");
    pingy_close(fd);
    pingy_close(barrier);
}

static void test_wake(const int32_t *wake) {
    int64_t events[PINGY_EVENT_WORDS];
    const int64_t before = pingy_now_us();
    pingy_wake(wake[1]);
    pingy_wake(wake[1]);
    check(pingy_wait(NULL, NULL, 0, wake[0], 5000, events, 1) == 0 && pingy_now_us() - before < 2500000,
          "a wake ends a long wait");
    struct pollfd p = { wake[0], POLLIN, 0 };
    check(poll(&p, 1, 0) == 0, "one wait takes every wake that came before it");
    for (int i = 0; i < 100000; i++) pingy_wake(wake[1]);
    check(pingy_wait(NULL, NULL, 0, wake[0], 5000, events, 1) == 0 && poll(&p, 1, 0) == 0,
          "a full wake pipe neither blocks nor stays full");
}

static void test_dead_sockets(int wake_fd) {
    int64_t events[4 * PINGY_EVENT_WORDS];
    int32_t fds[1] = { pingy_open("127.0.0.1") };
    shutdown(fds[0], SHUT_RDWR);
    /* SIGPIPE keeps its default action here, so a signal would end this program. */
    const int64_t rc = pingy_send(fds[0], 0, NONCE, 1, 32);
    check(rc < 0 && pingy_errno_class((int)-rc) == PINGY_ERROR_DEAD, "a socket that was shut down fails without SIGPIPE");
    const int n = pingy_wait(fds, &NONCE, 1, wake_fd, 100, events, 4);
#if defined(__APPLE__)
    check(n == 1 && kind_of(events) == PINGY_EVENT_LOST, "a socket that was shut down is lost once per wait");
#else
    printf("  info  events after shutdown: %d\n", n);
#endif
    pingy_close(fds[0]);
    check(pingy_wait(fds, &NONCE, 1, wake_fd, 100, events, 4) == 1 && kind_of(events) == PINGY_EVENT_LOST &&
              events[3] == EBADF, "a closed descriptor is lost");
    fds[0] = -1;
    check(pingy_wait(fds, &NONCE, 1, wake_fd, 0, events, 4) == 0, "a negative descriptor is skipped");
    check(pingy_wait(fds, &NONCE, PINGY_MAX_SOCKETS + 1, wake_fd, 0, events, 4) == -EINVAL, "too many sockets are refused");
}

static void test_batch_sockets(void) {
    int32_t wake[2] = { -1, -1 };
    check(pingy_wake_open(wake) == 0, "the wake pipe opens");
    test_wake(wake);
    const int fd = pingy_open("127.0.0.1");
    if (fd < 0) {
        printf("  skip  batch sockets (unprivileged ICMP unavailable here, errno %d)\n", -fd);
        return;
    }
    check((fcntl(fd, F_GETFD, 0) & FD_CLOEXEC) != 0 && (fcntl(fd, F_GETFL, 0) & O_NONBLOCK) != 0,
          "the batch socket is close on exec and non blocking");
    pingy_close(fd);
    test_one_wait_for_many_sockets(wake[0]);
    test_late_reader(wake[0]);
    test_dead_sockets(wake[0]);
    pingy_close(wake[0]);
    pingy_close(wake[1]);
}

int main(void) {
    printf("icmp_core protocol tests\n");
    test_checksum_alignment();
    test_echo_format();
    test_reply_parser();
    test_quoted_probe();
    test_errno_classes();
    test_addresses();
    test_source_address();
    test_batch_sockets();

    if (failures == 0) {
        printf("PASS: all icmp_core assertions\n");
        return 0;
    }
    printf("FAIL: %d assertion(s)\n", failures);
    return 1;
}
