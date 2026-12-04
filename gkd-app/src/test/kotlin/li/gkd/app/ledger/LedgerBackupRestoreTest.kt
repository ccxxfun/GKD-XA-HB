package li.gkd.app.ledger

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import li.gkd.app.data.backup.readLedgerRecordsBackup
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LedgerBackupRestoreTest {
    @Test
    fun defaultExportOnlyCapturesConfigurationWithoutOpeningDatabase() {
        val entries = captureLedgerBackupEntries("custom-config", includeRecords = false) {
            error("Default export must not query receipt records")
        }
        assertEquals(mapOf("store/gongde_ledger.json" to "custom-config"), entries)
    }

    @Test
    fun optedInExportAndRestoreKeepsEveryArchivedRecordAndId() = withFixture { database, preferences ->
        val archived = listOf(record(7), record(42).copy(
            sender = "另一位发送人",
            amountCents = 456,
            receivedDate = "2026-12-01",
            receivedAt = 1_796_083_200_000,
        ))
        LedgerDao.replaceAll(database, archived)
        val entries = captureLedgerBackupEntries("archived-config", true) { database }
        val decoded = LedgerStore.validateRecordsBackupJson(entries.getValue("ledger_records.json"))
        assertEquals(archived, decoded.records)
        LedgerDao.replaceAll(database, listOf(record(99)))
        withLedgerBackupRestore(
            Mutex(), preferences, "config", { database },
            entries.getValue("store/gongde_ledger.json"), decoded.records,
        ) { applyLedger -> applyLedger() }
        assertEquals(archived, LedgerDao.listAll(database))
        assertEquals("archived-config", preferences.getString("config", null))
        // Further receipts get a new ID rather than colliding with an imported record.
        assertTrue(LedgerDao.insert(database, record(0)) > 42)
    }

    @Test
    fun skippedMissingAndEmptyRecordEntriesPreserveCurrentRecords() = withFixture { database, preferences ->
        val original = listOf(record(13))
        LedgerDao.replaceAll(database, original)
        val directory = Files.createTempDirectory("ledger-restore-selection").toFile()
        try {
            val entry = directory.resolve("ledger_records.json")
            assertNull(readLedgerRecordsBackup(entry, restoreSelected = true))
            entry.writeText("{invalid json")
            assertNull(readLedgerRecordsBackup(entry, restoreSelected = false))
            entry.writeText("""{"formatVersion":1,"records":[]}""")
            assertNull(readLedgerRecordsBackup(entry, restoreSelected = true))
            val skippedRecords = readLedgerRecordsBackup(entry, restoreSelected = true)
            withLedgerBackupRestore(
                Mutex(), preferences, "config", { error("Skipped records must not open the ledger") },
                "restored-config", skippedRecords?.records,
            ) { applyLedger -> applyLedger() }
            assertEquals(original, LedgerDao.listAll(database))
            assertEquals("restored-config", preferences.getString("config", null))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun invalidSelectedEntryFailsBeforeAnyLedgerMutation() = withFixture { database, _ ->
        val original = listOf(record(13))
        LedgerDao.replaceAll(database, original)
        val directory = Files.createTempDirectory("ledger-restore-invalid").toFile()
        try {
            val entry = directory.resolve("ledger_records.json")
            listOf("{}", """{"formatVersion":1}""", """{"records":[]}""",
                """{"formatVersion":99,"records":[]}""").forEach { invalid ->
                entry.writeText(invalid)
                assertThrows(IllegalArgumentException::class.java) {
                    readLedgerRecordsBackup(entry, restoreSelected = true)
                }
            }
            val duplicateEntry = captureLedgerBackupEntries("config", true) { database }
                .getValue("ledger_records.json")
            entry.writeText(duplicateEntry)
            assertEquals(original, readLedgerRecordsBackup(entry, true)!!.records)
            assertEquals(original, LedgerDao.listAll(database))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun recordReplacementFailureRollsBackRowsAndConfig() = withFixture { database, preferences ->
        val original = listOf(record(13))
        LedgerDao.replaceAll(database, original)
        var failed = false
        try {
            withLedgerBackupRestore(
                Mutex(), preferences, "config", { database }, "archived-config",
                listOf(record(7), record(7)),
            ) { applyLedger -> applyLedger() }
        } catch (_: SQLiteConstraintException) {
            failed = true
        }
        assertTrue("Duplicate IDs must fail the real SQLite replacement", failed)
        assertEquals(original, LedgerDao.listAll(database))
        assertEquals("local-config", preferences.getString("config", null))
    }

    @Test
    fun failureAfterApplyingLedgerRestoresOriginalConfigAndIds() = withFixture { database, preferences ->
        val original = listOf(record(13), record(28))
        LedgerDao.replaceAll(database, original)
        preferences.edit().remove("config").commit()
        var failed = false
        try {
            withLedgerBackupRestore(
                Mutex(), preferences, "config", { database }, "archived-config", listOf(record(7)),
            ) { applyLedger ->
                applyLedger()
                assertEquals(listOf(record(7)), LedgerDao.listAll(database))
                throw IOException("Simulated surrounding settings/subscription commit failure")
            }
        } catch (_: IOException) {
            failed = true
        }
        assertTrue(failed)
        assertEquals(original, LedgerDao.listAll(database))
        assertFalse(preferences.contains("config"))
    }

    @Test
    fun cancellationRollsBackBeforeReleasingLedgerWriterLock() = withFixture { database, preferences ->
        val original = listOf(record(13))
        LedgerDao.replaceAll(database, original)
        val mutex = Mutex()
        val applied = CompletableDeferred<Unit>()
        val restore = kotlinx.coroutines.coroutineScope {
            val job = launch(Dispatchers.Default) {
                withLedgerBackupRestore(
                    mutex, preferences, "config", { database }, "archived-config", listOf(record(7)),
                ) { applyLedger ->
                    applyLedger()
                    applied.complete(Unit)
                    awaitCancellation()
                }
            }
            applied.await()
            job.cancelAndJoin()
            job
        }
        assertTrue(restore.isCancelled)
        assertFalse(mutex.isLocked)
        assertEquals(original, LedgerDao.listAll(database))
        assertEquals("local-config", preferences.getString("config", null))
    }

    @Test
    fun concurrentWriterWaitsUntilFailedRestoreHasRolledBack() = withFixture { database, preferences ->
        val original = record(13)
        LedgerDao.replaceAll(database, listOf(original))
        val mutex = Mutex()
        val applied = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        kotlinx.coroutines.coroutineScope {
            val restore = launch(Dispatchers.Default) {
                try {
                    withLedgerBackupRestore(
                        mutex, preferences, "config", { database }, "archived-config", listOf(record(7)),
                    ) { applyLedger ->
                        applyLedger()
                        applied.complete(Unit)
                        finish.await()
                        throw IOException("Simulated commit failure")
                    }
                } catch (_: IOException) {
                    // The original rows must be restored before the queued writer proceeds.
                }
            }
            applied.await()
            val writer = launch(start = CoroutineStart.UNDISPATCHED) {
                mutex.withLock {
                    assertEquals(listOf(original), LedgerDao.listAll(database))
                    LedgerDao.insert(database, record(0).copy(sender = "恢复期间收到的新红包"))
                    preferences.edit().putString("config", "later-user-config").commit()
                }
            }
            assertFalse(writer.isCompleted)
            finish.complete(Unit)
            restore.join()
            writer.join()
        }
        val records = LedgerDao.listAll(database)
        assertEquals(2, records.size)
        assertEquals(original, records.first())
        assertEquals("恢复期间收到的新红包", records.last().sender)
        assertEquals("later-user-config", preferences.getString("config", null))
    }

    private fun withFixture(block: suspend (SQLiteDatabase, SharedPreferences) -> Unit) = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("gongde_ledger.db")
        val preferences = context.getSharedPreferences("ledger-backup-test", Context.MODE_PRIVATE)
        preferences.edit().clear().putString("config", "local-config").commit()
        try {
            LedgerDb(context).use { helper -> block(helper.writableDatabase, preferences) }
        } finally {
            context.deleteDatabase("gongde_ledger.db")
            preferences.edit().clear().commit()
        }
    }

    private fun record(id: Long) = LedgerRecord(
        id = id,
        sender = "张三",
        amountCents = 123,
        remarkRaw = "日行一善 供花",
        remark = "供花",
        remarkIsDefault = false,
        receivedAt = 1_796_015_000_000,
        receivedDate = "2026-11-30",
        rawTexts = "张三的红包\n1.23元\n日行一善 供花",
    )
}
