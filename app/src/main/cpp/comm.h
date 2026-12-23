#pragma once
// Simulated control uplink: compact binary packet (protobuf-like fixed layout) over UDP loopback.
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
#include <algorithm>
#include "thread_util.h"

#pragma pack(push, 1)
struct CtrlPacket {
    uint32_t magic;
    uint32_t seq;
    int64_t tsNs;
    float x, y, yaw;
    float reserved[5];
};
#pragma pack(pop)
static_assert(sizeof(CtrlPacket) == 48, "ctrl packet size");

struct CommStatsSnapshot {
    uint32_t tx = 0, rx = 0, loss = 0, bad = 0, fail = 0;
    double rttAvgMs = 0, rttP95Ms = 0, rttP99Ms = 0;
    double decodeAvgUs = 0, decodeP99Us = 0;
};

struct CommUdp {
    int rxFd = -1, txFd = -1;
    sockaddr_in dst{};
    std::thread th;
    std::atomic<bool> running{false};
    std::mutex mu;
    bool sampling = false;
    uint32_t txCount = 0, rxCount = 0, lossCount = 0, badCount = 0, failCount = 0;
    int32_t lastSeq = -1;
    std::vector<double> rttMs, decodeUs;

    void start() {
        rxFd = socket(AF_INET, SOCK_DGRAM, 0);
        if (rxFd < 0) return;
        sockaddr_in addr{};
        addr.sin_family = AF_INET;
        addr.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
        addr.sin_port = 0;
        if (bind(rxFd, (sockaddr*)&addr, sizeof(addr)) != 0) { close(rxFd); rxFd = -1; return; }
        socklen_t alen = sizeof(addr);
        getsockname(rxFd, (sockaddr*)&addr, &alen);
        struct timeval tv; tv.tv_sec = 0; tv.tv_usec = 150000;
        setsockopt(rxFd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));
        int rcvbuf = 65536;
        setsockopt(rxFd, SOL_SOCKET, SO_RCVBUF, &rcvbuf, sizeof(rcvbuf));
        txFd = socket(AF_INET, SOCK_DGRAM, 0);
        if (txFd < 0) { close(rxFd); rxFd = -1; return; }
        dst = addr;
        running = true;
        th = std::thread([this]() { peerLoop(); });
    }

    void stop() {
        running = false;
        if (th.joinable()) th.join();
        if (rxFd >= 0) { close(rxFd); rxFd = -1; }
        if (txFd >= 0) { close(txFd); txFd = -1; }
    }

    void peerLoop() {
        setThreadNice("comm-peer", 10);
        uint8_t buf[256];
        while (running.load()) {
            ssize_t n = recvfrom(rxFd, buf, sizeof(buf), 0, nullptr, nullptr);
            if (n <= 0) continue;
            int64_t t0 = monoNs();
            if (n != (ssize_t)sizeof(CtrlPacket)) {
                std::lock_guard<std::mutex> g(mu);
                if (sampling) badCount++;
                continue;
            }
            CtrlPacket p;
            memcpy(&p, buf, sizeof(p));
            if (p.magic != 0x43504B54u) {
                std::lock_guard<std::mutex> g(mu);
                if (sampling) badCount++;
                continue;
            }
            // simulate simple decode validation
            volatile float acc = p.x + p.y + p.yaw;
            for (int i = 0; i < 5; ++i) acc += p.reserved[i];
            (void)acc;
            int64_t recvNs = monoNs();
            double rtt = (recvNs - p.tsNs) / 1e6;
            double dec = (monoNs() - t0) / 1e3;
            std::lock_guard<std::mutex> g(mu);
            if (sampling) {
                rxCount++;
                if ((int32_t)p.seq > lastSeq + 1 && lastSeq >= 0) lossCount += (uint32_t)(p.seq - lastSeq - 1);
                if ((int32_t)p.seq <= lastSeq) badCount++;
                lastSeq = (int32_t)p.seq;
                rttMs.push_back(rtt);
                decodeUs.push_back(dec);
            }
        }
    }

    void resetSampling() {
        std::lock_guard<std::mutex> g(mu);
        sampling = true;
        txCount = rxCount = lossCount = badCount = failCount = 0;
        lastSeq = -1;
        rttMs.clear(); decodeUs.clear();
    }

    void sendControl(uint32_t seq, int64_t tsNs, float x, float y, float yaw) {
        if (txFd < 0) return;
        CtrlPacket p{};
        p.magic = 0x43504B54u;
        p.seq = seq; p.tsNs = tsNs; p.x = x; p.y = y; p.yaw = yaw;
        ssize_t n = sendto(txFd, &p, sizeof(p), 0, (const sockaddr*)&dst, sizeof(dst));
        std::lock_guard<std::mutex> g(mu);
        if (sampling) {
            txCount++;
            if (n != (ssize_t)sizeof(p)) failCount++;
        }
    }

    CommStatsSnapshot snapshotAndStop() {
        CommStatsSnapshot s;
        std::vector<double> rtt, dec;
        {
            std::lock_guard<std::mutex> g(mu);
            sampling = false;
            s.tx = txCount; s.rx = rxCount; s.loss = lossCount; s.bad = badCount; s.fail = failCount;
            rtt.swap(rttMs); dec.swap(decodeUs);
        }
        if (!rtt.empty()) {
            std::vector<double> v = rtt; std::sort(v.begin(), v.end());
            double sum = 0; for (double x : rtt) sum += x;
            s.rttAvgMs = sum / rtt.size();
            s.rttP95Ms = v[(size_t)std::min<long long>(v.size() - 1, (long long)std::floor((v.size() - 1) * 0.95))];
            s.rttP99Ms = v[(size_t)std::min<long long>(v.size() - 1, (long long)std::floor((v.size() - 1) * 0.99))];
        }
        if (!dec.empty()) {
            std::vector<double> v = dec; std::sort(v.begin(), v.end());
            double sum = 0; for (double x : dec) sum += x;
            s.decodeAvgUs = sum / dec.size();
            s.decodeP99Us = v[(size_t)std::min<long long>(v.size() - 1, (long long)std::floor((v.size() - 1) * 0.99))];
        }
        return s;
    }
};
