package li.gkd.app.a11y

import li.gkd.app.ledger.canAutoBackFromLedgerResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerAutoBackSafetyTest {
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

    @Test
    fun staleReceiptPageCannotIssueBackAfterNavigationOrSameActivityRefresh() {
        val resultPage = TopActivity(
            "com.tencent.mm", "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI", 10,
        )
        val nextResultPage = resultPage.copy(number = 11)
        val chatPage = TopActivity("com.tencent.mm", "com.tencent.mm.ui.chatting.ChattingUI", 0)
        var backActions = 0

        assertEquals(1, runIfTopActivitySnapshotMatches(resultPage, resultPage) { ++backActions })
        assertFalse(runIfTopActivitySnapshotMatches(resultPage, nextResultPage) { ++backActions } != null)
        assertFalse(runIfTopActivitySnapshotMatches(resultPage, chatPage) { ++backActions } != null)
        assertFalse(runIfTopActivitySnapshotMatches(resultPage, TopActivity("com.android.launcher", null)) { ++backActions } != null)
        assertEquals(1, backActions)
    }
}
