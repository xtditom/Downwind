#include <arpa/inet.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <sys/resource.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

static int read_fixture(JNIEnv *env, jstring path) {
    const char *name = (*env)->GetStringUTFChars(env, path, NULL);
    if (!name) {
        return ENOMEM;
    }
    int fd = open(name, O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
    int result = fd < 0 ? errno : 0;
    (*env)->ReleaseStringUTFChars(env, path, name);
    if (fd >= 0) {
        char byte;
        if (read(fd, &byte, sizeof(byte)) < 0) {
            result = errno;
        }
        close(fd);
    }
    return result;
}

static int socket_error(int family, int type) {
    int fd = socket(family, type | SOCK_CLOEXEC, 0);
    if (fd < 0) {
        return errno;
    }
    close(fd);
    return 0;
}

JNIEXPORT jstring JNICALL
Java_me_ditom_downwind_probe_IsolationProbeService_inspectBoundary(
    JNIEnv *env, jobject receiver, jstring root_path, jstring private_path, jstring cache_path, jint port
) {
    (void)receiver;
    const char *root = (*env)->GetStringUTFChars(env, root_path, NULL);
    if (!root) {
        return NULL;
    }
    struct stat root_stat;
    int root_error = stat(root, &root_stat) < 0 ? errno : 0;
    (*env)->ReleaseStringUTFChars(env, root_path, root);
    int private_error = read_fixture(env, private_path);
    int cache_error = read_fixture(env, cache_path);
    int tcp = socket(AF_INET, SOCK_STREAM | SOCK_NONBLOCK | SOCK_CLOEXEC, 0);
    int tcp_error = tcp < 0 ? errno : 0;
    int connect_error = -1;
    if (tcp >= 0) {
        struct sockaddr_in addr = {
            .sin_family = AF_INET,
            .sin_port = htons((uint16_t)port),
            .sin_addr.s_addr = htonl(INADDR_LOOPBACK),
        };
        connect_error = connect(tcp, (struct sockaddr *)&addr, sizeof(addr)) < 0 ? errno : 0;
        close(tcp);
    }
    int pair[2];
    int unix_error = socketpair(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0, pair) < 0 ? errno : 0;
    if (!unix_error) {
        close(pair[0]);
        close(pair[1]);
    }
    char report[192];
    snprintf(report, sizeof(report), "root=%d private=%d cache=%d tcp4=%d connect4=%d tcp6=%d udp4=%d unix=%d",
             root_error, private_error, cache_error, tcp_error, connect_error, socket_error(AF_INET6, SOCK_STREAM),
             socket_error(AF_INET, SOCK_DGRAM), unix_error);
    return (*env)->NewStringUTF(env, report);
}

JNIEXPORT jint JNICALL
Java_me_ditom_downwind_probe_IsolationProbeService_armCpuLimit(JNIEnv *env, jobject receiver) {
    (void)env;
    (void)receiver;
    const struct rlimit target = {.rlim_cur = 1, .rlim_max = 1};
    struct rlimit actual;
    if (setrlimit(RLIMIT_CPU, &target) || getrlimit(RLIMIT_CPU, &actual)) {
        return errno;
    }
    return actual.rlim_cur == target.rlim_cur && actual.rlim_max == target.rlim_max ? 0 : EINVAL;
}

JNIEXPORT void JNICALL
Java_me_ditom_downwind_probe_IsolationProbeService_runNativeWork(JNIEnv *env, jobject receiver, jboolean burn_cpu) {
    (void)env;
    (void)receiver;
    if (!burn_cpu) {
        const struct timespec delay = {.tv_sec = 4, .tv_nsec = 0};
        nanosleep(&delay, NULL);
        return;
    }
    // Bound the synthetic loop even if the kernel limit failed to terminate this process.
    struct timespec deadline, now;
    if (clock_gettime(CLOCK_MONOTONIC, &deadline)) {
        return;
    }
    deadline.tv_sec += 5;
    volatile uint32_t counter = 0;
    do {
        for (int i = 0; i < 16384; i++) {
            counter++;
        }
        if (clock_gettime(CLOCK_MONOTONIC, &now)) {
            return;
        }
    } while (now.tv_sec < deadline.tv_sec ||
             (now.tv_sec == deadline.tv_sec && now.tv_nsec < deadline.tv_nsec));
}

JNIEXPORT jint JNICALL
Java_me_ditom_downwind_probe_IsolationProbeService_armWallLimit(JNIEnv *env, jobject receiver) {
    (void)env;
    (void)receiver;
    struct sigevent event = {.sigev_notify = SIGEV_SIGNAL, .sigev_signo = SIGKILL};
    const struct itimerspec limit = {.it_value = {.tv_sec = 1}};
    timer_t timer;
    if (timer_create(CLOCK_MONOTONIC, &event, &timer)) {
        return errno;
    }
    if (timer_settime(timer, 0, &limit, NULL)) {
        int error = errno;
        timer_delete(timer);
        return error;
    }
    // This named diagnostic process is disposable. The kernel reclaims the timer on exit.
    return 0;
}
