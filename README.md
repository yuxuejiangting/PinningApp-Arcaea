<div align="center">
<h1>固定应用 · Arcaea 改版（PinningApp-Arcaea）</h1>
<p>基于 <a href="https://github.com/HChenX/PinningApp">HChenX/PinningApp</a>（作者 <b>焕晨HChen</b>）的 LSPosed 插件改版</p>
<p><b><a href="README-upstream.md">原版说明（简体中文）</a> | <a href="README-en.md">Upstream README (English)</a></b></p>
</div>

> **原作者与许可**：本项目是 [HChenX/PinningApp](https://github.com/HChenX/PinningApp) 的分支（fork），原作者 **焕晨HChen（HChenX）**。代码取自上游 `master` 提交 `eb3dca7`，在其之上追加 Arcaea 改版提交；原版 README 见 [README-upstream.md](README-upstream.md)。
> 原项目与本改版均以 **GNU GPL-3.0** 发布（见 [`LICENSE`](LICENSE)）。按原项目要求：使用本模块须注明原作者与 GitHub 地址 `https://github.com/HChenX/PinningApp`。
> 本改版的修改同样以 GPL-3.0 开源，改动处在源码中以 `Arcaea mod` 注释标出。

## 这是什么

原版 PinningApp 用安卓自带的「固定应用（LockTask / 屏幕固定）」把当前应用锁在前台，并在系统界面、桌面、安全中心里补上一些拦截（屏蔽返回/上滑手势、Dock、侧边栏等）。

本改版是为 **在小米平板上玩 Arcaea（音游）** 做的：打开游戏就自动固定，防止打歌时误触手势退出；需要退出时长按音量下 2 秒解除。

## 相对原版的改动

| 功能 | 说明 | 所在源码 |
|---|---|---|
| **自动固定** | `moe.low.arc`、`moe.low.arc.offline` 进入前台（全屏窗口）时自动固定，不弹确认框。复用原版 `Settings.Global key_lock_app` → `SyLockApp` → `startSystemLockTaskMode` 链路 | `system/AutoPin.java` |
| **长按音量下 2 秒解除** | 固定期间接管音量下：按住 2 秒解除固定（震动 + 「已解除固定」提示）；短按在**松开时**降一格音量。解除后只要游戏还在前台就不会重新固定；切到别的应用/桌面或熄屏后再回来会重新固定 | `system/AutoPin.java` |
| **停用状态栏长按「锁定」** | 原版「长按状态栏窄条 1.5 秒进入固定」的锁定分支已停用（改为自动固定）；**解锁分支保留**作应急出口 | `systemui/UiLockApp.java` |
| **修复 SystemUI 崩溃** | HyperOS 的 `AutoHideController` 没有 `scheduleAutoHide()`，原版每次固定都会 `NoSuchMethodError` 让 SystemUI 崩溃（连续崩溃会触发 LSPosed 安全模式）。现已 try/catch | `systemui/UiLockApp.java` |
| **桌面 Dock 观察者防崩** | Dock 相关视图/方法缺失时不再让桌面崩溃 | `home/LockApp.java` |
| **隐藏「重启获得最佳显示」气泡** | 隐藏 size-compat 提示气泡与重启按钮（`CompatUILayout.setViewVisibility` + `updateVisibilityOfViews`）；仅 size compat、无相机控件时 `eligibleToShowLayout()` 直接返回 false（不建窗口）；兜底：0 尺寸的兼容窗口加 `FLAG_NOT_TOUCHABLE`，避免看不见的窗口吞掉全屏触摸。相机兼容控件不受影响 | `systemui/CompatHint.java` |
| **修复「解除固定后桌面上滑手势失效」** | 原版固定时会写 `Settings.Global hide_gesture_line=1` 隐藏小白条；在 HyperOS 平板上这会销毁 SystemUI 的 NavigationBar，解除固定时没人清除 `SYSUI_STATE_SCREEN_PINNING`，桌面一直停在 `GestureModeScreenPinning`，上滑回桌面/多任务全部失效。现已不再切换该设置（固定期间手势仍被 LockTask 本身与 `GestureInputHelper` hook 拦截） | `home/LockApp.java` |

构建层面：去掉了「必须存在 `local.properties`」的硬依赖、签名改为从 `local.properties` / `-P` 参数 / 环境变量读取；Java 目标版本由 20 改为 17（AGP 8.2 官方支持的 LTS）。

## 适用范围与 LSPosed 作用域

- 设备：**仅小米（MIUI / HyperOS）**。本改版只在 **小米平板 6（HyperOS，Android 14）** 上实测；手机分支沿用原版逻辑但未测试。
- 作用域（与原版相同，安装后在 LSPosed 管理器勾选并**重启**）：
  - `android`（系统框架）
  - `com.android.systemui`（系统界面）
  - `com.miui.home`（系统桌面）
  - `com.miui.securitycenter`（手机管家）
- 需要 Root + LSPosed（Zygisk）。

## 使用方法

1. 安装 APK，在 LSPosed 中启用模块并勾选上述作用域，重启。
2. 打开 Arcaea（`moe.low.arc` 或 `moe.low.arc.offline`）→ 自动进入固定（HOME、最近任务、上滑、顶部下拉都无法离开）。
3. **解除固定**：长按**音量下**约 2 秒，设备震动并提示「已解除固定」。之后可以正常回桌面。
4. 应急解除：
   - 在非全屏界面长按状态栏窄条约 1.5 秒（原版解锁分支）；
   - `adb shell settings put global key_lock_app -1`（或 root shell 执行）；
   - 重启（开机会自动清除残留的固定状态）。
5. 支持的包名写在 `system/AutoPin.java` 的 `isTarget()`，需要固定别的应用时改这里重新编译。
6. 原版的 `pm pinning -l/-s` 命令（退出固定时锁屏、固定时拒绝侧边栏）保留未改。

## 已知限制

- 类名、方法名绑定当前 HyperOS 的 MiuiSystemUI / MiuiHome / 框架实现。**系统更新后可能失效**：失效的 hook 只会在 LSPosed 日志里打一条 `E:`，不会崩溃，但功能可能缺失。
- 游戏是沉浸式全屏时状态栏出不来，状态栏长按解锁在游戏内不可用，请用长按音量下。
- 固定期间音量下被接管：短按在松开时才降一格；按住不会连续降；「电源 + 音量下」截屏组合键失效。音量上不受影响。
- `CompatHint` 是全局 hook：任何应用进入 size compat 都不再显示「重启获得最佳显示」及其按钮（需要重启应用时请手动结束再打开）。
- 固定期间桌面小白条不再被隐藏（原版会隐藏）；全屏游戏中本来也看不到小白条。
- 本插件不读写任何游戏数据、成绩或账号；不包含任何签名密钥。

## 回退

- 回到原版：卸载本 APK 后安装原版 [Releases](https://github.com/HChenX/PinningApp/releases)。**注意**：原版在 HyperOS 平板上会因 `scheduleAutoHide` 让 SystemUI 崩溃。
- 签名不同的 APK 不能覆盖安装，需要先卸载；卸载前可在 LSPosed 中先停用模块，避免作用域丢失。
- 异常时：`settings put global key_lock_app -1` 立即解除固定；若 SystemUI 连续崩溃导致 LSPosed 进入安全模式，在管理器里停用本模块并重启。

## 构建

需要 JDK 17、Android SDK（platform 34、build-tools 34）。

```bash
# 可选：发布签名（不要提交到仓库）。三选一：
#  1) local.properties（已在 .gitignore）：
#       keyStoreFile=/path/to/release.jks
#       keyStorePassword=...
#       keyAlias=...
#       keyAliasPassword=...
#  2) 环境变量：PINNING_KEYSTORE_FILE / PINNING_KEYSTORE_PASSWORD / PINNING_KEY_ALIAS / PINNING_KEY_PASSWORD
#  3) Gradle 参数：-PkeyStoreFile=... -PkeyStorePassword=... -PkeyAlias=... -PkeyAliasPassword=...
# 未提供时 release 会用本机 debug key 签名（仅供本地测试）。

./gradlew assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

更新已安装的版本时必须使用**同一把签名密钥**，否则需要先卸载。

## 致谢

- 原项目 [HChenX/PinningApp](https://github.com/HChenX/PinningApp) 及其作者 **焕晨HChen**、Pad 适配贡献者 [Sevtinge](https://github.com/Sevtinge)。
- Xposed / LSPosed、[DexKit](https://github.com/LuckyPray/DexKit)。

## 许可

GPL-3.0，见 [`LICENSE`](LICENSE)。本改版不对因使用造成的任何后果负责（见 GPL-3.0 第 15、16 条）。
