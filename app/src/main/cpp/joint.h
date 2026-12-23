#pragma once
// Simulated 25-joint telemetry stream: compact binary packets over UDP loopback,
// decoded in a receiver thread into a preallocated ring buffer, sampled/interpolated by render thread.
#include <sys/socket.h>
#include <netinet/in.h>
#include <arpa/inet.h>
#include <unistd.h>
#include <sys/time.h>
#include <atomic>
#include <thread>
#include <mutex>
#include <vector>
#include <cstring>
#include <cstdint>
#include <cmath>
#include <algorithm>
#include "thread_util.h"

#pragma pack(push, 1)
struct JointPacket {
    uint32_t magic;
    uint32_t seq;
    int64_t tsNs;
    uint16_t jointCount;
    uint16_t channels;
    int16_t values[25 * 3];
};
#pragma pack(pop)
static_assert(sizeof(JointPacket) == 170, "joint packet size");

struct JointStats {
    double hz = 0;
    uint32_t rxFrames = 0, seqGaps = 0, outOfOrder = 0, expired = 0, bad = 0;
    double rxLatAvgMs = 0, rxLatP95Ms = 0, rxLatP99Ms = 0;
    double decodeAvgUs = 0, decodeP99Us = 0;
    double renderAvgUs = 0, renderP99Us = 0;
    double rxWallMs = 0;
};

struct JointStream {
    static constexpr int RING = 64;
    struct Sample {
        uint32_t seq = 0;
        int64_t sendNs = 0;
        int64_t recvNs = 0;
        float v[25][3];
    };

    int hz = 0;
    int dropEvery = 0;
    int64_t staleNs = 120 * 1000000LL;
    std::atomic<double> liveDecodeUs{0};
    std::atomic<double> liveRenderUs{0};
    std::atomic<double> liveRxHz{0};
    uint32_t liveRxWindowCount = 0;
    int64_t liveRxWindowStartNs = 0;
    int rxFd = -1, txFd = -1;
    sockaddr_in dst{};
    std::thread txThread, rxThread;
    std::atomic<bool> running{false};

    std::mutex ringMu;
    Sample ring[RING];
    uint32_t latestSeq = 0;
    bool hasLatest = false;

    std::mutex statMu;
    bool sampling = false;
    double statStartNs = 0;
    uint32_t rxCount = 0, seqGaps = 0, outOfOrder = 0, expired = 0, bad = 0;
    int32_t lastSeq = -1;
    std::vector<double> rxLat, decodeUs, renderUs;

    void start(int hz_, int dropEvery_) {
        hz = hz_;
        dropEvery = dropEvery_;
        if (hz <= 0) return;
        rxFd = socket(AF_INET, SOCK_DGRAM, 0);
        if (rxFd < 0) return;
        sockaddr_in addr{};
        addr.sin_family = AF_INET;
        addr.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
        addr.sin_port = 0;
        if (bind(rxFd, (sockaddr*)&addr, sizeof(addr)) != 0) { close(rxFd); rxFd = -1; return; }
        socklen_t alen = sizeof(addr);
        getsockname(rxFd, (sockaddr*)&addr, &alen);
        struct timeval tv; tv.tv_sec = 0; tv.tv_usec = 100000;
        setsockopt(rxFd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));
        int rcvbuf = 262144;
        setsockopt(rxFd, SOL_SOCKET, SO_RCVBUF, &rcvbuf, sizeof(rcvbuf));
        txFd = socket(AF_INET, SOCK_DGRAM, 0);
        if (txFd < 0) { close(rxFd); rxFd = -1; return; }
        int sndbuf = 262144;
        setsockopt(txFd, SOL_SOCKET, SO_SNDBUF, &sndbuf, sizeof(sndbuf));
        dst = addr;
        running = true;
        rxThread = std::thread([this]() { rxLoop(); });
        txThread = std::thread([this]() { txLoop(); });
    }

    void stop() {
        running = false;
        if (txThread.joinable()) txThread.join();
        if (rxThread.joinable()) rxThread.join();
        if (rxFd >= 0) { close(rxFd); rxFd = -1; }
        if (txFd >= 0) { close(txFd); txFd = -1; }
    }

    void txLoop() {
        setThreadNice("joint-peer", 10);
        JointPacket pkt{};
        pkt.magic = 0x4A535431u; // JST1
        pkt.jointCount = 25;
        pkt.channels = 3;
        uint32_t seq = 0;
        int64_t periodNs = 1000000000LL / hz;
        int64_t nextNs = monoNs();
        int64_t start = nextNs;
        while (running.load()) {
            nextNs += periodNs;
            struct timespec ts;
            ts.tv_sec = nextNs / 1000000000LL;
            ts.tv_nsec = nextNs % 1000000000LL;
            clock_nanosleep(CLOCK_MONOTONIC, TIMER_ABSTIME, &ts, nullptr);
            if (!running.load()) break;
            int64_t t = monoNs();
            double tSec = (t - start) / 1e9;
            pkt.seq = seq++;
            pkt.tsNs = t;
            for (int j = 0; j < 25; ++j) {
                float amp = (j == 0) ? 0.004f : 0.028f;
                for (int c = 0; c < 3; ++c) {
                    double ph = tSec * (0.85 + 0.03 * j) + j * 0.13 + c * 1.2;
                    double mult = (c == 0) ? 0.6 : (c == 1 ? 0.9 : 0.5);
                    double val = amp * mult * std::sin(ph) + 0.006 * std::sin(tSec * 0.6 + j * 0.07);
                    long q = std::lround(val * 10000.0);
                    if (q > 32767) q = 32767;
                    if (q < -32768) q = -32768;
                    pkt.values[j * 3 + c] = (int16_t)q;
                }
            }
            if (dropEvery > 0 && (seq % (uint32_t)dropEvery) == 0) continue; // simulated packet loss
            sendto(txFd, &pkt, sizeof(pkt), 0, (const sockaddr*)&dst, sizeof(dst));
        }
    }

    void rxLoop() {
        setThreadNice("joint-rx", 0);
        uint8_t buf[256];
        while (running.load()) {
            ssize_t n = recvfrom(rxFd, buf, sizeof(buf), 0, nullptr, nullptr);
            if (n <= 0) continue;
            int64_t t0 = monoNs();
            if (n != (ssize_t)sizeof(JointPacket)) {
                std::lock_guard<std::mutex> g(statMu);
                if (sampling) bad++;
                continue;
            }
            JointPacket pkt;
            memcpy(&pkt, buf, sizeof(pkt));
            if (pkt.magic != 0x4A535431u || pkt.jointCount != 25 || pkt.channels != 3) {
                std::lock_guard<std::mutex> g(statMu);
                if (sampling) bad++;
                continue;
            }
            Sample s;
            s.seq = pkt.seq;
            s.sendNs = pkt.tsNs;
            for (int j = 0; j < 25; ++j)
                for (int c = 0; c < 3; ++c)
                    s.v[j][c] = pkt.values[j * 3 + c] * 1e-4f;
            int64_t recvNs = monoNs();
            s.recvNs = recvNs;
            double decUs = (monoNs() - t0) / 1e3;
            liveDecodeUs.store(decUs);
            if (liveRxWindowStartNs == 0) liveRxWindowStartNs = recvNs;
            liveRxWindowCount++;
            if (recvNs - liveRxWindowStartNs >= 500000000LL) {
                double hz = liveRxWindowCount * 1e9 / (double)(recvNs - liveRxWindowStartNs);
                liveRxHz.store(hz);
                liveRxWindowCount = 0;
                liveRxWindowStartNs = recvNs;
            }
            bool expiredPkt = (recvNs - s.sendNs) > staleNs;
            {
                std::lock_guard<std::mutex> g(statMu);
                if (sampling) {
                    rxCount++;
                    rxLat.push_back((recvNs - s.sendNs) / 1e6);
                    decodeUs.push_back(decUs);
                    if (lastSeq >= 0) {
                        int32_t seq = (int32_t)s.seq;
                        if (seq > lastSeq + 1) seqGaps += (uint32_t)(seq - lastSeq - 1);
                        else if (seq <= lastSeq) outOfOrder++;
                    }
                    lastSeq = (int32_t)s.seq;
                    if (expiredPkt) expired++;
                }
            }
            if (expiredPkt) continue;
            std::lock_guard<std::mutex> g(ringMu);
            ring[s.seq & (RING - 1)] = s;
            latestSeq = s.seq;
            hasLatest = true;
        }
    }

    void resetSampling() {
        std::lock_guard<std::mutex> g(statMu);
        sampling = hz > 0;
        statStartNs = monoNs();
        rxCount = seqGaps = outOfOrder = expired = bad = 0;
        lastSeq = -1;
        rxLat.clear(); decodeUs.clear(); renderUs.clear();
    }

    // Sample interpolated target at render time (small jitter delay) from ring buffer.
    bool getOffsets(int64_t nowNs, float out[25][3]) {
        uint32_t lseq; Sample latest; Sample prev; bool hasPrev = false;
        {
            std::lock_guard<std::mutex> g(ringMu);
            if (!hasLatest) return false;
            lseq = latestSeq;
            latest = ring[lseq & (RING - 1)];
            if (latest.seq != lseq) return false;
            if (lseq > 0) {
                uint32_t pseq = lseq - 1;
                const Sample& ps = ring[pseq & (RING - 1)];
                if (ps.seq == pseq) { prev = ps; hasPrev = true; }
            }
        }
        // render ~ one half packet in the past to interpolate between arrivals
        int64_t targetNs = nowNs - 8000000LL;
        if (hasPrev && latest.sendNs > prev.sendNs) {
            double a = (double)(targetNs - prev.sendNs) / (double)(latest.sendNs - prev.sendNs);
            if (a < 0) a = 0;
            if (a > 1) a = 1;
            float af = (float)a;
            for (int j = 0; j < 25; ++j)
                for (int c = 0; c < 3; ++c)
                    out[j][c] = prev.v[j][c] * (1.0f - af) + latest.v[j][c] * af;
        } else {
            for (int j = 0; j < 25; ++j)
                for (int c = 0; c < 3; ++c)
                    out[j][c] = latest.v[j][c];
        }
        return true;
    }

    void recordRenderUs(double us) {
        liveRenderUs.store(us);
        std::lock_guard<std::mutex> g(statMu);
        if (sampling) renderUs.push_back(us);
    }

    JointStats snapshotAndStop() {
        JointStats s;
        s.hz = hz;
        std::vector<double> rl, du, ru;
        int64_t startNs;
        {
            std::lock_guard<std::mutex> g(statMu);
            sampling = false;
            startNs = (int64_t)statStartNs;
            s.rxFrames = rxCount; s.seqGaps = seqGaps; s.outOfOrder = outOfOrder;
            s.expired = expired; s.bad = bad;
            rl.swap(rxLat); du.swap(decodeUs); ru.swap(renderUs);
        }
        s.rxWallMs = (monoNs() - startNs) / 1e6;
        auto stats3 = [](std::vector<double>& v, double& avg, double& p95, double& p99) {
            if (v.empty()) return;
            std::vector<double> sv = v; std::sort(sv.begin(), sv.end());
            double sum = 0; for (double x : v) sum += x;
            avg = sum / v.size();
            p95 = sv[(size_t)std::min<long long>(sv.size() - 1, (long long)std::floor((sv.size() - 1) * 0.95))];
            p99 = sv[(size_t)std::min<long long>(sv.size() - 1, (long long)std::floor((sv.size() - 1) * 0.99))];
        };
        double dummy;
        stats3(rl, s.rxLatAvgMs, s.rxLatP95Ms, s.rxLatP99Ms);
        stats3(du, s.decodeAvgUs, dummy, s.decodeP99Us);
        stats3(ru, s.renderAvgUs, dummy, s.renderP99Us);
        return s;
    }
};
