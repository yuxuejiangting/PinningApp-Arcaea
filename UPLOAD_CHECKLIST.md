# 上传 GitHub 前检查清单（PinningApp-Arcaea）

> 已推送仓库：GitHub Fork **`yuxuejiangting/PinningApp-Arcaea`**（上游 `HChenX/PinningApp`，GPL-3.0，`fork: true`），改动位于分支 `arcaea-mod`（`master` 为上游基线）。下面保留仓库确认项与发布说明，供发布 Release / 打 tag 时参考。

## 1. 仓库与提交

- [x] 仓库：GitHub Fork `HChenX/PinningApp` → `yuxuejiangting/PinningApp-Arcaea`（public，fork），改动在分支 `arcaea-mod`；README 顶部与源码文件头均注明原作者焕晨HChen、上游仓库。
- [x] 提交作者：`yuxuejiangting <146424239+yuxuejiangting@users.noreply.github.com>`。
- [ ] 是否发布 Release APK，以及用哪把**发布密钥**签名（见第 4 节）。用户设备上已安装的版本用的是本地 debug key，换密钥后需要先卸载。

## 2. 不能进仓库的文件（推送前 `git status` / `git ls-files` 核对）

- `local.properties`（含 SDK 路径 / 签名口令）— 已在 `.gitignore`
- 任何 `*.jks`、`*.keystore`、`*.apk`、`*.aab`、`*.idsig`、`signing.properties` — 已在 `.gitignore`
- `app/build/`、`build/`、`.gradle/`、`.idea/workspace.xml` 等 IDE / 构建产物 — 已在 `.gitignore`
- 设备序列号、本机用户名路径（如 `C:\Users\...`、`E:\...`）、adb 日志、截图、LSPosed 日志
- 游戏 APK、谱面、成绩、存档、账号信息（本仓库本来就不需要任何这些）

快速自检命令：

```bash
git ls-files | grep -Ei '\.(jks|keystore|apk|aab|idsig)$|local\.properties' && echo "!! 有敏感文件"
git grep -nEi 'storePassword\s*=|keyPassword\s*=|C:\\\\Users|/Users/|serial' -- . ':!UPLOAD_CHECKLIST.md' && echo "!! 请检查上面的命中"
git log -p upstream/master..arcaea-mod | grep -Ei 'password|keystore' | grep -v 'PINNING_\|keyStorePassword /\|signProp\|storePassword signProp\|keyPassword signProp'
```

## 3. GPL-3.0 合规

- [ ] 保留原 `LICENSE`（GPL-3.0）原样，不得改成其他许可。
- [ ] 保留原源码文件头中的 GPL 声明与 `Copyright (C) 2023-2024 PinningApp Contributions`；新增文件已带同样的头并注明来源。
- [ ] README 顶部保留原作者 **焕晨HChen** 与 `https://github.com/HChenX/PinningApp` 地址（原项目明确要求「任何使用本模块必须注明作者和 GitHub 地址」）。
- [ ] 发布 APK 时同时提供对应源码（推送的 tag / commit 即可满足 GPL 的源码提供义务），Release 说明里写明对应的 commit。
- [ ] 不要使用原作者的名义发布；Release 标题写明是「Arcaea 改版」。

## 4. 签名准备（本地）

- 生成独立发布密钥（只保存在本机或 CI Secret 中）：
  `keytool -genkeypair -v -keystore pinningapp-arcaea-release.jks -alias pinning -keyalg RSA -keysize 2048 -validity 10000`
- 构建时通过 `local.properties`、环境变量 `PINNING_KEYSTORE_FILE / PINNING_KEYSTORE_PASSWORD / PINNING_KEY_ALIAS / PINNING_KEY_PASSWORD` 或 `-P` 参数注入，见 README「构建」。
- 不提供签名时 release 会用 debug key（仅本地测试用，不要拿来发布）。

## 5. Release 命名与说明（建议）

- Tag：`v1.0-arcaea.1`；APK 文件名：`PinningApp-Arcaea-v1.0-arcaea.1.apk`。
- 说明模板：
  - 基于 HChenX/PinningApp（GPL-3.0）的 Arcaea 改版；原作者：焕晨HChen。
  - 新增：Arcaea 自动固定、长按音量下 2 秒解除、隐藏「重启获得最佳显示」气泡。
  - 修复：HyperOS 上 SystemUI 因 `scheduleAutoHide` 崩溃；解除固定后桌面上滑手势失效；兼容提示窗口吞触摸。
  - 已测：小米平板 6 / HyperOS / Android 14。其他机型未测试。
  - 作用域：android、com.android.systemui、com.miui.home、com.miui.securitycenter；安装后重启。
  - 已知限制与回退：见 README。
  - 对应源码 commit：`<hash>`。

## 6. CI 建议（可选）

- GitHub Actions：`actions/setup-java@v4`（temurin 17）+ `gradle/actions/setup-gradle` + `./gradlew assembleRelease`。
- 签名用仓库 Secrets：把 keystore 做 base64 存 `PINNING_KEYSTORE_B64`，在 job 中解码到 runner 临时目录，再通过上述 4 个环境变量注入；**不要**把 keystore 或解码后的文件提交或作为 artifact 上传。
- PR 构建不注入签名（走 debug key），仅 tag 构建签名并上传 Release。

## 7. 推送步骤（由有凭据的主会话执行）

```bash
git remote add origin https://github.com/yuxuejiangting/PinningApp-Arcaea.git   # Fork 自 HChenX/PinningApp
git push -u origin arcaea-mod
```
