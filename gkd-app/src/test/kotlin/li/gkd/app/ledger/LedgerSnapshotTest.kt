package li.gkd.app.ledger

import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.time.LocalDate

class LedgerSnapshotTest {
    private val date = LocalDate.of(2026, 11, 30)
    private val records = listOf(
        LedgerRecord(1, "张三", 50, "供花", "供花", false, 1000, date.toString(), ""),
        LedgerRecord(2, "张三", 100, "", "", true, 2000, date.toString(), ""),
    )

    @Test
    fun failedDailyFileStillShowsBothSavedRecordsAndTotal() {
        val day = createLedgerDaySnapshot(date, records, LedgerConfig.Default) {
            throw IOException("disk full")
        }
        assertEquals(records, day.records)
        assertEquals(2, day.count)
        assertEquals("1.5", day.total)
        assertEquals(2, day.donorCount)
        assertTrue(day.text.contains("供花 0.5元"))
        assertTrue(day.text.contains("张三 1元"))
        assertNull(day.file)
        assertTrue(day.error!!.contains("disk full"))
    }

    @Test
    fun invalidCustomTemplateFallsBackWithoutHidingSavedRecords() {
        var attemptedWrite = false
        val day = createLedgerDaySnapshot(
            date, records, LedgerConfig.Default.copy(textTemplate = "{unknown_value}"),
        ) {
            attemptedWrite = true
            File("unused")
        }
        assertEquals(records, day.records)
        assertEquals("1.5", day.total)
        assertEquals("今日红包\n供花 0.5元\n张三 1元\n今日红包合计1.5元。\n", day.text)
        assertNotNull(day.error)
        assertNull(day.file)
        assertFalse(attemptedWrite)
    }

    @Test
    fun savedLegacyBlessingTemplateIsDisplayedAsRedPacketTerminology() {
        val day = LedgerRenderer.build(
            date,
            records,
            LedgerConfig.Default.copy(
                textTemplate = "今日善款\n{items}\n今日合计功德善款{total}元。",
            ),
        )
        assertTrue(day.text.startsWith("今日红包\n"))
        assertTrue(day.text.contains("今日红包合计1.5元。"))
        assertFalse(day.text.contains("善款"))
    }

    @Test
    fun successfulDailyFileIsReturnedAlongsideTheRecords() {
        val file = File("daily.txt")
        val day = createLedgerDaySnapshot(date, records, LedgerConfig.Default) { file }
        assertEquals(records, day.records)
        assertEquals(file, day.file)
        assertNull(day.error)
    }

    @Test(expected = CancellationException::class)
    fun cancelledReadIsNotConvertedIntoAReportWarning() {
        createLedgerDaySnapshot(date, records, LedgerConfig.Default) {
            throw CancellationException("newer refresh")
        }
    }
}
