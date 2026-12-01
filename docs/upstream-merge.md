# 上游同步与本地功能保留策略

## 结论

上游代码同步**可以保留**本地善款账本，但不能仅凭“文件还在”认为完整保留。账本是横跨动作、规则、解析、UI、导航、持久化、构建与测试的纵向功能；同步上游时若只保留主要页面，仍可能出现 `ledger` 动作无法识别、规则导入成功却不执行、入口消失或数据迁移丢失。

当前 checkout 在这个工作环境中没有可读取的 `.git/config`、Git 可执行文件/远程记录。因此这次评估依据工作树源码和 README 中声明的来源关系，**不能确认远程是否可直接 fast-forward，也没有做合并或同步上游操作**。

## 本地功能边界

善款账本的改动不是单一目录：

- `gkd-app/src/main/kotlin/li/gkd/app/ledger/`：账本数据模型、解析器、SQLite、存储、渲染和快照。
- `gkd-app/src/main/kotlin/li/gkd/app/feature/ledger/`：账本页面、设置页、ViewModel 和完整红包规则例子。
- `gkd-app/src/main/kotlin/li/gkd/app/data/GkdAction.kt`：注册并执行 `action: 'ledger'`；这是规则动作入口，不能丢。
- `gkd-app/src/main/kotlin/li/gkd/app/ui/app/MainNavigation.kt`：将账本路由注册到应用导航。
- `gkd-app/src/main/kotlin/li/gkd/app/ui/home/SettingsPage.kt`：设置入口。
- `gkd-app/src/test/kotlin/li/gkd/app/ledger/`：解析、规则、持久化、导出和页面行为回归测试。
- `docs/ledger.md`、本地应用规则文件及构建版本配置：使用和打包层。

文件可在上游同步时被整体覆盖、删除或重命名。尤其是上游 `GkdAction`、导航、设置页及规则模型的结构演进，需要逐处人工移植/合并。

## 数据兼容

账本独立存于应用私有数据库 `gongde_ledger.db`，当前 SQLite schema version 为 1；同一包名、同一签名的覆盖安装通常保留应用数据，但这不等于数据库 schema 自动兼容。若改表结构，必须增加迁移和升级测试；当前 `onUpgrade` 是空实现，不能把它视作已有迁移保障。

应用升级还受 Android 包名、签名、versionCode 和存储路径迁移影响。项目 README 已要求升级前导出备份，并指出较新私有目录不一定能被旧版直接读取。手工同步上游前后应检查这些标识与目录逻辑，不要通过卸载来“解决”合并问题。

本地订阅文件 `wechat-redpacket-ledger.local.json5` 是独立配置，不会随着源码合并自动变成手机运行配置；同步后需确认已导入的本地订阅仍保留并包含 `ledger` 动作规则。动作不存在或新版过滤/解析规则字段变化时，规则文本即使还在也可能不再运行。

## 推荐同步方式

1. 先为工作树、手机账本数据和本地订阅各自做备份；确认可以还原。
2. 建立/确认自己的 Git 分支和 `upstream` remote；同步前记下基线 commit。当前 checkout 没有可验证的 Git remote，先恢复仓库历史/remote 信息再执行合并。
3. 获取上游更新后，在单独分支做 merge 或 rebase；不直接覆盖整个 `gkd-app/src/main`，也不把 `GkdAction.kt`、导航文件或设置页按上游版本整文件替换。
4. 对本地账本目录与上游同名文件分别 diff，优先用小而清楚的提交/补丁移植。若上游已加入类似能力，保留上游新架构，再将账本业务逻辑适配到新接口，而不是用旧文件覆盖上游。
5. 执行账本与规则测试、全量 Kotlin 测试和构建；检查数据库升级、包名/签名/versionCode、订阅 JSON 解析与 `ledger` 动作可执行性。
6. 在设备上安装前备份账本，验证升级后历史记录数量不变、手动领取和自动领取都能入账，再检查自动返回与日报。

## 同步验收清单

- [ ] 账本设置入口仍可达，导航 route 已注册。
- [ ] `ActionPerformer.getAction("ledger")` 能取回 `Ledger`，且结算规则具有正确 activity 范围。
- [ ] 结算入账规则没有重新引入 `preKeys: [1, 2]`；手动领取仍可走通。
- [ ] 微信红包关键规则保留所需完整窗口匹配，并与上游无障碍引擎语义兼容。
- [ ] `LedgerCoreTest`、`LedgerRuleTest`、`LedgerPersistenceTest`、导出/页面测试通过。
- [ ] 若 schema 变化，旧版数据库升级测试通过；版本回退策略明确。
- [ ] Debug/Perf APK 身份和签名符合覆盖安装条件；更新后账本与订阅均保留。
- [ ] 手机上的数据库旧记录、日报、本地规则和新手动领取记录逐项核验。

**简答：**按上述策略同步，可以把本地功能无损保留下来；但这是一次需要逐点移植和升级验收的维护工作，并非自动保证。当前最敏感的断点是 `GkdAction` 的 `ledger` 动作注册、数据库迁移、导航/入口以及手动领取规则的无前置条件。
