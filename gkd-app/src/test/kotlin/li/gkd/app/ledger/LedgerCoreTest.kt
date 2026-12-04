package li.gkd.app.ledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LedgerCoreTest {
    @Test
    fun parsesWechatDetailTexts() {
        val packet = RedPacketParser.parse(
            listOf("张三的红包", "¥1.00", "已存入零钱", "恭喜发财，大吉大利", "查看我的红包记录"),
            LedgerConfig.Default,
        )
        assertNotNull(packet)
        assertEquals("张三", packet!!.sender)
        assertEquals(100L, packet.amountCents)
        assertEquals("恭喜发财，大吉大利", packet.remark)
    }

    @Test
    fun parsesQuotedSenderDetailTexts() {
        val packet = RedPacketParser.parse(
            listOf("“张三”的红包", "￥ 0.01", "已存入零钱"),
            LedgerConfig.Default,
        )
        assertNotNull(packet)
        assertEquals("张三", packet!!.sender)
        assertEquals(1L, packet.amountCents)
    }

    @Test
    fun parsesAmountWithYuanSuffix() {
        val packet = RedPacketParser.parse(
            listOf("李四的红包", "0.50元", "已存入零钱，可直接提现", "随喜供僧"),
            LedgerConfig.Default,
        )
        assertNotNull(packet)
        assertEquals(50L, packet!!.amountCents)
        assertEquals("随喜供僧", packet.remark)
    }

    @Test
    fun rejectsChatBubble() {
        val packet = RedPacketParser.parse(
            listOf("张三", "恭喜发财，大吉大利", "微信红包"),
            LedgerConfig.Default,
        )
        assertEquals(null, packet)
    }

    @Test
    fun parsesSentByTitleWithoutAddingTheSuffixToSender() {
        val packet = RedPacketParser.parse(
            listOf("张三发出的红包", "恭喜发财，大吉大利", "1.00", "元", "已存入零钱"),
            LedgerConfig.Default,
        )!!
        assertEquals("张三", packet.sender)
        assertEquals(100L, packet.amountCents)
    }

    @Test
    fun parsesSplitSenderAndAmountNodes() {
        val packet = RedPacketParser.parse(
            listOf("张三", "的红包", "随喜供僧", "1.00", "元", "已存入零钱"),
            LedgerConfig.Default,
        )!!
        assertEquals("张三", packet.sender)
        assertEquals(100L, packet.amountCents)
        assertEquals("随喜供僧", packet.remark)
    }

    @Test
    fun parsesTraditionalDetailAndFullWidthAmount() {
        val packet = RedPacketParser.parse(
            listOf("「陳先生」發出的紅包", "供花", "１．２０", "元", "已存入零錢"),
            LedgerConfig.Default,
        )!!
        assertEquals("陳先生", packet.sender)
        assertEquals(120L, packet.amountCents)
    }

    @Test
    fun parsesDetailWithoutTheStoredInWalletWording() {
        val packet = RedPacketParser.parse(
            listOf("张三的红包", "随喜", "0.50", "元", "已领取2/3个，共10.00元", "李四", "5.00元"),
            LedgerConfig.Default,
        )!!
        assertEquals(50L, packet.amountCents)
        assertEquals("随喜", packet.remark)
    }

    @Test
    fun personalReceivedLabelBeforeAmountDoesNotHideTheAmount() {
        val packet = RedPacketParser.parse(
            listOf("张三的红包", "已领取", "0.50", "元", "已存入零钱"),
            LedgerConfig.Default,
        )!!
        assertEquals(50L, packet.amountCents)
        assertEquals("", packet.remark)
    }

    @Test
    fun picksPersonalAmountInsteadOfMoneyMentionedInBlessingOrOtherRows() {
        val packet = RedPacketParser.parse(
            listOf("张三的红包", "供花100元", "0.50", "元", "已存入零钱", "已领取2/3个，共10.00元", "李四", "5.00元"),
            LedgerConfig.Default,
        )!!
        assertEquals(50L, packet.amountCents)
        assertEquals("供花100元", packet.remark)
    }

    @Test
    fun rejectsTotalAndOtherPeoplesAmountsWithoutPersonalReceipt() {
        for (texts in listOf(
            listOf("张三的红包", "已领取2/3个，共10.00元", "李四", "5.00元"),
            listOf("张三的红包", "红包已被领完", "李四", "5.00元"),
            listOf("张三的红包", "红包已过期", "10.00元"),
            listOf("张三的红包", "供花100元"),
            listOf("我发出的红包", "1.00元", "已存入零钱"),
            listOf("张三的红包", "0.50元", "1.00元", "已存入零钱"),
        )) {
            assertEquals(texts.toString(), null, RedPacketParser.parse(texts, LedgerConfig.Default))
        }
    }

    @Test
    fun partialDetailWaitsUntilAmountArrives() {
        assertEquals(null, RedPacketParser.parse(listOf("张三的红包", "供花"), LedgerConfig.Default))
        assertNotNull(RedPacketParser.parse(listOf("张三的红包", "供花", "0.01元"), LedgerConfig.Default))
    }

    @Test
    fun cleansDefaultAndCustomTexts() {
        val config = LedgerConfig.Default.copy(
            stripTexts = listOf("恭喜发财", "大吉大利", "感恩"),
            fallbackText = "",
        )
        val cleaned = cleanRemark("恭喜发财，大吉大利 供花 感恩", config)
        assertEquals("供花", cleaned.text)
        assertFalse(cleaned.isDefault)

        val defaultOnly = cleanRemark("恭喜发财，大吉大利", config)
        assertEquals("", defaultOnly.text)
        assertTrue(defaultOnly.isDefault)
    }

    @Test
    fun buildsCustomRangeReportWithInclusiveStartExclusiveEndAndFiltersRecords() {
        val previousZone = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Shanghai"))
        try {
            val zone = java.time.ZoneId.systemDefault()
        val start = java.time.LocalDateTime.parse("2026-11-30T20:00").atZone(zone).toInstant().toEpochMilli()
        val end = java.time.LocalDateTime.parse("2026-12-01T19:00").atZone(zone).toInstant().toEpochMilli()
        fun at(text: String) = java.time.LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
        val date = LocalDate.of(2026, 11, 30)
        val records = listOf(
            recordAt(1, "开始边界", 100, "", at("2026-11-30T20:00")),
            recordAt(2, "区间中", 250, "供花", at("2026-12-01T12:30")),
            recordAt(3, "结束边界", 500, "", end),
            recordAt(4, "区间前", 700, "", start - 1),
        )
        val result = LedgerRenderer.buildRange(start, end, records, LedgerConfig.Default)

        assertEquals(2, result.records.size)
        assertEquals("3.5", result.total)
        assertTrue(result.text.startsWith("统计区间：2026-11-30 20:00 至 2026-12-01 19:00（结束时刻不包含）"))
        assertTrue(result.text.contains("开始边界 1元"))
        assertTrue(result.text.contains("供花 2.5元"))
        assertFalse(result.text.contains("结束边界"))
        assertFalse(result.text.contains("区间前"))
        } finally {
            java.util.TimeZone.setDefault(previousZone)
        }
    }

    @Test
    fun rejectsInvalidRange() {
        try {
            LedgerRenderer.buildRange(10, 10, emptyList(), LedgerConfig.Default)
            throw AssertionError("expected invalid range")
        } catch (expected: IllegalArgumentException) {
            assertEquals("开始时间必须早于结束时间", expected.message)
        }
    }

    private fun recordAt(id: Long, sender: String, cents: Long, remark: String, at: Long): LedgerRecord {
        val cleaned = cleanRemark(remark, LedgerConfig.Default)
        val date = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        return LedgerRecord(id, sender, cents, remark, cleaned.text, cleaned.isDefault, at, date.toString(), "")
    }
    @Test
    fun rendersSampleDailyText() {
        val config = LedgerConfig.Default
        val date = LocalDate.of(2026, 11, 29)
        val records = listOf(
            record(1, "张三", 100, "恭喜发财，大吉大利", date),
            record(2, "李四", 50, "随喜供僧", date),
        )
        val day = LedgerRenderer.build(date, records, config)
        assertEquals(
            "今日红包\n张三 1元\n随喜供僧 0.5元\n今日红包合计1.5元。\n",
            day.text,
        )
        assertEquals("1.5", day.total)
    }

    @Test
    fun sameSenderRemainsSeparateByDefaultAndCanBeGroupedExplicitly() {
        val config = LedgerConfig.Default
        val date = LocalDate.of(2026, 11, 29)
        val records = listOf(
            record(1, "张三", 100, "供花", date),
            record(2, "张三", 80, "放生", date),
            record(3, "李四", 50, "", date),
        )
        val day = LedgerRenderer.build(date, records, config)
        assertEquals(3, day.groups.size)
        assertEquals(
            "今日红包\n供花 1元\n放生 0.8元\n李四 0.5元\n今日红包合计2.3元。\n",
            day.text,
        )

        val merged = LedgerRenderer.build(date, records, config.copy(groupBySender = true))
        assertEquals(2, merged.groups.size)
        assertEquals(
            "今日红包\n供花 / 放生 1.8元\n李四 0.5元\n今日红包合计2.3元。\n",
            merged.text,
        )
    }

    @Test
    fun remarkSuffixIsEmptyWhenNoRemark() {
        val config = LedgerConfig.Default.copy(itemTemplate = "{name} {amount}元{remark_suffix}")
        val date = LocalDate.of(2026, 11, 29)
        val day = LedgerRenderer.build(
            date,
            listOf(
                record(1, "张三", 100, "供花", date),
                record(2, "李四", 50, "", date),
            ),
            config,
        )
        assertEquals(
            "今日红包\n供花 1元（供花）\n李四 0.5元\n今日红包合计1.5元。\n",
            day.text,
        )
    }

    private fun record(
        id: Long,
        sender: String,
        cents: Long,
        remark: String,
        date: LocalDate,
    ): LedgerRecord {
        val at = date.atTime(9, 15).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val cleaned = cleanRemark(remark, LedgerConfig.Default)
        return LedgerRecord(
            id = id,
            sender = sender,
            amountCents = cents,
            remarkRaw = remark,
            remark = cleaned.text,
            remarkIsDefault = cleaned.isDefault,
            receivedAt = at,
            receivedDate = date.toString(),
            rawTexts = "",
        )
    }
}
