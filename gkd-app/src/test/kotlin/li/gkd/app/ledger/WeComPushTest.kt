package li.gkd.app.ledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate

class WeComPushTest {
    @Test
    fun plainTextSplitsByUtf8ByteLengthAndPreservesNewlines() {
        val source = "红包明细\n".repeat(500)
        val parts = splitWeComText(source, maxBytes = 500)
        assertTrue(parts.size > 1)
        assertTrue(parts.all { it.toByteArray(Charsets.UTF_8).size <= 500 })
        assertTrue(parts.first().startsWith("（1/"))
        assertTrue(parts.joinToString("").contains("红包明细"))
    }

    @Test
    fun separateHeaderAndBodyKeepBodyFreeOfRangeMetadata() {
        val date = LocalDate.of(2026, 12, 4)
        val record = LedgerRecord(
            id = 1,
            sender = "天空坐满了石头",
            amountCents = 10,
            remarkRaw = "",
            remark = "",
            remarkIsDefault = false,
            receivedAt = date.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
            receivedDate = date.toString(),
            rawTexts = "",
        )
        val body = LedgerRenderer.build(date, listOf(record), LedgerConfig.Default).text.trimEnd()
        assertTrue(body.startsWith("今日红包"))
        assertTrue(body.contains("天空坐满了石头 0.1元"))
        assertFalse(body.contains("统计区间："))
    }

    @Test
    fun separateMessagesAreKeptInOrder() {
        val parts = listOf("红包账本日报\n统计日期：2026-12-04", "今日红包\n张三 1元")
            .flatMap(::splitWeComText)
        assertEquals(2, parts.size)
        assertTrue(parts[0].startsWith("红包账本日报"))
        assertTrue(parts[1].startsWith("今日红包"))
    }

    @Test
    fun webhookValidationRejectsNonWeComEndpoints() {
        assertEquals("", validateWeComWebhook("  "))
        assertThrows(IllegalArgumentException::class.java) { validateWeComWebhook("http://example.com") }
    }

    @Test
    fun configDefaultsAndRoundTripsPushSettings() {
        val config = LedgerConfig.Default.copy(
            wecomEnabled = true,
            wecomWebhook = "https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=abc",
            wecomDailyTime = "08:30",
            wecomLastSentDate = "2026-12-04",
            wecomLastSentSlot = "2026-12-04 08:30",
            wecomHistory = listOf(WeComSendRecord("2026-12-04", "2026-12-04 08:30:02", "2026-12-04 08:30", "成功", "2 条消息")),
        )
        val raw = kotlinx.serialization.json.Json { encodeDefaults = true }
            .encodeToString(LedgerConfig.serializer(), config)
        assertEquals(config, decodeLedgerConfig(raw))
    }
}
