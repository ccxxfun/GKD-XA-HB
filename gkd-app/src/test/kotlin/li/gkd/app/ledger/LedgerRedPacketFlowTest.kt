package li.gkd.app.ledger

import li.gkd.app.a11y.runIfTopActivityMatches
import li.gkd.app.a11y.runIfTopActivitySnapshotMatches
import li.gkd.app.a11y.TopActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerRedPacketFlowTest {
    @Test
    fun normalResultParsingProducesAnAcceptedPacket() {
        val packet = RedPacketParser.parse(
            listOf("張三的紅包", "恭喜发财，大吉大利", "0.01", "元", "已存入零钱"),
            LedgerConfig.Default,
        )
        assertNotNull(packet)
        assertEquals("張三", packet!!.sender)
        assertEquals(1L, packet.amountCents)
    }

    @Test
    fun staleResultNodeIsRejectedAfterNextPacketRefreshesSameActivity() {
        val firstPacketPage = TopActivity(
            "com.tencent.mm", "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI", 10,
        )
        val secondPacketPage = firstPacketPage.copy(number = 11)
        var ledgerWrites = 0
        assertEquals(1, runIfTopActivitySnapshotMatches(firstPacketPage, firstPacketPage) { ++ledgerWrites })
        assertFalse(runIfTopActivitySnapshotMatches(firstPacketPage, secondPacketPage) { ++ledgerWrites } != null)
        assertEquals(1, ledgerWrites)
    }

    @Test
    fun delayedGlobalBackIsRejectedAfterLeavingTheResultPage() {
        val resultPage = TopActivity(
            "com.tencent.mm", "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI", 10,
        )
        val chatPage = TopActivity("com.tencent.mm", "com.tencent.mm.ui.chatting.ChattingUI", 0)
        var backs = 0
        assertEquals(1, runIfTopActivityMatches(resultPage.appId, resultPage.activityId, resultPage) { ++backs })
        assertFalse(runIfTopActivityMatches(resultPage.appId, resultPage.activityId, chatPage) { ++backs } != null)
        assertEquals(1, backs)
    }

    @Test
    fun visuallyIdenticalNextResultPageHasNewSnapshotGenerationAndCancelsOldBack() {
        val oldPage = TopActivity(
            "com.tencent.mm", "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI", 10,
        )
        val nextPage = oldPage.copy(number = 11)
        var backs = 0
        assertEquals(1, runIfTopActivitySnapshotMatches(oldPage, oldPage) { ++backs })
        assertFalse(runIfTopActivitySnapshotMatches(oldPage, nextPage) { ++backs } != null)
        assertEquals(1, backs)
    }
}
