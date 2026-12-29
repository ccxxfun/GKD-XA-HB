package li.gkd.app.ledger

import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

internal fun captureLedgerBackupEntries(
    config: String,
    includeRecords: Boolean,
    database: () -> SQLiteDatabase,
): Map<String, String> = buildMap {
    put("store/gongde_ledger.json", config)
    if (includeRecords) {
        val db = database()
        put("ledger_records.json", Json.encodeToString(
            LedgerRecordsBackup.serializer(),
            LedgerRecordsBackup(
                records = LedgerDao.listAll(db),
                pendingRecords = LedgerDao.listPendingBackup(db),
            ),
        ))
    }
}

/** Keep ledger writers excluded until the surrounding settings/subscription restore commits. */
internal suspend fun <T> withLedgerBackupRestore(
    mutex: Mutex,
    preferences: SharedPreferences,
    configKey: String,
    database: () -> SQLiteDatabase,
    config: String?,
    records: LedgerRecordsBackup?,
    block: suspend (applyLedger: suspend () -> Unit) -> T,
): T = mutex.withLock {
    val configBefore = if (config != null) preferences.getString(configKey, null) else null
    val recordsBefore = if (records != null) {
        withContext(Dispatchers.IO) {
            val db = database()
            LedgerRecordsBackup(
                records = LedgerDao.listAll(db),
                pendingRecords = LedgerDao.listPendingBackup(db),
            )
        }
    } else null
    var configApplied = false
    var recordsApplied = false
    try {
        block {
            withContext(Dispatchers.IO) {
                if (config != null) {
                    // A failed commit may still have changed the in-memory preferences.
                    configApplied = true
                    check(preferences.edit().putString(configKey, config).commit()) {
                        "红包账本配置恢复失败"
                    }
                }
                if (records != null) {
                    // Legacy v1 archives leave current pending confirmations untouched.
                    val pending = records.pendingRecords ?: LedgerDao.listPendingBackup(database())
                    LedgerDao.replaceAllAndPending(database(), records.records, pending)
                    recordsApplied = true
                }
            }
        }
    } catch (error: Throwable) {
        withContext(NonCancellable + Dispatchers.IO) {
            if (recordsApplied) {
                runCatching {
                    val before = checkNotNull(recordsBefore)
                    LedgerDao.replaceAllAndPending(
                        database(), before.records, before.pendingRecords.orEmpty(),
                    )
                }
                    .exceptionOrNull()?.let(error::addSuppressed)
            }
            if (configApplied) {
                runCatching {
                    val editor = preferences.edit()
                    if (configBefore == null) editor.remove(configKey) else editor.putString(configKey, configBefore)
                    check(editor.commit()) { "红包账本配置回滚失败" }
                }.exceptionOrNull()?.let(error::addSuppressed)
            }
        }
        throw error
    }
}
