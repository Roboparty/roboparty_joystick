# 桌面预览（Linux 本次验证；Windows/macOS 预留）

同一套共享 Compose UI 与业务流程的桌面宿主：**掌机**与**平板**两个独立窗口，各自拥有独立 profile 存储、虚拟机器人档案与配对绑定；窗口内容区严格等于设备视口 dp，**不提供桌面专用顶部切页条/按钮**，页面入口来自共享移动端 UI，调试/自动化切页走命令行控制口。

## 启动与热重载

```bash
desktop/scripts/run-desktop.sh
```

`run-desktop.sh` 自动定位/接受 `JAVA_HOME` 的 JDK 21，默认执行 `./gradlew :desktop:hotRunJvm --autoReload`。Linux 下自动使用软件 Skiko 渲染。用户数据目录按平台惯例解析（Linux `$XDG_DATA_HOME` 或 `~/.local/share/roboparty-joystick`），profile 在 `profiles/handheld` / `profiles/tablet`；清理状态用现有命令（`dev off`、`virtual clear`、`safety reset` 等）或手动删除 profile 目录。

## 本机控制口（HTTP + CLI）

桌面宿主默认在 **仅 `127.0.0.1`** 上启动本机回环 HTTP 控制口，并在用户数据目录写入 `control-port` 端口文件；CLI `desktop/scripts/ctl` 读取该端口文件或用 `--port` 指定。

- 配置/关闭：
  - `--control-port <port|off>` 或环境变量 `ROBOPARTY_DESKTOP_CONTROL_PORT`（`off`/`disabled` 关闭；`0` 为临时端口，默认）。
  - 端口文件默认 `<用户数据目录>/roboparty-joystick/control-port`，可用 `--control-port-file <path>` 或环境变量 `ROBOPARTY_DESKTOP_CONTROL_PORT_FILE` 指定。
- 窗口选择：
  - `ctl --window handheld <command>` / `ctl --window tablet <command>`；省略 `--window` 时使用最近聚焦/第一个窗口。
  - HTTP：`GET /windows` 返回 `{"port":...,"active":"handheld","windows":["handheld","tablet"]}`；`POST /command?window=<id>` 请求体为命令文本，响应体为 `ok ...` 或 `err code=N ...`，响应头 `X-Command-Code` 为 0–6。
- 语法、返回格式与退出码 0–6（`0 ok`、`1 BAD_ARGS`、`2 UNKNOWN_CMD`、`3 NOT_READY`、`4 NOT_EXPOSED`、`5 BUSY`、`6 FAILED`）与 Android adb 广播命令共用同一共享 `CommandCore`；桌面命令在对应窗口的 UI/主调度线程执行。

```bash
# 查看端口/窗口发现
desktop/scripts/ctl windows

# 在两个窗口分别执行命令
desktop/scripts/ctl --window handheld help
desktop/scripts/ctl --window tablet app info
desktop/scripts/ctl --window handheld dev on
desktop/scripts/ctl --window handheld virtual add 客厅
desktop/scripts/ctl --window handheld virtual list
desktop/scripts/ctl --window handheld virtual select <id>
desktop/scripts/ctl --window handheld virtual prompt
desktop/scripts/ctl --window handheld status
desktop/scripts/ctl --window handheld connect
desktop/scripts/ctl --window handheld input key A --ms 50
desktop/scripts/ctl --window handheld stop status
desktop/scripts/ctl --window handheld ui route settings --tab about
desktop/scripts/ctl --window tablet ui route discover
```

### 虚拟机器人可控模拟（共享 `virtual` 调试命令）

默认虚拟机器人保持正常连接/推理/默认策略/停止回执，无随机故障、默认无遥测与技能目录；遥测、技能、断连、租约异常、状态过期/未知、停止失败/无法送达、保护状态与推理/策略只由下列显式命令注入（`--id <id>` 可指定当前选中外的虚拟机器人，Android adb 广播与桌面 CLI/HTTP 共用同一实现与返回码）：

- 遥测：`virtual telemetry status|battery <0..100>|imu [--roll --pitch --yaw]|motors [count]|reset`（结果同时进入 `diag battery/imu/motors` 与电池告警 UI）。
- 技能：`virtual skill status|catalog [list|set <id...>|default|clear]|run <id> [--progress P]|progress P|complete|abort|reset`。
- 状态/保护/推理：`virtual state status|normal|stale|unknown|body <...>|protection <...>`；`virtual inference status|start [--policy P]|stop|policy P`。
- 断连/租约/停止：`virtual link status|drop|restore`；`virtual lease status|lost|busy|held|release|takeover|outcome|clear`；`virtual stop status|normal|fail|unreachable`。
- 重置：`virtual reset [--id ID]` 清除指定/当前虚拟机器人全部模拟注入并恢复正常状态；`virtual clear` 同步清除其模拟状态。

### 命令行切页/导航与 UI 语义动作（`ui` 组）

- `ui status`：输出当前 `route=... settings_tab=...`。
- `ui route <home|discover|settings|about|developer|mydevices|guide|safety|confirm|control> [--tab motion|controller|about|developer]`：走真实界面路由 reducer 切页；`about`/`developer` 是 `settings` 对应分组别名。Android adb 入口同样支持该组命令。
- `ui nodes [prefix]`：列出当前窗口注册且可见的 UI 动作节点（`nodes=N`，每行 `id=... enabled=0|1 text=...`；文本转义/截断）；无节点返回 `ok nodes=0`。
- `ui click <id>`：在窗口 UI 主调度线程调用真实控件回调（`ok clicked id=...`）；不存在返回 `reason=node_not_found` 并带相近 ID 提示，禁用返回 `reason=node_disabled`，回调异常返回 `reason=action_failed` 不崩溃。
- `ui input <id> --text <value>`：给已注册文本输入控件走真实 `onValueChange`。
- 注册表按窗口隔离：掌机/平板各自只看到本窗口当前页面节点；界面不绘制 ID、不占布局、无可见变化；命令仍只在本机 `127.0.0.1` 控制口暴露。关键页面/控件稳定 ID 与 Android 完全一致（见 `desktop/README.md` 对应命令表与测试）。

### 桌面能力边界

- 支持：共享命令核心、配置/状态、开发者模式与虚拟机器人管理、虚拟配对/绑定、虚拟连接/控制工作台输入/停止闭环/控制权、安全须知、发现（虚拟候选）、确认页、`ui` 切页、语音设置项、授权概况等。
- 平台不支持命令返回明确错误（不静默成功）：真实 Wi-Fi（`wifi ...` → `err code=6`，提示使用虚拟机器人）、系统音量（`volume ...` → `code=3`）、系统熄屏设置（`screen timeout ...` → `code=3`；`screen status` 报告桌面无常亮/超时控制）、OTA（`ota ...` → `code=3`）、Android 负载测试页（`loadtest ...` → `code=6`）、真实机器人 `about` 读取（`code=3`）。

## 目录

- `src/jvmMain/kotlin/com/roboparty/desktop/Main.kt`：双窗口与灯窗入口、控制口启动与窗口注册。
- `DesktopControl.kt` / `DesktopLiveSession.kt`：桌面平台后端、HTTP 控制口、窗口命令注册表。
- `DesktopSessionController.kt`、`DesktopPlatform.kt`、`DesktopStores.kt`、`DesktopPairing.kt`、`DesktopViewport.kt`：共享 UI 会话编排、文件存储与视口/多屏几何。
- `scripts/run-desktop.sh`：启动桌面双窗口预览（热重载）。
- `scripts/ctl`：本机控制口 CLI 包装（`--help` 为唯一用法来源）。
- `src/jvmTest/kotlin/com/roboparty/desktop/`：存储/几何/会话/控制/命令与 HTTP+CLI 语义测试。
