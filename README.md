<a id="top"></a>

<p align="center">
  <strong>English</strong> &nbsp; / &nbsp; <a href="README_cn.md">简体中文</a>
</p>

<a href="https://github.com/Roboparty/roboparty_joystick/releases/latest">
  <img src="assets/hero.jpg" alt="Roboparty Joystick control surface" width="100%">
</a>

<h1 align="center">Roboparty Joystick</h1>

<p align="center">
  A focused Android control surface for Roboparty robots.<br>
  Physical gamepads, touch joysticks, a protobuf-over-WSS robot link, telemetry and skills in one cockpit.
</p>

<p align="center">
  <a href="https://github.com/Roboparty/roboparty_joystick/actions/workflows/build-apk.yml"><img src="https://img.shields.io/github/actions/workflow/status/Roboparty/roboparty_joystick/build-apk.yml?branch=main&style=flat-square&label=Build" alt="Build"></a>
  <a href="https://github.com/Roboparty/roboparty_joystick/releases/latest"><img src="https://img.shields.io/github/v/release/Roboparty/roboparty_joystick?display_name=tag&sort=semver&style=flat-square&label=Latest%20release" alt="Latest release"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0--or--later-2563EB?style=flat-square" alt="License"></a>
  <a href="obtainium://add/https://github.com/Roboparty/roboparty_joystick"><img src="https://img.shields.io/badge/Get%20it%20on-Obtainium-7C3AED?style=flat-square&logo=android&logoColor=white" alt="Get it on Obtainium"></a>
  <a href="https://github.com/Roboparty/roboparty_joystick/releases/latest"><img src="https://img.shields.io/badge/Download-latest%20APK-16A34A?style=flat-square&logo=github&logoColor=white" alt="Download latest APK"></a>
</p>

---

## Control Without the Black Box

**Roboparty Joystick is the Android operator console for real-time robot control.** It combines the protobuf-over-WSS robot link with gamepad input, touch control, telemetry, skill actions and a latched software stop.

<table width="100%">
<thead>
<tr><th align="left" width="33%">Control</th><th align="left" width="33%">Connection</th><th align="left" width="34%">Operations</th></tr>
</thead>
<tbody>
<tr><td valign="top">Dual virtual joysticks, physical gamepads, the four-state control workspace and 50 Hz control packets.</td><td valign="top">Protobuf over WSS is the rp_server transport. Auth uses a paired-key ECDSA challenge (Android Keystore).</td><td valign="top">Battery/IMU/motor telemetry (hidden diag commands), reliable skills, latched software stop and OTA updates (hidden ota commands).</td></tr>
</tbody>
</table>

<p align="center"><sub>Designed for operators who need the robot state and the next action in the same view.</sub></p>

## Release & Updates

Use the Obtainium badge above or open the latest GitHub Release. Tagged CI builds publish the signed `app-release.apk` and a SHA-256 checksum. `KEYSTORE_BASE64` must contain the persistent release keystore so future updates remain installable.

## Features

### Core Control
- **Control channel**: WSS `/ws` — protobuf binary control/telemetry, JSON control plane (auth, lease, heartbeat, skill actions), with explicit control lease
- **Gamepad input**: physical gamepads supported (sticks, buttons, D-pad)
- **Touch control**: virtual joystick discs with touch-drag support
- **High-frequency sending**: 50Hz control packet rate (20ms/frame)
- **Button mapping**: A/B/X/Y, LB/RB/LT/RT, D-pad, stick press (L3/R3)
- **Emergency stop**: stop button or A+B held for 1s sends a latched software stop with four-stage feedback (request sent → received → confirmed stopped / unconfirmed); timeout (15s) covers the server's 5s SIGTERM + SIGKILL policy stop flow. While A+B is held, a red progress ring outside the control-page stop button fills over the 1s window (when a physical gamepad is present) and resets on early release; once both keys were pressed together, single-key A/B actions are suppressed until both are released. A confirmed stop stays confirmed if the link drops later, with connection loss shown separately. This is a software request, not proof of hardware E-stop or motor power-off.

### Control Workspace (T-10/T-10b/T-11b/T-13/T-14)
- **Dark HUD + native 3D stage**: the control page reuses the native T14 `RobotStage` scene, picks a quality tier from device capabilities and locks to 60fps (or explicit 30fps) on high-refresh screens; non-motion/anomaly states freeze the current frame and always show the “状态示意” label. Third/first-person views can be switched.
- **Four-state flow with real status**: the disabled/enabled/reset/inference stepper sends button pulses (X/A/B) over the existing control-frame path and waits for `SkillState` confirmation; reset requires the “area clear” confirmation and disable requires the hoist/support confirmation. Transitions the robot controller cannot perform (reset back to enabled) stay locked instead of faking state.
- **Mode/strategy from deploy**: `SkillState.active_policy` maps `default`=walk, `amp`=run, `soft`=follow (run/follow reuse the walk animation); `available_policies` comes from the robot policy catalog, with no local hard-coded mode selection. Handheld shows keycap hints and LT/RT turn buttons; tablet shows the mode menu and horizontal virtual yaw stick.
- **Input gating**: reuses the existing radial-deadzone stick shaping, `InputMerger`, `ControlSnapshot`, lease and skill-lock rules; motion input is disabled and zeroed while disconnected, without lease, in anomaly/modal/safety states.
- **End control after stop**: a confirmed software stop terminates the inference node, whose destructor deinitializes the motors. Ending control from that state clears the stop latch and goes straight to T-23 without hoist/disable confirmation or waiting for a fresh `disabled` `SkillState` snapshot (which becomes stale after the node exits).

### Authentication & Security
- **Three-step authentication**: AuthRequest → Challenge → ChallengeResponse → Token
- **Challenge-response auth**: ECDSA-P256 with an Android Keystore key, verified by the paired app key in-band on `/ws`
- **Key storage**: encrypted with Android Keystore; no key is hardcoded in the APK. The legacy Settings → 授权与绑定 entry is hidden per the HTML prototype; bindings/trust are managed in My Devices and the `pair`/`auth` broadcast commands
- **SN binding**: `GET /identity` (SN from TUI) is checked before auth; a changed SN blocks the connection until the binding is cleared
- **6-digit pairing code**: start a pairing request in the discovery/pairing flow (or `pair start` / `pair submit`), read the one-time code printed in the robot service log, and enter it to register the app EC P-256 key and save the TLS pin/device identity automatically
- **Automatic token renewal**: reconnects automatically when the token expires
- **Heartbeat keep-alive**: periodic heartbeat for connection status monitoring

### Skill Action System
- **Reliable delivery**: two-phase ACK mechanism (ACK1 = received, ACK2 = executed)
- **Single-action constraint**: only one action can run at a time
- **Predefined actions**: handshake, bow, wave, nod, dance, and more
- **Swipe-triggered**: swipe gestures in the skill library panel trigger actions

### OTA Self-Update
- **Version check**: query the separate OTA service over UDP
- **HTTP download**: APK download with status polling (`ota status`), SHA-256 verification (legacy MD5 fallback)
- **System installer**: invokes the system installer via FileProvider
- **Independent config**: OTA server address is configurable separately (`config set ota.host/ota.port`)
- **Hidden UI**: the legacy settings OTA page is hidden per the HTML prototype; capabilities remain in `ota status|check|download|install` broadcast commands backed by the same `OtaManager`

### UI
- **Single adaptive shell**: dark RP UX/UI V0.1 prototype pages for Home, device discovery/AP password, color/6-digit pairing, occupied page, confirm robot, safety notice, control workspace, My Devices, Settings center (motion/controller/about) and usage guide
- **Robot stage**: native GLES 3.2 `RobotStage` (state indication, on-demand Home rendering, 60/30fps control page)
- **Legacy entries hidden**: old floating ball/diagnostic card, input debug overlay and old settings subpages (network, auth, screen, voice, volume, OTA, etc.) no longer take UI space; BMS/IMU/motor/input diagnostics, OTA, voice config, volume, screen, network and auth/binding capabilities remain available through adb broadcast commands (see “Hidden legacy broadcast commands” below)
- **Hidden load test**: `loadtest` broadcast commands open the hidden stress page, HUD, quality/fps overrides and simulated loads

## Desktop Preview (Linux verified; Windows/macOS reserved)

The repository is a **single KMP build**: `:shared` carries the shared Compose UI, state machines, ViewModel orchestration, virtual robot, command core and platform interfaces (`commonMain` + `jvmCommonMain`), `:protocol` carries the shared protobuf generated sources, `:app` is the Android application plus real platform adapters, and `:desktop` is the desktop preview host. Hilt/KSP were removed; both Android and desktop use plain constructor injection with explicit composition roots (`AppGraph` on Android, manual assembly on desktop).

- **Run / hot reload**: `desktop/scripts/run-desktop.sh` finds or accepts JDK 21, builds the desktop native 3D library and starts `:desktop:hotRunJvm --autoReload` (Compose Hot Reload 1.3.0). Use `desktop/scripts/run-desktop.sh --help`, `desktop/scripts/build-native.sh --help`.
- **Two independent windows**: `掌机` (808.4×454.7dp viewport, config 808×383dp, built-in gamepad shape) and `平板` (1280×800dp, config 1280×746dp, gamepad shape only when an external gamepad is connected). Window content equals the device viewport dp; there is no desktop-only top bar or page-switch strip. Each window has its own profile under the platform user data directory (`$XDG_DATA_HOME`/`~/.local/share/roboparty-joystick/profiles/{handheld,tablet}` on Linux, `%LOCALAPPDATA%` on Windows, `Application Support` on macOS), independent virtual robots, bindings, settings and route. The first launch is clean; developer mode is unlocked by tapping the app version 10 times on the About tab.
- **Same flows**: discovery, color/6-digit pairing (with an independent lamp window driven by `ColorFlashSchedule`), confirm, safety notice, full control workspace (four states, joystick/steer, stop four-stage, A+B hold 1s, control lease, end control), settings 4 groups, developer/virtual robots, My Devices/trust list, guide and about/details run on the shared UI and business logic. The virtual robot simulator exposes deterministic debug state injection via the shared command core.
- **Loopback HTTP + CLI control**: the desktop host listens on **127.0.0.1 only**, writes a `control-port` file under the user data directory and accepts the same command syntax/exit codes 0–6 as the Android adb broadcast core. Use `desktop/scripts/ctl --help`:

```bash
desktop/scripts/ctl windows
desktop/scripts/ctl --window handheld status
desktop/scripts/ctl --window tablet ui route settings --tab about
desktop/scripts/ctl --window handheld dev on
desktop/scripts/ctl --window handheld virtual add 客厅
desktop/scripts/ctl --window handheld ui nodes
desktop/scripts/ctl --window handheld ui click home.nav.settings
```

  HTTP: `GET /windows`, `GET /health`, `POST /command?window=<handheld|tablet>` (body is command text; response `ok ...` / `err code=N ...` with `X-Command-Code`). Commands execute on the target window's UI/main dispatch thread. Unsupported desktop commands return an explicit error (e.g. real Wi-Fi, volume, OTA, Android load test). `ROBOPARTY_DESKTOP_CONTROL_PORT=off` disables the loopback server; `--control-port` / `--control-port-file` or environment variables configure the port.
- **Keyboard / gamepad / haptics**: keyboard input enters the same `GamepadInputService`/`RawInput`/`InputMerger`/`AbComboArbiter` chain (focus loss releases all inputs and requires recentering; text fields do not steal keys while focused):
  - D-pad/arrows: `Up/Down/Left/Right`; left stick: `W/A/S/D`; right stick: `I/J/K/L`
  - A/B/X/Y: `Z/X/C/V`; LB/RB: `Q/E`; LT/RT: `R/F`; START/SELECT: `Enter/Backspace`
  - A+B hold 1s stop: hold `Z` + `X` for 1 second
  - External gamepads use the cross-platform Jamepad/SDL2 adapter with hot-plug; haptics follows the shared `HapticsEngine` policy and maps vibration to left/right rumble, or silently degrades when no motor is available. Desktop input diagnostics: `input desktop keys|status|key|focus|fake-gamepad` (loopback control only).
- **3D stage**: the desktop reuses the same `app/src/main/cpp/renderer.cpp` (`RP_DESKTOP` offscreen EGL pbuffer/GLES3 + `glReadPixels` RGBA readback), with one renderer per window; Linux verification uses Mesa/llvmpipe and software Skiko. Home, control, discovery, confirm and pairing pages use the real stage; `home.stage.*` semantic actions and desktop-only `stage status` support coordinate-free checks.
- **Windows/macOS (reserved, not verified in this release)**: platform abstractions, native library name resolution, ANGLE preload hooks (`ROBOPARTY_ANGLE_LIB_DIR` / `ROBOPARTY_ANGLE_SDK`) and `desktop/scripts/build-native.sh` placeholders are present, but Windows/macOS were not actually built or run. Real external gamepad buttons/hot-plug/rumble, real Wi-Fi pairing, real robot WSS connection and real motion remain unverified on desktop.
- Full details and platform capability boundaries: [`desktop/README.md`](desktop/README.md). Android and desktop share the same debug `ui route/nodes/click/input` semantic command set; desktop screenshots/automation must target a single window (no full-screen capture).

## Tech Stack

| Category | Technology |
|----------|------------|
| Language | Kotlin 2.2.21 |
| UI framework | Compose Multiplatform 1.10.3 (Android + Desktop) |
| Architecture | KMP shared module (`:shared`) + MVI orchestration |
| Dependency injection | Explicit composition root (no Hilt/KSP/DI framework) |
| Serialization | kotlinx.serialization + protobuf-javalite (`:protocol`) |
| Coroutines | Kotlin Coroutines + Flow |
| Desktop runtime | JVM 21 + Compose Hot Reload 1.3.0 |
| Build | Gradle 8.13, AGP 8.11.1 |
| Min API | 28 (Android 9.0) |
| Target API | 34 (Android 14; compileSdk 35) |

<!--
## Project Structure

```
app/src/main/java/com/gamepad/controller/
├── data/
│   ├── config/
│   │   └── ConnectionConfig.kt          # Connection config (WSS/OTA/fail-safe)
│   ├── model/
│   │   ├── BatteryData.kt               # BMS battery data
│   │   ├── DeviceProfile.kt             # Gamepad device profile (axis/deadzone/button mapping)
│   │   ├── ImuData.kt                   # IMU sensor data
│   │   ├── MotorStatus.kt               # Motor status
│   │   ├── SkillAction.kt               # Skill action definitions
│   │   ├── enums/
│   │   │   ├── ConnectionStatus.kt      # Connection status enum
│   │   │   └── GamepadButton.kt         # Gamepad button enum
│   │   └── packet/
│   │       ├── AxesState.kt             # Stick/trigger axis state
│   │       ├── ControlPacket.kt         # Control packet
│   │       ├── OtaPacket.kt             # OTA version check packet
│   │       ├── SkillActionPacket.kt     # Skill action packet
│   └── service/
│       ├── GamepadInputManager.kt       # Gamepad input manager
│       ├── OtaManager.kt                # OTA update manager
│       ├── ReliableActionSender.kt      # Reliable action sender
├── di/
│   ├── AppModule.kt                     # Application module
│   └── NetworkModule.kt                 # Network module
├── domain/
│   ├── model/
│   │   ├── ActionRequestState.kt        # Action request state
│   │   ├── OtaState.kt                  # OTA state
│   │   ├── RawInput.kt                  # Raw gamepad input
│   │   ├── UiIntent.kt                  # UI intents
│   │   └── UiState.kt                   # UI state
│   └── service/
│       ├── ControlChannel.kt            # Control channel interface
│       └── GamepadInputService.kt       # Gamepad input interface
└── presentation/
    ├── MainActivity.kt                  # Main Activity
    ├── RobotControlViewModel.kt         # Main ViewModel
    ├── components/
    │   ├── MainScreen.kt                # Main screen
    │   ├── RobotViewer.kt               # Robot Lottie animation
    │   ├── JoystickDisc.kt              # Virtual joystick
    │   ├── PostureSwitcher.kt           # Posture switcher
    │   ├── SideControlBar.kt            # Side control bar
    │   ├── SkillLibraryPanel.kt         # Skill library panel
    │   ├── NotificationPanel.kt         # Notification panel
    │   ├── ImuDataList.kt               # IMU data list
    │   ├── ImuDetailCard.kt             # IMU detail card
    │   ├── MotorStatusList.kt           # Motor status list
    │   ├── MotorDetailCard.kt           # Motor detail card
    │   ├── ConnectionDialog.kt          # Connection dialog
    │   ├── SettingsPanel.kt             # Settings panel
    │   ├── FloatingBall.kt              # Floating ball
    │   ├── FloatingCard.kt              # Floating card
    │   ├── StatusBar.kt                 # Status bar
    │   ├── TopNavBar.kt                 # Top navigation bar
    │   └── settings/
    │       ├── NetworkSettings.kt       # Network settings
    │       ├── AuthPasswordSettings.kt  # Authorization password settings
    │       ├── MotionSettings.kt        # Motion settings
    │       ├── VoiceSettings.kt         # Voice settings
    │       ├── VolumeSettings.kt        # Volume settings
    │       ├── AboutSettings.kt         # About page
    │       └── OtaSettings.kt           # OTA update page
    └── theme/
        ├── Color.kt                     # Color definitions
        └── Theme.kt                     # Theme definitions
```

-->

## Configuration

The configuration file is located at `app/src/main/assets/connection_config.json`:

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

`host` is only the default. On connect the app probes the configured address and,
if it fails, the current Wi-Fi gateway (the robot is the gateway on its own
hotspot); once the control connection is up it stores that address. TLS
verification uses the pin only — hostname/SAN is not checked, so the robot can move to any
IP or hotspot. The OTA host follows the control address unless it was set explicitly.

| Section | Description |
|---------|-------------|
| control | Control server address and port |
| controlParams | Control parameters (velocity, frequency) |
| failSafe | Fail-safe parameters (gamepad input timeout, stale packet threshold) |
| auth | Authentication, heartbeat, and reconnection parameters |
| ota | OTA update server configuration |

**The asset is only the first-run default.** `server.host` / `server.port` /
`ota.host` / `ota.port` are persisted in SharedPreferences (`app_settings`) the
first time the UI or an `adb` command changes them, and control, pairing and
OTA all read that one copy. `config unset <key|all>` drops the override and
falls back to the asset again. `control.tls` and `ota.http_base_url` are parsed
but not used (control is always WSS; APK download uses the URL returned by
`/ota/check`).

## adb Commands

Debug builds also take commands over adb, for scripted setup and diagnostics:

```bash
adb shell am broadcast \
  -n com.gamepad.controller.debug/com.gamepad.controller.command.CommandReceiver \
  -e cmd "'help'"
```

`help` lists the available commands (`pair`, `connect`, `input`, `status`, ...).
The ordered broadcast's `result` is the exit code (0 ok, 1 bad args, 2 unknown,
3 not ready, 4 not exposed on non-debug, 5 busy, 6 failed). **Exposure policy**: only debug
builds expose the command entry (`BuildConfig.DEBUG=true`); `assemblePerf` and release
(non-debuggable, perf shares the `.debug` package) return NOT_EXPOSED(4), and both
`CommandReceiver` and `CommandExecutor` gate every command consistently (including
`loadtest`/`diag`/`ota`/`voice`; no special-case branch). Pairing, config, status,
screen timeout, volume, voice config and auth status work without the UI; `connect` /
`disconnect` / `input` / `diag` / `ota` need the app running because the control loop and
telemetry live there. `screen timeout` writes `Settings.System.SCREEN_OFF_TIMEOUT` directly
and therefore needs `WRITE_SETTINGS` (grant with
`adb shell appops set com.gamepad.controller.debug WRITE_SETTINGS allow`); `off` only
keeps the screen on while the app is in the foreground; `screen status` reads the current
mode and write permission.

### Hidden legacy broadcast commands

Legacy UI entries (old settings subpages, floating ball/diagnostic card, input debug
overlay, etc.) are hidden or removed per the HTML prototype; the capabilities below reuse
the existing command router, ViewModel, services and stores. Existing script arguments,
exit codes and output formats stay compatible (`help <group>` prints usage):

| Category | Commands | Notes |
|----------|----------|-------|
| Diagnostics / BMS / IMU / motors | `diag status`, `diag battery`, `diag imu`, `diag motors`, `diag input` | Read-only live telemetry/input debug; missing fields report `none` / `available=0`, never fake data; requires the app running |
| Floating ball / diagnostic card | Removed (hidden UI); diagnostics use `diag`, stop uses `stop status\|request\|resync\|clear\|ab` | Old hardcoded function/warning lists are no longer shown; real notices are in `status` / `diag status` |
| OTA | `ota status`, `ota check`, `ota download`, `ota install` | Reuses the ViewModel `OtaManager`; `check`/`download` accept async jobs then poll `ota status`; `install` opens the system installer (no bypass) |
| Voice (legacy config) | `voice status`, `voice set disabled <on\|off>`, `voice set language <zh\|en>`, `voice set timbre <default_female\|default_male>`, `voice set listen <1..60>` | Persists the legacy VoiceSettings fields; no voice service/robot dispatch is wired yet, so it never claims real effect |
| Volume | `volume status`, `volume set <0..max>`, `volume up [steps]`, `volume down [steps]` | Reuses system media volume (AudioManager STREAM_MUSIC) |
| Screen timeout | `screen status`, `screen timeout <sec\|off>` | Legacy arguments/output/exit codes unchanged; `off` = app foreground always-on |
| Network | `wifi status\|scan\|connect\|disconnect`, `config dump\|set\|unset`, `connect [--host H] [--port P]`, `status`, `control request\|release` | Covers legacy NetworkSettings WiFi/server address/current network/control lease actions |
| Authorization / binding | `auth status`, `auth clear-key`, `pair robots\|select\|unbind\|devices\|revoke\|start\|submit\|color ...` | `auth clear-key` matches the legacy “clear app pairing key”: clears only the local key, keeps bindings and robot trust records (`pair revoke` handles those) |
| Hidden render load test / quality-fps overrides | `loadtest start\|stop\|config\|pause\|resume\|sample\|status` | Opens the hidden stress page and HUD; supports `scene/fps/quality/scale/msaa/shadow/bg/...` overrides; off by default, debug exposure only |

Existing `pair`, `discover`, `haptics`, `battery`, `safety`, `confirm`, `stop`, `loadtest`
commands and outputs remain compatible; new commands are additive and keep the existing
`key=value` output and exit codes.

Controller settings (requires the app running; shares the same persisted state as the settings-page haptics toggle):
- `haptics status`: print the current switch state (`enabled=1|0 state=on|off`).
- `haptics set <on|off>`: toggle haptics and persist it; the settings-page switch updates to match.

Battery/global-status-bar debug verification (requires the app running; debug builds only, not persisted,
never writes real telemetry, and does not take part in any low-battery protection logic):
- `battery status`: print `real_soc` (real telemetry, `none` when unavailable), `injected_soc`,
  `effective_soc`, and `source=real|injected|unavailable`.
- `battery set <0..100>`: inject the effective SOC for controlled ≤20% low-battery / ≤10% critical-alert
  verification; `battery clear` restores real telemetry.
- When real telemetry SOC is unavailable the UI hides the battery pill and shows no battery alert
  instead of inventing a normal value.

Pairing commands run as async jobs; poll `pair status` after the accepted reply:

- 6-digit code: `pair start`, then `pair submit <6-digit code>` (the robot only
  prints the code to its service log).
- LED colors: `pair color start`, `pair color submit <sequence>`,
  `pair color replay`, `pair color cancel`. The sequence accepts
  `red yellow blue green`, `r y b g`, or a single 4-letter abbreviation such as
  `RYBG` (case-insensitive); exactly 4 valid colors are required.
- `pair status` returns the latest pairing/device-management result. The LED
  pairing dialog and broadcast commands share the same active session and busy
  exclusion, so only one pairing or device-management task can run at a time.
- Device management: `pair robots`, `pair select <serial|host>`,
  `pair unbind <serial|host>`, `pair devices [--robot <serial|host>]`,
  `pair revoke <appKeyId> [--robot <serial|host>]`.

Discovery / AP password flow (T-02/T-03a; requires the app to be running and
shares the same ViewModel/state model as the UI; passwords are never printed or logged):

- `discover scan`: trigger a real Wi-Fi scan (async; poll `discover status`).
- `discover status`: print the current step and **candidate Wi-Fi hotspot** list
  (`candidate_kind=wifi_hotspot`, SSID/RSSI/security/remembered/links=ap); scanning
  cannot verify robot identity, so entries stay candidates and never include the password.
- `discover select <ssid>`: expand/collapse a candidate hotspot card.
- `discover connect <ssid> [--password <password>] [--remember 0|1]`: connect a
  candidate hotspot; without a saved password or `--password` it enters the T-03a
  AP password step (submit with `discover password`); with `--password` it runs the
  same validation/connect path; `--remember` controls saving the password. Quote SSIDs
  containing spaces.
- `discover password --password <password> [--remember 0|1]`: submit the active AP
  password step (async; poll `discover status` / `status`; a successful link proceeds
  to the normal control connection).
- `discover cancel`: cancel the AP password step and return to the candidate list.

Hidden render load test / HUD (debug builds; off by default — normal app launch
does not create extra load threads or show the HUD):

- `loadtest start [key=value ...]`: open the hidden load-test page and start
  sampling. Config keys include `scene=t14|home`, `fps=60|30` (90fps is rejected),
  `hud=0|1`, `quality=auto|full|balanced|high_res|low_msaa|low_shadow|minimal`,
  explicit `scale/msaa/shadow/bg` overrides (`auto` or values), `3d=0|1`,
  `control=0|1` + `controlHz`, `input=0|1` + `inputHz`, `comm=0|1`,
  `jointHz` + `jointDropEvery`, `nice`, `mask` (`0x` hex), `autodrag`,
  `autoDegrade=0|1`, `label`. Example:
  `loadtest start scene=t14 fps=60 hud=1 control=1 controlHz=50 input=1 inputHz=200 comm=1 jointHz=50 nice=5`
- `loadtest config key=value ...`: update the load-test config (stage re-attaches
  with the new scene/quality/fps/load options).
- `loadtest pause` / `loadtest resume`: pause/resume the 3D renderer while 2D UI,
  HUD and simulated control/input/comm/joint loads keep running.
- `loadtest sample`: print the current HUD/load metrics line (`3d_fps`, `2d_fps`,
  GPU/CPU/PSS/battery/joint/control/input/threads) and trigger native
  `STATS`/`CTRL`/`JOINT` window logs.
- `loadtest status`: print current config, device capability probe result and
  latest metrics.
- `loadtest stop`: stop sampling and hide the hidden page (returns to normal HOME).

The normal HOME 3D viewer also probes device GPU/GLES/resolution/long edge/refresh/
API/memory, applies the shared quality tiers (proven HOME baseline `1024 + MSAA4`,
with runtime frame-time auto-degrade via resolution → MSAA → shadow → background),
and time-paces high-refresh displays to 60fps or explicit 30fps (never 90fps).

## Communication Protocol

The link is WSS `/ws` with the `roboparty.v2.proto` subprotocol. Control and
telemetry are protobuf binary frames (one `roboparty.v1.Envelope` per frame);
the control plane stays JSON text frames.

| Messages | Frame type |
|---|---|
| Control frames, IMU / battery / motor telemetry, software stop (`StopRequest`/`StopAck`), `status` snapshots, `notice` events, `skill_catalog`/`skill_state`/`skill_command_result`/`skill_event`, `state_sync` | protobuf binary |
| Auth handshake and in-band renewal, lease, heartbeat, skill actions and their acks, errors | JSON text |

### Status and Notices

`Envelope.status` (`RobotStatus`) is a full snapshot — route
(`app`/`gamepad`/`idle`), gamepad presence, inference state and display-only
`fields` — sent on connect and on every change. `Envelope.notice` is a one-shot
event with a monotonic `seq`; the server replays the tail on connect with
`replayed = true`, and sticky notices (`PAD_BLOCKED_BY_GAMEPAD`) stay until the
condition behind them is resolved. A `status.seq` lower than the local
watermark means the server lost its history file: the app drops its own history
and keeps going.

`RobotStatus.fields` includes `inference_ready` and the real control stop latch
truth `control_stop_latched` / `control_stop_fault`. `Envelope.skill_state`
(`SkillState`) is the robot's filtered motion/deploy state: `state`
(`disabled`/`enabled`/`reset`/`inference`), `resetting`, `selected_skill`,
`active_skill`, `switch_pending`, `playback_progress`, `executable_skills`,
`can_return`, deploy `active_policy`, `available_policies`, `stale`, `missing`,
and `protect_state` (`protecting` / `disabled` / `protect_failed` / `unknown`).
Missing or expired robot status is reported truthfully (`missing=true` /
`stale=true`), never as normal state.

### Control Frame

`Envelope.control` is a `ControlFrame`: a `Header` (timestamp, `uint32`
sequence), six `Joystick` axes and ten `ButtonEvent` entries. Axes are
normalised to `[-1,1]`. `lt`/`rt` go out as negative `AXIS_LT`/`AXIS_RT`
because inference reads them as yaw, with the button bit as the digital
fallback.

The frame carries no token: rp_server authorises from the session token.

`Envelope.state_sync` (`StateSyncRequest { request_id }`) asks rp_server to
immediately re-send the current `RobotStatus` and `SkillState` snapshots (plus
current stop-latch fields). Snapshots stay `stale`/`missing` when the robot
status is actually unavailable; the app never clears unknown/protection flags
locally without a fresh robot snapshot.

### Skill Action

Legacy JSON text frames still use a two-phase ack:

```json
{
  "type": "skill_action",
  "action_id": "handshake",
  "request_id": "uuid-xxx",
  "sequence": 1,
  "timestamp": 1723024800000
}
```

`Envelope.skill_execute` / `skill_abort` use protobuf and return a synchronous
`SkillCommandResult`; `skill_catalog`, `skill_state`, `skill_command_result` and
filtered `skill_event`s are pushed by rp_server. Events are filtered robot events
and are never fabricated locally.

### Software Stop

`StopRequest.status` is `"request"` or `"clear"`. A request latches the software
stop synchronously and rejects new `lease.acquire` requests until explicitly
cleared. rp_server sends an immediate `received` receipt, then the final receipt
after the managed policy process exits (or fails):

```
Client -> Server: Envelope.stop { status: "request", request_id }
Server -> Client: Envelope.stop_ack {
  status: "received", request_id, received: true, received_at_ms,
  confirmed: false, motor_state: "unknown", estop_state: "unknown" }

Server -> Client: Envelope.stop_ack {
  status: "stopped" | "failed", request_id, received: true, confirmed,
  software_stopped, motor_state, estop_state, confirmed_at_ms, reason }

Client -> Server: Envelope.stop { status: "clear", request_id }
Server -> Client: Envelope.stop_ack { status: "cleared", request_id }
```

`software_stopped` confirms only the software stop path; `motor_state` and
`estop_state` remain `unknown` unless a verified source exists. The app maps
feedback in four stages: request sent (`已发请求`) -> received (`已收到`) ->
confirmed stopped (`已确认停止`) / unconfirmed (`未收到确认`); timeout is 15 s to
cover the server's 5 s SIGTERM + SIGKILL policy stop flow. After `cleared`, the
client must acquire the control lease again. A confirmed stop remains confirmed
if the connection drops later, while the connection interruption is shown as
separate truth.

### WSS control (recommended)

Requires rp_server 1.7.0 or newer: the app dials `/ws` and authenticates in-band, which older servers reject.

Set `control.tls` to `true` for WSS. Pair first by starting a 6-digit code session from the app (the robot prints only the code), then the app signs the challenge with its Keystore EC key; TLS is pinned to the saved TLS SPKI pin from the signed pairing payload.

### Authentication Flow

```
Client → Server: { type: "auth_request", device_id: "xxx" }
Server → Client: { type: "challenge", challenge_code: "xxx" }
Client → Server: { type: "challenge_response", signature: "ECDSA-P256(...)" }
Server → Client: { type: "auth_result", ok: true, token: "xxx" }
```

## Build & Run

### Requirements

- Android Studio Hedgehog or later (Android targets)
- JDK 21 (required by the desktop/KMP build; Android compiles to Java 17 bytecode compatibility)
- Android SDK platform 35 and build-tools 35.0.0 (compileSdk 35)
- Android NDK `26.1.10909125` and CMake `3.22.1` (builds the native GLES 3.2
  `librpstage.so` renderer; C++17)
- Desktop (Linux verified): system Mesa `libEGL.so.1` / `libGLESv2.so.2` and `g++`;
  Windows/macOS are reserved placeholders (ANGLE load/build hooks, not verified)
- `arm64-v8a` device/ABI (the app packages `lib/arm64-v8a/librpstage.so` and
  the native mesh/gait assets)

### Build, test and desktop run

```bash
export JAVA_HOME=/path/to/jdk21
export PATH="$JAVA_HOME/bin:$PATH"

# full unit tests + Android debug/perf builds (single KMP build)
./gradlew --offline :shared:jvmTest :desktop:jvmTest :app:testDebugUnitTest \
  :app:assembleDebug :app:assemblePerf

# Android only
./gradlew --offline assembleDebug
./gradlew --offline installDebug

# Desktop native library + desktop tests/build
./gradlew --offline :desktop:buildDesktopNative :desktop:jvmTest
desktop/scripts/run-desktop.sh --help
desktop/scripts/run-desktop.sh   # hot reload preview; add --offline via Gradle args if needed
```

`assembleDebug` is needed for adb broadcast commands; `assemblePerf` builds the
non-debuggable same-package perf variant. Both build the `arm64-v8a` native library.
**Only debug builds expose the broadcast command entry**: perf and release builds return
`NOT_EXPOSED` (result code 4) for every command, including `loadtest` (the command table
exists in code only for `help`/unit tests and debug builds). The shared KMP module is also
covered by `:shared:jvmTest` and the desktop adapters by `:desktop:jvmTest`.

## Permissions

| Permission | Purpose |
|------------|---------|
| WRITE_SETTINGS | Apply screen-off timeout to system settings |
| INTERNET | WSS network communication |
| ACCESS_NETWORK_STATE | Network state detection |
| CHANGE_NETWORK_STATE | Network connection changes |
| ACCESS_WIFI_STATE | WiFi state detection |
| CHANGE_WIFI_STATE | WiFi connection changes |
| ACCESS_FINE_LOCATION | WiFi scanning |
| ACCESS_COARSE_LOCATION | Coarse location (WiFi scanning compatibility) |
| VIBRATE | Gamepad vibration feedback |
| REQUEST_INSTALL_PACKAGES | OTA APK installation |

## License

[GPL-3.0-or-later](LICENSE)
