<a id="top"></a>

<p align="center">
  <a href="README.md">English</a> &nbsp; / &nbsp; <strong>简体中文</strong>
</p>

<a href="https://github.com/Roboparty/roboparty_joystick/releases/latest">
  <img src="assets/hero.jpg" alt="Roboparty Joystick 控制界面" width="100%">
</a>

<h1 align="center">Roboparty Joystick</h1>

<p align="center">
  面向 Roboparty 机器人的 Android 控制端。<br>
  物理手柄、触屏摇杆、protobuf over WSS 机器人链路、遥测和技能动作集中在一个控制台中。
</p>

<p align="center">
  <a href="https://github.com/Roboparty/roboparty_joystick/actions/workflows/build-apk.yml"><img src="https://img.shields.io/github/actions/workflow/status/Roboparty/roboparty_joystick/build-apk.yml?branch=main&style=flat-square&label=%E6%9E%84%E5%BB%BA" alt="构建"></a>
  <a href="https://github.com/Roboparty/roboparty_joystick/releases/latest"><img src="https://img.shields.io/github/v/release/Roboparty/roboparty_joystick?display_name=tag&sort=semver&style=flat-square&label=%E6%9C%80%E6%96%B0%E7%89%88%E6%9C%AC" alt="最新版本"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0--or--later-2563EB?style=flat-square" alt="许可证"></a>
  <a href="obtainium://add/https://github.com/Roboparty/roboparty_joystick"><img src="https://img.shields.io/badge/Get%20it%20on-Obtainium-7C3AED?style=flat-square&logo=android&logoColor=white" alt="Get it on Obtainium"></a>
  <a href="https://github.com/Roboparty/roboparty_joystick/releases/latest"><img src="https://img.shields.io/badge/%E4%B8%8B%E8%BD%BD-%E6%9C%80%E6%96%B0%20APK-16A34A?style=flat-square&logo=github&logoColor=white" alt="下载最新 APK"></a>
</p>

---

## 不被黑盒限制的控制台

**Roboparty Joystick 是面向真实机器人的 Android 操作控制台。** 它把 protobuf over WSS 机器人链路、手柄输入、触屏控制、遥测、技能动作和带锁存的软件停止流程集中到一个界面中。

<table width="100%">
<thead>
<tr><th align="left" width="33%">控制</th><th align="left" width="33%">连接</th><th align="left" width="34%">运行</th></tr>
</thead>
<tbody>
<tr><td valign="top">双虚拟摇杆、物理手柄、四态控制工作台和 50 Hz 控制包发送。</td><td valign="top">protobuf over WSS 是 rp_server 的传输方式。认证使用配对密钥的 ECDSA 挑战（Android Keystore）。</td><td valign="top">电池/IMU/电机遥测（隐藏 diag 广播）、可靠技能动作、软件停止锁存和 OTA 更新（隐藏 ota 广播）。</td></tr>
</tbody>
</table>

<p align="center"><sub>让操作员在同一个视图里看到机器人状态和下一步动作。</sub></p>

## 发布与更新

点击上方 Obtainium 徽章，或打开最新 GitHub Release。带版本标签的 CI 构建会发布签名 `app-release.apk` 和 SHA-256 校验文件。`KEYSTORE_BASE64` 必须保存持久化的 release 签名密钥，确保后续版本可以正常升级。

## 功能特性

### 核心控制
- **控制通道**：WSS `/ws` —— 控制帧与遥测走 protobuf 二进制帧，认证 / 租约 / 心跳 / 技能动作走 JSON 文本帧，带显式控制租约
- **手柄输入**：支持物理游戏手柄（摇杆、按键、十字键）
- **触屏操控**：虚拟摇杆圆盘，支持触屏拖拽控制
- **高频发送**：50Hz 控制包发送频率（20ms/帧）
- **按键映射**：A/B/X/Y、LB/RB/LT/RT、十字键、摇杆按下（L3/R3）
- **急停保护**：停止按钮或 A+B 同时按住满 1s 发送锁存软件停止，四阶段反馈（已发请求 → 已收到 → 已确认停止 / 未收到确认）；15s 超时对齐服务端 5s SIGTERM + SIGKILL 停止流程。A+B 按住期间控制页停止按钮**外侧**红色进度条在 1s 内转满（检测到实体手柄时显示），提前松开归零；两键曾同时按下后，全部松开前不会误触发复位/失能/返回等单键动作。确认停止后若后续断连仍保持已确认停止，连接中断事实单独展示。这只是软件请求，不等同硬件急停或电机断电确认。

### 控制工作台（T-10/T-10b/T-11b/T-13/T-14）
- **深色 HUD + 原生 3D 舞台**：控制页复用 `RobotStage` 原生 T14 场景，按设备能力选档并在 90Hz 屏锁 60fps（或显式 30fps），非运动/异常状态冻结当前画面并始终标注“状态示意”；支持第三/第一视角切换。
- **四态与真实状态**：失能/使能/复位/推理步骤条与状态请求通过现有控制帧按钮路径发脉冲（X/A/B）并等待 `SkillState` 快照确认；复位确认“周围无人”、失能确认吊绳支撑；机器人不支持的“复位直接回使能”保持锁定，不伪造状态。
- **模式/策略以 deploy 上报为准**：`SkillState.active_policy` 映射 `default`=行走、`amp`=奔跑、`soft`=跟随，奔跑/跟随复用行走动画；`available_policies` 来自机器人策略目录，App 不硬编码本地模式选择。掌机显示键帽提示与 LT/RT 转向按钮，平板显示模式菜单与水平虚拟转向摇杆。
- **输入门禁**：复用现有摇杆死区单位圆、`InputMerger`、`ControlSnapshot`、租约与技能锁定规则；未连接/未持权/异常/安全须知或确认弹窗期间禁用并归零运动输入。
- **停止后结束控制**：软件停止确认会终止推理节点，其析构调用 `deinit_motors()` 使电机失能；从该状态点「结束控制」时直接清除停止锁存并进入 T-23，不再弹吊绳/失能确认，也不等待推理退出后会变成 stale 的 `disabled` 状态快照。

### 认证与安全
- **三步认证**：AuthRequest → Challenge → ChallengeResponse → Token
- **挑战-响应认证**：在 `/ws` 上带内完成，使用 Android Keystore 的 ECDSA-P256，由已配对 App 公钥验签
- **密钥存储**：使用 Android Keystore 加密，APK 内不再硬编码；旧「设置 → 授权与绑定」入口按 HTML 隐藏，绑定/信任管理在「我的设备」与 `pair`/`auth` 广播命令中完成
- **身份校验**：认证前用绑定的 TLS SPKI pin 校验 `GET /identity` 的证书/设备公钥指纹与协议能力；SN 只在「关于设备」展示，不阻断连接
- **6 位配对码**：在发现/配对流程（或 `pair start` / `pair submit` 广播命令）发起配对请求，机器人日志打印 6 位一次性码；输入后登记 App 公钥（EC P-256，Keystore 私钥）并自动保存 TLS pin/设备身份
- **Token 自动续期**：Token 过期自动重连
- **心跳保活**：定期心跳检测连接状态

### 技能动作系统
- **可靠传输**：两阶段 ACK 确认机制（ACK1 收到确认 + ACK2 执行完成）
- **单动作约束**：同一时间只能执行一个动作
- **预定义动作**：握手、鞠躬、挥手、点头、跳舞等
- **滑动执行**：技能库面板支持滑动手势触发动作

### OTA 自更新
- **版本检查**：通过独立的 OTA 服务 UDP 查询最新版本
- **HTTP 下载**：APK 文件下载，支持进度查询（`ota status`）、SHA-256 校验（兼容旧 MD5）
- **系统安装**：通过 FileProvider 调用系统安装器
- **独立配置**：OTA 服务器地址可独立配置（`config set ota.host/ota.port`）
- **UI 隐藏**：旧设置页 OTA 入口按 HTML 隐藏，能力保留在 `ota status|check|download|install` 广播命令，复用同一 `OtaManager`

### UI 界面
- **单一自适应壳层**：按 RP UX/UI V0.1 深色原型实现首页、设备发现/AP 密码、灯色/6 位码配对、占用页、确认机器人、安全须知、控制工作台、我的设备、设置中心（运动/手柄/关于）与使用引导
- **机器人舞台**：原生 GLES 3.2 `RobotStage`（状态示意、首页按需渲染、控制页 60/30fps）
- **旧功能入口隐藏**：旧悬浮球/诊断卡、输入调试浮层与旧设置子页（网络、授权、屏幕、语音、音量、OTA 等）不再占界面；BMS/IMU/电机/输入调试、OTA、语音配置、音量、屏幕、网络与授权绑定能力保留在 adb 广播命令（见下方「旧功能隐藏广播命令」）
- **隐藏负载测试**：`loadtest` 广播命令可调起渲染压力页、HUD、画质/帧率覆写与模拟负载

## 桌面预览（Linux 已验证；Windows/macOS 预留未验证）

仓库是**单一 KMP 构建**：`:shared` 承载同一套 Compose UI、状态机、ViewModel 编排、虚拟机器人、命令核心与平台接口（`commonMain` + `jvmCommonMain`），`:protocol` 承载共享 protobuf 生成代码，`:app` 是 Android 应用与真实平台适配，`:desktop` 是桌面预览宿主。已去掉 Hilt/KSP，Android 与桌面统一使用普通构造函数注入 + 显式组合根（Android `AppGraph`、桌面手工装配），共享层零 DI 框架依赖。

- **运行 / 热重载**：`desktop/scripts/run-desktop.sh` 自动定位/接受 JDK 21，先构建桌面原生 3D 库，再执行 `:desktop:hotRunJvm --autoReload`（Compose Hot Reload 1.3.0）。用法见 `desktop/scripts/run-desktop.sh --help`、`desktop/scripts/build-native.sh --help`。
- **双独立窗口**：`掌机`（视口 808.4×454.7dp、config 808×383dp、自带实体手柄形态）与 `平板`（1280×800dp、config 1280×746dp、仅接入外接手柄时显示键帽形态）。窗口内容区严格等于设备视口 dp，不提供桌面专用顶部切页条/按钮。两窗口各自独立 profile（Linux `$XDG_DATA_HOME`/`~/.local/share/roboparty-joystick/profiles/{handheld,tablet}`、Windows `%LOCALAPPDATA%`、macOS `Application Support`）、独立虚拟机器人/绑定/设置/路由；首次启动干净，需在关于应用页连点版本 10 次解锁开发者模式。
- **同一套流程**：发现、灯色/6 位码配对（含独立亮灯窗口，由 `ColorFlashSchedule` 驱动）、确认、安全须知、完整控制工作台（四态、摇杆/转向、停止四阶段、A+B 按住 1s、控制权、结束控制）、设置 4 组、开发者/虚拟机器人、我的设备/信任列表、使用引导与关于/设备详情全部运行同一份共享 UI 与业务逻辑；虚拟机器人模拟器的异常/特殊状态只由共享命令核心显式注入。
- **本机回环 HTTP + CLI 控制口**：桌面宿主只监听 **127.0.0.1**，在用户数据目录写 `control-port` 端口文件，命令语法、返回格式 `ok ...`/`err code=N ...` 与退出码 0–6 和 Android adb 广播共用同一命令核心。用法见 `desktop/scripts/ctl --help`：

```bash
desktop/scripts/ctl windows
desktop/scripts/ctl --window handheld status
desktop/scripts/ctl --window tablet ui route settings --tab about
desktop/scripts/ctl --window handheld dev on
desktop/scripts/ctl --window handheld virtual add 客厅
desktop/scripts/ctl --window handheld ui nodes
desktop/scripts/ctl --window handheld ui click home.nav.settings
```

  HTTP：`GET /windows`、`GET /health`、`POST /command?window=<handheld|tablet>`（请求体为命令文本，响应 `ok ...`/`err code=N ...` 且带 `X-Command-Code`）。命令在目标窗口的 UI/主调度线程执行；平台不支持命令明确报错（如真实 Wi-Fi、音量、OTA、Android 负载测试）。`ROBOPARTY_DESKTOP_CONTROL_PORT=off` 可关闭控制口；端口可用 `--control-port` / `--control-port-file` 或环境变量配置。
- **键盘 / 外接手柄 / 振动**：键盘输入进入与 Android 相同的 `GamepadInputService`/`RawInput`/`InputMerger`/`AbComboArbiter` 链路（失焦释放全部输入并锁存回中；文本框聚焦时不抢键）：
  - 十字键/方向：`Up/Down/Left/Right`；左摇杆：`W/A/S/D`；右摇杆：`I/J/K/L`
  - A/B/X/Y：`Z/X/C/V`；LB/RB：`Q/E`；LT/RT：`R/F`；START/SELECT：`Enter/Backspace`
  - A+B 按住 1s 停止：同时按住 `Z` + `X` 满 1 秒
  - 外接手柄使用跨平台 Jamepad/SDL2 适配器并支持热插拔；振动沿用共享 `HapticsEngine` 策略并映射为左右马达 rumble，无马达时静默降级并记录日志。桌面输入诊断命令：`input desktop keys|status|key|focus|fake-gamepad`（仅本机控制口）。
- **3D 舞台**：桌面复用同一份 `app/src/main/cpp/renderer.cpp` 的 `RP_DESKTOP` 分支（离屏 EGL pbuffer/GLES3 + `glReadPixels` RGBA 回读），每窗口独立 renderer；Linux 验证使用 Mesa/llvmpipe 与软件 Skiko。首页、控制页、发现页、确认页与配对背景均注入真实舞台；`home.stage.*` 语义动作与桌面只读 `stage status` 用于无坐标验证。
- **Windows/macOS（预留，本次未验证）**：已保留平台抽象、原生库名解析、ANGLE 预加载入口（`ROBOPARTY_ANGLE_LIB_DIR` / `ROBOPARTY_ANGLE_SDK`）与 `desktop/scripts/build-native.sh` 构建占位，但本次未在 Windows/macOS 实际构建/运行。真实外接手柄按键/热插拔/rumble、真实 Wi-Fi 配对、真实机器人 WSS 连接与真实运动在桌面端仍未验证。
- 完整说明与桌面平台能力边界见 [`desktop/README.md`](desktop/README.md)。Android 与桌面共用同一套 debug `ui route/nodes/click/input` 语义命令；桌面截图/自动化必须只截单窗口客户区，禁止全屏截图。

## 技术栈

| 类别 | 技术 |
|------|------|
| 语言 | Kotlin 2.2.21 |
| UI 框架 | Compose Multiplatform 1.10.3（Android + Desktop） |
| 架构 | KMP 共享模块（`:shared`）+ MVI 编排 |
| 依赖注入 | 显式组合根（无 Hilt/KSP/DI 框架） |
| 序列化 | kotlinx.serialization + protobuf-javalite（`:protocol`） |
| 协程 | Kotlin Coroutines + Flow |
| 桌面运行时 | JVM 21 + Compose Hot Reload 1.3.0 |
| 构建 | Gradle 8.13、AGP 8.11.1 |
| 最低 API | 28（Android 9.0） |
| 目标 API | 35（Android 15，compileSdk 35） |

<!--
## 项目结构

```
app/src/main/java/com/gamepad/controller/
├── data/
│   ├── config/
│   │   └── ConnectionConfig.kt          # 连接配置（WSS/OTA/失效保护）
│   ├── model/
│   │   ├── BatteryData.kt               # BMS 电池数据
│   │   ├── DeviceProfile.kt             # 手柄设备配置（轴映射/死区/按键映射）
│   │   ├── ImuData.kt                   # IMU 传感器数据
│   │   ├── MotorStatus.kt               # 电机状态
│   │   ├── SkillAction.kt               # 技能动作定义
│   │   ├── enums/
│   │   │   ├── ConnectionStatus.kt      # 连接状态枚举
│   │   │   └── GamepadButton.kt         # 手柄按键枚举
│   │   └── packet/
│   │       ├── AxesState.kt             # 摇杆/扳机轴状态
│   │       ├── ControlPacket.kt         # 控制数据包
│   │       ├── OtaPacket.kt             # OTA 版本检查数据包
│   │       ├── SkillActionPacket.kt     # 技能动作数据包
│   └── service/
│       ├── GamepadInputManager.kt       # 手柄输入管理
│       ├── OtaManager.kt                # OTA 更新管理器
│       ├── ReliableActionSender.kt      # 可靠动作发送器
├── di/
│   ├── AppModule.kt                     # 应用模块
│   └── NetworkModule.kt                 # 网络模块
├── domain/
│   ├── model/
│   │   ├── ActionRequestState.kt        # 动作请求状态
│   │   ├── OtaState.kt                  # OTA 状态
│   │   ├── RawInput.kt                  # 手柄原始输入
│   │   ├── UiIntent.kt                  # UI 意图
│   │   └── UiState.kt                   # UI 状态
│   └── service/
│       ├── ControlChannel.kt            # 控制通道接口
│       └── GamepadInputService.kt       # 手柄输入接口
└── presentation/
    ├── MainActivity.kt                  # 主 Activity
    ├── RobotControlViewModel.kt         # 主 ViewModel
    ├── components/
    │   ├── MainScreen.kt                # 主屏幕
    │   ├── RobotViewer.kt               # 机器人 Lottie 动画
    │   ├── JoystickDisc.kt              # 虚拟摇杆
    │   ├── PostureSwitcher.kt           # 姿态切换
    │   ├── SideControlBar.kt            # 侧边控制栏
    │   ├── SkillLibraryPanel.kt         # 技能库面板
    │   ├── NotificationPanel.kt         # 通知面板
    │   ├── ImuDataList.kt               # IMU 数据列表
    │   ├── ImuDetailCard.kt             # IMU 详情卡片
    │   ├── MotorStatusList.kt           # 电机状态列表
    │   ├── MotorDetailCard.kt           # 电机详情卡片
    │   ├── ConnectionDialog.kt          # 连接对话框
    │   ├── SettingsPanel.kt             # 设置面板
    │   ├── FloatingBall.kt              # 悬浮球
    │   ├── FloatingCard.kt              # 悬浮卡片
    │   ├── StatusBar.kt                 # 状态栏
    │   ├── TopNavBar.kt                 # 顶部导航
    │   └── settings/
    │       ├── NetworkSettings.kt       # 网络设置
    │       ├── AuthPasswordSettings.kt  # 授权密码设置
    │       ├── MotionSettings.kt        # 运动设置
    │       ├── VoiceSettings.kt         # 语音设置
    │       ├── VolumeSettings.kt        # 音量设置
    │       ├── AboutSettings.kt         # 关于页面
    │       └── OtaSettings.kt           # OTA 更新页面
    └── theme/
        ├── Color.kt                     # 颜色定义
        └── Theme.kt                     # 主题定义
```

-->

## 配置说明

配置文件位于 `app/src/main/assets/connection_config.json`：

```json
{
  "control": {
    "host": "192.168.50.1",
    "port": 9000,
    "tls": true
  },
  "controlParams": {
    "max_linear_velocity": 1.5,
    "max_angular_velocity": 3.0,
    "send_frequency_hz": 50
  },
  "failSafe": {
    "gamepad_timeout_ms": 500,
    "stale_packet_ms": 300
  },
  "auth": {
    "timeout_ms": 5000,
    "retry_count": 3,
    "heartbeat_interval_ms": 500,
    "heartbeat_timeout_ms": 5000,
    "reconnect_delay_ms": 2000,
    "reconnect_max_count": 5
  },
  "ota": {
    "host": "192.168.50.1",
    "port": 9001,
    "timeout_ms": 5000,
    "http_base_url": "http://192.168.50.1:8080/releases"
  }
}
```

`host` 只是默认值。连接时先探测配置的地址，不通就探测当前 WiFi 的默认网关
（掌机连机器人热点时，网关就是机器人）；控制连接建立后才把该地址写回配置。
TLS 只校验 pin，不校验主机名/SAN，所以机器人可以换到任意 IP 或热点。OTA 地址
未单独设置时跟随控制地址。

| 配置段 | 说明 |
|--------|------|
| control | 控制服务器地址和端口 |
| controlParams | 控制参数（速度、频率） |
| failSafe | 失效保护参数（手柄输入超时、数据包过期阈值） |
| auth | 认证、心跳、重连参数 |
| ota | OTA 更新服务器配置 |

**assets 只是首次安装的默认值。** 界面或 adb 命令改过的
`server.host` / `server.port` / `ota.host` / `ota.port` 落在 SharedPreferences
（`app_settings`），控制、配对、OTA 读同一份；`config unset <key|all>` 删掉覆盖后
回落到 assets。`control.tls` 和 `ota.http_base_url` 解析了但没用到（控制固定走 WSS，
APK 下载地址取 `/ota/check` 的返回值）。

## adb 命令入口

debug 包支持用 adb 直接下命令，给脚本和现场诊断用：

```bash
adb shell am broadcast \
  -n com.gamepad.controller.debug/com.gamepad.controller.command.CommandReceiver \
  -e cmd "'help'"
```

`help` 列出全部命令（`pair`、`connect`、`input`、`status`、`about` 等），ordered
broadcast 的 `result` 就是退出码（0 ok / 1 参数错 / 2 未知命令 / 3 现在做不了 /
4 非 debug 不开放 / 5 忙 / 6 执行失败）。**暴露策略**：仅 debug 构建开放命令入口
（`BuildConfig.DEBUG=true`）；`assemblePerf` 与 release 同包名/非可调试构建均返回
NOT_EXPOSED(4)，且 `CommandReceiver` 与 `CommandExecutor` 对所有命令统一门禁（包括
`loadtest`/`diag`/`ota`/`voice` 等，不单独分支）。配对、配置、状态、熄屏、音量、
语音配置、授权状态不需要界面；`screen timeout` 直接写系统
`Settings.System.SCREEN_OFF_TIMEOUT`，需要 `WRITE_SETTINGS`
（`adb shell appops set com.gamepad.controller.debug WRITE_SETTINGS allow`）；
`off` 只让 App 在前台常亮；`screen status` 只读查看当前档位与写权限。
`connect` / `disconnect` / `input` / `diag` / `ota` 需要 App 在运行（控制循环与遥测在 App 里）；
`about [refresh]` 返回最近一次读取的机器人关于信息（`refresh` 触发重新读取，
未配对时读取 `/public/about` 受限公开信息，连接后读取 `/api/about` 完整信息）。

### 旧功能隐藏广播命令

旧主界面/设置中的调试入口（旧设置子页、悬浮球/诊断卡、输入调试浮层等）已按 HTML
隐藏或移除；下列能力全部复用现有命令路由、ViewModel、服务与存储，脚本参数/退出码/
输出格式与既有命令保持兼容（`help <组>` 可查看用法）：

| 类别 | 命令 | 说明 |
|------|------|------|
| 诊断 / BMS / IMU / 电机 | `diag status`、`diag battery`、`diag imu`、`diag motors`、`diag input` | 只读实时遥测/输入调试；缺失字段输出 `none` / `available=0`，不伪造数据；需要 App 运行 |
| 悬浮球 / 诊断卡 | 已移除（不占界面）；诊断用 `diag`，急停/停止用 `stop status\|request\|resync\|clear\|ab` | 旧卡片中的功能/告警硬编码列表不再展示，真实告警见 `status` / `diag status` 的 notices |
| OTA | `ota status`、`ota check`、`ota download`、`ota install` | 复用 ViewModel 的 `OtaManager`；`check`/`download` 异步受理后轮询 `ota status`；`install` 拉起系统安装器（不绕过系统确认） |
| 语音（旧配置项） | `voice status`、`voice set disabled <on\|off>`、`voice set language <zh\|en>`、`voice set timbre <default_female\|default_male>`、`voice set listen <1..60>` | 持久化旧 VoiceSettings 配置项；当前未接入语音服务/机器人下发，不伪称生效 |
| 音量 | `volume status`、`volume set <0..max>`、`volume up [steps]`、`volume down [steps]` | 复用系统媒体音量（AudioManager STREAM_MUSIC） |
| 屏幕超时 | `screen status`、`screen timeout <sec\|off>` | 旧命令参数/输出/退出码不变；`off` = App 前台常亮 |
| 网络 | `wifi status\|scan\|connect\|disconnect`、`config dump\|set\|unset`、`connect [--host H] [--port P]`、`status`、`control request\|release` | 对应旧 NetworkSettings 的 WiFi/服务器地址/当前网络/控制权切换 |
| 授权与绑定 | `auth status`、`auth clear-key`、`pair robots\|select\|unbind\|devices\|revoke\|start\|submit\|color ...` | `auth clear-key` 等同旧「清除 App 配对密钥」，只清本机密钥，不删除绑定记录或机器人端信任记录（需 `pair revoke`） |
| 隐藏渲染负载测试 / 画质帧率覆写 | `loadtest start\|stop\|config\|pause\|resume\|sample\|status` | 调起隐藏压测页与 HUD，支持 `scene/fps/quality/scale/msaa/shadow/bg/...` 覆写；默认关闭，仅 debug 暴露 |

`pair`、`discover`、`haptics`、`battery`、`safety`、`confirm`、`stop`、`loadtest` 等
既有命令及输出保持兼容；新增命令只追加，不改变既有命令的退出码与 `key=value` 输出。

手柄设置（需要 App 在运行；与设置页「振动提示」开关共用同一状态并持久化）：
- `haptics status`：返回当前开关状态（`enabled=1|0 state=on|off`）。
- `haptics set <on|off>`：切换振动提示并持久化，设置页开关同步更新。

低电量/全局状态栏调试验收（需要 App 在运行；仅 debug 构建开放，不持久化、不写真实遥测，
也不参与任何低电量保护逻辑）：
- `battery status`：返回 `real_soc`（真实遥测，缺失为 `none`）、`injected_soc`、`effective_soc` 与 `source=real|injected|unavailable`。
- `battery set <0..100>`：受控注入有效 SOC，用于验证 ≤20% 低电量警示/≤10% 极低告警；`battery clear` 恢复真实遥测。
- 真实遥测 SOC 缺失时界面隐藏电量且不显示低电量告警，不伪造正常电量。

配对命令（异步任务受理后轮询 `pair status`）：

- 6 位码：`pair start` 发起，`pair submit <6位码>` 提交（机器人只把配对码打到服务日志）。
- 灯色：`pair color start` 发起，`pair color submit <颜色序列>` 提交，`pair color replay`
  重播，`pair color cancel` 取消并恢复默认灯色。颜色序列支持 `red yellow blue green`、
  `r y b g` 或单个 4 字母缩写（如 `RYBG`），大小写不敏感，必须恰好 4 个合法颜色。
- `pair status` 返回最近一次配对/设备管理任务结果；界面灯色配对弹窗与广播命令共用
  同一活动会话和忙碌互斥状态，同一时间只允许一个配对/设备管理任务。
- 设备管理：`pair robots`、`pair select <serial|host>`、`pair unbind <serial|host>`、
  `pair devices [--robot <serial|host>]`、`pair revoke <appKeyId> [--robot <serial|host>]`。

发现/AP 密码流程（T-02/T-03a，需要 App 在运行；与界面共用同一 ViewModel/状态模型，密码不输出、不入日志）：

- `discover scan`：触发真实 Wi-Fi 扫描（异步，之后 `discover status` 轮询）。
- `discover status`：输出当前步骤与**候选 Wi-Fi 热点**列表（`candidate_kind=wifi_hotspot`、SSID/RSSI/安全类型/是否记住密码/links=ap）；扫描阶段不能确认是机器人，只按候选热点报告，不输出密码。
- `discover select <ssid>`：展开/收起候选热点卡片。
- `discover connect <ssid> [--password <password>] [--remember 0|1]`：连接候选热点；无保存密码且未带 `--password` 时进入 T-03a AP 密码步骤，之后用 `discover password` 提交；带 `--password` 直接走同一校验/连接路径；`--remember` 控制记住密码（默认沿用界面勾选状态）。SSID 含空格用引号包裹。
- `discover password --password <password> [--remember 0|1]`：提交当前 AP 密码步骤（异步，之后 `discover status` / `status` 查询；连接成功后自动接控制通道）。
- `discover cancel`：取消 AP 密码步骤回到候选热点列表。

隐藏渲染负载测试 / HUD（仅 debug 构建开放；默认关闭，正常启动不创建额外负载线程、不显示 HUD）：

- `loadtest start [key=value ...]`：调起隐藏负载测试页并开始采样。配置键包括
  `scene=t14|home`、`fps=60|30`（拒绝 90fps）、`hud=0|1`、
  `quality=auto|full|balanced|high_res|low_msaa|low_shadow|minimal`，
  以及 `scale/msaa/shadow/bg` 显式覆盖（`auto` 或具体值）、`3d=0|1`、
  `control=0|1` + `controlHz`、`input=0|1` + `inputHz`、`comm=0|1`、
  `jointHz` + `jointDropEvery`、`nice`、`mask`（`0x` 十六进制）、`autodrag`、
  `autoDegrade=0|1`、`label`。示例：
  `loadtest start scene=t14 fps=60 hud=1 control=1 controlHz=50 input=1 inputHz=200 comm=1 jointHz=50 nice=5`
- `loadtest config key=value ...`：修改负载测试配置（重新 attach 场景/画质/帧率/负载参数）。
- `loadtest pause` / `loadtest resume`：暂停/恢复 3D 渲染；2D UI、HUD 与模拟控制/输入/回环/关节流继续运行。
- `loadtest sample`：输出当前 HUD/负载指标行（`3d_fps`、`2d_fps`、GPU/CPU/PSS/电池/关节/控制/输入/线程等），
  并触发原生 `STATS`/`CTRL`/`JOINT` 窗口日志。
- `loadtest status`：输出当前配置、设备能力探测结果和最近一次指标。
- `loadtest stop`：停止采样并隐藏隐藏页（回到正常首页）。

正常首页 3D 查看器同样会探测设备 GPU/GLES/分辨率/长边/刷新率/API/内存，应用共享画质档
（首页 proven 基线 `1024 + MSAA4`，运行时按分辨率 → MSAA → 阴影 → 背景自动降档），
高刷屏按时间节拍锁 60fps 或显式 30fps（不跑 90fps）。

## 通信协议

链路是 WSS `/ws`（子协议 `roboparty.v2.proto`）。控制帧和遥测走 protobuf 二进制帧
（一帧一个 `roboparty.v1.Envelope`），控制面仍走 JSON 文本帧。

| 消息 | 帧类型 |
|---|---|
| 控制帧、IMU / 电池 / 电机遥测、软件停止（`StopRequest`/`StopAck`）、`status` 快照、`notice` 事件、`skill_catalog`/`skill_state`/`skill_command_result`/`skill_event`、`state_sync` | protobuf 二进制 |
| 认证握手与带内续期、租约、心跳、技能动作及其 ack、错误 | JSON 文本 |

### 状态与通知

`Envelope.status`（`RobotStatus`）是全量快照——路由（`app`/`gamepad`/`idle`）、
手柄在位、推理状态，以及只用于显示的 `fields`——连接时和每次变化都推一份。
`Envelope.notice` 是一次性事件，带单调 `seq`；服务端连接时重放尾部并标
`replayed = true`，粘性通知（`PAD_BLOCKED_BY_GAMEPAD`）要等服务端条件解除。
`status.seq` 比本地水位小时说明服务端丢了历史文件：App 清空本地历史继续跑。

`RobotStatus.fields` 包含 `inference_ready` 以及真实控制停止锁存
`control_stop_latched` / `control_stop_fault`。`Envelope.skill_state`
（`SkillState`）是机器人过滤后的技能/部署状态：`state`
（`disabled`/`enabled`/`reset`/`inference`）、`resetting`、`selected_skill`、
`active_skill`、`switch_pending`、`playback_progress`、`executable_skills`、
`can_return`、deploy `active_policy`、`available_policies`、`stale`、`missing`
以及 `protect_state`（`protecting` / `disabled` / `protect_failed` / `unknown`）。
机器人状态缺失或过期会如实上报（`missing=true` / `stale=true`），不伪装正常态。

### 控制帧

`Envelope.control` 是 `ControlFrame`：`Header`（时间戳、`uint32` 序列号）、
六个 `Joystick` 轴和十个 `ButtonEvent`。轴归一化到 `[-1,1]`；`lt`/`rt` 以负的
`AXIS_LT`/`AXIS_RT` 发出（推理侧把它们当转向），按键位作为数字量兜底。

帧里不带 token：rp_server 用会话 token 鉴权。

`Envelope.state_sync`（`StateSyncRequest { request_id }`）要求 rp_server 立即
重发当前 `RobotStatus` 与 `SkillState` 快照（以及当前停止锁存字段）。机器人状态
确实不可用时快照仍保持 `stale`/`missing`；App 不会在没有新鲜机器人快照时本地清
unknown/protect 标志。

### 技能动作

旧的 JSON 文本帧仍保留两阶段确认：

```json
{
  "type": "skill_action",
  "action_id": "handshake",
  "request_id": "uuid-xxx",
  "sequence": 1,
  "timestamp": 1723024800000
}
```

`Envelope.skill_execute` / `skill_abort` 使用 protobuf 并返回同步
`SkillCommandResult`；`skill_catalog`、`skill_state`、`skill_command_result` 和
过滤后的 `skill_event` 由 rp_server 推送。事件来自机器人过滤事件，绝不本地伪造。

### 软件停止

`StopRequest.status` 为 `"request"` 或 `"clear"`。请求会同步锁存软件停止，
直到显式清除前拒绝新的 `lease.acquire`。rp_server 先立即回 `received` 回执，
受管策略进程退出（或失败）后再回最终回执：

```
客户端 -> 服务器: Envelope.stop { status: "request", request_id }
服务器 -> 客户端: Envelope.stop_ack {
  status: "received", request_id, received: true, received_at_ms,
  confirmed: false, motor_state: "unknown", estop_state: "unknown" }

服务器 -> 客户端: Envelope.stop_ack {
  status: "stopped" | "failed", request_id, received: true, confirmed,
  software_stopped, motor_state, estop_state, confirmed_at_ms, reason }

客户端 -> 服务器: Envelope.stop { status: "clear", request_id }
服务器 -> 客户端: Envelope.stop_ack { status: "cleared", request_id }
```

`software_stopped` 仅确认软件停止路径；没有可信来源时 `motor_state` 与
`estop_state` 保持 `unknown`。App 映射四阶段反馈：已发请求 -> 已收到 ->
已确认停止 / 未收到确认；15s 超时覆盖服务端 5s SIGTERM + SIGKILL 策略停止流程。
`cleared` 后需要重新申请控制权。确认停止后若后续断连仍保持已确认停止，连接中断
事实单独展示。

### 认证流程

```
客户端 → 服务器: { type: "auth_request", device_id: "xxx" }
服务器 → 客户端: { type: "challenge", challenge_code: "xxx" }
客户端 → 服务器: { type: "challenge_response", signature: "ECDSA-P256(...)" }
服务器 → 客户端: { type: "auth_result", ok: true, token: "xxx" }
```

## 构建与运行

### 环境要求

- Android Studio Hedgehog 或更高版本（Android 目标）
- JDK 21（桌面/KMP 构建必需；Android 保持 Java 17 字节码兼容）
- Android SDK platform 35 与 build-tools 35.0.0（compileSdk 35）
- Android NDK `26.1.10909125` 与 CMake `3.22.1`（编译原生 GLES 3.2 `librpstage.so` 渲染器，C++17）
- 桌面（Linux 已验证）：系统 Mesa `libEGL.so.1` / `libGLESv2.so.2` 与 `g++`；
  Windows/macOS 为 ANGLE 加载/构建占位，本次未验证
- `arm64-v8a` 设备/ABI（APK 打包 `lib/arm64-v8a/librpstage.so` 与原生 mesh/gait 资源）

### 构建、测试与桌面运行

```bash
export JAVA_HOME=/path/to/jdk21
export PATH="$JAVA_HOME/bin:$PATH"

# 单构建全量单测 + Android debug/perf 构建
./gradlew --offline :shared:jvmTest :desktop:jvmTest :app:testDebugUnitTest \
  :app:assembleDebug :app:assemblePerf

# 仅 Android
./gradlew --offline assembleDebug
./gradlew --offline installDebug

# 桌面原生库 + 桌面单测/构建
./gradlew --offline :desktop:buildDesktopNative :desktop:jvmTest
desktop/scripts/run-desktop.sh --help
desktop/scripts/run-desktop.sh   # 热重载预览；需要离线可把 --offline 作为 Gradle 参数透传
```

`assembleDebug` 用于 adb 广播命令；`assemblePerf` 构建同包名不可调试性能版。
两者都会编译 `arm64-v8a` 原生库。**仅 debug 构建开放广播命令入口**：perf 与 release
构建收到广播命令时统一返回 `NOT_EXPOSED`（result code 4），`loadtest` 等其他命令
同样不开放（命令表在代码中存在仅用于 `help`/单测与 debug 构建）。共享 KMP 模块另由
`:shared:jvmTest` 覆盖，桌面适配层由 `:desktop:jvmTest` 覆盖。

### 安装

```bash
./gradlew installDebug
```

## 权限说明

| 权限 | 用途 |
|------|------|
| WRITE_SETTINGS | 将熄屏超时直接写入系统设置 |
| INTERNET | WSS 网络通信 |
| ACCESS_NETWORK_STATE | 网络状态检测 |
| CHANGE_NETWORK_STATE | 网络连接变更 |
| ACCESS_WIFI_STATE | WiFi 状态检测 |
| CHANGE_WIFI_STATE | WiFi 连接变更 |
| ACCESS_FINE_LOCATION | WiFi 扫描 |
| ACCESS_COARSE_LOCATION | 粗略定位（WiFi 扫描兼容） |
| VIBRATE | 手柄震动反馈 |
| REQUEST_INSTALL_PACKAGES | OTA APK 安装 |

## License

[GPL-3.0-or-later](LICENSE)
