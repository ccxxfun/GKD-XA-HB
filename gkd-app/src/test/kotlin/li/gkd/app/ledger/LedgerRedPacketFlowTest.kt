package li.gkd.app.ledger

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

    // [GKD-HB:上游同步] 上游 ActionAdmission 已接管同页刷新/离开页面的并发发布保护，
    // 旧 runIfTopActivity* helper 与 TopActivity snapshot 测试由 ActionAdmissionTest
    // 覆盖；本测试只保留仍适用当前 parser 逻辑的领取结果断言。
}
