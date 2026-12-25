#include <jni.h>
#ifdef RP_DESKTOP
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <memory>
#include <unordered_map>
#else
#include <android/log.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#endif
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <cmath>
#include <cstdint>
#include <string>
#include <vector>
#include <map>
#include <mutex>
#include <condition_variable>
#include <thread>
#include <atomic>
#include <algorithm>
#include <chrono>
#include <time.h>

#include "math3d.h"
#include "gait.h"
#include "thread_util.h"
#include "joint_ring.h"
#include "comm.h"
#include "joint.h"

#ifndef GL_TIME_ELAPSED_EXT
#define GL_TIME_ELAPSED_EXT 0x88BF
#endif
#ifndef GL_GPU_DISJOINT_EXT
#define GL_GPU_DISJOINT_EXT 0x8FBB
#endif
typedef void (GL_APIENTRY *PFN_glGenQueriesEXT)(GLsizei, GLuint*);
typedef void (GL_APIENTRY *PFN_glDeleteQueriesEXT)(GLsizei, const GLuint*);
typedef void (GL_APIENTRY *PFN_glBeginQueryEXT)(GLenum, GLuint);
typedef void (GL_APIENTRY *PFN_glEndQueryEXT)(GLenum);
typedef void (GL_APIENTRY *PFN_glGetQueryObjectuivEXT)(GLuint, GLenum, GLuint*);

#define TAG "Native3D"
#ifdef RP_DESKTOP
#define LOGI(...) do { fprintf(stderr, "[%s] ", TAG); fprintf(stderr, __VA_ARGS__); fprintf(stderr, "\n"); fflush(stderr); } while (0)
#define LOGE(...) do { fprintf(stderr, "[%s] ERROR: ", TAG); fprintf(stderr, __VA_ARGS__); fprintf(stderr, "\n"); fflush(stderr); } while (0)
#else
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)
#endif

#ifdef RP_DESKTOP
// 多窗口共享同一 EGL display（引用计数），每个 Renderer 独立 pbuffer/context，
// 避免某个窗口销毁时 eglTerminate 影响仍在渲染的其他窗口。
static std::recursive_mutex gDesktopEglMu;
static EGLDisplay gDesktopEglDisplay = EGL_NO_DISPLAY;
static int gDesktopEglRefs = 0;
static EGLDisplay acquireDesktopEglDisplay() {
    std::lock_guard<std::recursive_mutex> lk(gDesktopEglMu);
    if (gDesktopEglRefs == 0) {
        EGLDisplay d = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if (d == EGL_NO_DISPLAY) return EGL_NO_DISPLAY;
        if (!eglInitialize(d, nullptr, nullptr)) return EGL_NO_DISPLAY;
        gDesktopEglDisplay = d;
    }
    gDesktopEglRefs++;
    return gDesktopEglDisplay;
}
static void releaseDesktopEglDisplay() {
    std::lock_guard<std::recursive_mutex> lk(gDesktopEglMu);
    if (gDesktopEglRefs > 0) gDesktopEglRefs--;
    if (gDesktopEglRefs == 0 && gDesktopEglDisplay != EGL_NO_DISPLAY) {
        eglTerminate(gDesktopEglDisplay);
        gDesktopEglDisplay = EGL_NO_DISPLAY;
    }
}
#endif

static int64_t nowNs() {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t)ts.tv_sec * 1000000000LL + ts.tv_nsec;
}
static double nowMs() { return nowNs() / 1e6; }

// ---------------------------------------------------------------------------
// Config
// ---------------------------------------------------------------------------
struct Config {
    std::string scene = "t14";      // t14 | home
    std::string mesh = "full";      // full | 80k | 60k | 30k (also 76k alias)
    std::string shadow = "full";    // full | blob | none
    std::string bg = "proc";        // proc | simple | flat | baked
    float scale = 1.0f;             // T14 render scale; for home scale multiplies home resolution if homeRes not explicit
    int homeRes = 1024;             // prototype resolution = 1024 -> 688x1270
    int msaa = 0;                   // 0 | 2 | 4
    int fps = 60;                   // 60 | 30 | 0 (unlimited)
    int shadowSize = 512;
    bool autoDrag = false;
    bool ubo = true;
    bool showFace = true;
    bool route = true;
    bool skinGpu = true;
    bool fxaa = false;
    bool paced = false;
    int renderNice = 5;
    bool joints = false;
    bool bench = false;
    bool controlEnabled = true;
    bool inputEnabled = true;
    int controlHz = 50;
    int inputHz = 200;
    bool comm = true;
    int jointHz = 0;
    int jointDropEvery = 0;
    unsigned long renderCpuMask = 0;
    std::string label = "home";
    std::string raw = "";

    static Config parse(const std::string& s) {
        Config c; c.raw = s;
        size_t pos = 0;
        while (pos < s.size()) {
            size_t end = s.find(';', pos);
            if (end == std::string::npos) end = s.size();
            std::string kv = s.substr(pos, end - pos);
            pos = end + 1;
            size_t eq = kv.find('=');
            if (eq == std::string::npos) continue;
            std::string k = kv.substr(0, eq), v = kv.substr(eq + 1);
            if (k == "scene") c.scene = v;
            else if (k == "mesh") c.mesh = v;
            else if (k == "shadow") c.shadow = v;
            else if (k == "bg") c.bg = v;
            else if (k == "scale") c.scale = std::max(0.2f, std::min(2.0f, (float)atof(v.c_str())));
            else if (k == "homeRes") c.homeRes = std::max(256, std::min(2130, atoi(v.c_str())));
            else if (k == "msaa") c.msaa = atoi(v.c_str());
            else if (k == "fps") c.fps = atoi(v.c_str());
            else if (k == "shadowSize") c.shadowSize = std::max(128, std::min(2048, atoi(v.c_str())));
            else if (k == "autodrag") c.autoDrag = (v == "1" || v == "true");
            else if (k == "ubo") c.ubo = (v != "0" && v != "false");
            else if (k == "face") c.showFace = (v != "0" && v != "false");
            else if (k == "route") c.route = (v != "0" && v != "false");
            else if (k == "skin") c.skinGpu = (v != "cpu");
            else if (k == "fxaa") c.fxaa = (v == "1" || v == "true");
            else if (k == "paced") c.paced = (v == "1" || v == "true");
            else if (k == "renderNice") c.renderNice = atoi(v.c_str());
            else if (k == "joints") c.joints = (v == "1" || v == "true");
            else if (k == "bench") c.bench = (v == "1" || v == "true");
            else if (k == "control") c.controlEnabled = !(v == "0" || v == "false");
            else if (k == "input") c.inputEnabled = !(v == "0" || v == "false");
            else if (k == "controlHz") c.controlHz = std::max(1, atoi(v.c_str()));
            else if (k == "inputHz") c.inputHz = std::max(1, atoi(v.c_str()));
            else if (k == "comm") c.comm = !(v == "0" || v == "false");
            else if (k == "jointHz") c.jointHz = std::max(0, atoi(v.c_str()));
            else if (k == "jointDropEvery") c.jointDropEvery = std::max(0, atoi(v.c_str()));
            else if (k == "renderCpuMask") c.renderCpuMask = strtoul(v.c_str(), nullptr, 0);
            else if (k == "label") c.label = v;
        }
        return c;
    }
    std::string describe() const {
        char b[512];
        snprintf(b, sizeof(b), "scene=%s mesh=%s shadow=%s bg=%s scale=%.2f homeRes=%d msaa=%d fps=%d paced=%d shadowSize=%d autodrag=%d ubo=%d face=%d route=%d skin=%s fxaa=%d renderNice=%d joints=%d bench=%d control=%d controlHz=%d input=%d inputHz=%d comm=%d jointHz=%d jointDropEvery=%d renderCpuMask=0x%lx label=%s",
                 scene.c_str(), mesh.c_str(), shadow.c_str(), bg.c_str(), scale, homeRes, msaa, fps, paced ? 1 : 0, shadowSize,
                 autoDrag ? 1 : 0, ubo ? 1 : 0, showFace ? 1 : 0, route ? 1 : 0, skinGpu ? "gpu" : "cpu",
                 fxaa ? 1 : 0, renderNice, joints ? 1 : 0, bench ? 1 : 0, controlEnabled ? 1 : 0, controlHz,
                 inputEnabled ? 1 : 0, inputHz, comm ? 1 : 0, jointHz, jointDropEvery, renderCpuMask, label.c_str());
        return b;
    }
};

// ---------------------------------------------------------------------------
// GL helpers / shaders
// ---------------------------------------------------------------------------
static GLuint compileShader(GLenum type, const std::string& src, const char* name) {
    GLuint sh = glCreateShader(type);
    const char* s = src.c_str();
    glShaderSource(sh, 1, &s, nullptr);
    glCompileShader(sh);
    GLint ok = 0;
    glGetShaderiv(sh, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char log[4096];
        glGetShaderInfoLog(sh, sizeof(log), nullptr, log);
        LOGE("shader compile failed [%s]: %s\n%s", name, log, src.c_str());
    }
    return sh;
}

static GLuint linkProgram(const std::string& vs, const std::string& fs, const char* name) {
    GLuint v = compileShader(GL_VERTEX_SHADER, vs, name);
    GLuint f = compileShader(GL_FRAGMENT_SHADER, fs, name);
    GLuint p = glCreateProgram();
    glAttachShader(p, v);
    glAttachShader(p, f);
    glLinkProgram(p);
    GLint ok = 0;
    glGetProgramiv(p, GL_LINK_STATUS, &ok);
    if (!ok) {
        char log[4096];
        glGetProgramInfoLog(p, sizeof(log), nullptr, log);
        LOGE("link failed [%s]: %s", name, log);
    }
    glDeleteShader(v);
    glDeleteShader(f);
    return p;
}

static GLint loc(GLuint p, const char* n) { return glGetUniformLocation(p, n); }

static const char* kLightSpace = R"(
vec2 shadowUV(vec3 P){ return 0.5 + (P.xz - P.y * vec2(0.685, -0.278)) / 3.5; }
vec4 softTap(sampler2D tex, vec2 u, float lod){ return textureLod(tex, u, lod); }
)";

// Fullscreen triangle vertex for procedural background (port of prototype backdrop vs).
static const char* kBgVS = R"(#version 300 es
precision highp float;
out vec2 vScreenPos;
out vec3 vRay;
uniform mat4 uView;
uniform mat4 uProj;
void main(){
  vec2 pos = vec2(-1.0, -1.0);
  if (gl_VertexID == 1) pos = vec2(3.0, -1.0);
  else if (gl_VertexID == 2) pos = vec2(-1.0, 3.0);
  vScreenPos = pos;
  vec2 slopes = pos / vec2(uProj[0][0], uProj[1][1]);
  vRay = vec3(slopes, -1.0) * mat3(uView);
  gl_Position = vec4(pos, 1.0, 1.0);
}
)";

static std::string buildBgFS(bool proc, bool simple, bool flat, int shadowMode) {
    // shadowMode: 0 full, 1 blob, 2 none
    std::string s = R"(#version 300 es
precision highp float;
in vec2 vScreenPos;
in vec3 vRay;
uniform sampler2D uNoise;
uniform vec2 uOrigin;
uniform sampler2D uProjected;
uniform vec3 uSolePoints[4];
uniform float uShowShadow;
uniform vec3 uCamPos;
out vec4 fragColor;
)" + std::string(kLightSpace) + R"(
float pool(vec2 v){ return exp(-dot(v,v)); }
float soleShadow(vec2 p, vec3 a, vec3 b){
  vec2 d = b.xz - a.xz;
  float t = clamp(dot(p - a.xz, d) / max(0.0001, dot(d, d)), 0.0, 1.0);
  vec3 closest = mix(a, b, t);
  float h = max(0.0, closest.y), r = length(p - closest.xz);
  float occlusion = 0.22 * exp(-pow(r / (0.082 + 0.30 * h), 2.0) - h * 26.0);
  return occlusion + 0.06 * exp(-pow(r / (0.20 + 0.44 * h), 2.0) - h * 7.0);
}
void main(){
  vec3 dir = normalize(vRay);
  float rim = max(0.0, dot(dir, vec3(0.67, 0.50, -0.55)));
  float bounce = max(0.0, dot(dir, vec3(-0.55, 0.28, 0.78)));
  float soft = pow(rim, 2.0) + 0.58 * bounce * bounce;
  vec3 bg = vec3(5.0, 7.0, 9.0) + vec3(18.0, 19.0, 21.0) * soft;
  float t = uCamPos.y / max(0.001, -vRay.y);
  vec2 p = uCamPos.xz - uOrigin + vRay.xz * t;
  vec2 uv = (uOrigin + p) * 0.001953125;
)";
    if (proc) {
        s += R"(
  float fine = texture(uNoise, uv * 246.0).r - 0.5;
  float mid = texture(uNoise, uv * 87.0).g - 0.5;
  float rough = texture(uNoise, uv * 32.0).b - 0.5;
  float cloud = texture(uNoise, uv * 7.0).a - 0.5;
  float finish = 1.0 + 0.12 * fine + 0.06 * mid + 0.03 * rough + 0.018 * cloud;
)";
    } else if (simple) {
        s += R"(
  float mid = texture(uNoise, uv * 87.0).g - 0.5;
  float finish = 1.0 + 0.08 * mid;
)";
    } else {
        s += R"(
  float finish = 1.0;
)";
    }
    if (flat) {
        // still evaluate floor intersection for base look, but skip all pools/shadow texture work
        s += R"(
  float shade = 0.0;
  float sweep = pool(p / vec2(5.7, 5.0));
  float light = pool((p - vec2(0.70, -0.47)) / vec2(1.83, 1.57));
  vec3 lit = vec3(6.0, 7.0, 8.0) * sweep + vec3(30.0, 31.0, 34.0) * light;
  if (uShowShadow > 0.5) {
    float contact = 0.82 * (soleShadow(p, uSolePoints[0], uSolePoints[1]) + soleShadow(p, uSolePoints[2], uSolePoints[3]));
    shade = 1.0 - (1.0 - min(0.22, contact));
  }
  vec3 floorColor = (bg + lit * finish) * (1.0 - shade) + vec3(8.0, 9.0, 10.0) * shade;
  vec3 color = mix(bg, floorColor, smoothstep(0.001, 0.064, -dir.y));
  float vignette = 1.0 - 0.22 * dot(vScreenPos * vec2(0.92, 0.8), vScreenPos * vec2(0.92, 0.8));
  float dither = fract(52.982 * fract(dot(gl_FragCoord.xy, vec2(0.06711, 0.005837)))) - 0.5;
  fragColor = vec4((color * vignette + 2.6 * dither) / 255.0, 1.0);
}
)";
        return s;
    }
    s += R"(
  float sweep = pool(p / vec2(5.7, 5.0));
  float light = pool((p - vec2(0.70, -0.47)) / vec2(1.83, 1.57));
  float spill = pool((p - vec2(0.33, -0.45)) / vec2(3.35, 2.43));
  vec3 lit = vec3(6.0, 7.0, 8.0) * sweep + vec3(17.0, 18.0, 20.0) * spill + vec3(30.0, 31.0, 34.0) * light;
  float shade = 0.0;
)";
    if (shadowMode == 0) {
        s += R"(
  if (uShowShadow > 0.5 && dot(p, p) < 3.0) {
    vec2 uvS = shadowUV(vec3(p.x, 0.0, p.y));
    vec2 ss = softTap(uProjected, uvS, 3.6).rg;
    float blur = 3.0 + 2.9 * smoothstep(0.04, 0.86, 1.5 * ss.g / max(0.05, ss.r));
    vec2 ds = vec2(exp2(blur) * 0.00072, 0.0);
    float bodyShadow = 0.052 * (softTap(uProjected, uvS, blur).r + softTap(uProjected, uvS + ds, blur).r +
      softTap(uProjected, uvS - ds, blur).r + softTap(uProjected, uvS + ds.yx, blur).r + softTap(uProjected, uvS - ds.yx, blur).r);
    float contact = 0.82 * (soleShadow(p, uSolePoints[0], uSolePoints[1]) + soleShadow(p, uSolePoints[2], uSolePoints[3]));
    float ambient = 0.035 * pool(p / vec2(0.39, 0.31)) + 0.024 * softTap(uProjected, uvS, 5.4).r;
    shade = 1.0 - (1.0 - 0.23 * bodyShadow) * (1.0 - ambient) * (1.0 - min(0.22, contact));
  }
)";
    } else if (shadowMode == 1) {
        s += R"(
  if (uShowShadow > 0.5 && dot(p, p) < 3.0) {
    float contact = 0.82 * (soleShadow(p, uSolePoints[0], uSolePoints[1]) + soleShadow(p, uSolePoints[2], uSolePoints[3]));
    float body = 0.30 * exp(-dot(p / vec2(0.52, 0.40), p / vec2(0.52, 0.40)));
    float ambient = 0.035 * pool(p / vec2(0.39, 0.31));
    shade = 1.0 - (1.0 - body) * (1.0 - ambient) * (1.0 - min(0.22, contact));
  }
)";
    } else {
        s += "  shade = 0.0;\n";
    }
    s += R"(
  vec3 floorColor = (bg + lit * finish) * (1.0 - shade) + vec3(8.0, 9.0, 10.0) * shade;
  vec3 color = mix(bg, floorColor, smoothstep(0.001, 0.064, -dir.y));
  float vignette = 1.0 - 0.22 * dot(vScreenPos * vec2(0.92, 0.8), vScreenPos * vec2(0.92, 0.8));
  float dither = fract(52.982 * fract(dot(gl_FragCoord.xy, vec2(0.06711, 0.005837)))) - 0.5;
  fragColor = vec4((color * vignette + 2.6 * dither) / 255.0, 1.0);
}
)";
    return s;
}

// Baked background draw: sample pre-rendered texture + optional analytic blob/sole shadows.
static const char* kBakedVS = R"(#version 300 es
precision highp float;
out vec2 vUv;
out vec2 vScreenPos;
uniform mat4 uView;
uniform mat4 uProj;
void main(){
  vec2 pos = vec2(-1.0, -1.0);
  if (gl_VertexID == 1) pos = vec2(3.0, -1.0);
  else if (gl_VertexID == 2) pos = vec2(-1.0, 3.0);
  vScreenPos = pos;
  vUv = pos * 0.5 + 0.5;
  gl_Position = vec4(pos, 1.0, 1.0);
})";
static const char* kBakedFS = R"(#version 300 es
precision highp float;
in vec2 vUv;
in vec2 vScreenPos;
uniform sampler2D uBaked;
uniform sampler2D uNoise;
uniform vec2 uOrigin;
uniform vec3 uSolePoints[4];
uniform float uShowShadow;
uniform vec3 uCamPos;
uniform mat4 uView;
uniform mat4 uProj;
uniform int uUseSole;
out vec4 fragColor;
float pool(vec2 v){ return exp(-dot(v,v)); }
float soleShadow(vec2 p, vec3 a, vec3 b){
  vec2 d = b.xz - a.xz;
  float t = clamp(dot(p - a.xz, d) / max(0.0001, dot(d, d)), 0.0, 1.0);
  vec3 closest = mix(a, b, t);
  float h = max(0.0, closest.y), r = length(p - closest.xz);
  float occlusion = 0.22 * exp(-pow(r / (0.082 + 0.30 * h), 2.0) - h * 26.0);
  return occlusion + 0.06 * exp(-pow(r / (0.20 + 0.44 * h), 2.0) - h * 7.0);
}
void main(){
  vec3 col = texture(uBaked, vUv).rgb;
  if (uShowShadow > 0.5 && uUseSole == 1) {
    // approximate world floor position of fragment to place analytic contact shadow
    vec2 slopes = vScreenPos / vec2(uProj[0][0], uProj[1][1]);
    vec3 ray = vec3(slopes, -1.0) * mat3(uView);
    float t = uCamPos.y / max(0.001, -ray.y);
    vec2 p = uCamPos.xz - uOrigin + ray.xz * t;
    float contact = 0.82 * (soleShadow(p, uSolePoints[0], uSolePoints[1]) + soleShadow(p, uSolePoints[2], uSolePoints[3]));
    float body = 0.30 * exp(-dot(p / vec2(0.52, 0.40), p / vec2(0.52, 0.40)) * 10.0);
    float sh = 1.0 - (1.0 - 0.23 * body) * (1.0 - min(0.22, contact));
    col = mix(col, vec3(8.0, 9.0, 10.0) / 255.0, sh);
  }
  fragColor = vec4(col, 1.0);
})";

static std::string buildSkinVS(bool ubo) {
    std::string s = "#version 300 es\nprecision highp float;\n";
    if (ubo) s += "#define USE_UBO 1\n";
    s += R"(
layout(location=0) in vec3 position;
layout(location=1) in vec3 normal;
layout(location=2) in float linkIndex;
layout(location=3) in vec2 surface;
uniform mat4 uModel;
uniform mat4 uView;
uniform mat4 uProj;
uniform vec2 uOrigin;
out vec3 vP;
out vec3 vN;
out vec2 vFinish;
#ifdef USE_UBO
layout(std140) uniform Bones { mat4 links[25]; };
#else
uniform mat4 links[25];
#endif
void main(){
  mat4 part = uModel * links[int(linkIndex + 0.5)];
  vec4 wp = part * vec4(position, 1.0);
  vP = wp.xyz - vec3(uOrigin.x, 0.0, uOrigin.y);
  vN = mat3(part) * normal;
  vFinish = surface;
  gl_Position = uProj * uView * wp;
}
)";
    return s;
}

static std::string buildRobotFS(bool shadowFull) {
    std::string s = "#version 300 es\nprecision highp float;\n";
    if (shadowFull) s += "#define SHADOW_FULL 1\n";
    s += R"(
in vec3 vN;
in vec3 vP;
in vec2 vFinish;
uniform vec3 uCamPos;
uniform vec2 uOrigin;
uniform sampler2D uProjected;
out vec4 fragColor;
)" + std::string(kLightSpace) + R"(
void main(){
  vec3 n = normalize(vN);
  vec3 worldPos = vP + vec3(uOrigin.x, 0.0, uOrigin.y);
  vec3 V = normalize(uCamPos - worldPos);
  vec3 L = normalize(vec3(0.685, 1.0, -0.278));
  vec3 F = normalize(vec3(-0.65, 0.55, 0.89));
  float occ = 0.0;
#ifdef SHADOW_FULL
  vec2 coord = shadowUV(vP);
  for (int i = 0; i < 6; i++) {
    float th = float(i) * 2.39996;
    float mapH = 1.5 * texture(uProjected, coord + vec2(cos(th), sin(th)) * 0.00265).g;
    occ += smoothstep(0.016, 0.063, mapH - vP.y) / 6.0;
  }
#endif
  float key = pow(max(0.0, (dot(n, L) + 0.33) / 1.33), 1.42) * (1.0 - 0.70 * occ);
  float fill = max(0.0, (dot(n, F) + 0.28) / 1.28);
  float sky = 0.5 + 0.5 * n.y;
  float ao = 1.0 - 0.55 * vFinish.x / 255.0;
  float falloff = 0.78 + 0.22 * smoothstep(0.0, 0.32, vP.y);
  float fres = pow(1.0 - max(0.0, dot(n, V)), 3.0);
  float gloss = pow(max(0.0, dot(n, normalize(L + V))), 28.0) * (1.0 - occ);
  gloss += 0.44 * pow(max(0.0, dot(n, normalize(F + V))), 18.0);
  float rim = pow(max(0.0, dot(n, normalize(vec3(-0.92, 0.42, -0.32)))), 6.0);
  float diffuse = 0.30 + 0.60 * (0.65 * key + 0.35 * fill) + 0.166 * sky + 0.075 + 0.096 * max(0.0, dot(n, V));
  vec3 albedo = vFinish.y < 0.5 ? vec3(0.982, 0.987, 1.0) : (vFinish.y < 1.5 ? vec3(0.075, 0.268, 0.87) : vec3(0.083, 0.10, 0.137));
  vec3 light = albedo * diffuse + (0.13 * rim + 0.127 * fres + 0.165 * gloss) * vec3(0.94, 0.967, 1.0);
  light += (1.0 - sky) * 0.046 * (1.0 - occ);
  fragColor = vec4(light * ao * falloff, 1.0);
}
)";
    return s;
}

static std::string buildCasterVS(bool ubo) {
    std::string s = "#version 300 es\nprecision highp float;\n";
    if (ubo) s += "#define USE_UBO 1\n";
    s += R"(
layout(location=0) in vec3 position;
layout(location=2) in float linkIndex;
uniform mat4 uModel;
uniform vec2 uOrigin;
out vec3 vP;
#ifdef USE_UBO
layout(std140) uniform Bones { mat4 links[25]; };
#else
uniform mat4 links[25];
#endif
)" + std::string(kLightSpace) + R"(
void main(){
  mat4 part = uModel * links[int(linkIndex + 0.5)];
  vP = (part * vec4(position, 1.0)).xyz - vec3(uOrigin.x, 0.0, uOrigin.y);
  gl_Position = vec4(shadowUV(vP) * 2.0 - 1.0, 0.98 - vP.y * 1.3, 1.0);
}
)";
    return s;
}
static const char* kCasterFS = R"(#version 300 es
precision highp float;
in vec3 vP;
out vec4 fragColor;
void main(){ fragColor = vec4(1.0, vP.y / 1.5, 0.0, 1.0); }
)";

// Face screen / backing (same shaders as prototype home viewer).
static const char* kPlaneVS = R"(#version 300 es
precision highp float;
layout(location=0) in vec3 position;
uniform mat4 uModel;
uniform mat4 uViewProj;
out vec2 vP;
void main(){ vP = position.xy * 1000.0; gl_Position = uViewProj * uModel * vec4(position, 1.0); }
)";
static const char* kScreenFS = R"(#version 300 es
precision highp float;
in vec2 vP;
out vec4 fragColor;
float box(vec2 pt, vec2 size, float r){ vec2 q = abs(pt) - size + r; return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r; }
void main(){
  float d = box(vP, vec2(68.0, 44.0), 40.0);
  if (d > 0.6) discard;
  float eye = box(vec2(abs(vP.x) - 23.0, vP.y), vec2(7.0, 17.0), 7.0);
  vec3 col = vec3(0.018, 0.022, 0.032) + 0.046 * smoothstep(-28.0, 65.0, vP.y - 0.24 * vP.x);
  col = mix(col, vec3(0.948, 0.96, 0.988), 1.0 - smoothstep(-0.8, 0.8, eye));
  col = mix(col, vec3(0.29, 0.32, 0.36), 1.0 - smoothstep(2.0, 3.0, length(vP - vec2(0.0, 36.0))));
  fragColor = vec4(col, 1.0 - smoothstep(-0.6, 0.6, d));
}
)";
static const char* kBackingFS = R"(#version 300 es
precision highp float;
in vec2 vP;
out vec4 fragColor;
void main(){
  vec2 q = abs(vP) - vec2(27.0, 4.0);
  if (length(max(q, 0.0)) > 43.0) discard;
  fragColor = vec4(vec3(0.785 + 0.0015 * vP.y), 1.0);
}
)";

static const char* kHomeVS = R"(#version 300 es
precision highp float;
layout(location=0) in vec3 position;
layout(location=1) in vec3 normal;
layout(location=3) in vec2 surface;
uniform mat4 uModel;
uniform mat4 uViewProj;
out vec3 vN;
out vec2 vFinish;
out vec3 vPos;
void main(){
  mat3 m = mat3(uModel);
  vN = m * normal;
  vFinish = surface;
  vPos = position;
  gl_Position = uViewProj * uModel * vec4(position, 1.0);
}
)";
static const char* kHomeFS = R"(#version 300 es
precision highp float;
in vec3 vN;
in vec2 vFinish;
in vec3 vPos;
uniform float uMirror;
uniform float uGround;
out vec4 fragColor;
void main(){
  vec3 n = normalize(vN);
  float key = dot(n, normalize(vec3(-0.57, 0.78, 0.82)));
  float fill = dot(n, normalize(vec3(0.92, 0.32, 0.77)));
  float fres = pow(1.0 - max(n.z, 0.0), 3.0);
  float sky = 0.5 + 0.5 * n.y;
  float occ = 1.0 - 0.48 * vFinish.x / 255.0;
  float soft = 0.44 + 0.14 * sky + 0.335 * max(0.0, key) + 0.135 * max(0.0, fill);
  float shine = 0.044 * pow(max(dot(n, normalize(vec3(-0.41, 0.56, 1.0))), 0.0), 21.0)
              + 0.058 * pow(max(dot(n, normalize(vec3(0.62, 0.25, 1.0))), 0.0), 32.0);
  float edge = pow(max(dot(n, normalize(vec3(1.0, 0.48, 0.04))), 0.0), 6.0)
             + pow(max(dot(n, normalize(vec3(-0.86, 0.23, 0.12))), 0.0), 8.0);
  vec3 color = vec3(mix(0.87, 1.0, smoothstep(0.42, 0.90, soft)) * soft + 0.18 * edge + 0.07 * fres + shine);
  if (vFinish.y > 0.5) {
    color = vec3(0.135, 0.337, 0.922) * (soft + 0.03) + vec3(0.56, 0.71, 0.98) * (0.18 * edge + 0.2 * fres + shine * 3.0);
    if (vFinish.y > 1.5) color = vec3(0.105, 0.125, 0.16) * soft + shine;
  }
  color *= occ;
  if (uMirror > 0.5) {
    float fade = 1.0 - smoothstep(0.0, 0.212, vPos.y - uGround);
    float gray = dot(color, vec3(0.2126, 0.7152, 0.0722));
    fragColor = vec4(vec3(gray), 0.16 * fade);
  } else {
    fragColor = vec4(color, 1.0);
  }
}
)";

static const char* kFxaaVS = R"(#version 300 es
precision highp float;
out vec2 vUv;
void main(){
  vec2 pos = vec2(-1.0, -1.0);
  if (gl_VertexID == 1) pos = vec2(3.0, -1.0);
  else if (gl_VertexID == 2) pos = vec2(-1.0, 3.0);
  vUv = pos * 0.5 + 0.5;
  gl_Position = vec4(pos, 0.0, 1.0);
})";
static const char* kFxaaFS = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uTex;
uniform vec2 uTexel;
out vec4 fragColor;
float luma(vec3 c){ return dot(c, vec3(0.299, 0.587, 0.114)); }
void main(){
  vec3 rgbM = texture(uTex, vUv).rgb;
  float lumaM = luma(rgbM);
  float lumaNW = luma(texture(uTex, vUv + vec2(-1.0, -1.0) * uTexel).rgb);
  float lumaNE = luma(texture(uTex, vUv + vec2( 1.0, -1.0) * uTexel).rgb);
  float lumaSW = luma(texture(uTex, vUv + vec2(-1.0,  1.0) * uTexel).rgb);
  float lumaSE = luma(texture(uTex, vUv + vec2( 1.0,  1.0) * uTexel).rgb);
  float lumaMin = min(lumaM, min(min(lumaNW, lumaNE), min(lumaSW, lumaSE)));
  float lumaMax = max(lumaM, max(max(lumaNW, lumaNE), max(lumaSW, lumaSE)));
  vec2 dir;
  dir.x = -((lumaNW + lumaNE) - (lumaSW + lumaSE));
  dir.y =  ((lumaNW + lumaSW) - (lumaNE + lumaSE));
  float dirReduce = max((lumaNW + lumaNE + lumaSW + lumaSE) * 0.03125, 1.0 / 128.0);
  float rcpDirMin = 1.0 / (min(abs(dir.x), abs(dir.y)) + dirReduce);
  dir = clamp(dir * rcpDirMin, vec2(-8.0), vec2(8.0)) * uTexel;
  vec3 rgbA = 0.5 * (texture(uTex, vUv + dir * (1.0 / 3.0 - 0.5)).rgb + texture(uTex, vUv + dir * (2.0 / 3.0 - 0.5)).rgb);
  vec3 rgbB = rgbA * 0.5 + 0.25 * (texture(uTex, vUv + dir * -0.5).rgb + texture(uTex, vUv + dir * 0.5).rgb);
  float lumaB = luma(rgbB);
  fragColor = vec4((lumaB < lumaMin || lumaB > lumaMax) ? rgbA : rgbB, 1.0);
})";

static const char* kHomeFxaaFS = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uTex;
uniform vec2 uTexel;
uniform vec4 uRect;
out vec4 fragColor;
float luma(vec3 c){ return dot(c, vec3(0.299, 0.587, 0.114)); }
void main(){
  vec2 fc = gl_FragCoord.xy;
  vec2 rectMin = uRect.xy;
  vec2 rectMax = uRect.xy + uRect.zw;
  if (fc.x < rectMin.x || fc.y < rectMin.y || fc.x > rectMax.x || fc.y > rectMax.y) {
    fragColor = vec4(0.0392157, 0.054902, 0.0862745, 1.0);
    return;
  }
  vec2 uv = (fc - rectMin) / uRect.zw;
  vec3 rgbM = texture(uTex, uv).rgb;
  float lumaM = luma(rgbM);
  float lumaNW = luma(texture(uTex, uv + vec2(-1.0, -1.0) * uTexel).rgb);
  float lumaNE = luma(texture(uTex, uv + vec2( 1.0, -1.0) * uTexel).rgb);
  float lumaSW = luma(texture(uTex, uv + vec2(-1.0,  1.0) * uTexel).rgb);
  float lumaSE = luma(texture(uTex, uv + vec2( 1.0,  1.0) * uTexel).rgb);
  float lumaMin = min(lumaM, min(min(lumaNW, lumaNE), min(lumaSW, lumaSE)));
  float lumaMax = max(lumaM, max(max(lumaNW, lumaNE), max(lumaSW, lumaSE)));
  vec2 dir;
  dir.x = -((lumaNW + lumaNE) - (lumaSW + lumaSE));
  dir.y =  ((lumaNW + lumaSW) - (lumaNE + lumaSE));
  float dirReduce = max((lumaNW + lumaNE + lumaSW + lumaSE) * 0.03125, 1.0 / 128.0);
  float rcpDirMin = 1.0 / (min(abs(dir.x), abs(dir.y)) + dirReduce);
  dir = clamp(dir * rcpDirMin, vec2(-8.0), vec2(8.0)) * uTexel;
  vec3 rgbA = 0.5 * (texture(uTex, uv + dir * (1.0 / 3.0 - 0.5)).rgb + texture(uTex, uv + dir * (2.0 / 3.0 - 0.5)).rgb);
  vec3 rgbB = rgbA * 0.5 + 0.25 * (texture(uTex, uv + dir * -0.5).rgb + texture(uTex, uv + dir * 0.5).rgb);
  float lumaB = luma(rgbB);
  fragColor = vec4((lumaB < lumaMin || lumaB > lumaMax) ? rgbA : rgbB, 1.0);
})";

static const char* kFloorShadowVS = R"(#version 300 es
precision highp float;
layout(location=0) in vec2 position;
uniform mat4 uProj;
uniform vec2 uCenter;
uniform vec2 uSize;
out vec2 vUv;
void main(){
  vUv = position;
  vec2 world = uCenter + position * uSize;
  gl_Position = uProj * vec4(world, 0.0, 1.0);
}
)";
static const char* kFloorShadowFS = R"(#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;
void main(){
  float r = length(vUv);
  float a = 0.62 * smoothstep(1.0, 0.0, r) * smoothstep(1.0, 0.35, r);
  fragColor = vec4(0.0, 0.0, 0.0, a);
}
)";

static const char* kRouteVS = R"(#version 300 es
precision highp float;
layout(location=0) in vec3 position;
uniform mat4 uModel;
uniform mat4 uViewProj;
out float vTravel;
void main(){ vTravel = -position.z; gl_Position = uViewProj * uModel * vec4(position, 1.0); }
)";
static const char* kRouteFS = R"(#version 300 es
precision highp float;
in float vTravel;
uniform float uAlpha;
out vec4 fragColor;
void main(){
  float fade = smoothstep(0.31, 0.8, vTravel) * (1.0 - smoothstep(1.6, 3.65, vTravel));
  fragColor = vec4(vec3(0.50, 0.69, 0.9), uAlpha * fade);
}
)";

// ---------------------------------------------------------------------------
// Assets / mesh
// ---------------------------------------------------------------------------
struct GpuVertex {
    float px, py, pz;
    int8_t nx, ny, nz;
    uint8_t link;
    uint8_t sx, sy;
    uint8_t pad[2];
};
static_assert(sizeof(GpuVertex) == 20, "vtx");

struct Mesh {
    uint32_t vertexCount = 0, indexCount = 0, indexStride = 4;
    float amin = 0, amax = 0, minC = 0, maxC = 0;
    std::vector<GpuVertex> cpuVerts;
    std::vector<uint32_t> cpuIndices;
    std::vector<float> positions; // xyz for possible CPU skinning / reflection test
    GLuint vao = 0, vbo = 0, ibo = 0;
    GLuint reflVao = 0, reflIbo = 0;
    uint32_t reflIndexCount = 0;
    uint32_t reflIndexStride = 4;

    bool parse(const std::vector<uint8_t>& data) {
        if (data.size() < 32) return false;
        const uint8_t* p = data.data();
        uint32_t magic, vc, ic, is;
        float a0, a1, c0, c1;
        memcpy(&magic, p, 4); memcpy(&vc, p + 4, 4); memcpy(&ic, p + 8, 4); memcpy(&is, p + 12, 4);
        memcpy(&a0, p + 16, 4); memcpy(&a1, p + 20, 4); memcpy(&c0, p + 24, 4); memcpy(&c1, p + 28, 4);
        if (magic != 0x334d5052u) return false;
        vertexCount = vc; indexCount = ic; indexStride = is;
        amin = a0; amax = a1; minC = c0; maxC = c1;
        size_t need = 32 + (size_t)vc * 20 + (size_t)ic * is;
        if (data.size() < need) return false;
        cpuVerts.resize(vc);
        memcpy(cpuVerts.data(), p + 32, (size_t)vc * 20);
        positions.resize((size_t)vc * 3);
        for (uint32_t i = 0; i < vc; ++i) {
            positions[i * 3 + 0] = cpuVerts[i].px;
            positions[i * 3 + 1] = cpuVerts[i].py;
            positions[i * 3 + 2] = cpuVerts[i].pz;
        }
        cpuIndices.resize(ic);
        const uint8_t* ip = p + 32 + (size_t)vc * 20;
        if (is == 2) {
            const uint16_t* i16 = (const uint16_t*)ip;
            for (uint32_t i = 0; i < ic; ++i) cpuIndices[i] = i16[i];
        } else {
            memcpy(cpuIndices.data(), ip, (size_t)ic * 4);
        }
        return true;
    }

    void upload() {
        glGenVertexArrays(1, &vao);
        glGenBuffers(1, &vbo);
        glGenBuffers(1, &ibo);
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, (GLsizeiptr)(cpuVerts.size() * sizeof(GpuVertex)), cpuVerts.data(), GL_STATIC_DRAW);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 3, GL_FLOAT, GL_FALSE, 20, (void*)0);
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 3, GL_BYTE, GL_TRUE, 20, (void*)12);
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(2, 1, GL_UNSIGNED_BYTE, GL_FALSE, 20, (void*)15);
        glEnableVertexAttribArray(3);
        glVertexAttribPointer(3, 2, GL_UNSIGNED_BYTE, GL_FALSE, 20, (void*)16);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo);
        if (indexStride == 2) {
            std::vector<uint16_t> i16(indexCount);
            for (uint32_t i = 0; i < indexCount; ++i) i16[i] = (uint16_t)cpuIndices[i];
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, (GLsizeiptr)(i16.size() * 2), i16.data(), GL_STATIC_DRAW);
        } else {
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, (GLsizeiptr)(cpuIndices.size() * 4), cpuIndices.data(), GL_STATIC_DRAW);
        }
        glBindVertexArray(0);

        // Foot reflection subset for HOME viewer: y < minC + 0.30 (matches prototype).
        std::vector<uint32_t> footIdx;
        footIdx.reserve(indexCount / 3);
        for (uint32_t i = 0; i + 2 < indexCount; i += 3) {
            uint32_t i0 = cpuIndices[i];
            if (cpuVerts[i0].py < minC + 0.30f) {
                footIdx.push_back(cpuIndices[i]);
                footIdx.push_back(cpuIndices[i + 1]);
                footIdx.push_back(cpuIndices[i + 2]);
            }
        }
        reflIndexCount = (uint32_t)footIdx.size();
        glGenVertexArrays(1, &reflVao);
        glGenBuffers(1, &reflIbo);
        glBindVertexArray(reflVao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 3, GL_FLOAT, GL_FALSE, 20, (void*)0);
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 3, GL_BYTE, GL_TRUE, 20, (void*)12);
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(2, 1, GL_UNSIGNED_BYTE, GL_FALSE, 20, (void*)15);
        glEnableVertexAttribArray(3);
        glVertexAttribPointer(3, 2, GL_UNSIGNED_BYTE, GL_FALSE, 20, (void*)16);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, reflIbo);
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, (GLsizeiptr)(footIdx.size() * 4), footIdx.data(), GL_STATIC_DRAW);
        glBindVertexArray(0);
    }
};

#ifdef RP_DESKTOP
static std::vector<uint8_t> readAssetDesktop(const std::string& dir, const std::string& name) {
    std::string path = dir + "/" + name;
    FILE* f = fopen(path.c_str(), "rb");
    if (!f) { LOGE("asset open failed: %s", path.c_str()); return {}; }
    fseek(f, 0, SEEK_END);
    long len = ftell(f);
    fseek(f, 0, SEEK_SET);
    if (len <= 0) { fclose(f); LOGE("asset empty: %s", path.c_str()); return {}; }
    std::vector<uint8_t> buf((size_t)len);
    size_t r = fread(buf.data(), 1, (size_t)len, f);
    fclose(f);
    if ((long)r != len) { LOGE("asset read failed: %s", path.c_str()); return {}; }
    return buf;
}
#else
static std::vector<uint8_t> readAsset(AAssetManager* mgr, const std::string& name) {
    AAsset* a = AAssetManager_open(mgr, name.c_str(), AASSET_MODE_BUFFER);
    if (!a) { LOGE("asset open failed: %s", name.c_str()); return {}; }
    off_t len = AAsset_getLength(a);
    std::vector<uint8_t> buf(len);
    int r = AAsset_read(a, buf.data(), len);
    AAsset_close(a);
    if (r != len) { LOGE("asset read failed: %s", name.c_str()); return {}; }
    return buf;
}
#endif

// ---------------------------------------------------------------------------
// Offscreen target helpers
// ---------------------------------------------------------------------------
struct Fbo {
    GLuint fbo = 0, color = 0, depth = 0, colorTex = 0;
    int w = 0, h = 0, samples = 0;
    bool valid() const { return fbo != 0; }
};

static Fbo createFbo(int w, int h, int samples, bool useTex = false) {
    Fbo f; f.w = w; f.h = h; f.samples = samples;
    glGenFramebuffers(1, &f.fbo);
    glBindFramebuffer(GL_FRAMEBUFFER, f.fbo);
    if (useTex && samples == 0) {
        glGenTextures(1, &f.colorTex);
        glBindTexture(GL_TEXTURE_2D, f.colorTex);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, f.colorTex, 0);
    } else {
        glGenRenderbuffers(1, &f.color);
        glBindRenderbuffer(GL_RENDERBUFFER, f.color);
        if (samples > 0)
            glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, GL_RGBA8, w, h);
        else
            glRenderbufferStorage(GL_RENDERBUFFER, GL_RGBA8, w, h);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, f.color);
    }
    glGenRenderbuffers(1, &f.depth);
    glBindRenderbuffer(GL_RENDERBUFFER, f.depth);
    if (samples > 0)
        glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, GL_DEPTH_COMPONENT24, w, h);
    else
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, w, h);
    glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, f.depth);
    GLenum st = glCheckFramebufferStatus(GL_FRAMEBUFFER);
    if (st != GL_FRAMEBUFFER_COMPLETE) LOGE("FBO incomplete %x (%dx%d s=%d)", st, w, h, samples);
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    return f;
}
// ---------------------------------------------------------------------------
// Stats
// ---------------------------------------------------------------------------
static std::atomic<uint32_t> gPresentCounter{0};
static std::atomic<int> gGpuLoadPct{-1};

struct BurstSummary {
    int frames = 0;
    double fps = 0, avgMs = 0, p99Ms = 0, maxMs = 0, durationMs = 0;
    int over33 = 0;
};

static double percentile(const std::vector<double>& v, double p) {
    if (v.empty()) return 0;
    size_t i = (size_t)std::min<long long>((long long)v.size() - 1, (long long)std::floor((v.size() - 1) * p));
    return v[i];
}

static std::vector<double> sortedCopy(std::vector<double> v) { std::sort(v.begin(), v.end()); return v; }
static double avgOf(const std::vector<double>& v) {
    if (v.empty()) return 0;
    double s = 0; for (double x : v) s += x; return s / v.size();
}
struct Summary {
    int n = 0; double avgMs = 0, p50 = 0, p90 = 0, p95 = 0, p99 = 0, max = 0, fpsByInt = 0;
    int gt33 = 0, gt25 = 0, gt20 = 0;
};
static Summary summarize(const std::vector<double>& raw) {
    Summary s; s.n = (int)raw.size();
    if (raw.empty()) return s;
    std::vector<double> v = sortedCopy(raw);
    s.avgMs = avgOf(raw);
    s.fpsByInt = s.avgMs > 0 ? 1000.0 / s.avgMs : 0;
    s.p50 = percentile(v, 0.5); s.p90 = percentile(v, 0.9); s.p95 = percentile(v, 0.95);
    s.p99 = percentile(v, 0.99); s.max = v.back();
    for (double x : raw) { if (x > 33.333) s.gt33++; if (x > 25) s.gt25++; if (x > 20) s.gt20++; }
    return s;
}

struct Stats {
    std::mutex mu;
    uint32_t totalFrames = 0;
    int64_t firstFrameNs = 0, lastFrameNs = 0;
    double lastIntervalMs = 0;
    double lastGaitMs = 0;
    double lastDisplayIntervalMs = 0;
    double lastCpuMs = 0;
    int burstFrames = 0;
    int64_t burstFirstNs = 0, burstLastNs = 0;
    double burstIntervals[1024];
    int burstIntervalCount = 0;

    // sampling (load test windows)
    bool active = false;
    int64_t startNs = 0;
    int64_t lastPresentNs = 0, lastDisplayNs = 0;
    int sampleFrames = 0, displayFrames = 0;
    int64_t pendingInputEventNs = 0;
    std::string label;
    std::vector<double> frameMs, displayFrameMs, gaitMs, cpuMs, inputLatMs;

    void reset() {
        std::lock_guard<std::mutex> g(mu);
        totalFrames = 0; firstFrameNs = 0; lastFrameNs = 0; lastIntervalMs = 0; lastGaitMs = 0;
        lastDisplayIntervalMs = 0; lastCpuMs = 0;
        burstFrames = 0; burstFirstNs = 0; burstLastNs = 0; burstIntervalCount = 0;
    }
    void startSampling(const std::string& lbl) {
        std::lock_guard<std::mutex> g(mu);
        active = true; startNs = nowNs(); lastPresentNs = 0; lastDisplayNs = 0;
        frameMs.clear(); displayFrameMs.clear(); gaitMs.clear(); cpuMs.clear(); inputLatMs.clear();
        pendingInputEventNs = 0; label = lbl; sampleFrames = 0; displayFrames = 0;
    }
    void recordPresent(int64_t presentNs) {
        gPresentCounter.fetch_add(1, std::memory_order_relaxed);
        std::lock_guard<std::mutex> g(mu);
        if (totalFrames == 0) firstFrameNs = presentNs;
        if (lastFrameNs != 0) lastIntervalMs = (presentNs - lastFrameNs) / 1e6;
        lastFrameNs = presentNs;
        totalFrames++;
        if (burstFrames == 0) burstFirstNs = presentNs;
        if (burstLastNs != 0 && burstIntervalCount < 1024)
            burstIntervals[burstIntervalCount++] = (presentNs - burstLastNs) / 1e6;
        burstLastNs = presentNs;
        burstFrames++;
        if (active) {
            sampleFrames++;
            if (lastPresentNs != 0) frameMs.push_back((presentNs - lastPresentNs) / 1e6);
            lastPresentNs = presentNs;
            if (pendingInputEventNs > 0) {
                inputLatMs.push_back((presentNs - pendingInputEventNs) / 1e6);
                pendingInputEventNs = 0;
            }
        }
    }
    void recordDisplayPresent(int64_t presentNs) {
        std::lock_guard<std::mutex> g(mu);
        bool hadPrev = lastDisplayNs != 0;
        if (hadPrev) lastDisplayIntervalMs = (presentNs - lastDisplayNs) / 1e6;
        lastDisplayNs = presentNs;
        if (!active) return;
        displayFrames++;
        if (hadPrev) displayFrameMs.push_back(lastDisplayIntervalMs);
    }
    void recordGait(double ms) {
        std::lock_guard<std::mutex> g(mu);
        lastGaitMs = ms;
        if (active) gaitMs.push_back(ms);
    }
    void recordCpu(double ms) {
        std::lock_guard<std::mutex> g(mu);
        lastCpuMs = ms;
        if (active) cpuMs.push_back(ms);
    }
    void setInputEvent(int64_t ns) {
        std::lock_guard<std::mutex> g(mu);
        if (active && ns > 0) pendingInputEventNs = ns;
    }

    BurstSummary summarizeBurstLocked() const {
        BurstSummary out;
        out.frames = burstFrames;
        if (burstFrames <= 0) return out;
        out.durationMs = (burstLastNs - burstFirstNs) / 1e6;
        if (burstIntervalCount > 0) {
            std::vector<double> v(burstIntervals, burstIntervals + burstIntervalCount);
            double sum = 0, maxV = 0;
            for (double x : v) {
                sum += x;
                if (x > maxV) maxV = x;
                if (x > 33.333) out.over33++;
            }
            out.avgMs = sum / v.size();
            out.fps = out.avgMs > 0 ? 1000.0 / out.avgMs : 0;
            std::sort(v.begin(), v.end());
            out.p99Ms = percentile(v, 0.99);
            out.maxMs = maxV;
        } else if (out.durationMs > 0) {
            out.fps = (burstFrames - 1) * 1000.0 / out.durationMs;
        }
        return out;
    }
    BurstSummary takeBurst() {
        std::lock_guard<std::mutex> g(mu);
        BurstSummary out = summarizeBurstLocked();
        burstFrames = 0; burstFirstNs = 0; burstLastNs = 0; burstIntervalCount = 0;
        return out;
    }
    BurstSummary peekBurst() {
        std::lock_guard<std::mutex> g(mu);
        return summarizeBurstLocked();
    }
    void snapshot(uint32_t& framesOut, double& lastIntervalMsOut, double& lastGaitMsOut,
                  double& lastDisplayMsOut, double& lastCpuMsOut, BurstSummary& burstOut) {
        std::lock_guard<std::mutex> g(mu);
        framesOut = totalFrames;
        lastIntervalMsOut = lastIntervalMs;
        lastGaitMsOut = lastGaitMs;
        lastDisplayMsOut = lastDisplayIntervalMs;
        lastCpuMsOut = lastCpuMs;
        burstOut = summarizeBurstLocked();
    }
    struct SampleResult {
        int frames = 0, displayFrames = 0;
        double wallMs = 0, fpsWall = 0;
        Summary frame, display, gait, cpu, inputLat;
        std::string label;
    };
    SampleResult takeSample(bool keepActive) {
        std::lock_guard<std::mutex> g(mu);
        SampleResult r;
        int64_t stopNs = nowNs();
        r.frames = sampleFrames; r.displayFrames = displayFrames;
        r.wallMs = (stopNs - startNs) / 1e6;
        r.fpsWall = r.wallMs > 0 ? sampleFrames * 1000.0 / r.wallMs : 0;
        r.frame = summarize(frameMs);
        r.display = summarize(displayFrameMs);
        r.gait = summarize(gaitMs);
        r.cpu = summarize(cpuMs);
        r.inputLat = summarize(inputLatMs);
        r.label = label;
        frameMs.clear(); displayFrameMs.clear(); gaitMs.clear(); cpuMs.clear(); inputLatMs.clear();
        sampleFrames = 0; displayFrames = 0; pendingInputEventNs = 0;
        active = keepActive;
        startNs = keepActive ? nowNs() : 0;
        lastPresentNs = 0; lastDisplayNs = 0;
        return r;
    }
};

// 200Hz input sampling + 50Hz control loop + simulated loopback uplink (hidden load test).
struct ControlLoop {
    struct InputSample { int64_t timeNs = 0; float x = 0, y = 0, yaw = 0; uint32_t seq = 0; };
    std::mutex inputMu;
    InputSample latestInput;
    std::mutex statMu;
    bool sampling = false;
    bool hasPrevCtrl = false, hasPrevInput = false;
    int64_t prevCtrlWake = 0, prevInputWake = 0;
    std::vector<double> ctrlIntervals;
    std::vector<double> ctrlLateness;
    std::vector<double> inputIntervals;
    std::vector<double> inputToPacket;
    int missed1 = 0, missed2 = 0, over20 = 0, consec = 0, consecMax = 0;
    int inputMissed2 = 0;
    uint32_t controlSeq = 0;
    uint32_t inputSeq = 0;
    CommUdp comm;
    bool commEnabled = false;
    bool inputEnabled = true;
    bool controlEnabled = true;
    int controlHz = 50;
    int inputHz = 200;
    std::thread inputTh, ctrlTh;
    std::atomic<bool> running{false};
    std::atomic<double> liveCtrlIntervalMs{0};
    std::atomic<double> liveCtrlLateMs{0};
    std::atomic<double> liveInputIntervalMs{0};
    std::atomic<double> liveInputToPacketMs{0};

    void startThread(bool enableControl, bool enableInput, bool enableComm,
                     int ctrlHz = 50, int inHz = 200) {
        controlEnabled = enableControl;
        inputEnabled = enableInput;
        commEnabled = enableComm;
        controlHz = ctrlHz > 0 ? ctrlHz : 50;
        inputHz = inHz > 0 ? inHz : 200;
        if (!controlEnabled && !inputEnabled) return;
        running = true;
        if (commEnabled && controlEnabled) comm.start();
        if (inputEnabled) inputTh = std::thread([this]() { inputLoop(); });
        if (controlEnabled) ctrlTh = std::thread([this]() { ctrlLoop(); });
    }
    void stopThread() {
        running = false;
        if (inputTh.joinable()) inputTh.join();
        if (ctrlTh.joinable()) ctrlTh.join();
        if (commEnabled) comm.stop();
    }

    void inputLoop() {
        setThreadNice("input200", 0);
        int64_t periodNs = 1000000000LL / std::max(1, inputHz);
        int64_t nextNs = monoNs();
        while (running.load()) {
            nextNs += periodNs;
            struct timespec ts;
            ts.tv_sec = nextNs / 1000000000LL;
            ts.tv_nsec = nextNs % 1000000000LL;
            clock_nanosleep(CLOCK_MONOTONIC, TIMER_ABSTIME, &ts, nullptr);
            int64_t wake = monoNs();
            double sec = wake / 1e9;
            float x = 0.18f + 0.002f * (float)std::sin(sec * 1.7);
            float y = 0.72f + 0.002f * (float)std::sin(sec * 1.3);
            float yaw = -1.0f;
            {
                std::lock_guard<std::mutex> g(inputMu);
                latestInput.timeNs = wake;
                latestInput.x = x; latestInput.y = y; latestInput.yaw = yaw;
                latestInput.seq = ++inputSeq;
            }
            std::lock_guard<std::mutex> g(statMu);
            if (sampling) {
                if (hasPrevInput) {
                    double iv = (wake - prevInputWake) / 1e6;
                    inputIntervals.push_back(iv);
                    liveInputIntervalMs.store(iv);
                    if (iv > 7.0) inputMissed2++;
                }
                prevInputWake = wake;
                hasPrevInput = true;
            }
        }
    }

    void ctrlLoop() {
        setThreadNice("ctrl50", 0);
        int64_t periodNs = 1000000000LL / std::max(1, controlHz);
        int64_t nextNs = monoNs();
        while (running.load()) {
            nextNs += periodNs;
            struct timespec ts;
            ts.tv_sec = nextNs / 1000000000LL;
            ts.tv_nsec = nextNs % 1000000000LL;
            clock_nanosleep(CLOCK_MONOTONIC, TIMER_ABSTIME, &ts, nullptr);
            int64_t deadline = nextNs;
            int64_t wake = monoNs();
            InputSample in;
            {
                std::lock_guard<std::mutex> g(inputMu);
                in = latestInput;
            }
            int64_t packetTime = monoNs();
            double inpLat = in.timeNs > 0 ? (packetTime - in.timeNs) / 1e6 : 0.0;
            busyMicros(150);
            int64_t pktTs = monoNs();
            if (commEnabled) comm.sendControl(controlSeq++, pktTs, in.x, in.y, in.yaw);
            double latenessMs = (wake - deadline) / 1e6;
            double intervalMs = hasPrevCtrl ? (wake - prevCtrlWake) / 1e6 : 0.0;
            liveCtrlLateMs.store(latenessMs);
            if (intervalMs > 0) liveCtrlIntervalMs.store(intervalMs);
            if (inpLat > 0) liveInputToPacketMs.store(inpLat);
            std::lock_guard<std::mutex> g(statMu);
            if (sampling) {
                if (latenessMs > 1.0) missed1++;
                if (latenessMs > 2.0) missed2++;
                if (hasPrevCtrl) {
                    ctrlIntervals.push_back(intervalMs);
                    ctrlLateness.push_back(latenessMs);
                    if (intervalMs > 20.5) over20++;
                    if (inpLat > 0) inputToPacket.push_back(inpLat);
                }
                if (latenessMs > 1.0) { consec++; if (consec > consecMax) consecMax = consec; } else consec = 0;
                prevCtrlWake = wake;
                hasPrevCtrl = true;
            }
        }
    }

    void start() {
        {
            std::lock_guard<std::mutex> g(statMu);
            sampling = true;
            hasPrevCtrl = hasPrevInput = false;
            prevCtrlWake = prevInputWake = 0;
            ctrlIntervals.clear(); ctrlLateness.clear(); inputIntervals.clear(); inputToPacket.clear();
            missed1 = missed2 = over20 = consec = consecMax = inputMissed2 = 0;
            controlSeq = 0;
        }
        if (commEnabled) comm.resetSampling();
    }

    void snapshotAndContinue(bool keepActive) {
        std::vector<double> ci, cl, ii, ip;
        int m1, m2, o20, cmax, im2;
        {
            std::lock_guard<std::mutex> g(statMu);
            sampling = keepActive;
            ci = ctrlIntervals; cl = ctrlLateness; ii = inputIntervals; ip = inputToPacket;
            m1 = missed1; m2 = missed2; o20 = over20; cmax = consecMax; im2 = inputMissed2;
            ctrlIntervals.clear(); ctrlLateness.clear(); inputIntervals.clear(); inputToPacket.clear();
        }
        Summary s = summarize(ci);
        Summary cs = summarize(cl);
        Summary is = summarize(ii);
        Summary ps = summarize(ip);
        CommStatsSnapshot cm;
        if (commEnabled) cm = comm.snapshotAndStop();
        LOGI("CTRL {\"n\":%d,\"avgMs\":%.3f,\"avgHz\":%.2f,\"p50\":%.3f,\"p90\":%.3f,\"p95\":%.3f,\"p99\":%.3f,\"max\":%.3f,\"lateP50\":%.3f,\"lateP95\":%.3f,\"lateP99\":%.3f,\"missedDeadline1ms\":%d,\"missedDeadline2ms\":%d,\"over20_5\":%d,\"consecutiveMax\":%d,\"inputN\":%d,\"inputAvgMs\":%.3f,\"inputP95\":%.3f,\"inputP99\":%.3f,\"inputMax\":%.3f,\"inputMissed2ms\":%d,\"inputToPacketN\":%d,\"inputToPacketP50\":%.3f,\"inputToPacketP95\":%.3f,\"inputToPacketP99\":%.3f,\"commEnabled\":%d,\"commTx\":%u,\"commRx\":%u,\"commLoss\":%u,\"commBad\":%u,\"commFail\":%u,\"commRttAvgMs\":%.3f,\"commRttP95Ms\":%.3f,\"commRttP99Ms\":%.3f,\"commDecodeAvgUs\":%.3f,\"commDecodeP99Us\":%.3f}",
             s.n, s.avgMs, s.avgMs > 0 ? 1000.0 / s.avgMs : 0, s.p50, s.p90, percentile(sortedCopy(ci), 0.95), s.p99, s.max,
             cs.p50, percentile(sortedCopy(cl), 0.95), cs.p99, m1, m2, o20, cmax,
             is.n, is.avgMs, percentile(sortedCopy(ii), 0.95), is.p99, is.max, im2,
             ps.n, ps.p50, percentile(sortedCopy(ip), 0.95), ps.p99,
             commEnabled ? 1 : 0, cm.tx, cm.rx, cm.loss, cm.bad, cm.fail, cm.rttAvgMs, cm.rttP95Ms, cm.rttP99Ms,
             cm.decodeAvgUs, cm.decodeP99Us);
        if (keepActive) start();
    }
};

// ---------------------------------------------------------------------------
// Renderer
// ---------------------------------------------------------------------------
static std::atomic<int> gStageStatus{0}; // 0 starting, 1 ready, 2 failed, 3 stopped
static std::mutex gStageErrorMu;
static std::string gStageError;

static void setStageStatus(int status, const char* error) {
    if (error && error[0]) {
        std::lock_guard<std::mutex> g(gStageErrorMu);
        gStageError = error;
    }
    if (status >= 0) gStageStatus.store(status, std::memory_order_release);
}
static int stageStatus() { return gStageStatus.load(std::memory_order_acquire); }
static std::string stageError() {
    std::lock_guard<std::mutex> g(gStageErrorMu);
    return gStageError;
}
class Renderer {
public:
    Config cfg;
#ifdef RP_DESKTOP
    std::string desktopAssetDir;
    int desktopWidth = 0, desktopHeight = 0;
    bool desktopDisplayAcquired = false;
    std::atomic<int> desktopStatus{0};
    std::mutex desktopErrorMu;
    std::string desktopError;
    std::mutex desktopFrameMu;
    std::vector<uint8_t> desktopFramePixels;
    std::atomic<uint64_t> desktopFrameSeq{0};
    int desktopFrameW = 0, desktopFrameH = 0;
#else
    AAssetManager* assetMgr = nullptr;
    ANativeWindow* window = nullptr;
#endif
    Stats stats;
    ControlLoop ctrl;
    JointStream joint;
    JointRing jointRing;
    std::atomic<int> sceneState{0};
    // 控制页连续输入（与原型 STATE.move.x/y、STATE.yaw 同语义：x 右正、y 前正、yaw 右转正）
    std::atomic<float> controlDriveX{0.0f};
    std::atomic<float> controlDriveY{0.0f};
    std::atomic<float> controlDriveYaw{0.0f};
    bool sceneDirty = true;
    std::atomic<bool> benchSampling{false};

    int screenW = 0, screenH = 0;

    EGLDisplay eglDisplay = EGL_NO_DISPLAY;
    EGLContext eglContext = EGL_NO_CONTEXT;
    EGLSurface eglSurface = EGL_NO_SURFACE;
    EGLConfig eglConfig = nullptr;
    bool tsEnabled = false;
    PFNEGLGETNEXTFRAMEIDANDROIDPROC pGetNextFrameId = nullptr;
    PFNEGLGETFRAMETIMESTAMPSANDROIDPROC pGetFrameTimestamps = nullptr;
    struct PendingTs { EGLuint64KHR id; int64_t swapNs; };
    std::vector<PendingTs> pendingTs;

    // Optional GPU timer query fallback (used on MTK/Mali where kgsl sysfs is unavailable)
    bool gpuQueryEnabled = false;
    PFN_glGenQueriesEXT pGenQueriesEXT = nullptr;
    PFN_glDeleteQueriesEXT pDeleteQueriesEXT = nullptr;
    PFN_glBeginQueryEXT pBeginQueryEXT = nullptr;
    PFN_glEndQueryEXT pEndQueryEXT = nullptr;
    PFN_glGetQueryObjectuivEXT pGetQueryObjectuivEXT = nullptr;
    GLuint gpuQueries[2] = {0, 0};
    bool gpuPending[2] = {false, false};
    double gpuIntervalMs[2] = {16.667, 16.667};
    int gpuNextSlot = 0;
    int gpuActiveSlot = -1;
    double gpuSmoothPct = 0.0;
    bool hasGpuSmooth = false;

    GLuint noiseTex = 0;
    GLuint shadowFbo = 0, shadowTex = 0;
    int shadowSize = 512;

    // T14 GL objects
    GLuint bgProg = 0, bakeProg = 0, bakedProg = 0;
    GLuint robotProg = 0, casterProg = 0, screenProg = 0, backingProg = 0, routeProg = 0;
    GLuint emptyVao = 0;
    GLuint boneUbo = 0;
    GLuint bakedTex = 0, bakedFbo = 0;
    int bakedW = 1024, bakedH = 576;
    GLuint screenVao = 0, screenVbo = 0, backingVao = 0, backingVbo = 0;
    GLuint routeVao = 0, routeVbo = 0;
    std::vector<float> routeVerts;

    // Home GL objects
    GLuint homeProg = 0, floorShadowProg = 0, fxaaProg = 0, homeFxaaProg = 0;
    GLuint floorShadowVao = 0, floorShadowVbo = 0;

    Mesh mesh;
    Gait gait;

    // render target
    Fbo msaaFbo, resolveFbo, sceneFbo; // sceneFbo used for msaa==0&&scale<1 or home single target
    bool renderToDefault = false;

    std::atomic<bool> running{false};
    std::atomic<bool> paused{false};
    std::thread renderThread;
    std::mutex vsyncMu;
    std::condition_variable vsyncCv;
    uint64_t vsyncTicks = 0;
    std::mutex viewMu;
    std::condition_variable viewCv;
    double homeYaw = -0.46, homePitch = 0.038, homeZoom = 1.0, homePan = 0.0;
    uint64_t viewGen = 0;
    bool homeDirty = true;

    Pose pose;
    double lastFrameTime = 0;
    int lastPresentFrame = 0;

#ifdef RP_DESKTOP
    Renderer(int width, int height, const Config& c)
        : cfg(c), desktopWidth(width), desktopHeight(height) {}
#else
    Renderer(ANativeWindow* w, AAssetManager* am, const Config& c) : cfg(c), assetMgr(am), window(w) {}
#endif
    ~Renderer() { stop(); }

    void reportStatus(int status, const char* error) {
#ifdef RP_DESKTOP
        if (error && error[0]) {
            std::lock_guard<std::mutex> g(desktopErrorMu);
            desktopError = error;
        }
        if (status >= 0) desktopStatus.store(status, std::memory_order_release);
#else
        setStageStatus(status, error);
#endif
    }
    int currentStatus() const {
#ifdef RP_DESKTOP
        return desktopStatus.load(std::memory_order_acquire);
#else
        return stageStatus();
#endif
    }
#ifdef RP_DESKTOP
    std::string currentError() {
        std::lock_guard<std::mutex> g(desktopErrorMu);
        return desktopError;
    }
#endif

    void start() {
        running = true;
        if (cfg.bench) {
            ctrl.startThread(cfg.controlEnabled, cfg.inputEnabled, cfg.comm, cfg.controlHz, cfg.inputHz);
            if (cfg.jointHz > 0) joint.start(cfg.jointHz, cfg.jointDropEvery);
        }
        renderThread = std::thread([this]() { threadMain(); });
    }
    void notifyVsync() {
        { std::lock_guard<std::mutex> g(vsyncMu); vsyncTicks++; }
        vsyncCv.notify_all();
    }
    void setSceneState(int state) {
        sceneState.store(state, std::memory_order_relaxed);
        {
            std::lock_guard<std::mutex> g(viewMu);
            sceneDirty = true;
        }
        viewCv.notify_all();
    }
    void setControlDrive(float x, float y, float yaw) {
        controlDriveX.store(x, std::memory_order_relaxed);
        controlDriveY.store(y, std::memory_order_relaxed);
        controlDriveYaw.store(yaw, std::memory_order_relaxed);
    }
    void stop() {
        running.exchange(false);
        { std::lock_guard<std::mutex> g(viewMu); viewCv.notify_all(); }
        { std::lock_guard<std::mutex> g(vsyncMu); vsyncCv.notify_all(); }
        if (renderThread.joinable()) renderThread.join();
        if (cfg.bench) {
            ctrl.stopThread();
            joint.stop();
        }
#ifndef RP_DESKTOP
        if (window) { ANativeWindow_release(window); window = nullptr; }
#endif
    }

    void logSnapshot(bool keepActive) {
        Stats::SampleResult sr = stats.takeSample(keepActive);
        LOGI("STATS {\"label\":\"%s\",\"scene\":\"%s\",\"frames\":%d,\"intervals\":%d,\"wallMs\":%.1f,\"fpsByWall\":%.2f,\"fpsByInterval\":%.2f,\"avgMs\":%.3f,\"p50\":%.3f,\"p90\":%.3f,\"p99\":%.3f,\"max\":%.3f,\"over20\":%d,\"over25\":%d,\"over33\":%d,\"displayN\":%d,\"displayFps\":%.2f,\"displayAvgMs\":%.3f,\"displayP50\":%.3f,\"displayP90\":%.3f,\"displayP95\":%.3f,\"displayP99\":%.3f,\"displayMax\":%.3f,\"displayOver33\":%d,\"gaitAvgMs\":%.4f,\"gaitP99\":%.4f,\"cpuAvgMs\":%.3f,\"cpuP99\":%.3f,\"inputLatN\":%d,\"inputLatP50\":%.2f,\"inputLatP90\":%.2f,\"config\":\"%s\"}",
             sr.label.c_str(), cfg.scene.c_str(), sr.frames, sr.frame.n, sr.wallMs, sr.fpsWall, sr.frame.fpsByInt,
             sr.frame.avgMs, sr.frame.p50, sr.frame.p90, sr.frame.p99, sr.frame.max, sr.frame.gt20, sr.frame.gt25, sr.frame.gt33,
             sr.display.n, sr.display.fpsByInt, sr.display.avgMs, sr.display.p50, sr.display.p90,
             sr.display.p95, sr.display.p99, sr.display.max, sr.display.gt33,
             sr.gait.avgMs, sr.gait.p99, sr.cpu.avgMs, sr.cpu.p99, sr.inputLat.n, sr.inputLat.p50, sr.inputLat.p90,
             cfg.describe().c_str());
        if (cfg.bench && cfg.jointHz > 0) {
            JointStats js = joint.snapshotAndStop();
            LOGI("JOINT {\"hz\":%.0f,\"rx\":%u,\"rxFps\":%.2f,\"seqGaps\":%u,\"outOfOrder\":%u,\"expired\":%u,\"bad\":%u,\"rxLatAvgMs\":%.3f,\"rxLatP95Ms\":%.3f,\"rxLatP99Ms\":%.3f,\"decodeAvgUs\":%.3f,\"decodeP99Us\":%.3f,\"renderAvgUs\":%.3f,\"renderP99Us\":%.3f}",
                 js.hz, js.rxFrames, js.rxWallMs > 0 ? js.rxFrames * 1000.0 / js.rxWallMs : 0, js.seqGaps, js.outOfOrder, js.expired, js.bad,
                 js.rxLatAvgMs, js.rxLatP95Ms, js.rxLatP99Ms, js.decodeAvgUs, js.decodeP99Us, js.renderAvgUs, js.renderP99Us);
            if (keepActive) joint.resetSampling();
        }
        if (cfg.bench) ctrl.snapshotAndContinue(keepActive);
        benchSampling.store(keepActive);
    }

    void command(const std::string& c) {
        if (c == "start") {
            stats.takeBurst();
            stats.startSampling(cfg.label.empty() ? cfg.scene : cfg.label);
            if (cfg.bench) ctrl.start();
            if (cfg.bench && cfg.jointHz > 0) joint.resetSampling();
            benchSampling.store(true);
            LOGI("START %s", cfg.describe().c_str());
        } else if (c == "stop") {
            logSnapshot(false);
        } else if (c == "snapshot") {
            logSnapshot(benchSampling.load());
        } else if (c == "pause") {
            paused.store(true);
            LOGI("CMD pause");
        } else if (c == "resume") {
            paused.store(false);
            stats.takeBurst();
            LOGI("CMD resume");
        } else if (c == "reset") {
            LOGI("CMD reset");
        } else {
            LOGI("CMD unknown %s", c.c_str());
        }
    }

    void homeSetView(double yaw, double pitch, double zoom, double pan, int64_t eventNs) {
        (void)eventNs;
        {
            std::lock_guard<std::mutex> g(viewMu);
            homeYaw = yaw; homePitch = pitch; homeZoom = zoom; homePan = pan;
            viewGen++;
            homeDirty = true;
        }
        viewCv.notify_all();
    }
    void resetHomeView() {
        homeSetView(-0.46, 0.038, 1.0, 0.0, 0);
    }
    void pushJoints(const float* offsets, int64_t tsNs, uint32_t seq) {
        jointRing.push(offsets, tsNs, seq);
    }

    // ---------------- EGL ----------------
    bool initEGL() {
#ifdef RP_DESKTOP
        std::lock_guard<std::recursive_mutex> eglLock(gDesktopEglMu);
        eglBindAPI(EGL_OPENGL_ES_API);
        eglDisplay = acquireDesktopEglDisplay();
        if (eglDisplay == EGL_NO_DISPLAY) { LOGE("no EGL display"); return false; }
        desktopDisplayAcquired = true;
#else
        eglDisplay = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if (eglDisplay == EGL_NO_DISPLAY) { LOGE("no EGL display"); return false; }
        if (!eglInitialize(eglDisplay, nullptr, nullptr)) { LOGE("eglInitialize failed"); return false; }
#endif
        EGLint attrs[] = {
            EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
#ifdef RP_DESKTOP
            EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
#else
            EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
#endif
            EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 0,
            EGL_DEPTH_SIZE, 24, EGL_STENCIL_SIZE, 0,
            EGL_SAMPLE_BUFFERS, 0, EGL_SAMPLES, 0,
            EGL_NONE
        };
        EGLint num = 0;
        if (!eglChooseConfig(eglDisplay, attrs, &eglConfig, 1, &num) || num < 1) {
            LOGE("eglChooseConfig (alpha0) failed, retrying alpha8");
            attrs[11] = 8; // value of EGL_ALPHA_SIZE
            if (!eglChooseConfig(eglDisplay, attrs, &eglConfig, 1, &num) || num < 1) {
                LOGE("eglChooseConfig failed"); return false;
            }
        }
        EGLint r = 0, g = 0, b = 0, a = 0, d = 0, sb = 0, ss = 0;
        eglGetConfigAttrib(eglDisplay, eglConfig, EGL_RED_SIZE, &r);
        eglGetConfigAttrib(eglDisplay, eglConfig, EGL_GREEN_SIZE, &g);
        eglGetConfigAttrib(eglDisplay, eglConfig, EGL_BLUE_SIZE, &b);
        eglGetConfigAttrib(eglDisplay, eglConfig, EGL_ALPHA_SIZE, &a);
        eglGetConfigAttrib(eglDisplay, eglConfig, EGL_DEPTH_SIZE, &d);
        eglGetConfigAttrib(eglDisplay, eglConfig, EGL_SAMPLE_BUFFERS, &sb);
        eglGetConfigAttrib(eglDisplay, eglConfig, EGL_SAMPLES, &ss);
        LOGI("EGLCONFIG rgba=%d%d%d%d depth=%d sampleBuffers=%d samples=%d", r, g, b, a, d, sb, ss);

        EGLint ctxAttrs[] = { EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE };
        eglContext = eglCreateContext(eglDisplay, eglConfig, EGL_NO_CONTEXT, ctxAttrs);
        if (eglContext == EGL_NO_CONTEXT) { LOGE("eglCreateContext failed"); cleanupEGL(); return false; }
#ifdef RP_DESKTOP
        EGLint pbAttrs[] = {
            EGL_WIDTH, desktopWidth > 0 ? desktopWidth : 640,
            EGL_HEIGHT, desktopHeight > 0 ? desktopHeight : 360,
            EGL_NONE
        };
        eglSurface = eglCreatePbufferSurface(eglDisplay, eglConfig, pbAttrs);
        if (eglSurface == EGL_NO_SURFACE) { LOGE("eglCreatePbufferSurface failed 0x%x", eglGetError()); cleanupEGL(); return false; }
#else
        eglSurface = eglCreateWindowSurface(eglDisplay, eglConfig, window, nullptr);
        if (eglSurface == EGL_NO_SURFACE) { LOGE("eglCreateWindowSurface failed"); return false; }
#endif
        if (!eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) { LOGE("eglMakeCurrent failed 0x%x", eglGetError()); cleanupEGL(); return false; }
        EGLint interval = (cfg.fps == 0) ? 0 : 1;
        eglSwapInterval(eglDisplay, interval);
#ifdef RP_DESKTOP
        screenW = desktopWidth > 0 ? desktopWidth : 640;
        screenH = desktopHeight > 0 ? desktopHeight : 360;
#else
        screenW = ANativeWindow_getWidth(window);
        screenH = ANativeWindow_getHeight(window);
#endif
        LOGI("GLINFO vendor=%s renderer=%s version=%s", glGetString(GL_VENDOR), glGetString(GL_RENDERER), glGetString(GL_VERSION));
        LOGI("GLINFO sl=%s surface=%dx%d swapInterval=%d", glGetString(GL_SHADING_LANGUAGE_VERSION), screenW, screenH, interval);
        const char* ext = (const char*)glGetString(GL_EXTENSIONS);
        LOGI("GLEXT timerQuery=%d disjoint=%d", ext && strstr(ext, "timer_query") ? 1 : 0, ext && strstr(ext, "disjoint_timer") ? 1 : 0);
#ifndef RP_DESKTOP
        const char* eglExt = eglQueryString(eglDisplay, EGL_EXTENSIONS);
        LOGI("EGLEXT %s", eglExt ? eglExt : "(null)");
        if (eglExt && strstr(eglExt, "EGL_ANDROID_get_frame_timestamps")) {
            pGetNextFrameId = (PFNEGLGETNEXTFRAMEIDANDROIDPROC)eglGetProcAddress("eglGetNextFrameIdANDROID");
            pGetFrameTimestamps = (PFNEGLGETFRAMETIMESTAMPSANDROIDPROC)eglGetProcAddress("eglGetFrameTimestampsANDROID");
            EGLBoolean ok = eglSurfaceAttrib(eglDisplay, eglSurface, EGL_TIMESTAMPS_ANDROID, EGL_TRUE);
            LOGI("FRAMETS procs=%d,%d enable=%d err=0x%x", pGetNextFrameId != nullptr, pGetFrameTimestamps != nullptr, ok, eglGetError());
            tsEnabled = (pGetNextFrameId && pGetFrameTimestamps);
        }
#endif
        return true;
    }

    void cleanupEGL() {
#ifdef RP_DESKTOP
        std::lock_guard<std::recursive_mutex> eglLock(gDesktopEglMu);
        if (eglDisplay != EGL_NO_DISPLAY) {
            eglMakeCurrent(eglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            if (eglSurface != EGL_NO_SURFACE) eglDestroySurface(eglDisplay, eglSurface);
            if (eglContext != EGL_NO_CONTEXT) eglDestroyContext(eglDisplay, eglContext);
            if (desktopDisplayAcquired) {
                desktopDisplayAcquired = false;
                releaseDesktopEglDisplay();
            }
        }
        eglDisplay = EGL_NO_DISPLAY; eglContext = EGL_NO_CONTEXT; eglSurface = EGL_NO_SURFACE;
#else
        if (eglDisplay != EGL_NO_DISPLAY) {
            eglMakeCurrent(eglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            if (eglSurface != EGL_NO_SURFACE) eglDestroySurface(eglDisplay, eglSurface);
            if (eglContext != EGL_NO_CONTEXT) eglDestroyContext(eglDisplay, eglContext);
            eglTerminate(eglDisplay);
        }
        eglDisplay = EGL_NO_DISPLAY; eglContext = EGL_NO_CONTEXT; eglSurface = EGL_NO_SURFACE;
#endif
    }

    void beginFrameTs() {
        if (!tsEnabled) return;
        EGLuint64KHR id = 0;
        if (pGetNextFrameId(eglDisplay, eglSurface, &id)) {
            pendingTs.push_back({id, nowNs()});
            if (pendingTs.size() > 240) pendingTs.erase(pendingTs.begin());
        }
    }
    void pollFrameTs() {
        if (!tsEnabled || pendingTs.empty()) return;
        int64_t now = nowNs();
        EGLint attr = EGL_DISPLAY_PRESENT_TIME_ANDROID;
        for (auto it = pendingTs.begin(); it != pendingTs.end(); ) {
            EGLnsecsANDROID val = 0;
            EGLBoolean ok = pGetFrameTimestamps(eglDisplay, eglSurface, it->id, 1, &attr, &val);
            if (ok && val >= 0) {
                stats.recordDisplayPresent((int64_t)val);
                it = pendingTs.erase(it);
            } else if (now - it->swapNs > 2000000000LL) {
                it = pendingTs.erase(it);
            } else {
                ++it;
            }
        }
    }

    void makeNoiseTexture() {
        const int N = 512;
        std::vector<uint8_t> grain(N * N * 4);
        uint32_t seed = 1721;
        for (size_t i = 0; i < grain.size(); ++i) {
            seed = seed * 1664525u + 1013904223u;
            grain[i] = (uint8_t)(seed >> 24);
        }
        glGenTextures(1, &noiseTex);
        glBindTexture(GL_TEXTURE_2D, noiseTex);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, N, N, 0, GL_RGBA, GL_UNSIGNED_BYTE, grain.data());
        glGenerateMipmap(GL_TEXTURE_2D);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    }

    void makeShadowTarget() {
        shadowSize = cfg.shadowSize;
        glGenTextures(1, &shadowTex);
        glBindTexture(GL_TEXTURE_2D, shadowTex);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RG8, shadowSize, shadowSize, 0, GL_RG, GL_UNSIGNED_BYTE, nullptr);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glGenFramebuffers(1, &shadowFbo);
        glBindFramebuffer(GL_FRAMEBUFFER, shadowFbo);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, shadowTex, 0);
        GLenum st = glCheckFramebufferStatus(GL_FRAMEBUFFER);
        if (st != GL_FRAMEBUFFER_COMPLETE) LOGE("shadow FBO incomplete %x", st);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
    }

    void makeQuad(GLuint& vao, GLuint& vbo, float hx, float hy) {
        float v[] = { -hx, -hy, 0, hx, -hy, 0, hx, hy, 0, -hx, -hy, 0, hx, hy, 0, -hx, hy, 0 };
        glGenVertexArrays(1, &vao);
        glGenBuffers(1, &vbo);
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, sizeof(v), v, GL_STATIC_DRAW);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 3, GL_FLOAT, GL_FALSE, 12, (void*)0);
        glBindVertexArray(0);
    }

    void makeRoute() {
        routeVerts.resize(26 * 4 * 3);
        glGenVertexArrays(1, &routeVao);
        glGenBuffers(1, &routeVbo);
        glBindVertexArray(routeVao);
        glBindBuffer(GL_ARRAY_BUFFER, routeVbo);
        glBufferData(GL_ARRAY_BUFFER, (GLsizeiptr)(routeVerts.size() * 4), nullptr, GL_DYNAMIC_DRAW);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 3, GL_FLOAT, GL_FALSE, 12, (void*)0);
        std::vector<uint32_t> idx;
        idx.reserve(150);
        for (int grp = 0; grp < 3; ++grp) {
            for (int i = 0; i < 25; ++i) {
                int j = grp;
                uint32_t a = (uint32_t)(i * 4 + j);
                idx.push_back(a); idx.push_back(a + 1); idx.push_back(a + 4);
                idx.push_back(a + 1); idx.push_back(a + 5); idx.push_back(a + 4);
            }
        }
        GLuint ibo;
        glGenBuffers(1, &ibo);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo);
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, (GLsizeiptr)(idx.size() * 4), idx.data(), GL_STATIC_DRAW);
        // store ibo? draw via binding to vao; leak tiny; keep in routeIbo
        routeIbo = ibo;
        glBindVertexArray(0);
    }
    GLuint routeIbo = 0;

    void setupUbo(GLuint prog) {
        if (!cfg.ubo) return;
        GLuint bi = glGetUniformBlockIndex(prog, "Bones");
        if (bi != GL_INVALID_INDEX) glUniformBlockBinding(prog, bi, 0);
    }

    bool initGL() {
        // mesh
        std::string meshName = cfg.mesh;
        if (meshName == "76k") meshName = "80k";
        std::string meshFile = "mesh_" + meshName + ".bin";
#ifdef RP_DESKTOP
        auto mb = readAssetDesktop(desktopAssetDir, meshFile);
#else
        auto mb = readAsset(assetMgr, meshFile);
#endif
        if (mb.empty() || !mesh.parse(mb)) { LOGE("mesh parse failed %s", meshFile.c_str()); return false; }
        mesh.upload();

#ifdef RP_DESKTOP
        auto gb = readAssetDesktop(desktopAssetDir, "gait.bin");
#else
        auto gb = readAsset(assetMgr, "gait.bin");
#endif
        if (gb.empty() || !gait.load(gb, mesh.amin, mesh.amax)) { LOGE("gait load failed"); return false; }

        makeNoiseTexture();
        makeShadowTarget();
        glGenVertexArrays(1, &emptyVao);
        makeQuad(screenVao, screenVbo, 0.072f, 0.050f);
        makeQuad(backingVao, backingVbo, 0.071f, 0.0485f);
        makeRoute();

        int shadowMode = cfg.shadow == "full" ? 0 : (cfg.shadow == "blob" ? 1 : 2);
        bool proc = cfg.bg == "proc" || cfg.bg == "baked";
        bool simple = cfg.bg == "simple";
        bool flat = cfg.bg == "flat";
        if (cfg.bg != "baked") {
            bgProg = linkProgram(kBgVS, buildBgFS(proc, simple, flat, shadowMode), "bg");
        } else {
            bakeProg = linkProgram(kBgVS, buildBgFS(true, false, false, 2), "bakeBg");
            bakedProg = linkProgram(kBakedVS, kBakedFS, "bakedBg");
            // baked texture target
            glGenTextures(1, &bakedTex);
            glBindTexture(GL_TEXTURE_2D, bakedTex);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, bakedW, bakedH, 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            glGenFramebuffers(1, &bakedFbo);
            glBindFramebuffer(GL_FRAMEBUFFER, bakedFbo);
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, bakedTex, 0);
            glBindFramebuffer(GL_FRAMEBUFFER, 0);
        }

        std::string robotVS = buildSkinVS(cfg.ubo);
        robotProg = linkProgram(robotVS, buildRobotFS(cfg.shadow == "full"), "robot");
        casterProg = linkProgram(buildCasterVS(cfg.ubo), kCasterFS, "caster");
        screenProg = linkProgram(kPlaneVS, kScreenFS, "screen");
        backingProg = linkProgram(kPlaneVS, kBackingFS, "backing");
        routeProg = linkProgram(kRouteVS, kRouteFS, "route");
        homeProg = linkProgram(kHomeVS, kHomeFS, "home");
        floorShadowProg = linkProgram(kFloorShadowVS, kFloorShadowFS, "floorShadow");
        fxaaProg = linkProgram(kFxaaVS, kFxaaFS, "fxaa");
        homeFxaaProg = linkProgram(kFxaaVS, kHomeFxaaFS, "homeFxaa");

        if (cfg.ubo) {
            for (GLuint p : {robotProg, casterProg}) setupUbo(p);
            glGenBuffers(1, &boneUbo);
            glBindBuffer(GL_UNIFORM_BUFFER, boneUbo);
            glBufferData(GL_UNIFORM_BUFFER, 25 * 16 * sizeof(float), nullptr, GL_DYNAMIC_DRAW);
            glBindBufferBase(GL_UNIFORM_BUFFER, 0, boneUbo);
            glBindBuffer(GL_UNIFORM_BUFFER, 0);
        }

        // create targets
        if (cfg.scene == "t14") {
            int rw = std::max(1, (int)std::lround(screenW * cfg.scale));
            int rh = std::max(1, (int)std::lround(screenH * cfg.scale));
            int ms = (cfg.msaa == 2 || cfg.msaa == 4) ? cfg.msaa : 0;
            if (ms == 0 && rw == screenW && rh == screenH && !cfg.fxaa) {
                renderToDefault = true;
            } else {
                if (ms > 0) {
                    msaaFbo = createFbo(rw, rh, ms, false);
                    resolveFbo = createFbo(rw, rh, 0, cfg.fxaa);
                } else {
                    sceneFbo = createFbo(rw, rh, 0, cfg.fxaa);
                }
            }
            LOGI("TARGET t14 render=%dx%d msaa=%d fxaa=%d default=%d", rw, rh, ms, cfg.fxaa ? 1 : 0, renderToDefault ? 1 : 0);
        } else {
            // home: prototype canvas resolution = homeRes; ww=resolution*w/h, hh=resolution*1.24
            double h = mesh.amax - mesh.amin;
            double w = h * 1.5 * 530.0 / 1183.0;
            int res = (int)std::lround(cfg.homeRes * cfg.scale);
            int hw = std::max(1, (int)std::lround(res * (w / h)));
            int hh = std::max(1, (int)std::lround(res * 1.24));
            int ms = (cfg.msaa == 2 || cfg.msaa == 4) ? cfg.msaa : 0;
            if (ms > 0) {
                msaaFbo = createFbo(hw, hh, ms, false);
                resolveFbo = createFbo(hw, hh, 0, cfg.fxaa);
            } else {
                sceneFbo = createFbo(hw, hh, 0, cfg.fxaa);
            }
            LOGI("TARGET home render=%dx%d res=%d msaa=%d fxaa=%d", hw, hh, res, ms, cfg.fxaa ? 1 : 0);
        }
        if (cfg.bg == "baked") bakeBackground();
        glEnable(GL_DEPTH_TEST);
        glDepthFunc(GL_LEQUAL);
        glClearDepthf(1.0f);
        // Enable GPU timer queries only when the sysfs GPU busy counter is unavailable.
        bool sysfsGpuReadable = false;
        { FILE* tf = fopen("/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage", "r"); if (tf) { sysfsGpuReadable = true; fclose(tf); } }
        const char* glext = (const char*)glGetString(GL_EXTENSIONS);
        if (!sysfsGpuReadable && glext && strstr(glext, "GL_EXT_disjoint_timer_query")) {
            pGenQueriesEXT = (PFN_glGenQueriesEXT)eglGetProcAddress("glGenQueriesEXT");
            pDeleteQueriesEXT = (PFN_glDeleteQueriesEXT)eglGetProcAddress("glDeleteQueriesEXT");
            pBeginQueryEXT = (PFN_glBeginQueryEXT)eglGetProcAddress("glBeginQueryEXT");
            pEndQueryEXT = (PFN_glEndQueryEXT)eglGetProcAddress("glEndQueryEXT");
            pGetQueryObjectuivEXT = (PFN_glGetQueryObjectuivEXT)eglGetProcAddress("glGetQueryObjectuivEXT");
            if (pGenQueriesEXT && pBeginQueryEXT && pEndQueryEXT && pGetQueryObjectuivEXT) {
                pGenQueriesEXT(2, gpuQueries);
                gpuQueryEnabled = true;
            }
        }
        LOGI("GPULOAD sysfs=%d timerQuery=%d", sysfsGpuReadable ? 1 : 0, gpuQueryEnabled ? 1 : 0);
        LOGI("INITGL ok mesh=%u/%u gait=%d", mesh.vertexCount, mesh.indexCount, 1);
        return true;
    }

    void bakeBackground() {
        // Render procedural background once with camera corresponding to initial T14 pose (pose 0, heading 0).
        glBindFramebuffer(GL_FRAMEBUFFER, bakedFbo);
        glViewport(0, 0, bakedW, bakedH);
        glDisable(GL_DEPTH_TEST);
        glUseProgram(bakeProg);
        double fov = 38.0, aspect = (double)bakedW / bakedH;
        Vec3 eye = {0.0, 0.732 + 3.52 * std::sin(0.118), 3.52 * std::cos(0.118)};
        Vec3 target = {0.0, 0.732, 0.0};
        Mat4 viewM = Mat4::lookAtRotation(eye, target, {0, 1, 0}).rigidInverse();
        Mat4 projM = Mat4::perspective(fov, aspect, 0.025, 65.0, 1.0);
        glUniformMatrix4fv(loc(bakeProg, "uView"), 1, GL_FALSE, viewM.e);
        glUniformMatrix4fv(loc(bakeProg, "uProj"), 1, GL_FALSE, projM.e);
        glUniform3f(loc(bakeProg, "uCamPos"), (float)eye.x, (float)eye.y, (float)eye.z);
        glUniform2f(loc(bakeProg, "uOrigin"), 0, 0);
        glUniform1f(loc(bakeProg, "uShowShadow"), 0);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, noiseTex);
        glUniform1i(loc(bakeProg, "uNoise"), 0);
        glBindVertexArray(emptyVao);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        glBindVertexArray(0);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glEnable(GL_DEPTH_TEST);
    }

    // ---------------- T14 draw ----------------
    Mat4 cameraViewMatrix(const Vec3& eye, const Vec3& target) {
        return Mat4::lookAtRotation(eye, target, {0, 1, 0}).rigidInverse();
    }

    void drawBackgroundT14(const Mat4& viewM, const Mat4& projM, const Vec3& camPos, const Vec3& look) {
        (void)look;
        if (cfg.bg == "baked") {
            glDisable(GL_DEPTH_TEST);
            glUseProgram(bakedProg);
            glUniformMatrix4fv(loc(bakedProg, "uView"), 1, GL_FALSE, viewM.e);
            glUniformMatrix4fv(loc(bakedProg, "uProj"), 1, GL_FALSE, projM.e);
            glUniform3f(loc(bakedProg, "uCamPos"), (float)camPos.x, (float)camPos.y, (float)camPos.z);
            glUniform2f(loc(bakedProg, "uOrigin"), (float)pose.x, (float)pose.z);
            glUniform1f(loc(bakedProg, "uShowShadow"), cfg.shadow == "none" ? 0.0f : 1.0f);
            glUniform1i(loc(bakedProg, "uUseSole"), cfg.shadow == "blob" ? 1 : 0);
            float sp[12];
            for (int i = 0; i < 4; ++i) {
                int fi = i / 2, j = i % 2;
                Vec3 pt = (j ? gait.feet[fi].toe : gait.feet[fi].heel);
                // rotate local into world: base * robot (Ry(heading) * Ry(PI))
                Vec3 p = pt;
                double a = pose.heading + M_PI;
                double c = std::cos(a), s = std::sin(a);
                double rx = c * p.x + s * p.z, rz = -s * p.x + c * p.z;
                sp[i * 3 + 0] = (float)(pose.x + rx - pose.x);
                sp[i * 3 + 1] = (float)p.y;
                sp[i * 3 + 2] = (float)(pose.z + rz - pose.z);
            }
            glUniform3fv(loc(bakedProg, "uSolePoints"), 4, sp);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, bakedTex);
            glUniform1i(loc(bakedProg, "uBaked"), 0);
            glActiveTexture(GL_TEXTURE1);
            glBindTexture(GL_TEXTURE_2D, noiseTex);
            glUniform1i(loc(bakedProg, "uNoise"), 1);
            glBindVertexArray(emptyVao);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            glBindVertexArray(0);
            glEnable(GL_DEPTH_TEST);
            return;
        }
        glDisable(GL_DEPTH_TEST);
        glUseProgram(bgProg);
        glUniformMatrix4fv(loc(bgProg, "uView"), 1, GL_FALSE, viewM.e);
        glUniformMatrix4fv(loc(bgProg, "uProj"), 1, GL_FALSE, projM.e);
        glUniform3f(loc(bgProg, "uCamPos"), (float)camPos.x, (float)camPos.y, (float)camPos.z);
        glUniform2f(loc(bgProg, "uOrigin"), (float)pose.x, (float)pose.z);
        glUniform1f(loc(bgProg, "uShowShadow"), cfg.shadow == "none" ? 0.0f : 1.0f);
        float sp[12];
        // sole points relative to origin, in base/world axes (prototype applies robot.matrixWorld then subtracts x,z)
        for (int i = 0; i < 4; ++i) {
            int fi = i / 2, j = i % 2;
            Vec3 pt = (j ? gait.feet[fi].toe : gait.feet[fi].heel);
            double a = pose.heading + M_PI;
            double c = std::cos(a), s = std::sin(a);
            double rx = c * pt.x + s * pt.z, rz = -s * pt.x + c * pt.z;
            sp[i * 3 + 0] = (float)rx;
            sp[i * 3 + 1] = (float)pt.y;
            sp[i * 3 + 2] = (float)rz;
        }
        glUniform3fv(loc(bgProg, "uSolePoints"), 4, sp);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, noiseTex);
        glUniform1i(loc(bgProg, "uNoise"), 0);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, shadowTex);
        glUniform1i(loc(bgProg, "uProjected"), 1);
        glBindVertexArray(emptyVao);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        glBindVertexArray(0);
        glEnable(GL_DEPTH_TEST);
    }

    void drawFace(const Mat4& baseFaceMatrix, const Mat4& viewM, const Mat4& projM) {
        if (!cfg.showFace) return;
        Mat4 vp = projM * viewM;
        // screen
        glUseProgram(screenProg);
        Mat4 sm = baseFaceMatrix * Mat4::translation(0.0, 0.1209838 + 0.36165 - gait.assetMid, 0.05953);
        glUniformMatrix4fv(loc(screenProg, "uModel"), 1, GL_FALSE, sm.e);
        glUniformMatrix4fv(loc(screenProg, "uViewProj"), 1, GL_FALSE, vp.e);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glDisable(GL_CULL_FACE);
        glBindVertexArray(screenVao);
        glDrawArrays(GL_TRIANGLES, 0, 6);
        // backing (BackSide => cull front)
        glUseProgram(backingProg);
        Mat4 bm = baseFaceMatrix * Mat4::translation(0.0, 0.1209838 + 0.36165 - gait.assetMid, 0.0500);
        glUniformMatrix4fv(loc(backingProg, "uModel"), 1, GL_FALSE, bm.e);
        glUniformMatrix4fv(loc(backingProg, "uViewProj"), 1, GL_FALSE, vp.e);
        glEnable(GL_CULL_FACE);
        glCullFace(GL_FRONT);
        glBindVertexArray(backingVao);
        glDrawArrays(GL_TRIANGLES, 0, 6);
        glCullFace(GL_BACK);
        glDisable(GL_BLEND);
        glBindVertexArray(0);
    }

    void drawRoute(const Mat4& baseModel, const Mat4& viewM, const Mat4& projM,
                   bool visible, float moveX, float moveY, float yaw) {
        if (!cfg.route || !visible) return;
        // 与原型 setPath 一致：路径长度/弯曲/朝向跟随当前左摇杆与转向输入。
        float dist = std::sqrt(moveX * moveX + moveY * moveY);
        for (int i = 0; i < 26; ++i) {
            float t = i / 25.0f;
            float bend = yaw * 1.24f * t * t;
            float z = -0.24f - t * (1.7f + dist * 3.1f);
            const float offs[4] = {-0.372f, -0.348f, 0.348f, 0.372f};
            for (int j = 0; j < 4; ++j) {
                size_t p = ((size_t)i * 4 + j) * 3;
                routeVerts[p + 0] = bend + offs[j];
                routeVerts[p + 1] = 0.003f;
                routeVerts[p + 2] = z;
            }
        }
        glBindBuffer(GL_ARRAY_BUFFER, routeVbo);
        glBufferSubData(GL_ARRAY_BUFFER, 0, (GLsizeiptr)(routeVerts.size() * 4), routeVerts.data());
        float routeAngle = dist > 0.02f ? -std::atan2(moveX, moveY) : 0.0f;
        Mat4 routeModel = baseModel * Mat4::rotationY(routeAngle);
        Mat4 vp = projM * viewM;
        glUseProgram(routeProg);
        glUniformMatrix4fv(loc(routeProg, "uModel"), 1, GL_FALSE, routeModel.e);
        glUniformMatrix4fv(loc(routeProg, "uViewProj"), 1, GL_FALSE, vp.e);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glDisable(GL_CULL_FACE);
        glDepthMask(GL_FALSE);
        glBindVertexArray(routeVao);
        // groups: 3 strips of 50 indices each, alphas .55 .105 .55
        const float alphas[3] = {0.55f, 0.105f, 0.55f};
        for (int g = 0; g < 3; ++g) {
            glUniform1f(loc(routeProg, "uAlpha"), alphas[g]);
            glDrawElements(GL_TRIANGLES, 50, GL_UNSIGNED_INT, (void*)(uintptr_t)(g * 50 * 4));
        }
        glDepthMask(GL_TRUE);
        glDisable(GL_BLEND);
        glBindVertexArray(0);
    }

    void renderT14(double dt) {
        // timing gait: sceneState bit0=frozen, bits2..=motion (0 idle,1 walk,2 run,3 follow), bit4=firstPerson
        int ss = sceneState.load(std::memory_order_relaxed);
        bool frozen = (ss & 1) != 0;
        int motion = (ss >> 2) & 3;
        bool firstPerson = (ss & 16) != 0;
        float driveXIn = controlDriveX.load(std::memory_order_relaxed);
        float driveYIn = controlDriveY.load(std::memory_order_relaxed);
        float yawIn = controlDriveYaw.load(std::memory_order_relaxed);
        int64_t t0 = nowNs();
        if (!frozen) {
            // 与原型 cameraView.tick 一致：x=move.x*min(.46, maxSpeed), y=move.y*maxSpeed, yaw=-STATE.yaw*1.02
            constexpr double kMaxSpeed = 0.8;
            Drive drive;
            drive.active = motion != 0;
            drive.x = driveXIn * std::min(0.46, kMaxSpeed);
            drive.y = driveYIn * kMaxSpeed;
            drive.yaw = -yawIn * 1.02;
            gait.advance(pose, dt, drive, false);
        }
        double gaitMs = (nowNs() - t0) / 1e6;
        stats.recordGait(gaitMs);
        if (cfg.bench && cfg.jointHz > 0) {
            int64_t tj = nowNs();
            float offs[25][3];
            if (joint.getOffsets(tj, offs)) gait.applyTelemetry(offs);
            joint.recordRenderUs((nowNs() - tj) / 1e3);
        } else if (cfg.joints) {
            float offs[25][3];
            if (jointRing.latest(offs, nullptr)) gait.applyTelemetry(offs);
        }

        Mat4 base = Mat4::translation(pose.x, 0, pose.z) * Mat4::rotationY(pose.heading);
        Mat4 robotModel = base * Mat4::rotationY(M_PI);

        double fov = firstPerson ? 61.0 : 38.0;
        double zoom = 1.0;
        double aspect = 1.0;
        int targetW = renderToDefault ? screenW : (msaaFbo.valid() ? msaaFbo.w : sceneFbo.w);
        int targetH = renderToDefault ? screenH : (msaaFbo.valid() ? msaaFbo.h : sceneFbo.h);
        aspect = (double)targetW / targetH;
        double normalYaw = pose.heading + 0.0;
        double normalTilt = firstPerson ? 0.34 : 0.118;
        double yaw = normalYaw, tilt = normalTilt;
        double dx = std::sin(yaw) * std::cos(tilt), dy = std::sin(tilt), dz = std::cos(yaw) * std::cos(tilt);
        double distance = 3.52;
        double aim = 0.732; // framingOffset(offset)=0
        Vec3 look = {pose.x, aim, pose.z};
        Vec3 camPos = {pose.x + distance * dx, aim + distance * dy, pose.z + distance * dz};
        if (firstPerson) {
            double pelvisY = gait.nodes[0].pos.y;
            double lat = (gait.nodes[0].pos.x - 0.0030127) * 0.34;
            double height = mesh.amax - mesh.amin;
            double camX = pose.x - 0.065 * std::sin(pose.heading) - lat * std::cos(pose.heading);
            double camY = height - 0.067 + 0.42 * (pelvisY + mesh.amin);
            double camZ = pose.z - 0.065 * std::cos(pose.heading) + lat * std::sin(pose.heading);
            camPos = {camX, camY, camZ};
            look = {camX - dx, camY - dy, camZ - dz};
        }
        Mat4 viewM = cameraViewMatrix(camPos, look);
        Mat4 projM = Mat4::perspective(fov, aspect, 0.025, 65.0, zoom);

        // bind target
        GLuint mainFbo = renderToDefault ? 0 : (msaaFbo.valid() ? msaaFbo.fbo : sceneFbo.fbo);
        glBindFramebuffer(GL_FRAMEBUFFER, mainFbo);
        glViewport(0, 0, targetW, targetH);
        glEnable(GL_DEPTH_TEST);
        glDepthMask(GL_TRUE);
        glEnable(GL_CULL_FACE);
        glCullFace(GL_BACK);
        glFrontFace(GL_CCW);
        glDisable(GL_BLEND);
        glClearColor(0, 0, 0, 1);
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);

        // upload bones
        if (cfg.ubo) {
            glBindBuffer(GL_UNIFORM_BUFFER, boneUbo);
            glBufferSubData(GL_UNIFORM_BUFFER, 0, 25 * 16 * sizeof(float), gait.palette);
            glBindBuffer(GL_UNIFORM_BUFFER, 0);
        }

        // shadow pass
        if (!firstPerson && cfg.shadow == "full") {
            glBindFramebuffer(GL_FRAMEBUFFER, shadowFbo);
            glViewport(0, 0, shadowSize, shadowSize);
            glDisable(GL_DEPTH_TEST);
            glDisable(GL_CULL_FACE);
            glEnable(GL_BLEND);
            glBlendEquation(GL_MAX);
            glBlendFunc(GL_ONE, GL_ONE);
            glClearColor(0, 0, 0, 0);
            glClear(GL_COLOR_BUFFER_BIT);
            glUseProgram(casterProg);
            glUniformMatrix4fv(loc(casterProg, "uModel"), 1, GL_FALSE, robotModel.e);
            glUniform2f(loc(casterProg, "uOrigin"), (float)pose.x, (float)pose.z);
            if (!cfg.ubo) glUniformMatrix4fv(loc(casterProg, "links"), 25, GL_FALSE, (const GLfloat*)gait.palette);
            glBindVertexArray(mesh.vao);
            glDrawElements(GL_TRIANGLES, mesh.indexCount, mesh.indexStride == 2 ? GL_UNSIGNED_SHORT : GL_UNSIGNED_INT, nullptr);
            glBindVertexArray(0);
            glDisable(GL_BLEND);
            glBlendEquation(GL_FUNC_ADD);
            glBindTexture(GL_TEXTURE_2D, shadowTex);
            glGenerateMipmap(GL_TEXTURE_2D);
            // restore main target state
            glBindFramebuffer(GL_FRAMEBUFFER, mainFbo);
            glViewport(0, 0, targetW, targetH);
            glEnable(GL_DEPTH_TEST);
            glDepthMask(GL_TRUE);
            glEnable(GL_CULL_FACE);
        }

        // background
        drawBackgroundT14(viewM, projM, camPos, look);

        // route：仅移动且左摇杆位移 >0.06 时显示，与原型一致
        bool routeVisible = !frozen && motion != 0 && std::hypot(driveXIn, driveYIn) > 0.06f;
        drawRoute(base, viewM, projM, routeVisible, driveXIn, driveYIn, yawIn);

        if (!firstPerson) {
            // body
            glEnable(GL_DEPTH_TEST);
            glDepthMask(GL_TRUE);
            glEnable(GL_CULL_FACE);
            glCullFace(GL_BACK);
            glUseProgram(robotProg);
            glUniformMatrix4fv(loc(robotProg, "uModel"), 1, GL_FALSE, robotModel.e);
            glUniformMatrix4fv(loc(robotProg, "uView"), 1, GL_FALSE, viewM.e);
            glUniformMatrix4fv(loc(robotProg, "uProj"), 1, GL_FALSE, projM.e);
            glUniform2f(loc(robotProg, "uOrigin"), (float)pose.x, (float)pose.z);
            glUniform3f(loc(robotProg, "uCamPos"), (float)camPos.x, (float)camPos.y, (float)camPos.z);
            if (!cfg.ubo) glUniformMatrix4fv(loc(robotProg, "links"), 25, GL_FALSE, (const GLfloat*)gait.palette);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, shadowTex);
            glUniform1i(loc(robotProg, "uProjected"), 0);
            glBindVertexArray(mesh.vao);
            glDrawElements(GL_TRIANGLES, mesh.indexCount, mesh.indexStride == 2 ? GL_UNSIGNED_SHORT : GL_UNSIGNED_INT, nullptr);
            glBindVertexArray(0);

            // face (screen/backing) uses face group = palette[14]
            Mat4 faceMatrix = robotModel * gait.palette[14];
            drawFace(faceMatrix, viewM, projM);
        }

        // present / blit
        if (!renderToDefault) {
            if (msaaFbo.valid()) {
                glBindFramebuffer(GL_READ_FRAMEBUFFER, msaaFbo.fbo);
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER, resolveFbo.fbo);
                glBlitFramebuffer(0, 0, msaaFbo.w, msaaFbo.h, 0, 0, resolveFbo.w, resolveFbo.h, GL_COLOR_BUFFER_BIT, GL_NEAREST);
            }
            if (cfg.fxaa) {
                Fbo& src = resolveFbo.valid() ? resolveFbo : sceneFbo;
                glBindFramebuffer(GL_FRAMEBUFFER, 0);
                glViewport(0, 0, screenW, screenH);
                glDisable(GL_DEPTH_TEST);
                glDisable(GL_BLEND);
                glDisable(GL_CULL_FACE);
                glClearColor(0, 0, 0, 1);
                glClear(GL_COLOR_BUFFER_BIT);
                glUseProgram(fxaaProg);
                glActiveTexture(GL_TEXTURE0);
                glBindTexture(GL_TEXTURE_2D, src.colorTex);
                glUniform1i(loc(fxaaProg, "uTex"), 0);
                glUniform2f(loc(fxaaProg, "uTexel"), 1.0f / src.w, 1.0f / src.h);
                glBindVertexArray(emptyVao);
                glDrawArrays(GL_TRIANGLES, 0, 3);
                glBindVertexArray(0);
            } else if (msaaFbo.valid()) {
                glBindFramebuffer(GL_READ_FRAMEBUFFER, resolveFbo.fbo);
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER, 0);
                glBlitFramebuffer(0, 0, resolveFbo.w, resolveFbo.h, 0, 0, screenW, screenH, GL_COLOR_BUFFER_BIT, GL_LINEAR);
                glBindFramebuffer(GL_FRAMEBUFFER, 0);
            } else {
                glBindFramebuffer(GL_READ_FRAMEBUFFER, sceneFbo.fbo);
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER, 0);
                glBlitFramebuffer(0, 0, sceneFbo.w, sceneFbo.h, 0, 0, screenW, screenH, GL_COLOR_BUFFER_BIT, GL_LINEAR);
                glBindFramebuffer(GL_FRAMEBUFFER, 0);
            }
        }
        glUseProgram(0);
    }

    // ---------------- HOME draw ----------------
    void renderHome() {
        double yaw, pitch, zoom, pan;
        {
            std::lock_guard<std::mutex> g(viewMu);
            yaw = homeYaw; pitch = homePitch; zoom = homeZoom; pan = homePan;
        }
        (void)pan;
        int targetW = msaaFbo.valid() ? msaaFbo.w : sceneFbo.w;
        int targetH = msaaFbo.valid() ? msaaFbo.h : sceneFbo.h;
        GLuint mainFbo = msaaFbo.valid() ? msaaFbo.fbo : sceneFbo.fbo;
        glBindFramebuffer(GL_FRAMEBUFFER, mainFbo);
        glViewport(0, 0, targetW, targetH);
        glEnable(GL_DEPTH_TEST);
        glDepthMask(GL_TRUE);
        glClearColor(0.0392157f, 0.054902f, 0.0862745f, 1.0f); // #0A0E16
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);

        double h = mesh.amax - mesh.amin;
        // Fit the robot below the HUD top bar; keep aspect equal to the portrait render target.
        double effectiveZoom = zoom > 0.1 ? zoom : 1.0;
        double halfH = 0.83 * h / effectiveZoom;
        double aspect = (double)targetW / targetH;
        double halfW = halfH * aspect;
        double left = -halfW, right = halfW, top = halfH, bottom = -halfH;
        Mat4 proj = Mat4::orthographic(left, right, top, bottom, 0.1, 8.0);
        Mat4 view = Mat4::identity();
        view.e[14] = -3.0f; // camera at z=3 looking -z -> view translation -3
        Mat4 viewProj = proj * view;

        Mat4 rig = Mat4::compose({0, 0, 0}, Quat::fromEulerXYZ(pitch, yaw, 0.0));

        // floor shadow (behind robot)
        glDisable(GL_DEPTH_TEST);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glUseProgram(floorShadowProg);
        glUniformMatrix4fv(loc(floorShadowProg, "uProj"), 1, GL_FALSE, proj.e);
        glUniform2f(loc(floorShadowProg, "uCenter"), 0.0f, (float)mesh.minC + 0.006f);
        glUniform2f(loc(floorShadowProg, "uSize"), 0.28f, 0.055f);
        glBindVertexArray(floorShadowVao);
        glDrawArrays(GL_TRIANGLES, 0, 6);
        glBindVertexArray(0);
        glDisable(GL_BLEND);
        glEnable(GL_DEPTH_TEST);

        // body
        glUseProgram(homeProg);
        glUniformMatrix4fv(loc(homeProg, "uModel"), 1, GL_FALSE, rig.e);
        glUniformMatrix4fv(loc(homeProg, "uViewProj"), 1, GL_FALSE, viewProj.e);
        glUniform1f(loc(homeProg, "uMirror"), 0.0f);
        glUniform1f(loc(homeProg, "uGround"), mesh.minC);
        glEnable(GL_CULL_FACE);
        glCullFace(GL_BACK);
        glBindVertexArray(mesh.vao);
        glDrawElements(GL_TRIANGLES, mesh.indexCount, mesh.indexStride == 2 ? GL_UNSIGNED_SHORT : GL_UNSIGNED_INT, nullptr);

        // face
        Mat4 faceM = rig;
        {
            Mat4 sm = faceM * Mat4::translation(0.0, 0.1209838 + 0.36165 - ((mesh.amin + mesh.amax) * 0.5), 0.05953);
            Mat4 bm = faceM * Mat4::translation(0.0, 0.1209838 + 0.36165 - ((mesh.amin + mesh.amax) * 0.5), 0.0500);
            glUseProgram(screenProg);
            glUniformMatrix4fv(loc(screenProg, "uModel"), 1, GL_FALSE, sm.e);
            glUniformMatrix4fv(loc(screenProg, "uViewProj"), 1, GL_FALSE, viewProj.e);
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            glDisable(GL_CULL_FACE);
            glBindVertexArray(screenVao);
            glDrawArrays(GL_TRIANGLES, 0, 6);
            glUseProgram(backingProg);
            glUniformMatrix4fv(loc(backingProg, "uModel"), 1, GL_FALSE, bm.e);
            glUniformMatrix4fv(loc(backingProg, "uViewProj"), 1, GL_FALSE, viewProj.e);
            glEnable(GL_CULL_FACE);
            glCullFace(GL_FRONT);
            glBindVertexArray(backingVao);
            glDrawArrays(GL_TRIANGLES, 0, 6);
            glCullFace(GL_BACK);
            glDisable(GL_BLEND);
        }

        // reflection
        glUseProgram(homeProg);
        Mat4 reflModel = rig * Mat4::translation(0.0, 2.0 * mesh.minC, 0.0) * Mat4::compose({0,0,0}, Quat{}, 1, -1, 1);
        glUniformMatrix4fv(loc(homeProg, "uModel"), 1, GL_FALSE, reflModel.e);
        glUniform1f(loc(homeProg, "uMirror"), 1.0f);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glDisable(GL_CULL_FACE);
        glDepthMask(GL_FALSE);
        glBindVertexArray(mesh.reflVao);
        glDrawElements(GL_TRIANGLES, mesh.reflIndexCount, GL_UNSIGNED_INT, nullptr);
        glDepthMask(GL_TRUE);
        glDisable(GL_BLEND);
        glBindVertexArray(0);

        // present to screen: clear dark full, then FXAA or blit into centered portrait rect
        int dw = (int)std::lround((double)screenH * targetW / targetH);
        int dh = screenH;
        if (dw > screenW) { dw = screenW; dh = (int)std::lround((double)screenW * targetH / targetW); }
        int x0 = (screenW - dw) / 2, y0 = (screenH - dh) / 2;
        GLuint srcFbo = resolveFbo.valid() ? resolveFbo.fbo : sceneFbo.fbo;
        int sw = resolveFbo.valid() ? resolveFbo.w : sceneFbo.w;
        int sh = resolveFbo.valid() ? resolveFbo.h : sceneFbo.h;
        if (msaaFbo.valid()) {
            glBindFramebuffer(GL_READ_FRAMEBUFFER, msaaFbo.fbo);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, resolveFbo.fbo);
            glBlitFramebuffer(0, 0, msaaFbo.w, msaaFbo.h, 0, 0, resolveFbo.w, resolveFbo.h, GL_COLOR_BUFFER_BIT, GL_NEAREST);
            srcFbo = resolveFbo.fbo; sw = resolveFbo.w; sh = resolveFbo.h;
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glViewport(0, 0, screenW, screenH);
        glDisable(GL_DEPTH_TEST);
        glClearColor(0.0392157f, 0.054902f, 0.0862745f, 1.0f);
        glClear(GL_COLOR_BUFFER_BIT);
        if (cfg.fxaa) {
            Fbo& src = resolveFbo.valid() ? resolveFbo : sceneFbo;
            glDisable(GL_BLEND);
            glDisable(GL_CULL_FACE);
            glUseProgram(homeFxaaProg);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, src.colorTex);
            glUniform1i(loc(homeFxaaProg, "uTex"), 0);
            glUniform2f(loc(homeFxaaProg, "uTexel"), 1.0f / src.w, 1.0f / src.h);
            glUniform4f(loc(homeFxaaProg, "uRect"), (float)x0, (float)y0, (float)dw, (float)dh);
            glBindVertexArray(emptyVao);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            glBindVertexArray(0);
        } else {
            glBindFramebuffer(GL_READ_FRAMEBUFFER, srcFbo);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, 0);
            glBlitFramebuffer(0, 0, sw, sh, x0, y0, x0 + dw, y0 + dh, GL_COLOR_BUFFER_BIT, GL_LINEAR);
            glBindFramebuffer(GL_FRAMEBUFFER, 0);
        }
        glEnable(GL_DEPTH_TEST);
        glUseProgram(0);
    }

    // ---------------- GPU timer query fallback ----------------
    void pollGpuQuery() {
        if (!gpuQueryEnabled) return;
        for (int slot = 0; slot < 2; ++slot) {
            if (!gpuPending[slot]) continue;
            GLuint avail = 0;
            pGetQueryObjectuivEXT(gpuQueries[slot], GL_QUERY_RESULT_AVAILABLE, &avail);
            if (!avail) continue;
            GLint disjoint = 0;
            glGetIntegerv(GL_GPU_DISJOINT_EXT, &disjoint);
            GLuint ns = 0;
            pGetQueryObjectuivEXT(gpuQueries[slot], GL_QUERY_RESULT, &ns);
            gpuPending[slot] = false;
            if (disjoint) continue;
            double gpuMs = ns / 1e6;
            double iv = std::max(1.0, gpuIntervalMs[slot]);
            double pct = std::min(100.0, std::max(0.0, gpuMs / iv * 100.0));
            gpuSmoothPct = hasGpuSmooth ? (gpuSmoothPct * 0.7 + pct * 0.3) : pct;
            hasGpuSmooth = true;
            gGpuLoadPct.store((int)std::lround(gpuSmoothPct), std::memory_order_relaxed);
        }
    }
    void beginGpuQuery(double frameIntervalMs) {
        gpuActiveSlot = -1;
        if (!gpuQueryEnabled) return;
        pollGpuQuery();
        int slot = gpuNextSlot;
        gpuNextSlot ^= 1;
        if (gpuPending[slot]) { pollGpuQuery(); if (gpuPending[slot]) return; }
        GLint disjoint = 0;
        glGetIntegerv(GL_GPU_DISJOINT_EXT, &disjoint);
        gpuIntervalMs[slot] = frameIntervalMs;
        pBeginQueryEXT(GL_TIME_ELAPSED_EXT, gpuQueries[slot]);
        gpuActiveSlot = slot;
    }
    void endGpuQuery() {
        if (!gpuQueryEnabled || gpuActiveSlot < 0) return;
        pEndQueryEXT(GL_TIME_ELAPSED_EXT);
        gpuPending[gpuActiveSlot] = true;
        gpuActiveSlot = -1;
    }

    // ---------------- main loop ----------------
    void waitUntilNs(int64_t ns) {
        int64_t now = nowNs();
        if (ns <= now) return;
        struct timespec ts;
        ts.tv_sec = ns / 1000000000LL;
        ts.tv_nsec = ns % 1000000000LL;
        clock_nanosleep(CLOCK_MONOTONIC, TIMER_ABSTIME, &ts, nullptr);
    }

    void presentFrame() {
        eglSwapBuffers(eglDisplay, eglSurface);
        stats.recordPresent(nowNs());
    }

#ifdef RP_DESKTOP
    void captureDesktopFrame() {
        if (screenW <= 0 || screenH <= 0) return;
        std::vector<uint8_t> px((size_t)screenW * (size_t)screenH * 4);
        glFinish();
        glBindFramebuffer(GL_READ_FRAMEBUFFER, 0);
        glPixelStorei(GL_PACK_ALIGNMENT, 1);
        glReadPixels(0, 0, screenW, screenH, GL_RGBA, GL_UNSIGNED_BYTE, px.data());
        GLenum err = glGetError();
        if (err != GL_NO_ERROR) { LOGE("captureDesktopFrame glReadPixels err=0x%x", err); return; }
        std::vector<uint8_t> flipped(px.size());
        size_t row = (size_t)screenW * 4;
        for (int y = 0; y < screenH; ++y) {
            memcpy(flipped.data() + (size_t)y * row,
                   px.data() + (size_t)(screenH - 1 - y) * row, row);
        }
        // EGL alpha=0 配置读回的 alpha 可能是 0，补成不透明避免 Compose Image 透明不可见。
        for (size_t i = 3; i < flipped.size(); i += 4) flipped[i] = 255;
        {
            std::lock_guard<std::mutex> lk(desktopFrameMu);
            desktopFramePixels.swap(flipped);
            desktopFrameW = screenW;
            desktopFrameH = screenH;
        }
        desktopFrameSeq.fetch_add(1, std::memory_order_release);
    }
#endif

    void threadMain() {
        setThreadNice("render3d", cfg.renderNice);
        setThreadAffinity("render3d", cfg.renderCpuMask);
        if (!initEGL()) { reportStatus(2, "initEGL failed"); LOGE("initEGL failed"); cleanupEGL(); return; }
        if (!initGL()) { reportStatus(2, "initGL failed"); LOGE("initGL failed"); cleanupEGL(); return; }
        if (cfg.scene == "t14") gait.rest(pose);
        lastFrameTime = nowMs();
        int64_t prevPresentNs = 0;
        double lastIntervalMs = 16.667;
        bool idleLogged = false;
        LOGI("READY %s", cfg.describe().c_str());

        while (running.load()) {
            if (paused.load()) {
                std::this_thread::sleep_for(std::chrono::milliseconds(5));
                lastFrameTime = nowMs();
                continue;
            }
            if (cfg.scene == "home") {
                uint64_t gen;
                {
                    std::unique_lock<std::mutex> lk(viewMu);
                    bool render = false;
                    while (running.load()) {
                        if (!homeDirty && !cfg.autoDrag) {
                            bool woke = viewCv.wait_for(lk, std::chrono::milliseconds(1000), [&]() {
                                return !running.load() || homeDirty || cfg.autoDrag;
                            });
                            if (!running.load()) break;
                            if (!woke) {
                                if (!idleLogged) {
                                    BurstSummary bs = stats.takeBurst();
                                    LOGI("STAGE_BURST scene=%s frames=%d fps=%.2f avgMs=%.3f p99Ms=%.3f maxMs=%.3f over33=%d durationMs=%.1f",
                                         cfg.scene.c_str(), bs.frames, bs.fps, bs.avgMs, bs.p99Ms, bs.maxMs, bs.over33, bs.durationMs);
                                    uint32_t total = 0; double li = 0, lg = 0, ld = 0, lc = 0; BurstSummary b2;
                                    stats.snapshot(total, li, lg, ld, lc, b2);
                                    LOGI("STAGE_IDLE scene=%s frames=0 idleMs=1000 totalFrames=%u", cfg.scene.c_str(), total);
                                    idleLogged = true;
                                }
                                continue;
                            }
                        }
                        if (!running.load()) break;
                        // 高刷屏锁 60/30：等待 Java Choreographer 时间节拍 tick（与 T14 同一节拍源，不做双重 pacing）。
                        if (cfg.fps == 30 || cfg.paced) {
                            lk.unlock();
                            bool stopped = false;
                            {
                                std::unique_lock<std::mutex> tlk(vsyncMu);
                                uint64_t before = vsyncTicks;
                                vsyncCv.wait(tlk, [&]() { return !running.load() || vsyncTicks != before; });
                                stopped = !running.load();
                            }
                            lk.lock();
                            if (stopped) break;
                            if (!running.load()) break;
                            if (!homeDirty && !cfg.autoDrag) continue;
                        }
                        render = true;
                        break;
                    }
                    if (!render) break;
                    if (cfg.autoDrag) {
                        double dt = std::min(0.05, (nowMs() - lastFrameTime) / 1000.0);
                        homeYaw += dt * 0.68;
                        lastFrameTime = nowMs();
                    }
                    gen = viewGen;
                    homeDirty = false;
                }
                idleLogged = false;
                int64_t frameStart = nowNs();
                beginGpuQuery(lastIntervalMs);
                renderHome();
                endGpuQuery();
                int64_t renderDone = nowNs();
                stats.recordCpu((renderDone - frameStart) / 1e6);
                beginFrameTs();
#ifdef RP_DESKTOP
                captureDesktopFrame();
#else
                eglSwapBuffers(eglDisplay, eglSurface);
#endif
                int64_t present = nowNs();
                if (prevPresentNs > 0) lastIntervalMs = (present - prevPresentNs) / 1e6;
                prevPresentNs = present;
                pollGpuQuery();
                stats.recordPresent(present);
                pollFrameTs();
                if (currentStatus() != 1) {
                    reportStatus(1, "");
                    LOGI("STAGE_READY scene=%s %s frames=%u", cfg.scene.c_str(), cfg.describe().c_str(), stats.peekBurst().frames);
                }
                {
                    std::lock_guard<std::mutex> g(viewMu);
                    if (gen == viewGen && !cfg.autoDrag) homeDirty = false;
                }
                if (cfg.autoDrag) lastFrameTime = nowMs();
            } else {
                int ssNow = sceneState.load(std::memory_order_relaxed);
                bool activeNow = ((ssNow & 1) == 0) && (((ssNow >> 2) & 3) != 0);
                if (!activeNow) {
                    bool shouldRender = false;
                    {
                        std::unique_lock<std::mutex> lk(viewMu);
                        if (!sceneDirty) {
                            viewCv.wait_for(lk, std::chrono::milliseconds(1000), [&]() {
                                return !running.load() || sceneDirty;
                            });
                        }
                        if (!running.load()) break;
                        int ssAfter = sceneState.load(std::memory_order_relaxed);
                        bool activeAfter = ((ssAfter & 1) == 0) && (((ssAfter >> 2) & 3) != 0);
                        shouldRender = sceneDirty || activeAfter;
                        if (shouldRender && !activeAfter) sceneDirty = false;
                    }
                    if (!shouldRender) continue;
                } else if (cfg.fps == 30 || cfg.paced) {
                    std::unique_lock<std::mutex> lk(vsyncMu);
                    uint64_t before = vsyncTicks;
                    vsyncCv.wait(lk, [&]() { return !running.load() || vsyncTicks != before; });
                    if (!running.load()) break;
                }
                double now = nowMs();
                double dt = std::min(0.05, std::max(0.0, (now - lastFrameTime) / 1000.0));
                lastFrameTime = now;
                int64_t frameStart = nowNs();
                beginGpuQuery(lastIntervalMs);
                renderT14(dt);
                endGpuQuery();
                int64_t renderDone = nowNs();
                stats.recordCpu((renderDone - frameStart) / 1e6);
                beginFrameTs();
#ifdef RP_DESKTOP
                captureDesktopFrame();
#else
                eglSwapBuffers(eglDisplay, eglSurface);
#endif
                int64_t present = nowNs();
                if (prevPresentNs > 0) lastIntervalMs = (present - prevPresentNs) / 1e6;
                prevPresentNs = present;
                pollGpuQuery();
                stats.recordPresent(present);
                pollFrameTs();
                if (currentStatus() != 1) {
                    reportStatus(1, "");
                    LOGI("STAGE_READY scene=%s %s", cfg.scene.c_str(), cfg.describe().c_str());
                }
            }
        }
        cleanupEGL();
        LOGI("RENDER_THREAD_EXIT");
    }
};

// ---------------------------------------------------------------------------
// JNI + global lifecycle
// ---------------------------------------------------------------------------
#ifndef RP_DESKTOP
static std::mutex gMu;
static Renderer* gRenderer = nullptr;
static std::string gGpuInfo;
#endif

static std::string probeGpuInfoOffscreen() {
    EGLDisplay d = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (d == EGL_NO_DISPLAY) return "";
    EGLint maj = 0, min = 0;
    if (!eglInitialize(d, &maj, &min)) return "";
    EGLint cfgAttrs[] = {
        EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 0,
        EGL_DEPTH_SIZE, 24, EGL_NONE
    };
    EGLConfig cfg = nullptr;
    EGLint num = 0;
    std::string out;
    if (eglChooseConfig(d, cfgAttrs, &cfg, 1, &num) && num >= 1) {
        EGLint ctxAttrs[] = { EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE };
        EGLContext ctx = eglCreateContext(d, cfg, EGL_NO_CONTEXT, ctxAttrs);
        EGLint pbAttrs[] = { EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE };
        EGLSurface surf = eglCreatePbufferSurface(d, cfg, pbAttrs);
        if (ctx != EGL_NO_CONTEXT && surf != EGL_NO_SURFACE &&
            eglMakeCurrent(d, surf, surf, ctx)) {
            const char* vendor = (const char*)glGetString(GL_VENDOR);
            const char* renderer = (const char*)glGetString(GL_RENDERER);
            const char* version = (const char*)glGetString(GL_VERSION);
            const char* sl = (const char*)glGetString(GL_SHADING_LANGUAGE_VERSION);
            char b[384];
            snprintf(b, sizeof(b), "vendor=%s;renderer=%s;version=%s;sl=%s",
                     vendor ? vendor : "", renderer ? renderer : "",
                     version ? version : "", sl ? sl : "");
            out = b;
            eglMakeCurrent(d, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        }
        if (surf != EGL_NO_SURFACE) eglDestroySurface(d, surf);
        if (ctx != EGL_NO_CONTEXT) eglDestroyContext(d, ctx);
    }
    eglTerminate(d);
    return out;
}

static std::string jstr(JNIEnv* env, jstring s) {
    if (!s) return "";
    const char* c = env->GetStringUTFChars(s, nullptr);
    std::string r = c ? c : "";
    env->ReleaseStringUTFChars(s, c);
    return r;
}

static std::string jsonEscape(const std::string& in) {
    std::string out;
    out.reserve(in.size() + 8);
    for (char ch : in) {
        if (ch == '"' || ch == '\\') { out.push_back('\\'); out.push_back(ch); }
        else if (ch == '\n') out += "\\n";
        else if (ch == '\r') out += "\\r";
        else out.push_back(ch);
    }
    return out;
}

#ifndef RP_DESKTOP
extern "C" JNIEXPORT jboolean JNICALL
Java_com_gamepad_controller_presentation_stage_NativeGlSceneHost_nativeStart(
        JNIEnv* env, jclass, jobject surface, jobject assetManager, jstring config) {
    std::lock_guard<std::mutex> g(gMu);
    if (gRenderer) {
        LOGI("STOPPING_PREVIOUS");
        gRenderer->stop();
        delete gRenderer;
        gRenderer = nullptr;
    }
    if (!surface) { setStageStatus(2, "surface null"); LOGE("surface null"); return JNI_FALSE; }
    ANativeWindow* w = ANativeWindow_fromSurface(env, surface);
    if (!w) { setStageStatus(2, "ANativeWindow null"); LOGE("ANativeWindow_fromSurface null"); return JNI_FALSE; }
    AAssetManager* am = AAssetManager_fromJava(env, assetManager);
    Config cfg = Config::parse(jstr(env, config));
    setStageStatus(0, "");
    LOGI("CONFIG %s", cfg.describe().c_str());
    if (gGpuInfo.empty()) gGpuInfo = probeGpuInfoOffscreen();
    gPresentCounter.store(0, std::memory_order_relaxed);
    gRenderer = new Renderer(w, am, cfg);
    gRenderer->start();
    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_gamepad_controller_presentation_stage_NativeGlSceneHost_nativeCommand(
        JNIEnv* env, jclass, jstring cmd) {
    std::string c = jstr(env, cmd);
    std::lock_guard<std::mutex> g(gMu);
    if (!gRenderer) { LOGE("command %s without renderer", c.c_str()); return JNI_FALSE; }
    gRenderer->command(c);
    return JNI_TRUE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_gamepad_controller_presentation_stage_NativeGlSceneHost_nativeProbeGpu(
        JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> g(gMu);
    if (gGpuInfo.empty()) gGpuInfo = probeGpuInfoOffscreen();
    return env->NewStringUTF(gGpuInfo.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_gamepad_controller_presentation_stage_NativeGlSceneHost_nativeStop(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> g(gMu);
    if (gRenderer) {
        gRenderer->stop();
        delete gRenderer;
        gRenderer = nullptr;
        if (stageStatus() != 2) setStageStatus(3, "");
        LOGI("STAGE_STOP");
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_gamepad_controller_presentation_stage_NativeGlSceneHost_nativeHomeSetView(
        JNIEnv*, jclass, jdouble yaw, jdouble pitch, jdouble zoom, jdouble pan, jlong eventTimeNs) {
    std::lock_guard<std::mutex> g(gMu);
    if (gRenderer) gRenderer->homeSetView(yaw, pitch, zoom, pan, (int64_t)eventTimeNs);
}

extern "C" JNIEXPORT void JNICALL
Java_com_gamepad_controller_presentation_stage_NativeGlSceneHost_nativeResetView(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> g(gMu);
    if (gRenderer) gRenderer->resetHomeView();
}

extern "C" JNIEXPORT void JNICALL
Java_com_gamepad_controller_presentation_stage_NativeGlSceneHost_nativeSetSceneState(
        JNIEnv*, jclass, jint state) {
    std::lock_guard<std::mutex> g(gMu);
    if (gRenderer) gRenderer->setSceneState((int)state);
}

extern "C" JNIEXPORT void JNICALL
Java_com_gamepad_controller_presentation_stage_NativeGlSceneHost_nativeSetControlDrive(
        JNIEnv*, jclass, jfloat x, jfloat y, jfloat yaw) {
    std::lock_guard<std::mutex> g(gMu);
    if (gRenderer) gRenderer->setControlDrive((float)x, (float)y, (float)yaw);
}

extern "C" JNIEXPORT void JNICALL
Java_com_gamepad_controller_presentation_stage_NativeGlSceneHost_nativeSubmitJoints(
        JNIEnv* env, jclass, jfloatArray offsets, jlong timestampNs, jint seq) {
    if (!offsets) return;
    std::lock_guard<std::mutex> g(gMu);
    if (!gRenderer) return;
    jsize len = env->GetArrayLength(offsets);
    if (len < 75) return;
    jfloat buf[75];
    env->GetFloatArrayRegion(offsets, 0, 75, buf);
    gRenderer->pushJoints(buf, (int64_t)timestampNs, (uint32_t)seq);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_gamepad_controller_presentation_stage_NativeGlSceneHost_nativeGetStatus(JNIEnv*, jclass) {
    return (jint)stageStatus();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_gamepad_controller_presentation_stage_NativeGlSceneHost_nativeGetError(JNIEnv* env, jclass) {
    return env->NewStringUTF(stageError().c_str());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_gamepad_controller_presentation_stage_NativeGlSceneHost_nativeGetFrameCount(JNIEnv*, jclass) {
    return (jint)(gPresentCounter.load(std::memory_order_relaxed) & 0x7fffffff);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_gamepad_controller_presentation_stage_NativeGlSceneHost_nativeGetGpuPct(JNIEnv*, jclass) {
    return (jint)gGpuLoadPct.load(std::memory_order_relaxed);
}

extern "C" JNIEXPORT void JNICALL
Java_com_gamepad_controller_presentation_stage_NativeGlSceneHost_nativeVsyncTick(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> g(gMu);
    if (gRenderer) gRenderer->notifyVsync();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_gamepad_controller_presentation_stage_NativeGlSceneHost_nativeInfo(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> g(gMu);
    if (!gRenderer) return env->NewStringUTF("no-renderer");
    return env->NewStringUTF(gRenderer->cfg.describe().c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_gamepad_controller_presentation_stage_NativeGlSceneHost_nativeGetStatsJson(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> g(gMu);
    char buf[2048];
    if (!gRenderer) {
        snprintf(buf, sizeof(buf), "{\"scene\":\"\",\"targetFps\":0,\"frames\":0,\"lastIntervalMs\":0,\"burstFrames\":0,\"burstFps\":0,\"burstAvgMs\":0,\"burstP99Ms\":0,\"burstOver33\":0,\"lastGaitMs\":0,\"status\":0,\"error\":\"\",\"gpuPct\":-1,\"lastDisplayMs\":0,\"lastCpuMs\":0,\"jointHz\":0,\"jointRxHz\":0,\"jointDecodeAvgUs\":0,\"jointApplyAvgUs\":0,\"ctrlIntervalMs\":0,\"ctrlLateMs\":0,\"inputIntervalMs\":0,\"inputToPacketMs\":0,\"bench\":0,\"paused\":0}");
        return env->NewStringUTF(buf);
    }
    uint32_t total = 0; double li = 0, lg = 0, ld = 0, lc = 0; BurstSummary bs;
    gRenderer->stats.snapshot(total, li, lg, ld, lc, bs);
    std::string err = jsonEscape(stageError());
    int gpuPct = gGpuLoadPct.load(std::memory_order_relaxed);
    snprintf(buf, sizeof(buf),
             "{\"scene\":\"%s\",\"targetFps\":%d,\"frames\":%u,\"lastIntervalMs\":%.3f,\"burstFrames\":%d,\"burstFps\":%.2f,\"burstAvgMs\":%.3f,\"burstP99Ms\":%.3f,\"burstOver33\":%d,\"lastGaitMs\":%.4f,\"status\":%d,\"error\":\"%s\",\"gpuPct\":%d,\"lastDisplayMs\":%.3f,\"lastCpuMs\":%.3f,\"jointHz\":%d,\"jointRxHz\":%.2f,\"jointDecodeAvgUs\":%.3f,\"jointApplyAvgUs\":%.3f,\"ctrlIntervalMs\":%.3f,\"ctrlLateMs\":%.3f,\"inputIntervalMs\":%.3f,\"inputToPacketMs\":%.3f,\"bench\":%d,\"paused\":%d}",
             gRenderer->cfg.scene.c_str(), gRenderer->cfg.fps, total, li,
             bs.frames, bs.fps, bs.avgMs, bs.p99Ms, bs.over33, lg, stageStatus(), err.c_str(),
             gpuPct, ld, lc, gRenderer->cfg.jointHz, gRenderer->joint.liveRxHz.load(),
             gRenderer->joint.liveDecodeUs.load(), gRenderer->joint.liveRenderUs.load(),
             gRenderer->ctrl.liveCtrlIntervalMs.load(), gRenderer->ctrl.liveCtrlLateMs.load(),
             gRenderer->ctrl.liveInputIntervalMs.load(), gRenderer->ctrl.liveInputToPacketMs.load(),
             gRenderer->cfg.bench ? 1 : 0, gRenderer->paused.load() ? 1 : 0);
    return env->NewStringUTF(buf);
}

#else
static std::mutex gDeskMu;
static std::unordered_map<jlong, std::shared_ptr<Renderer>> gDeskRenderers;
static jlong gDeskNextHandle = 1;

static std::shared_ptr<Renderer> deskLookup(jlong handle) {
    std::lock_guard<std::mutex> lk(gDeskMu);
    auto it = gDeskRenderers.find(handle);
    return it == gDeskRenderers.end() ? std::shared_ptr<Renderer>() : it->second;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_gamepad_controller_presentation_stage_DesktopNativeHost_nativeDesktopCreate(
        JNIEnv* env, jobject, jint width, jint height, jstring assetDir, jstring config) {
    auto dir = jstr(env, assetDir);
    Config cfg = Config::parse(jstr(env, config));
    if (width <= 0 || height <= 0) {
        LOGE("nativeDesktopCreate invalid size %dx%d", (int)width, (int)height);
        return 0;
    }
    auto renderer = std::make_shared<Renderer>((int)width, (int)height, cfg);
    renderer->desktopAssetDir = dir;
    renderer->start();
    std::lock_guard<std::mutex> lk(gDeskMu);
    jlong handle = gDeskNextHandle++;
    gDeskRenderers[handle] = renderer;
    LOGI("DESKTOP_CREATE handle=%lld %dx%d %s", (long long)handle, (int)width, (int)height, cfg.describe().c_str());
    return handle;
}

extern "C" JNIEXPORT void JNICALL
Java_com_gamepad_controller_presentation_stage_DesktopNativeHost_nativeDesktopDestroy(
        JNIEnv*, jobject, jlong handle) {
    std::shared_ptr<Renderer> renderer;
    {
        std::lock_guard<std::mutex> lk(gDeskMu);
        auto it = gDeskRenderers.find(handle);
        if (it != gDeskRenderers.end()) {
            renderer = it->second;
            gDeskRenderers.erase(it);
        }
    }
    if (renderer) {
        renderer->stop();
        LOGI("DESKTOP_DESTROY handle=%lld", (long long)handle);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_gamepad_controller_presentation_stage_DesktopNativeHost_nativeDesktopSetSceneState(
        JNIEnv*, jobject, jlong handle, jint state) {
    if (auto r = deskLookup(handle)) r->setSceneState((int)state);
}

extern "C" JNIEXPORT void JNICALL
Java_com_gamepad_controller_presentation_stage_DesktopNativeHost_nativeDesktopSetControlDrive(
        JNIEnv*, jobject, jlong handle, jfloat x, jfloat y, jfloat yaw) {
    if (auto r = deskLookup(handle)) r->setControlDrive((float)x, (float)y, (float)yaw);
}

extern "C" JNIEXPORT void JNICALL
Java_com_gamepad_controller_presentation_stage_DesktopNativeHost_nativeDesktopHomeSetView(
        JNIEnv*, jobject, jlong handle, jdouble yaw, jdouble pitch, jdouble zoom, jdouble pan, jlong eventTimeNs) {
    if (auto r = deskLookup(handle)) r->homeSetView(yaw, pitch, zoom, pan, (int64_t)eventTimeNs);
}

extern "C" JNIEXPORT void JNICALL
Java_com_gamepad_controller_presentation_stage_DesktopNativeHost_nativeDesktopResetView(
        JNIEnv*, jobject, jlong handle) {
    if (auto r = deskLookup(handle)) r->resetHomeView();
}

extern "C" JNIEXPORT void JNICALL
Java_com_gamepad_controller_presentation_stage_DesktopNativeHost_nativeDesktopVsyncTick(
        JNIEnv*, jobject, jlong handle) {
    if (auto r = deskLookup(handle)) r->notifyVsync();
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_gamepad_controller_presentation_stage_DesktopNativeHost_nativeDesktopFrameSeq(
        JNIEnv*, jobject, jlong handle) {
    auto r = deskLookup(handle);
    return r ? (jlong)r->desktopFrameSeq.load(std::memory_order_acquire) : 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_gamepad_controller_presentation_stage_DesktopNativeHost_nativeDesktopCopyFrame(
        JNIEnv* env, jobject, jlong handle, jbyteArray dst) {
    auto r = deskLookup(handle);
    if (!r || !dst) return 0;
    std::lock_guard<std::mutex> lk(r->desktopFrameMu);
    if (r->desktopFramePixels.empty()) return 0;
    jsize len = env->GetArrayLength(dst);
    jsize need = (jsize)r->desktopFramePixels.size();
    if (len < need) return -1;
    env->SetByteArrayRegion(dst, 0, need, (const jbyte*)r->desktopFramePixels.data());
    return need;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_gamepad_controller_presentation_stage_DesktopNativeHost_nativeDesktopGetStatus(
        JNIEnv*, jobject, jlong handle) {
    auto r = deskLookup(handle);
    return r ? (jint)r->currentStatus() : 3;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_gamepad_controller_presentation_stage_DesktopNativeHost_nativeDesktopGetError(
        JNIEnv* env, jobject, jlong handle) {
    auto r = deskLookup(handle);
    if (!r) return env->NewStringUTF("renderer not found");
    return env->NewStringUTF(r->currentError().c_str());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_gamepad_controller_presentation_stage_DesktopNativeHost_nativeDesktopGetWidth(
        JNIEnv*, jobject, jlong handle) {
    auto r = deskLookup(handle);
    return r ? (jint)r->desktopWidth : 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_gamepad_controller_presentation_stage_DesktopNativeHost_nativeDesktopGetHeight(
        JNIEnv*, jobject, jlong handle) {
    auto r = deskLookup(handle);
    return r ? (jint)r->desktopHeight : 0;
}
#endif
