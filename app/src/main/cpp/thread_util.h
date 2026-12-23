#pragma once
#include <pthread.h>
#include <sys/resource.h>
#include <sys/syscall.h>
#include <unistd.h>
#include <sched.h>
#include <cstdio>
#include <android/log.h>

#ifndef TAG
#define TAG "Native3D"
#endif

static inline void setThreadNice(const char* name, int niceDelta) {
    pthread_setname_np(pthread_self(), name);
    pid_t tid = (pid_t)syscall(SYS_gettid);
    int cur = getpriority(PRIO_PROCESS, tid);
    int target = cur + niceDelta;
    if (target > 19) target = 19;
    if (target < -20) target = -20;
    int ret = setpriority(PRIO_PROCESS, tid, target);
    int after = getpriority(PRIO_PROCESS, tid);
    __android_log_print(ANDROID_LOG_INFO, TAG, "THREAD name=%s tid=%d nice %d->%d (req %+d) ret=%d", name, (int)tid, cur, after, niceDelta, ret);
}

static inline void setThreadAffinity(const char* name, unsigned long mask) {
    if (mask == 0) return;
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < 32; ++i) if (mask & (1UL << i)) CPU_SET(i, &set);
    int ret = sched_setaffinity(0, sizeof(set), &set);
    __android_log_print(ANDROID_LOG_INFO, TAG, "AFFINITY name=%s mask=0x%lx ret=%d", name, mask, ret);
}

static inline int64_t monoNs() {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t)ts.tv_sec * 1000000000LL + ts.tv_nsec;
}

static inline void busyMicros(int micros) {
    int64_t end = monoNs() + (int64_t)micros * 1000;
    volatile uint32_t x = 1;
    while (monoNs() < end) {
        for (int i = 0; i < 32; ++i) x = x * 1664525u + 1013904223u;
    }
    if (x == 0xdeadbeef) __android_log_print(ANDROID_LOG_INFO, TAG, "never");
}
