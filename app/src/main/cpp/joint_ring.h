#pragma once
// Preallocated 25-joint snapshot ring buffer reserved for P1 joint-stream integration.
// No per-frame allocation; the render thread samples the latest snapshot when enabled.
#include <mutex>
#include <cstdint>
#include <cstring>

class JointRing {
public:
    static constexpr int CAP = 64;
    static constexpr int JOINTS = 25;
    static constexpr int CHANNELS = 3;

    void push(const float* offsets, int64_t tsNs, uint32_t seq) {
        if (!offsets) return;
        std::lock_guard<std::mutex> g(mu_);
        Slot& s = slots_[write_ % CAP];
        s.seq = seq;
        s.tsNs = tsNs;
        memcpy(s.offsets, offsets, sizeof(s.offsets));
        write_++;
        if (count_ < CAP) count_++;
    }

    bool latest(float out[JOINTS][CHANNELS], int64_t* tsNs) {
        std::lock_guard<std::mutex> g(mu_);
        if (count_ == 0) return false;
        const Slot& s = slots_[(write_ - 1) % CAP];
        memcpy(out, s.offsets, sizeof(s.offsets));
        if (tsNs) *tsNs = s.tsNs;
        return true;
    }

private:
    struct Slot {
        uint32_t seq = 0;
        int64_t tsNs = 0;
        float offsets[JOINTS][CHANNELS] = {};
    };
    Slot slots_[CAP];
    int write_ = 0;
    int count_ = 0;
    std::mutex mu_;
};
