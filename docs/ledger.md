# 红包账本（GKD 内置）

这是集成在 GKD-XA 里的微信红包账本：记录领取红包的发送人、金额和祝福语，直接复用 GKD 的无障碍节点和规则引擎。

## 数据流

```text
GKD 规则匹配领取结果页
  → action: "ledger"（新增的规则动作）
  → 读取当前窗口全部 text / content-desc
  → 解析 发送人 / 金额 / 备注
  → 备注清洗（默认祝福语、多词删除、替换）
  → SQLite: gongde_ledger.db
  → 生成 files/ledger/YYYY-MM-DD_红包记录.txt
  → 可选：自动按返回键回到聊天
```

## 构建

需要 JDK 21、Android SDK 37（`platforms;android-37.0`、`build-tools;37.0.0`）：

```powershell
./gradlew :gkd-app:assembleGkdDebug
```

Debug 版包名带 `.debug`；日常测试也可以构建 `assembleGkdPerf`。

> Windows 下如果项目或 SDK 路径含中文，AIDL 生成的 Java 文件可能因编码报错；建议把项目和 Android SDK 都放在纯 ASCII 路径（例如 `D:\code\...`）。

## 使用

1. 打开 GKD-XA 首页 → **快捷入口** → **红包账本**；
2. 点 **复制自动领取入账规则**；
3. 首页 → 订阅 → **本地订阅** → 应用规则 → 添加，粘贴复制的完整微信应用规则；在已有的微信应用内添加规则组时也可粘贴同一份内容；
4. **打开本地订阅总开关**，确认“功能类-自动领取红包并入账”规则组已启用；
5. **停用其他订阅里的“功能类-自动领取红包”规则组**（例如 id667 订阅中的微信规则组 5）。旧组会在结算页直接点击返回，与新组同时启用会产生冲突；
6. 领一个红包，回到 **红包账本** 查看当日记录和日报。是否自动返回聊天由“红包模板”中的自动返回设置控制。

应用内复制的是包含“点击别人发的红包 → 点击开 → 结算页入账”三步的完整规则，内容见下方 **自定义规则(自用)**，并与 [LedgerRoutes.kt](../gkd-app/src/main/kotlin/li/gkd/app/feature/ledger/LedgerRoutes.kt) 中的 `LEDGER_RULE_EXAMPLE` 保持一致。结算页入账规则不依赖前两步的 `preKeys`，所以用户手动点开并领取的红包也会统计。

## 自定义规则(自用)

以下是自用的微信自动领取与红包账本规则。两步领取动作分别加了 500 ms 和 1000 ms 固定匹配延时，放慢连续触发节奏；不是随机延时。复制整个对象，按上方步骤粘贴到本地订阅的微信应用规则中，并停用会在红包结果页直接返回的旧规则组。

```js
// GKD-XA 本地应用规则：自动领取微信红包并在结算页入账
// 粘贴到 首页-订阅-本地订阅-应用规则-微信。请替换原自动领取规则组，避免重复启用旧的“结算页返回”规则。
// 规则 3 使用 ledger 动作：入账成功后才按红包账本设置返回；解析失败时会留在页面等待重试。
{
  id: 'com.tencent.mm',
  name: '微信',
  groups: [{
  key: 5,
  enable: true,
  name: '功能类-自动领取红包并入账',
  desc: '自动领取私聊/群聊红包，结算页成功入账后再返回',
  fastQuery: true,
  rules: [
    {
      key: 1,
      name: '点击别人发的红包',
      matchDelay: 500,
      matches: [
        'LinearLayout[childCount=1] >2 @FrameLayout[clickable=true] >3 [childCount=1] <2 LinearLayout +(1,2) RelativeLayout > [text="微信红包"]',
      ],
      matchRoot: true,
      snapshotUrls: [
        'https://i.gkd.li/i/18134826',
        'https://i.gkd.li/i/24347101',
        'https://i.gkd.li/i/26586606',
      ],
      excludeSnapshotUrls: [
        'https://i.gkd.li/i/18134823',
        'https://i.gkd.li/i/18134833',
      ],
      activityIds: [
        '.ui.LauncherUI',
        '.ui.chatting.variants.ChattingMainUI',
      ],
    },
    {
      key: 2,
      name: '点击红包-开',
      matchDelay: 1000,
      preKeys: [1],
      matches: [
        '@Button[desc="开" || desc="開"] -(2,3) LinearLayout >2 [text$="红包" || text$="紅包"]',
      ],
      matchRoot: true,
      snapshotUrls: [
        'https://i.gkd.li/i/18134828',
        'https://i.gkd.li/i/21177180',
        'https://i.gkd.li/i/25901145',
        'https://i.gkd.li/i/25315061',
      ],
      excludeSnapshotUrls: [
        'https://i.gkd.li/i/12567698',
      ],
      activityIds: [
        '.plugin.luckymoney.ui.LuckyMoney',
      ],
    },
    {
      key: 3,
      name: '红包结算后先入账再返回',
      // 不设置 preKeys：用户手动点开红包时不会经过规则 1/2，但结果页仍应入账。
      matches: [
        '@ImageView[desc="返回"] +n LinearLayout >8 [text$="红包" || text$="紅包"]',
      ],
      matchRoot: true,
      action: 'ledger',
      actionCd: 1000,
      actionMaximum: 1,
      resetMatch: 'activity',
      priorityTime: 30000,
      priorityActionMaximum: 1,
      snapshotUrls: [
        'https://i.gkd.li/i/18134829',
        'https://i.gkd.li/i/18135031',
        'https://i.gkd.li/i/23825631',
        'https://i.gkd.li/i/24414957',
        'https://i.gkd.li/i/25315062',
      ],
      activityIds: [
        '.plugin.luckymoney.ui.LuckyMoney',
      ],
    },
  ],
  }],
}
```

最后一步使用 `action: 'ledger'`，覆盖 `.plugin.luckymoney.ui.LuckyMoney` 前缀的领取结果页面，并从完整窗口匹配（`matchRoot: true`），避免事件来源只是子节点时漏触发。它仅在解析并接受入账后返回；页面文字尚未加载完整时返回失败，保留动作次数以等待重试。每个结果页面最多成功执行一次。

安装更新 APK 会保留既有订阅和开关，**仍需核对本地订阅已开启、新规则已导入、旧红包规则组已停用**。仅更新安装包不会自动完成这些配置。

账目以数据库为准。日报文件或自定义模板出错时，页面仍显示已保存的明细和合计，并单独提示日报错误；模板错误会显示默认摘要。返回账本页面会自动刷新。

账本明细卡片支持手动编辑**昵称**与**祝福语/备注**。保存后自动重新清洗备注并刷新日报、时间区间统计和导出；金额、收款时间不变。若要改金额，可删除错误记录后通过适当方式重新录入。

## 自定义时间区间统计

账本页可切换到 **按时间段统计**，输入本机时区的起止时间，格式为 `yyyy-MM-dd HH:mm`，例如：

```text
开始时间：2026-11-30 20:00
结束时间：2026-12-01 19:00
```

区间采用“开始时刻包含、结束时刻不包含”的规则，即统计 `received_at >= 开始时间 && received_at < 结束时间`。查询结果会显示合计、笔数、人数和每笔明细；可直接复制统计文本，或另存区间 TXT 文件。文件名包含起止时刻，不会覆盖每日账本文件。该功能只筛选、汇总已有账本记录，不会补采尚未入账的红包。

## 模板

在 **红包账本 → 模板与文字清洗** 中修改。默认预览和 TXT 每条红包明细一行，优先使用剔除词库清洗后的祝福语作为显示名称；没有有效文字时，使用微信昵称。

- **每条明细自动换行**：默认开启；关闭后，`{items}` 和 `{names}` 使用配置的条目分隔符。`{lines}` 始终逐行。
- **优先使用祝福语作为导出名称**：默认开启；关闭后，`{name}` 使用微信昵称。`{sender}` 始终是原微信昵称。

词库位于 **红包账本 → 模板与文字清洗 → 祝福语与剔除词库**，可编辑“默认祝福语”和“剔除词库”，每行一条。默认词库包含“日行一善”，例如微信昵称为“李东”、祝福语为“日行一善”时，导出名称为“李东”；祝福语为“日行一善 供花”时，导出名称为“供花”。默认祝福语的兜底文字仅用于备注，不会替换导出名称。

整段占位符：

`{date}` `{date_cn}` `{weekday}` `{items}` `{lines}` `{total}` `{count}` `{donor_count}` `{names}` `{app_name}`

条目占位符：

`{index}` `{name}` `{sender}` `{amount}` `{remark}` `{remark_suffix}` `{packets}` `{time}`

默认整段模板：

```text
今日红包
{items}
今日红包合计{total}元。
```

例如：

```text
今日红包
李东 1元
供花 0.5元
今日红包合计1.5元。
```

开启“同一发送人合并”后，仍按微信昵称合并当天同一人的红包并累加金额；多个不同的有效祝福语去重后用 ` / ` 连接，例如“供花 / 放生”。关闭后，每笔红包单独导出。不同发送人的相同祝福语不会合并。

带备注（没有备注时不出现空括号）：

```json
"item": "{name} {amount}元{remark_suffix}"
```

词库保存后，返回账本页会刷新当前日期的预览和 TXT；使用“前一天／后一天”打开相应历史日期，即会根据原始祝福语和当前词库重新生成该日文件。数据库原始记录保持不变，尚未打开的历史日期文件不会批量重写。

## 完整备份与恢复

在 **设置 → 备份恢复** 中使用 GKD 原生完整备份。红包账本的模板、词库和开关配置会随完整备份保存和恢复。

- **导出备份 → 包含红包账本记录**：默认关闭。开启后，备份 ZIP 另行包含全部领取记录，包括发送人、金额、原始及清洗后的备注、收款时间和原始页面文字。
- **导入备份 → 恢复红包账本记录**：默认关闭。开启且备份中有实际领取记录时，使用备份记录替换本机记录；未开启、旧备份不含记录或备份记录为空时，保留本机领取记录。
- 每次打开导入或导出弹窗时，记录选项都默认关闭。切换选项后可继续选择文件、分享或保存。

选中的记录备份会先校验版本、必填字段、记录 ID、金额、发送人和日期；校验失败时不开始恢复。恢复期间的领取入账和模板保存会排队执行，可捕获的恢复错误会回滚原账本配置及记录。每日和时间区间 TXT 仍可从账本页按当前模板生成。

## 存储

- 数据库：应用私有数据库 `gongde_ledger.db`
- 每日文件：应用私有目录 `files/ledger/`
- 分享：账本页右上角分享；或“保存到下载目录”

## 限制

- 目前按微信红包的领取结果页适配；支付宝等需要改 `activityIds` / 选择器和解析规则。
- 备注（祝福语）是否显示取决于微信版本；页面没有时账本备注为空，可用“兜底文字”统一填“随喜”。
- 规则动作是 `ledger`，不是 GKD 上游已有动作；用 GKD 官方版本时该规则不会生效，必须使用本分支。
- 自动抢红包/读屏有微信风控与合规风险，请自行评估。
