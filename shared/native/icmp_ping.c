/*
 * JNI surface for Pingy's unprivileged ICMP transport, used by Android (NDK)
 * and the JVM desktop target.
 *
 * All protocol logic lives in icmp_core.h, which the iOS cinterop back end
 * includes as well. This file only marshals JNI types; keeping it thin is what
 * stops the two platforms from drifting apart.
 *
 * Not supported on Windows: Winsock exposes no SOCK_DGRAM + IPPROTO_ICMP, so
 * the JVM loader simply reports the library as unavailable there.
 */

#include <jni.h>
#include "icmp_core.h"

JNIEXPORT jint JNICALL
Java_com_yuroyami_pingy_utils_NativeIcmpPing_nativeOpenSocket(
    JNIEnv *env, jclass klass, jstring jipv4
) {
    (void)klass;
    if (jipv4 == NULL) return -1;
    const char *ipv4 = (*env)->GetStringUTFChars(env, jipv4, NULL);
    if (ipv4 == NULL) return -1;
    const int fd = pingy_open_socket(ipv4);
    (*env)->ReleaseStringUTFChars(env, jipv4, ipv4);
    return (jint)fd;
}

JNIEXPORT jlong JNICALL
Java_com_yuroyami_pingy_utils_NativeIcmpPing_nativeSendProbe(
    JNIEnv *env, jclass klass, jint fd, jlong session, jint seq, jint payload_size
) {
    (void)env; (void)klass;
    return (jlong)pingy_send_probe((int)fd, (int64_t)session, (int)seq, (int)payload_size);
}

JNIEXPORT jlong JNICALL
Java_com_yuroyami_pingy_utils_NativeIcmpPing_nativeAwaitReply(
    JNIEnv *env, jclass klass, jint fd, jlong session, jint budget_ms
) {
    (void)env; (void)klass;
    return (jlong)pingy_await_reply((int)fd, (int64_t)session, (int)budget_ms);
}

JNIEXPORT void JNICALL
Java_com_yuroyami_pingy_utils_NativeIcmpPing_nativeCloseSocket(
    JNIEnv *env, jclass klass, jint fd
) {
    (void)env; (void)klass;
    pingy_close_socket((int)fd);
}

/*
 * Resolve on the native side so both platforms share one code path. Returns
 * the dotted IPv4 string, or NULL when the host does not resolve to IPv4.
 */
JNIEXPORT jstring JNICALL
Java_com_yuroyami_pingy_utils_NativeIcmpPing_nativeResolveHost(
    JNIEnv *env, jclass klass, jstring jhost
) {
    (void)klass;
    if (jhost == NULL) return NULL;
    const char *host = (*env)->GetStringUTFChars(env, jhost, NULL);
    if (host == NULL) return NULL;

    char ip[INET_ADDRSTRLEN];
    const int rc = pingy_resolve_host(host, ip, (int)sizeof(ip));
    (*env)->ReleaseStringUTFChars(env, jhost, host);

    return rc == 0 ? (*env)->NewStringUTF(env, ip) : NULL;
}

/* ---------------------------------------------- batch contract, NativeProbe.kt */

/* Largest event batch of one wait. ProbeNet.MAX_EVENTS is the same number. */
#define MAX_EVENTS 256

JNIEXPORT jlong JNICALL
Java_com_yuroyami_pingy_probe_NativeProbe_nowUs(JNIEnv *env, jclass klass) {
    (void)env; (void)klass;
    return (jlong)pingy_now_us();
}

JNIEXPORT jint JNICALL
Java_com_yuroyami_pingy_probe_NativeProbe_open(JNIEnv *env, jclass klass, jstring address) {
    (void)klass;
    if (address == NULL) return -EINVAL;
    const char *text = (*env)->GetStringUTFChars(env, address, NULL);
    if (text == NULL) return -ENOMEM;
    const int fd = pingy_open(text);
    (*env)->ReleaseStringUTFChars(env, address, text);
    return (jint)fd;
}

JNIEXPORT jlong JNICALL
Java_com_yuroyami_pingy_probe_NativeProbe_send(
    JNIEnv *env, jclass klass, jint fd, jboolean v6, jlong nonce, jint token, jint payload
) {
    (void)env; (void)klass;
    return (jlong)pingy_send((int)fd, v6 == JNI_TRUE, (int64_t)nonce, (uint32_t)token, (int)payload);
}

/*
 * The arrays are copied in and out. Pinning them for the whole wait would stop
 * the garbage collector of the process.
 */
JNIEXPORT jint JNICALL
Java_com_yuroyami_pingy_probe_NativeProbe_waitEvents(
    JNIEnv *env, jclass klass, jintArray jfds, jlongArray jnonces, jint count,
    jint wake_fd, jint budget_ms, jlongArray jevents
) {
    (void)klass;
    int32_t fds[PINGY_MAX_SOCKETS];
    int64_t nonces[PINGY_MAX_SOCKETS];
    int64_t events[MAX_EVENTS * PINGY_EVENT_WORDS];
    if (count < 0 || count > PINGY_MAX_SOCKETS) return -EINVAL;
    (*env)->GetIntArrayRegion(env, jfds, 0, count, (jint *)fds);
    (*env)->GetLongArrayRegion(env, jnonces, 0, count, (jlong *)nonces);
    if ((*env)->ExceptionCheck(env)) return -EINVAL;

    int room = (int)((*env)->GetArrayLength(env, jevents) / PINGY_EVENT_WORDS);
    if (room > MAX_EVENTS) room = MAX_EVENTS;
    const int n = pingy_wait(fds, nonces, (int)count, (int)wake_fd, (int)budget_ms, events, room);
    if (n > 0) (*env)->SetLongArrayRegion(env, jevents, 0, n * PINGY_EVENT_WORDS, (const jlong *)events);
    return (jint)n;
}

JNIEXPORT jint JNICALL
Java_com_yuroyami_pingy_probe_NativeProbe_wakeOpen(JNIEnv *env, jclass klass, jintArray jends) {
    (void)klass;
    int32_t ends[2] = { -1, -1 };
    const int rc = pingy_wake_open(ends);
    const jint out[2] = { ends[0], ends[1] };
    if (rc == 0) (*env)->SetIntArrayRegion(env, jends, 0, 2, out);
    return (jint)rc;
}

JNIEXPORT void JNICALL
Java_com_yuroyami_pingy_probe_NativeProbe_wake(JNIEnv *env, jclass klass, jint fd) {
    (void)env; (void)klass;
    pingy_wake((int)fd);
}

JNIEXPORT void JNICALL
Java_com_yuroyami_pingy_probe_NativeProbe_close(JNIEnv *env, jclass klass, jint fd) {
    (void)env; (void)klass;
    pingy_close((int)fd);
}

JNIEXPORT jint JNICALL
Java_com_yuroyami_pingy_probe_NativeProbe_errnoClass(JNIEnv *env, jclass klass, jint err) {
    (void)env; (void)klass;
    return (jint)pingy_errno_class((int)err);
}

/* One numeric address per line, or an empty string when the lookup fails. */
JNIEXPORT jstring JNICALL
Java_com_yuroyami_pingy_probe_NativeProbe_resolve(JNIEnv *env, jclass klass, jstring jhost) {
    (void)klass;
    char out[768] = "";
    const char *host = jhost == NULL ? NULL : (*env)->GetStringUTFChars(env, jhost, NULL);
    if (host != NULL) {
        pingy_resolve(host, out, (int)sizeof(out));
        (*env)->ReleaseStringUTFChars(env, jhost, host);
    }
    return (*env)->NewStringUTF(env, out);
}
