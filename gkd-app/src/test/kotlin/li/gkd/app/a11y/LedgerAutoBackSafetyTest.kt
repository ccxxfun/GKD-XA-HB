package li.gkd.app.a11y

import li.gkd.app.ledger.canAutoBackFromLedgerResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerAutoBackSafetyTest {
    // [GKD-HB:上游同步] 上游已用 ActionAdmission/窗口 generation 替代本地 page snapshot
    // 帮助函数。保留账本返回范围断言，移除对已删除内部函数与无效参数的旧测试。
    @Test
    fun automaticBackIsAllowedOnlyForWechatLuckyMoneyActivities() {
        assertTrue(canAutoBackFromLedgerResult(
            "com.tencent.mm", "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
        ))
        assertTrue(canAutoBackFromLedgerResult(
            "com.tencent.mm", "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyReceiveUI",
        ))
        assertFalse(canAutoBackFromLedgerResult("com.tencent.mm", "com.tencent.mm.ui.LauncherUI"))
        assertFalse(canAutoBackFromLedgerResult("com.tencent.mm", "com.tencent.mm.ui.chatting.ChattingUI"))
        assertFalse(canAutoBackFromLedgerResult("other.app", "other.app.plugin.luckymoney.ui.LuckyMoney"))
        assertFalse(canAutoBackFromLedgerResult("com.tencent.mm", null))
    }
}
