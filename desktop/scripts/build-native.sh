#!/usr/bin/env bash
# 构建桌面原生 3D 库（复用 app/src/main/cpp/renderer.cpp 的 RP_DESKTOP 分支）。
# Linux：Mesa 系统 EGL/GLES（libEGL.so.1 / libGLESv2.so.2），离屏 pbuffer + glReadPixels。
# Windows/macOS：本次仅预留 ANGLE 接入与构建占位，未验证。
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
OUT_DIR="$REPO_ROOT/desktop/build/native"
JAVA_HOME_ARG=""

usage() {
    cat <<'USAGE'
用法: desktop/scripts/build-native.sh [--out <dir>] [--java-home <jdk>] [--help]

说明:
  - 在 Linux 上用 g++ 把 app/src/main/cpp/renderer.cpp 编译为 <out>/librpstage.so，
    链接系统 EGL/GLESv2（Mesa），需要 JDK 的 jni.h。
  - 可通过 JAVA_HOME 或 --java-home 指定 JDK 21；不写死任何机器路径。
  - Windows/macOS 为 ANGLE 预留占位（本次未验证）：设置 ROBOPARTY_ANGLE_SDK 指向
    ANGLE 头文件/库目录后按文档扩展本脚本；当前平台只输出说明并以 0 退出，不生成库。
USAGE
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        -h|--help) usage; exit 0 ;;
        --out) OUT_DIR="$2"; shift 2 ;;
        --out=*) OUT_DIR="${1#--out=}"; shift ;;
        --java-home) JAVA_HOME_ARG="$2"; shift 2 ;;
        --java-home=*) JAVA_HOME_ARG="${1#--java-home=}"; shift ;;
        *) echo "build-native: 未知参数 $1" >&2; usage >&2; exit 2 ;;
    esac
done

OS_NAME="$(uname -s 2>/dev/null || echo unknown)"
case "$OS_NAME" in
    Linux*) ;;
    *)
        echo "build-native: [$OS_NAME] ANGLE 预留占位：Windows/macOS 桌面原生 3D 本次未验证。" >&2
        echo "build-native: 请安装 ANGLE（libEGL/libGLESv2 + 头文件）并设置 ROBOPARTY_ANGLE_SDK；" >&2
        echo "build-native: 将 ANGLE 库放到 desktop/build/native 或 ROBOPARTY_DESKTOP_NATIVE_DIR，构建脚本/加载器已预留入口。" >&2
        exit 0
        ;;
esac

if [[ -z "$JAVA_HOME_ARG" ]]; then
    if [[ -n "${JAVA_HOME:-}" && -f "$JAVA_HOME/include/jni.h" ]]; then
        JAVA_HOME_ARG="$JAVA_HOME"
    elif [[ -x "$(dirname "$(dirname "$(readlink -f "$(command -v javac 2>/dev/null || true)")")")/bin/java" ]]; then
        JAVA_HOME_ARG="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"
    fi
fi
if [[ -z "$JAVA_HOME_ARG" || ! -f "$JAVA_HOME_ARG/include/jni.h" ]]; then
    echo "build-native: 找不到含 include/jni.h 的 JDK 21；设置 JAVA_HOME 或传 --java-home" >&2
    exit 1
fi

mkdir -p "$OUT_DIR"
OUT_LIB="$OUT_DIR/librpstage.so"
CXX="${CXX:-g++}"

set -x
"$CXX" -std=c++17 -O2 -DNDEBUG -fPIC -shared -fno-exceptions -fno-rtti -Wno-unused-parameter \
    -DRP_DESKTOP -DANDROID \
    -I"$REPO_ROOT/desktop/native/include" \
    -I"$REPO_ROOT/app/src/main/cpp" \
    -I"$JAVA_HOME_ARG/include" \
    -I"$JAVA_HOME_ARG/include/linux" \
    "$REPO_ROOT/app/src/main/cpp/renderer.cpp" \
    -o "$OUT_LIB" \
    -Wl,-l:libEGL.so.1 -Wl,-l:libGLESv2.so.2 -lpthread
set +x
ls -l "$OUT_LIB"
