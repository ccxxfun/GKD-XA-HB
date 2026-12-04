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
        put("ledger_records.json", Json.encodeToString(
            LedgerRecordsBackup.serializer(),
            LedgerRecordsBackup(records = LedgerDao.listAll(database())),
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
    records: List<LedgerRecord>?,
    block: suspend (applyLedger: suspend () -> Unit) -> T,
): T = mutex.withLock {
    val configBefore = if (config != null) preferences.getString(configKey, null) else null
    val recordsBefore = if (records != null) {
        withContext(Dispatchers.IO) { LedgerDao.listAll(database()) }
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
                    // This transaction contains no suspension and always keeps the archived IDs.
                    LedgerDao.replaceAll(database(), records)
                    recordsApplied = true
                }
            }
        }
    } catch (error: Throwable) {
        withContext(NonCancellable + Dispatchers.IO) {
            if (recordsApplied) {
                runCatching { LedgerDao.replaceAll(database(), checkNotNull(recordsBefore)) }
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
