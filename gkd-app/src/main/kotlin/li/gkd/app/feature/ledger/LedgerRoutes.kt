package li.gkd.app.feature.ledger

import kotlinx.serialization.Serializable
import top.yukonga.miuix.kmp.nav.core.NavKey

@Serializable
data object LedgerRoute : NavKey

@Serializable
data object LedgerSettingsRoute : NavKey

@Serializable
data object LedgerWeComSettingsRoute : NavKey

const val LEDGER_RULE_EXAMPLE = """
// GKD-XA 本地应用规则：自动领取微信红包并在结算页入账
// 粘贴到 首页-订阅-本地订阅-应用规则-微信。请替换原自动领取规则组，并停用其他返回规则，避免重复返回。
// 规则 3 仅负责 ledger 入账；规则 4 通过 preKeys 等规则 3 成功后，延时 800ms 执行一次返回。可修改 actionDelay 控制等待时间。
{
  id: 'com.tencent.mm',
  name: '微信',
  groups: [{
  key: 5,
  enable: true,
  name: '功能类-自动领取红包并入账',
  desc: '自动领取私聊/群聊红包；规则 3 入账、规则 4 延时返回',
  fastQuery: true,
  rules: [
    {
      key: 1,
      name: '点击别人发的红包',
      actionDelay: 500,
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
      actionDelay: 1000,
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
      // 同一 LuckyMoney Activity 会被微信重复用于后续红包；离开结果匹配页再进入时重置一次性额度。
      resetMatch: 'match',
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
    {
      key: 4,
      name: '入账后延时返回聊天对话框',
      action: 'back',
      actionDelay: 800,
      preKeys: [3],
      matchRoot: true,
      matches: ['[text$="红包" || text$="紅包"]'],
      activityIds: ['.plugin.luckymoney.ui.LuckyMoney'],
    },
  ],
  }],
}
"""
