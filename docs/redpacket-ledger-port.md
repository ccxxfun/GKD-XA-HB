# 红包账本上游迁移记录

## 上游基线

- 仓库：<https://github.com/ccxxfun/GKD-XA-HB>
- 基线分支：`main`
- 基线提交：`0a11b1413110ec0565e7eaab75af6fe0daddd01c`（上游 v1.6.1 / versionCode 162）
- 本目录是基于上游干净工作树建立的 `ledger-port` 分支；旁边的 `GKD-XA-Upstream` 保持未修改，供逐项对照。
- 现有本地版的包名为 `li.songe.gkdx`；迁移版设为 versionCode 175 / `1.6.3`。覆盖安装仍需原安装包签名一致。

## 迁移边界与定位

合并上游时，优先保留上游实现；不要把原旧版同名文件整文件覆盖到新版本。搜索 `GKD-HB:` 可定位主要接入点。

### 新增账本业务与页面

- `gkd-app/src/main/kotlin/li/gkd/app/ledger/`：解析微信领取结果、SQLite 数据库、账本配置、导出渲染、快照、企业微信机器人推送、每日调度和完整备份恢复。
- `gkd-app/src/main/kotlin/li/gkd/app/feature/ledger/`：账本页面、模板与清洗设置、企业微信设置、路由以及可复制的微信规则示例。
- `docs/ledger.md`：使用、规则与备份说明。
- `gkd-app/src/test/kotlin/li/gkd/app/ledger/`：解析、持久化、快照、规则、导出、WeCom 与恢复测试；`a11y/LedgerAutoBackSafetyTest.kt` 保留活动页安全用例。
- `gkd-app/src/main/kotlin/li/gkd/app/ui/home/BackupOptionsDialog.kt` 及其测试：每次打开均默认不导入/导出红包明细。

### 与上游文件的最小集成点

- `gkd-app/src/main/kotlin/li/gkd/app/data/GkdAction.kt`：新增 `ledger` 动作执行器和注册项；保留上游点击、手势和动作准入实现。
- `gkd-app/src/main/kotlin/li/gkd/app/ui/app/MainNavigation.kt`：注册账本、模板设置与 WeCom 设置路由。
- `gkd-app/src/main/kotlin/li/gkd/app/ui/home/ControlPage.kt`：首页快捷入口；`SettingsPage.kt` 增加设置入口和记录备份选项。
- `gkd-app/src/main/kotlin/li/gkd/app/data/backup/BackupManager.kt`：保留上游的恢复预览、AI 凭据确认、订阅文件事务、失败恢复队列与完整归档校验；仅扩展账本配置常规备份、用户可选的记录备份和同一提交边界内的恢复。
- `gkd-app/src/main/kotlin/li/gkd/app/MainViewModel.kt` / `ui/home/SettingsVm.kt`：传递记录恢复/导出选项，未显式选择时保持安全默认值。
- `gkd-app/src/main/kotlin/li/gkd/app/App.kt`、`receiver/BootReceiver.kt`、`AndroidManifest.xml`、`util/FolderUtils.kt`：初始化及开机重建日报任务、注册接收器、添加账本文件目录。
- `gkd-app/build.gradle.kts`：保留上游 `perf` 变体；新增 code 174 / `1.6.2-beta.1`。
- `gkd-app/src/test/kotlin/li/gkd/app/data/backup/BackupFormatTest.kt`：追加账本设置路径与 JSON 往返测试，不替换上游备份回归测试。

### 延续的本地策略

`AppMeta.updateEnabled` 被明确设为 `false`，保留本地版关闭应用内更新器的选择；上游文件其余更新组件保留，便于以后需要时重新启用。若改成整目录删除更新实现，会扩大与上游的冲突面。

## 建议的后续上游同步步骤

1. 在此仓库配置/确认 `upstream` 后获取最新 `main`，为新版本建立单独分支；不要将当前 `GKD-XA-Upstream` 目录当作永久最新版本。
2. 先同步上游，再按 `GKD-HB:` 标记迁移业务：新增 `ledger/` 与 `feature/ledger/` 文件，重新适配 `GkdAction`、导航、备份事务、Settings UI、启动/manifest。
3. 保留所有新上游安全行为和新测试；版本号以本地已发布 `versionCode` 为下限递增，校验应用 ID、签名、备份数据库 schema。
4. 运行账本专用测试、备份/恢复测试、上游完整 JVM 测试和 `assembleGkdPerf`；最后在设备上核对一笔新领取、历史账目、备份选项和 WeCom 测试消息。

## 验证记录

- 上游基线核对：`git rev-parse HEAD` 为 `0a11b1413110ec0565e7eaab75af6fe0daddd01c`。
- `git diff --check`：通过。
- 静态接线检查：`python scripts/verify_ledger_port.py` 通过（653 个 Kotlin 源码/测试 UTF-8 扫描、Manifest 接收器、账本 action、导航路由、备份/恢复 hook 与动作注册回归 hook）。
- UTF-8/接口检查：备份源文件无替换字符；保留上游 `exportData(onIncomplete)` 入口；导入已预校验账本项并接入事务恢复。
- JVM/Compose/设备测试：**当前在运行 JVM 单测**。JDK 21.0.13.1 已由 DSH Python HTTPS 下载并通过官方 SHA-256；Android API 37.0 平台与 Build Tools 37.0.0 已从 Google 官方归档下载并通过仓库 SHA-1 验证，`android.jar`、`aapt.exe`、`apksigner.bat` 已实测可运行。最新命令行工具 24.0 的 Android CLI 与 Java sdkmanager 13.0 均无法获取 Google 远程包清单，因此新增并使用 `scripts/install_sdk_packages.py` 从官方归档校验后直接安装平台和 Build Tools。Gradle wrapper 已重定向至 `.local-build-tools/gradle-home`，测试任务 `:gkd-app:testGkdDebugUnitTest --no-daemon` 正在执行。
- APK：**尚未构建**。单测通过后将运行 `:gkd-app:assembleGkdPerf`；当前尚无可验证 APK 产物。

正式构建目标是 R8/资源压缩且 `debuggable=false` 的 `gkdPerf` 变体。性能变体不等于官方发布签名；覆盖安装要求签名与已安装版本相同。
