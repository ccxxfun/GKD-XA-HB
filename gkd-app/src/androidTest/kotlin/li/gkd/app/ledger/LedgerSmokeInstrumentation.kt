package li.gkd.app.ledger

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import li.gkd.app.appRuntimeReady
import li.gkd.app.feature.ledger.LedgerVm
import java.io.IOException
import java.time.LocalDate

/**
 * Runs production rendering, storage and the page ViewModel on Android's actual runtime.
 * Reads the selected day's existing records and regenerates its report; never inserts/deletes money.
 * Optional adb args: -e date YYYY-MM-DD -e expectedCount 2 -e expectedTotal 1.5.
 */
class LedgerSmokeInstrumentation : Instrumentation() {
    private var arguments = Bundle()

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        this.arguments = arguments ?: Bundle()
        start()
    }

    override fun onStart() {
        val result = Bundle()
        try {
            runBlocking {
                withTimeout(30_000) { appRuntimeReady.await() }
                val date = arguments.getString("date")?.let(LocalDate::parse) ?: LocalDate.now()
                val records = LedgerStore.records(date)
                val day = LedgerStore.snapshot(date)
                check(day.records == records) { "Snapshot hid persisted records" }
                check(day.error == null) { "Daily report failed: ${day.error}" }
                val file = checkNotNull(day.file) { "Daily report file is missing" }
                check(file.readText() == day.text) { "Daily file differs from displayed text" }
                arguments.getString("expectedCount")?.let {
                    check(day.count == it.toInt()) { "Expected $it records, got ${day.count}" }
                }
                arguments.getString("expectedTotal")?.let {
                    check(day.total == it) { "Expected total $it, got ${day.total}" }
                }

                lateinit var vm: LedgerVm
                runOnMainSync {
                    vm = LedgerVm()
                    vm.setDate(date)
                }
                val state = withTimeout(10_000) {
                    vm.state.first { !it.loading && it.date == date && it.file != null }
                }
                check(state.records == records) { "Ledger page ViewModel hid persisted records" }
                check(state.total == day.total && state.error == null) { "Ledger page summary is incorrect" }
                runOnMainSync { repeat(10) { vm.load() } }
                val refreshed = withTimeout(10_000) {
                    vm.state.first { !it.loading && it.records == records && it.file != null }
                }
                check(refreshed.error == null) { "Cancelled refresh overwrote the page: ${refreshed.error}" }

                val failedFile = createLedgerDaySnapshot(date, records, LedgerConfig.Default) {
                    throw IOException("Android export failure regression")
                }
                check(failedFile.records == records && failedFile.total == day.total)
                check(failedFile.file == null && failedFile.error != null)

                result.putString("stream", "PASS: Android renderer, SQLite snapshot, LedgerVm and failed-export fallback\n" +
                    "date=$date, records=${day.count}, total=${day.total}, donors=${day.donorCount}\n" +
                    "file=${file.absolutePath}\n${day.text}")
                result.putInt("records", day.count)
                result.putString("total", day.total)
                result.putString("dailyFile", file.absolutePath)
                result.putString("dailyText", day.text)
            }
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("stream", "FAIL: ${error.stackTraceToString()}\n")
            finish(Activity.RESULT_CANCELED, result)
        }
    }
}
