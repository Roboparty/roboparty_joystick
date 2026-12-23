#pragma once
// Port of prototype createRPGait + advance (Three.js math semantics preserved in double).
#include "math3d.h"
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <vector>
#include <string>
#include <cmath>

static inline double g_clamp(double v, double a, double b) { return std::max(a, std::min(b, v)); }
static inline double g_mix(double x, double y, double t) { return x + (y - x) * t; }
static inline double g_ease(double t) { return t * t * (3 - 2 * t); }
static inline double g_wrap(double a) { return std::atan2(std::sin(a), std::cos(a)); }

struct Pose { double x = 0, z = 0, heading = 0, phase = 0; };
struct Drive { bool active = false; double x = 0, y = 0, yaw = 0; };

struct Gait {
    struct Node {
        int parentIdx = -1;
        Vec3 offset;
        Vec3 local;
        Quat q;
        Vec3 pos;
        Vec3 axis;
        double low = 0, high = 0, zero = 0;
        Mat4 bind;
    };
    struct Foot {
        int id = 0;
        double side = 1;
        Vec3 rest;
        double x = 0, z = 0, yaw = 0, lift = 0, tip = 0;
        Vec3 pos;
        Quat q;
        Vec3 toe, heel;
        bool planted = true;
    };
    struct Clip { float cycle = 1; int16_t frames[64][29]; };

    Node nodes[25];
    Foot feet[2];
    Clip clips[6]; // 0 f, 1 fs, 2 b, 3 bs, 4 l, 5 r
    double footHeel = 0, footToe = 0, footSole = 0;
    double restY = 0;
    double angles[25] = {0};
    Mat4 palette[25];
    double assetMin = 0, assetMid = 0;

    double travel = 0, lateral = 0, turn = 0, blend = 0, step = 0, u = 0, period = 1;
    bool landing = false, active = false, opening = true;
    int closing = 0;
    double startX = 0, startZ = 0, startYaw = 0, turnMix = 0, sideMix = 0, fastMix = 0;
    double fromLift = 0, fromTip = 0, release = 0, settle = 0, exitPhase = 0;
    double releaseAngles[25] = {0};
    double values[29] = {0};

    static const int* mirrored() {
        static const int m[29] = {6,7,8,9,10,11,0,1,2,3,4,5,12,13,19,20,21,22,23,14,15,16,17,18,24,25,26,27,28};
        return m;
    }

    bool load(const std::vector<uint8_t>& data, double amin, double amax) {
        if (data.size() < 20 || memcmp(data.data(), "GTA1", 4) != 0) return false;
        assetMin = amin; assetMax = amax; assetMid = (amin + amax) * 0.5;
        const uint8_t* p = data.data() + 4;
        auto rdU32 = [&]() { uint32_t v; memcpy(&v, p, 4); p += 4; return v; };
        auto rdF32 = [&]() { float v; memcpy(&v, p, 4); p += 4; return (double)v; };
        auto rdI32 = [&]() { int32_t v; memcpy(&v, p, 4); p += 4; return v; };
        uint32_t rigCount = rdU32(), clipCount = rdU32(), frames = rdU32(), channels = rdU32();
        if (rigCount != 24 || clipCount != 6 || frames != 64 || channels != 29) return false;
        footHeel = rdF32(); footToe = rdF32(); footSole = rdF32();
        nodes[0].parentIdx = -1;
        angles[0] = 0;
        for (uint32_t idx = 0; idx < 24; ++idx) {
            int parent = rdI32();
            double x = rdF32(), y = rdF32(), z = rdF32();
            double i = rdF32(), j = rdF32(), k = rdF32();
            double low = rdF32(), high = rdF32(), zero = rdF32();
            Node& n = nodes[idx + 1];
            n.parentIdx = parent;
            n.offset = {x, y, z};
            n.local = Vec3{i, j, k}.normalized();
            n.low = low; n.high = high; n.zero = zero;
            angles[idx + 1] = zero;
        }
        static const char* names[6] = {"f", "fs", "b", "bs", "l", "r"};
        (void)names;
        for (uint32_t c = 0; c < 6; ++c) {
            clips[c].cycle = (float)rdF32();
            for (int f = 0; f < 64; ++f)
                for (int ch = 0; ch < 29; ++ch) {
                    int16_t v; memcpy(&v, p, 2); p += 2; clips[c].frames[f][ch] = v;
                }
        }
        restY = -amin;
        // Initial bind pose: undo product viewer pose.
        nodes[0].q.identity();
        nodes[0].pos = {0.0030127, -assetMid, 0.038425};
        forward(1, 24);
        for (int i = 0; i < 25; ++i) {
            Mat4 m = Mat4::compose(nodes[i].pos, nodes[i].q);
            nodes[i].bind = m.rigidInverse();
        }
        const int ids[2] = {6, 12};
        for (int i = 0; i < 2; ++i) {
            feet[i].id = ids[i];
            feet[i].side = i ? -1.0 : 1.0;
            feet[i].rest = nodes[ids[i]].pos;
        }
        // Initialize rest at origin so static pose is valid before first advance.
        Pose initPose;
        rest(initPose);
        return true;
    }

    double assetMax = 0;

    void forward(int first, int last) {
        for (int i = first; i <= last; ++i) {
            Node& n = nodes[i];
            Node& p = nodes[n.parentIdx];
            n.pos = p.q.apply(n.offset) + p.pos;
            n.axis = p.q.apply(n.local);
            Quat aq = Quat::setFromAxisAngle(n.local, angles[i]);
            n.q = p.q.multiplied(aq);
        }
    }

    // Apply external joint telemetry as local Euler rotation offsets and refresh skeleton palettes.
    void applyTelemetry(const float extra[25][3]) {
        for (int i = 1; i < 25; ++i) {
            Node& n = nodes[i];
            Node& p = nodes[n.parentIdx];
            n.pos = p.q.apply(n.offset) + p.pos;
            n.axis = p.q.apply(n.local);
            Quat eq = Quat::fromEulerXYZ(extra[i][0], extra[i][1], extra[i][2]);
            Quat aq = Quat::setFromAxisAngle(n.local, angles[i]);
            n.q = p.q.multiplied(eq).multiplied(aq);
        }
        refresh();
    }

    void refresh() {
        for (int i = 0; i < 25; ++i)
            palette[i] = Mat4::compose(nodes[i].pos, nodes[i].q) * nodes[i].bind;
        for (int fi = 0; fi < 2; ++fi) {
            Foot& f = feet[fi];
            const Node& ankle = nodes[f.id];
            f.toe = ankle.q.apply({0, -footSole, footToe}) + ankle.pos;
            f.heel = ankle.q.apply({0, -footSole, footHeel}) + ankle.pos;
        }
    }

    struct Target { double x, z, yaw; };
    Target goal(const Pose& pose, const Foot& f, double dt, double width) {
        double mid = pose.heading + turn * dt * 0.5;
        double theta = pose.heading + turn * dt;
        double x = f.side * width, z = f.rest.z;
        Target t;
        t.x = pose.x + dt * (std::cos(mid) * lateral - std::sin(mid) * travel) - std::cos(theta) * x - std::sin(theta) * z;
        t.z = pose.z - dt * (std::sin(mid) * lateral + std::cos(mid) * travel) + std::sin(theta) * x - std::cos(theta) * z;
        t.yaw = theta;
        return t;
    }

    void rest(Pose& pose) {
        active = landing = false; opening = true;
        blend = turn = travel = lateral = 0; u = step = closing = settle = 0;
        nodes[0].q.identity();
        nodes[0].pos = {0.0030127, restY, 0.038425};
        for (int i = 1; i < 25; ++i) angles[i] = nodes[i].zero;
        forward(1, 24);
        for (int fi = 0; fi < 2; ++fi) {
            Foot& f = feet[fi];
            Target t = goal(pose, f, 0, std::fabs(f.rest.x));
            f.x = t.x; f.z = t.z; f.yaw = t.yaw; f.lift = f.tip = 0; f.planted = true;
            f.pos = nodes[f.id].pos;
            f.q.identity();
        }
        pose.phase = 0;
        refresh();
    }

    void beginStep() {
        Foot& f = feet[(int)step];
        startX = f.x; startZ = f.z; startYaw = f.yaw; fromLift = f.lift; fromTip = f.tip;
    }

    void solve(Foot& f) {
        const int last = f.id, first = last - 5;
        Node& end = nodes[last];
        const double weight = 0.18;
        double jac[6][6], a[6][7], rhs[6];
        for (int iter = 0; iter < 9; ++iter) {
            forward(first, last);
            Vec3 error = f.pos - end.pos;
            Quat rot = f.q.multiplied(end.q.inverted());
            double s = rot.w < 0 ? -2 * weight : 2 * weight;
            if (error.lengthSq() < 1e-8 && std::fabs(rot.w) > 0.9999998) return;
            rhs[0] = error.x; rhs[1] = error.y; rhs[2] = error.z;
            rhs[3] = s * rot.x; rhs[4] = s * rot.y; rhs[5] = s * rot.z;
            for (int i = 0; i < 6; ++i) {
                const Node& n = nodes[first + i];
                Vec3 d = end.pos - n.pos;
                Vec3 cr = cross(n.axis, d);
                jac[i][0] = cr.x; jac[i][1] = cr.y; jac[i][2] = cr.z;
                jac[i][3] = n.axis.x * weight; jac[i][4] = n.axis.y * weight; jac[i][5] = n.axis.z * weight;
            }
            for (int i = 0; i < 6; ++i)
                for (int j = 0; j <= 6; ++j) {
                    const double* u = jac[i];
                    const double* v = (j == 6) ? rhs : jac[j];
                    double sum = (i == j) ? 0.000045 : 0.0;
                    for (int k = 0; k < 6; ++k) sum += u[k] * v[k];
                    a[i][j] = sum;
                }
            for (int i = 0; i < 6; ++i) {
                double inv = 1.0 / a[i][i];
                for (int j = i + 1; j <= 6; ++j) a[i][j] *= inv;
                for (int k = 0; k < 6; ++k) if (k != i) {
                    double m = a[k][i];
                    for (int j = i + 1; j <= 6; ++j) a[k][j] -= m * a[i][j];
                }
            }
            for (int i = 0; i < 6; ++i) {
                int jn = first + i;
                Node& n = nodes[jn];
                angles[jn] = g_clamp(angles[jn] + g_clamp(a[i][6], -0.38, 0.38), n.low, n.high);
            }
        }
        forward(first, last);
    }

    void sample(const Clip& clip, double phase, double w, bool mirror = false) {
        if (w < 0.00001) return;
        double x = (phase + (mirror ? 0.5 : 0.0)) * 64.0;
        int idx = (int)std::floor(x);
        const int16_t* l = clip.frames[idx & 63];
        const int16_t* r = clip.frames[(idx + 1) & 63];
        double frac = x - idx;
        const int* mir = mirrored();
        for (int i = 0; i < 29; ++i) {
            int j = mirror ? mir[i] : i;
            double sign = 1.0;
            if (mirror && !(i == 4 || i == 10 || i == 25 || i == 27)) sign = -1.0;
            values[i] += g_mix(l[j], r[j], frac) * w * sign * 0.0001;
        }
    }

    void advance(Pose& pose, double dt, const Drive& cmd, bool hardStop) {
        if (dt < 0) dt = 0;
        if (hardStop || (!cmd.active && !active)) { rest(pose); return; }
        if (closing == 2) {
            settle += dt / 0.145;
            if (settle >= 1 || cmd.active) rest(pose);
            else {
                for (int i = 1; i <= 12; ++i) angles[i] = releaseAngles[i] * (1 - g_ease(settle));
                forward(1, 12);
                nodes[0].pos.y += footSole - (nodes[6].pos.y + nodes[12].pos.y) / 2;
                forward(1, 24);
                refresh();
                return;
            }
            if (!cmd.active) return;
        }
        if (!active) {
            rest(pose);
            active = true;
            step = cmd.x > 0 ? 1 : 0;
            beginStep();
        }
        if (cmd.active) {
            double alpha = 1 - std::exp(-dt / 0.115);
            travel = g_mix(travel, cmd.y, alpha);
            lateral = g_mix(lateral, cmd.x, alpha);
            turn = g_mix(turn, cmd.yaw, alpha);
            if (landing) { landing = false; closing = 0; opening = true; beginStep(); u = 0; }
            double yaw = pose.heading + turn * dt * 0.5;
            pose.x += dt * (std::cos(yaw) * lateral - std::sin(yaw) * travel);
            pose.z -= dt * (std::sin(yaw) * lateral + std::cos(yaw) * travel);
            pose.heading = g_wrap(pose.heading + turn * dt);
            double speed = std::hypot(travel, lateral), a = std::fabs(lateral), b = std::fabs(travel);
            sideMix = a / (a + b + 0.0001);
            turnMix = std::fabs(turn) * 0.22 / (speed + std::fabs(turn) * 0.22 + 0.0001);
            fastMix = g_clamp((b - (travel > 0 ? 0.53 : 0.275)) / (travel > 0 ? 0.615 : 0.6), 0, 1);
            double nominal = travel >= 0 ? g_mix(clips[1].cycle, clips[0].cycle, fastMix)
                                          : g_mix(clips[3].cycle, clips[2].cycle, fastMix);
            double cadence = g_mix(g_mix(nominal, clips[4].cycle, sideMix), clips[5].cycle, turnMix);
            period = g_clamp(std::min(std::min(cadence, (travel < 0 ? 0.724 : 0.814) / (speed + 0.001)), 0.34 / (a + 0.001)), 0.59, 1.46);
            blend = std::min(1.0, blend + dt * 3.5);
        } else {
            if (!landing) { landing = true; closing = 0; release = blend; exitPhase = pose.phase / (M_PI * 2); beginStep(); u = 0; }
            blend = release * (1 - g_clamp((closing + u + dt / 0.258) * 0.5, 0, 1));
        }
        u += dt / (landing ? 0.258 : period * (opening ? 0.274 : 0.5));
        Foot& f = feet[(int)step];
        double progress = g_clamp((u - 0.06) / 0.885, 0, 1);
        double arc = std::sin(M_PI * progress);
        double phase = landing ? exitPhase + (closing + u) * 0.185 : (step + std::min(u, 1.0)) * 0.5;
        pose.phase = phase * M_PI * 2;
        for (int i = 0; i < 29; ++i) values[i] = 0;
        double w = (1 - turnMix) * (1 - sideMix);
        sample(travel >= 0 ? clips[1] : clips[3], phase, w * (1 - fastMix));
        sample(travel >= 0 ? clips[0] : clips[2], phase, w * fastMix);
        sample(clips[4], phase, (1 - turnMix) * sideMix, lateral > 0);
        sample(clips[5], phase, turnMix, turn > 0);
        double activity = g_clamp(std::hypot(travel, lateral) * 1.04 + std::fabs(turn) * 0.42, 0.15, 1.0);
        double strength = g_ease(blend), power = strength * (0.42 + 0.58 * activity);
        double horizon = landing ? 0 : std::max(0.0, (0.5 + (1 - u) * (opening ? 0.55 : 1.0)) * period / 2);
        Target aim = goal(pose, f, horizon, landing ? std::fabs(f.rest.x) : 0.112 + 0.026 * sideMix);
        double interp = g_ease(progress);
        if (u <= 0.945 || !f.planted) {
            f.x = g_mix(startX, aim.x, interp);
            f.z = g_mix(startZ, aim.z, interp);
            f.yaw = startYaw + g_wrap(aim.yaw - startYaw) * interp;
        }
        f.planted = (progress == 1.0);
        int k = (int)step * 6;
        double knee = std::fabs(values[k + 3]);
        double clearance = (0.029 + 0.047 * g_clamp(knee / 1.32, 0, 1)) * (0.55 + 0.45 * activity);
        double closingHeight = g_clamp(std::hypot(aim.x - startX, aim.z - startZ) * 0.14, 0.003, 0.031);
        f.lift = fromLift * (1 - interp) + arc * arc * (landing ? closingHeight : clearance * (opening ? 0.75 : 1.0));
        double pitch = f.side * (values[k] - values[k + 3]) + values[k + 4] + values[25];
        f.tip = fromTip * (1 - interp) + (landing ? 0 : arc * 0.32 * std::tanh(1.65 * pitch) * power);
        double c = std::cos(pose.heading), s = std::sin(pose.heading);
        for (int fi = 0; fi < 2; ++fi) {
            Foot& foot = feet[fi];
            double dx = foot.x - pose.x, dz = foot.z - pose.z, tip = foot.tip;
            foot.q = Quat::setFromAxisAngle({0, 1, 0}, g_wrap(foot.yaw - pose.heading))
                     .multiplied(Quat::setFromAxisAngle({1, 0, 0}, tip));
            double y = footSole * std::cos(tip) + (tip >= 0 ? footToe : footHeel) * std::sin(tip) + foot.lift;
            foot.pos = {-c * dx + s * dz, y, -s * dx - c * dz};
        }
        double sway = (-0.031 * std::sin(pose.phase) + 0.28 * values[28]) * strength;
        nodes[0].q = Quat::fromEulerYXZ(0.75 * values[25] * power + 0.043 * travel * strength,
                                         values[26] * power * 0.83,
                                         -0.58 * values[24] * power);
        nodes[0].pos = {0.0030127 + sway,
                        restY - strength * (0.027 + 0.012 * activity) + values[27] * power * 0.64,
                        0.038425 + 0.015 * travel * strength};
        double maxY = restY;
        for (int fi = 0; fi < 2; ++fi) {
            const Foot& foot = feet[fi];
            const Node& hip = nodes[foot.id - 5];
            Vec3 d = nodes[0].q.apply(hip.offset);
            double x = foot.pos.x - nodes[0].pos.x - d.x;
            double z = foot.pos.z - 0.013067 - nodes[0].pos.z - d.z;
            double reach = 0.6605 - 0.012 * strength;
            maxY = std::min(maxY, foot.pos.y + 0.018922 - d.y + std::sqrt(std::max(0.15, reach * reach - x * x - z * z)));
        }
        nodes[0].pos.y = std::min(nodes[0].pos.y, maxY);
        for (int i = 1; i <= 12; ++i) angles[i] = values[i - 1] * power;
        for (int fi = 0; fi < 2; ++fi) {
            Foot& foot = feet[fi];
            double sign = foot.side;
            int j = foot.id - 2;
            angles[j] = -sign * std::max(0.25, std::fabs(angles[j]));
            solve(foot);
            for (int n = 0; n < 3; ++n) {
                const Node& ankle = nodes[foot.id];
                double yToe = ankle.q.apply(Vec3{0, -footSole, footToe}).y;
                double yHeel = ankle.q.apply(Vec3{0, -footSole, footHeel}).y;
                double height = std::min(yToe, yHeel) + ankle.pos.y;
                if (height > -0.00015) break;
                foot.pos.y -= height * 1.24;
                solve(foot);
            }
        }
        for (int i = 13; i <= 24; ++i) {
            Node& n = nodes[i];
            double v = n.zero + values[i - 1] * power * (i < 15 ? 0.78 : 0.82);
            if (i == 15 || i == 20) v += power * 0.17 * std::sin(pose.phase - 1.45) * g_clamp(travel * 1.3, -1, 1);
            if (i == 18 || i == 23) v += (i == 18 ? 1 : -1) * power * 0.22;
            if (i == 16 || i == 21) v += (i == 16 ? 1 : -1) * power * 0.05;
            angles[i] = g_clamp(v, n.low, n.high);
        }
        forward(13, 24);
        refresh();
        if (u >= 1) {
            u -= 1;
            opening = false;
            step = 1 - step;
            beginStep();
            if (landing && ++closing >= 2) {
                memcpy(releaseAngles, angles, sizeof(angles));
                settle = 0;
            }
        }
    }
};
