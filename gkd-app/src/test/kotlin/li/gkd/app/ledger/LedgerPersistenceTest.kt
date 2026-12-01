package li.gkd.app.ledger

import android.app.Application
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.nio.file.Files
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LedgerPersistenceTest {
    @Test
    fun manuallyEditedSenderAndBlessingPersistAndAffectDailyAndRangeReports() {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("gongde_ledger.db")
        val output = Files.createTempDirectory("ledger-edit").toFile()
        val date = LocalDate.of(2026, 11, 30)
        val at = date.atTime(20, 30).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        try {
            LedgerDb(context).use { helper ->
                val original = LedgerRecord(
                    0, "旧昵称", 350, "原祝福", "原祝福", false,
                    at, date.toString(), "raw original",
                )
                val id = LedgerDao.insert(helper.writableDatabase, original)
                assertEquals(1, LedgerDao.updateEditableFields(
                    helper.writableDatabase, id, "新昵称", "随喜供花", "随喜供花", false,
                ))
                val updated = LedgerDao.get(helper.readableDatabase, id)!!
                assertEquals("新昵称", updated.sender)
                assertEquals("随喜供花", updated.remarkRaw)
                assertEquals("随喜供花", updated.remark)
                assertEquals(350L, updated.amountCents)
                assertEquals(at, updated.receivedAt)

                val daily = LedgerRenderer.build(date, LedgerDao.listByDate(
                    helper.readableDatabase, date.toString(),
                ), LedgerConfig.Default)
                assertTrue(daily.text.contains("今日红包合计3.5元。"))
                assertFalse(daily.text.contains("旧昵称"))

                val range = LedgerRenderer.buildRange(
                    at - 1, at + 1,
                    LedgerDao.listByTimeRange(helper.readableDatabase, at - 1, at + 1),
                    LedgerConfig.Default,
                )
                assertTrue(range.text.contains("今日红包合计3.5元。"))
                assertEquals("3.5", range.total)
            }
        } finally {
            context.deleteDatabase("gongde_ledger.db")
            output.deleteRecursively()
        }
    }
    @Test
    fun receivedPacketPersistsAndAppearsInDailyLedgerAfterDatabaseReopen() {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("gongde_ledger.db")
        val output = Files.createTempDirectory("ledger-receipt").toFile()
        val config = LedgerConfig.Default
        val date = LocalDate.of(2026, 11, 30)
        val at = date.atTime(20, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val packet = RedPacketParser.parse(
            listOf("张三", "的红包", "随喜供花", "0.50", "元", "已存入零钱"), config,
        )!!
        val cleaned = cleanRemark(packet.remark, config)
        try {
            LedgerDb(context).use { helper ->
                assertTrue(LedgerDao.insert(helper.writableDatabase, LedgerRecord(
                    0, packet.sender, packet.amountCents, packet.remark, cleaned.text,
                    cleaned.isDefault, at, date.toString(), packet.texts.joinToString("\n"),
                )) > 0)
                val nextDay = date.plusDays(1)
                val atEnd = nextDay.atTime(19, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                LedgerDao.insert(helper.writableDatabase, LedgerRecord(
                    0, "结束时刻", 100, "", "", false, atEnd, nextDay.toString(), "",
                ))
                val records = LedgerDao.listByTimeRange(helper.readableDatabase, at, atEnd)
                assertEquals(1, records.size)
                assertEquals("张三", records.single().sender)
                assertTrue(LedgerDao.listByTimeRange(helper.readableDatabase, atEnd, atEnd + 1).single().sender == "结束时刻")
            }
            LedgerDb(context).use { helper ->
                val records = LedgerDao.listByDate(helper.readableDatabase, date.toString())
                assertEquals(1, records.size)
                assertEquals("张三", records.single().sender)
                assertEquals(50L, records.single().amountCents)
                val day = LedgerRenderer.build(date, records, config)
                val file = LedgerRenderer.write(output, day, config)
                assertEquals("今日红包\n随喜供花 0.5元\n今日红包合计0.5元。\n", file.readText())
                assertNotNull(LedgerDao.findDuplicate(helper.readableDatabase,
                    packet.sender, packet.amountCents, cleaned.text, at + 1000, 60_000))
            }
        } finally {
            context.deleteDatabase("gongde_ledger.db")
            output.deleteRecursively()
        }
    }
}
