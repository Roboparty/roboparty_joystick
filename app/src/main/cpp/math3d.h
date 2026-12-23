#pragma once
#include <cmath>
#include <cstring>
#include <algorithm>

struct Vec3 {
    double x = 0, y = 0, z = 0;
    Vec3() = default;
    Vec3(double x_, double y_, double z_) : x(x_), y(y_), z(z_) {}
    Vec3 operator+(const Vec3& o) const { return {x + o.x, y + o.y, z + o.z}; }
    Vec3 operator-(const Vec3& o) const { return {x - o.x, y - o.y, z - o.z}; }
    Vec3 operator*(double s) const { return {x * s, y * s, z * s}; }
    Vec3& operator+=(const Vec3& o) { x += o.x; y += o.y; z += o.z; return *this; }
    Vec3& operator-=(const Vec3& o) { x -= o.x; y -= o.y; z -= o.z; return *this; }
    double lengthSq() const { return x * x + y * y + z * z; }
    double length() const { return std::sqrt(lengthSq()); }
    Vec3 normalized() const { double l = length(); return l > 0 ? Vec3{x / l, y / l, z / l} : Vec3{}; }
    void normalize() { double l = length(); if (l > 0) { x /= l; y /= l; z /= l; } }
};

inline Vec3 cross(const Vec3& a, const Vec3& b) {
    return {a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x};
}

struct Quat {
    double x = 0, y = 0, z = 0, w = 1;
    Quat() = default;
    Quat(double x_, double y_, double z_, double w_) : x(x_), y(y_), z(z_), w(w_) {}
    void copy(const Quat& o) { x = o.x; y = o.y; z = o.z; w = o.w; }
    void identity() { x = y = z = 0; w = 1; }
    Quat multiplied(const Quat& o) const {
        return {
            x * o.w + w * o.x + y * o.z - z * o.y,
            y * o.w + w * o.y + z * o.x - x * o.z,
            z * o.w + w * o.z + x * o.y - y * o.x,
            w * o.w - x * o.x - y * o.y - z * o.z
        };
    }
    Quat inverted() const {
        // conjugate (unit quaternions)
        return {-x, -y, -z, w};
    }
    static Quat setFromAxisAngle(const Vec3& axis, double angle) {
        double half = angle * 0.5, s = std::sin(half);
        return {axis.x * s, axis.y * s, axis.z * s, std::cos(half)};
    }
    // Three.js Quaternion.setFromEuler order 'XYZ'
    static Quat fromEulerXYZ(double x, double y, double z) {
        double l = std::cos(x * 0.5), u = std::sin(x * 0.5);
        double c = std::cos(y * 0.5), d = std::sin(y * 0.5);
        double h = std::cos(z * 0.5), p = std::sin(z * 0.5);
        return {
            u * c * h + l * d * p,
            l * d * h - u * c * p,
            l * c * p + u * d * h,
            l * c * h - u * d * p
        };
    }
    // Three.js Quaternion.setFromEuler order 'YXZ'
    static Quat fromEulerYXZ(double x, double y, double z) {
        double l = std::cos(x * 0.5), u = std::sin(x * 0.5);
        double c = std::cos(y * 0.5), d = std::sin(y * 0.5);
        double h = std::cos(z * 0.5), p = std::sin(z * 0.5);
        return {
            u * c * h + l * d * p,
            l * d * h - u * c * p,
            l * c * p - u * d * h,
            l * c * h + u * d * p
        };
    }
    Vec3 apply(const Vec3& v) const {
        double x2 = x + x, y2 = y + y, z2 = z + z;
        double xx = x * x2, xy = x * y2, xz = x * z2;
        double yy = y * y2, yz = y * z2, zz = z * z2;
        double wx = w * x2, wy = w * y2, wz = w * z2;
        return {
            (1 - (yy + zz)) * v.x + (xy - wz) * v.y + (xz + wy) * v.z,
            (xy + wz) * v.x + (1 - (xx + zz)) * v.y + (yz - wx) * v.z,
            (xz - wy) * v.x + (yz + wx) * v.y + (1 - (xx + yy)) * v.z
        };
    }
};

// Column-major 4x4 matrix, same layout as Three.js / OpenGL.
struct Mat4 {
    float e[16] = {1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1};
    static Mat4 identity() { return Mat4(); }
    static Mat4 compose(const Vec3& pos, const Quat& q, double sx = 1, double sy = 1, double sz = 1) {
        Mat4 m;
        double x = q.x, y = q.y, z = q.z, w = q.w;
        double x2 = x + x, y2 = y + y, z2 = z + z;
        double xx = x * x2, xy = x * y2, xz = x * z2;
        double yy = y * y2, yz = y * z2, zz = z * z2;
        double wx = w * x2, wy = w * y2, wz = w * z2;
        m.e[0] = (float)((1 - (yy + zz)) * sx);
        m.e[1] = (float)((xy + wz) * sx);
        m.e[2] = (float)((xz - wy) * sx);
        m.e[3] = 0;
        m.e[4] = (float)((xy - wz) * sy);
        m.e[5] = (float)((1 - (xx + zz)) * sy);
        m.e[6] = (float)((yz + wx) * sy);
        m.e[7] = 0;
        m.e[8] = (float)((xz + wy) * sz);
        m.e[9] = (float)((yz - wx) * sz);
        m.e[10] = (float)((1 - (xx + yy)) * sz);
        m.e[11] = 0;
        m.e[12] = (float)pos.x;
        m.e[13] = (float)pos.y;
        m.e[14] = (float)pos.z;
        m.e[15] = 1;
        return m;
    }
    static Mat4 translation(double x, double y, double z) {
        Mat4 m; m.e[12] = (float)x; m.e[13] = (float)y; m.e[14] = (float)z; return m;
    }
    static Mat4 rotationY(double a) {
        Mat4 m;
        double c = std::cos(a), s = std::sin(a);
        m.e[0] = (float)c; m.e[2] = (float)(-s);
        m.e[8] = (float)s; m.e[10] = (float)c;
        return m;
    }
    static Mat4 rotationZ(double a) {
        Mat4 m;
        double c = std::cos(a), s = std::sin(a);
        m.e[0] = (float)c; m.e[1] = (float)s;
        m.e[4] = (float)(-s); m.e[5] = (float)c;
        return m;
    }
    static Mat4 rotationX(double a) {
        Mat4 m;
        double c = std::cos(a), s = std::sin(a);
        m.e[5] = (float)c; m.e[6] = (float)s;
        m.e[9] = (float)(-s); m.e[10] = (float)c;
        return m;
    }
    Mat4 operator*(const Mat4& o) const {
        Mat4 r;
        const float* a = e; const float* b = o.e;
        for (int col = 0; col < 4; ++col) {
            for (int row = 0; row < 4; ++row) {
                r.e[col * 4 + row] =
                    a[0 * 4 + row] * b[col * 4 + 0] +
                    a[1 * 4 + row] * b[col * 4 + 1] +
                    a[2 * 4 + row] * b[col * 4 + 2] +
                    a[3 * 4 + row] * b[col * 4 + 3];
            }
        }
        return r;
    }
    // Inverse for rigid transform (orthonormal rotation + translation).
    Mat4 rigidInverse() const {
        Mat4 r;
        // transpose rotation
        for (int i = 0; i < 3; ++i)
            for (int j = 0; j < 3; ++j)
                r.e[j * 4 + i] = e[i * 4 + j];
        r.e[3] = r.e[7] = r.e[11] = 0;
        r.e[15] = 1;
        for (int i = 0; i < 3; ++i) {
            float t = 0;
            for (int j = 0; j < 3; ++j) t += r.e[j * 4 + i] * e[12 + j];
            // Note: r.e[col*4 + i]; translation col 3 row i = -R^T * t
            r.e[12 + i] = -t;
        }
        return r;
    }
    static Mat4 perspective(double fovDeg, double aspect, double znear, double zfar, double zoom = 1.0) {
        Mat4 m; std::memset(m.e, 0, sizeof(m.e));
        double f = 1.0 / std::tan(fovDeg * M_PI / 360.0) * zoom;
        m.e[0] = (float)(f / aspect);
        m.e[5] = (float)f;
        m.e[10] = (float)((zfar + znear) / (znear - zfar));
        m.e[11] = -1;
        m.e[14] = (float)(2 * zfar * znear / (znear - zfar));
        return m;
    }
    static Mat4 orthographic(double left, double right, double top, double bottom, double znear, double zfar) {
        Mat4 m; std::memset(m.e, 0, sizeof(m.e));
        m.e[0] = (float)(2.0 / (right - left));
        m.e[5] = (float)(2.0 / (top - bottom));
        m.e[10] = (float)(-2.0 / (zfar - znear));
        m.e[12] = (float)(-(right + left) / (right - left));
        m.e[13] = (float)(-(top + bottom) / (top - bottom));
        m.e[14] = (float)(-(zfar + znear) / (zfar - znear));
        m.e[15] = 1;
        return m;
    }
    // Three.js Matrix4.lookAt(eye, target, up) builds a rotation matrix (camera world orientation)
    static Mat4 lookAtRotation(const Vec3& eye, const Vec3& target, const Vec3& up) {
        Vec3 z = (eye - target).normalized();
        if (z.lengthSq() == 0) z = {0, 0, 1};
        Vec3 x = cross(up, z);
        if (x.lengthSq() == 0) {
            if (std::fabs(up.z) == 1) z.x += 1e-4; else z.z += 1e-4;
            z.normalize();
            x = cross(up, z);
        }
        x.normalize();
        Vec3 y = cross(z, x);
        Mat4 m;
        m.e[0] = (float)x.x; m.e[4] = (float)y.x; m.e[8] = (float)z.x; m.e[12] = (float)eye.x;
        m.e[1] = (float)x.y; m.e[5] = (float)y.y; m.e[9] = (float)z.y; m.e[13] = (float)eye.y;
        m.e[2] = (float)x.z; m.e[6] = (float)y.z; m.e[10] = (float)z.z; m.e[14] = (float)eye.z;
        m.e[3] = 0; m.e[7] = 0; m.e[11] = 0; m.e[15] = 1;
        return m;
    }
};
