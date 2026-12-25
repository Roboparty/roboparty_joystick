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


## 3D 舞台与原生库（Linux 已验证；Windows/macOS ANGLE 预留未验证）

- 复用 Android 同一份 `app/src/main/cpp/renderer.cpp` 渲染主体（`#ifdef RP_DESKTOP` 分支）：桌面走离屏 EGL pbuffer + GLES3 + `glReadPixels` 回读 RGBA，再转为 Compose `ImageBitmap` 显示；Android `SurfaceView`/EGL/JNI 契约与场景配置、帧率/画质策略保持原样。
- 首页、控制页、发现页、确认页与配对页背景都注入同一桌面舞台：首页支持鼠标拖拽旋转、滚轮缩放、双击回正（复用共享 `HomeStageController` / `StageView` / `StageDrive` / `StageQualityPolicy`）；控制页复用共享 `ControlStageDrive`（`ControlWorkspaceRoute` 的 driveX/driveY/driveYaw）驱动步态与路线。
- 多窗口独立 renderer：每个 `DesktopRobotStage` 独立持有原生 handle，每个窗口独立 `DesktopStageTracker`；C++ 侧共享 EGL display 引用计数、每 renderer 独立 pbuffer/context，窗口关闭/切页只销毁自己的 handle，互不影响。
- 构建原生库（Gradle task，不写死本机路径，自动取当前 JDK 的 `include/jni.h`）：

```bash
./gradlew :desktop:buildDesktopNative
# 产物：desktop/build/native/librpstage.so（Linux Mesa 系统 libEGL.so.1 / libGLESv2.so.2）
```

`desktop/scripts/run-desktop.sh` 会先执行 `:desktop:buildDesktopNative` 再 `:desktop:hotRunJvm --autoReload`；也可直接使用 `desktop/scripts/build-native.sh --out <dir> --java-home <jdk>`。资源目录默认解析仓库 `app/src/main/assets`（`mesh_full.bin`、`gait.bin`、`mesh_meta.json`），Gradle 任务通过 `-Droboparty.native.dir` / `-Droboparty.assets.dir` 传入，可按需用环境变量 `ROBOPARTY_DESKTOP_NATIVE_DIR` / `ROBOPARTY_DESKTOP_ASSETS_DIR` 覆盖。
- 桌面舞台参数可通过环境变量覆盖（默认沿用原型验证值：首页 480px 宽/512 homeRes/MSAA0，控制页 640px 宽/scale 0.75/MSAA0，目标帧率仍锁 60/30）：`ROBOPARTY_DESKTOP_STAGE_HOME_PX`、`..._CONTROL_PX`、`..._HOME_RES`、`..._HOME_MSAA`、`..._CONTROL_SCALE`、`..._CONTROL_MSAA`、`..._HOME_SHADOW`、`..._HOME_BG`、`..._CONTROL_SHADOW`、`..._CONTROL_BG`。
- 无坐标调试/验证：首页注册语义动作 `home.stage.view`（只读视角摘要）、`home.stage.rotate.left/right/up/down`、`home.stage.zoom.in/out`、`home.stage.reset`；桌面 `stage status` 命令只读输出当前窗口原生舞台 `active/scene/lifecycle/frames/size/view_yaw/view_pitch/view_zoom/scene_state/drive_x/drive_y/drive_yaw/created/destroyed`，用于验证真实帧、驱动与切页释放/重建；与 Android 共享同一语义动作名。
- Linux 下 Skiko UI 继续使用软件渲染（`skiko.renderApi=SOFTWARE`），与 Mesa llvmpipe EGL 离屏上下文隔离；控制页 30fps 时间分频复用共享 `StageQualityPolicy.nextPacingTick`。
- **Windows/macOS 预留（本次未验证）**：`desktop/scripts/build-native.sh` 对非 Linux 平台输出 ANGLE 接入说明占位（不生成 Linux `.so`）；`DesktopNativeHost` 会按平台名解析 `rpstage.dll` / `librpstage.dylib`，并在设置了 `ROBOPARTY_ANGLE_LIB_DIR`（或 `ROBOPARTY_ANGLE_SDK` / `-Droboparty.angle.dir`）时先加载 ANGLE 的 `libEGL`/`libGLESv2`。本次未在 Windows/macOS 实际构建/运行，也未声称通过。

## 目录

- `src/jvmMain/kotlin/com/roboparty/desktop/Main.kt`：双窗口与灯窗入口、控制口启动与窗口注册。
- `DesktopControl.kt` / `DesktopLiveSession.kt`：桌面平台后端、HTTP 控制口、窗口命令注册表。
- `DesktopSessionController.kt`、`DesktopPlatform.kt`、`DesktopStores.kt`、`DesktopPairing.kt`、`DesktopViewport.kt`：共享 UI 会话编排、文件存储与视口/多屏几何。
- `scripts/run-desktop.sh`：启动桌面双窗口预览（热重载；先构建桌面原生库）。
- `scripts/build-native.sh`：桌面原生 `librpstage.so` 构建脚本（Linux Mesa；非 Linux 为 ANGLE 预留占位）。
- `native/include/`：桌面原生编译所需 Khronos EGL/GLES3 与日志兼容头文件。
- `scripts/ctl`：本机控制口 CLI 包装（`--help` 为唯一用法来源）。
- `src/jvmTest/kotlin/com/roboparty/desktop/`：存储/几何/会话/控制/命令与 HTTP+CLI 语义测试。

## 键盘、外接手柄与振动（Linux 已验证键盘/适配器/假 rumble；真实外接手柄与 rumble 未验证）

- 桌面输入统一通过共享 `GamepadInputService` 适配器输出与 Android 相同的 `RawInput`/`AxesState`，走同一 `InputMerger` / `AbComboArbiter` / `SettingsNavGesture` / 控制链路；窗口失焦发送取消事件释放全部按住的按键/摇杆（不触发单键确认/返回），文本输入框聚焦时键盘不透传手柄映射。
- 键位（`ctl --window <handheld|tablet> input desktop keys` 可查看；`input desktop key <KEY> [--state down|up|tap]` 走同一适配器映射）：
  - 十字键/方向：`Up`/`Down`/`Left`/`Right`（方向键）
  - 左摇杆：`W`(上) `S`(下) `A`(左) `D`(右)
  - 右摇杆：`I`(上) `K`(下) `J`(左) `L`(右)
  - A/B/X/Y：`Z`=A、`X`=B、`C`=X、`V`=Y
  - LB/RB：`Q`/`E`；LT/RT：`R`/`F`；START/SELECT：`Enter`/`Backspace`
  - A+B 组合停止：同时按住 `Z` + `X` 满 1 秒
- 外接手柄使用 Jamepad/SDL2 封装（`com.badlogicgames.jamepad:jamepad:2.30.0.0`，原生库随依赖打包），热插拔轮询并按标准键位/轴输出 `RawInput`；Linux 无外接手柄时自动降级为空源并记录 `DesktopGamepad` 日志，键盘仍完整可用。真实外接手柄与真实 rumble 本次无硬件未验证。
- 形态策略：掌机窗口始终按真机自带实体按键 `hasGamepad=true` 显示键帽/焦点形态；平板窗口仅检测到外接手柄时 `hasGamepad=true` 显示键帽，键盘输入不改变平板形态。`input desktop status` 输出 `focused/builtin_gamepad/external_gamepad/has_gamepad/text_focus/pressed/axes` 及最近一次振动结果便于验证。
- 振动保持共享 `HapticsEngine` 策略（设置开关 + 掌机终端 + 冷却 + 无马达静默降级）：桌面 `DesktopHapticsVibrator` 把“振/停”时序用 `HapticsRumbleMapper` 分段映射到外接手柄左右马达 rumble；无手柄时返回失败并记录 `Haptics` 日志，不改变业务状态。
- 调试/自动化语义入口（仅桌面本机控制口，无硬件环境验证用）：`input desktop focus <on|off>`、`input desktop key <KEY> [--state down|up|tap]`、`input desktop fake-gamepad <on|off>`（假外接手柄热插拔；rumble 写入日志 `FakeRumble` 假接收器）、`input desktop keys`。
