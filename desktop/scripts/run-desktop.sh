#!/usr/bin/env bash
# 启动桌面双窗口预览（Compose Hot Reload）。
# 自动接受外部 JAVA_HOME 或查找本机 JDK 21，不写死任何机器绝对路径。
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"

usage() {
    cat <<'USAGE'
用法: desktop/scripts/run-desktop.sh [--help]

说明:
  - 启动桌面预览双窗口（掌机 / 平板）与 Compose Hot Reload 自动重载。
  - 自动接受外部 JAVA_HOME 或查找 JDK 21（不写死机器路径）。
  - 启动前先构建桌面原生 3D 库（:desktop:buildDesktopNative），再执行
    ./gradlew :desktop:buildDesktopNative :desktop:hotRunJvm --autoReload。
  - 用户数据目录/控制口可用 ROBOPARTY_DESKTOP_CONTROL_PORT、
    ROBOPARTY_DESKTOP_CONTROL_PORT_FILE 配置；页面/窗口通过
    desktop/scripts/ctl --help 查看控制口用法。
  - 其余参数透传给 Gradle（如 --offline、-D...）。

示例:
  desktop/scripts/run-desktop.sh
  desktop/scripts/run-desktop.sh --help
USAGE
}

case "${1:-}" in
    -h|--help)
        usage
        exit 0
        ;;
esac

java_major() {
    local java_bin="$1"
    [[ -x "$java_bin" ]] || return 1
    local version
    version="$("$java_bin" -version 2>&1 | awk -F'"' '/version/ {print $2; exit}')"
    [[ -n "$version" ]] || return 1
    if [[ "$version" == 1.* ]]; then
        echo "$version" | cut -d. -f2
    else
        echo "${version%%.*}"
    fi
}

find_jdk21() {
    local candidates=()
    if [[ -n "${JAVA_HOME:-}" ]]; then
        candidates+=("$JAVA_HOME")
    fi
    if command -v java >/dev/null 2>&1; then
        local java_real
        java_real="$(readlink -f "$(command -v java)" 2>/dev/null || command -v java)"
        candidates+=("$(dirname "$(dirname "$java_real")")")
    fi
    for root in \
        "${HOME:-}/.jdks" \
        "${HOME:-}/.sdkman/candidates/java" \
        "/usr/lib/jvm" \
        "/usr/lib64/jvm" \
        "/opt/java" \
        "/Library/Java/JavaVirtualMachines"; do
        [[ -d "$root" ]] || continue
        while IFS= read -r -d '' candidate; do
            if [[ -x "$candidate/bin/java" ]]; then
                candidates+=("$candidate")
            elif [[ -x "$candidate/Contents/Home/bin/java" ]]; then
                candidates+=("$candidate/Contents/Home")
            fi
        done < <(find "$root" -maxdepth 2 -mindepth 1 -print0 2>/dev/null)
    done

    local seen=" "
    for candidate in "${candidates[@]}"; do
        [[ -n "$candidate" ]] || continue
        [[ "$seen" == *" $candidate "* ]] && continue
        seen="$seen$candidate "
        if [[ "$(java_major "$candidate/bin/java" 2>/dev/null || true)" == "21" ]]; then
            echo "$candidate"
            return 0
        fi
    done
    return 1
}

if ! FOUND_JAVA_HOME="$(find_jdk21)"; then
    echo "未找到 JDK 21：请设置 JAVA_HOME 指向 JDK 21，或安装 JDK 21 后重试。" >&2
    exit 1
fi
export JAVA_HOME="$FOUND_JAVA_HOME"
export PATH="$JAVA_HOME/bin:$PATH"

cd "$REPO_ROOT"
exec ./gradlew :desktop:buildDesktopNative :desktop:hotRunJvm --autoReload "$@"
