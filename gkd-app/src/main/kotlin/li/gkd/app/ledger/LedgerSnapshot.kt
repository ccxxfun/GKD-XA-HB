package li.gkd.app.ledger

import kotlinx.coroutines.CancellationException
import java.io.File
import java.time.LocalDate

/** Database records remain readable even when a template or the daily file fails. */
internal fun createLedgerDaySnapshot(
    date: LocalDate,
    records: List<LedgerRecord>,
    config: LedgerConfig,
    write: (LedgerDay) -> File,
): LedgerDay {
    val day = try {
        LedgerRenderer.build(date, records, config)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        // A damaged/imported template must not turn persisted records into an empty ledger.
        return LedgerRenderer.build(
            date,
            records,
            config.copy(
                itemTemplate = LedgerConfig.Default.itemTemplate,
                textTemplate = LedgerConfig.Default.textTemplate,
                emptyTemplate = LedgerConfig.Default.emptyTemplate,
            ),
        ).copy(error = "日报模板生成失败，已显示默认摘要：${error.message ?: error.javaClass.simpleName}")
    }
    return try {
        day.copy(file = write(day))
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        day.copy(error = "账目已保存，日报文件生成失败：${error.message ?: error.javaClass.simpleName}")
    }
}
