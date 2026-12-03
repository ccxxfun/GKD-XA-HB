package li.gkd.app.ledger

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import li.gkd.app.app
import li.gkd.app.util.FolderUtils
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class LedgerRecordResult(
    val accepted: Boolean,
    val added: Boolean,
    val day: LedgerDay?,
    val error: String? = null,
)

object LedgerStore {
    private const val PREFS = "gongde_ledger"
    private const val KEY_CONFIG = "config"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }
    private val prefs by lazy { app.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private val db by lazy { LedgerDb(app) }
    private val mutex = Mutex()

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun config(): LedgerConfig {
        val raw = prefs.getString(KEY_CONFIG, null) ?: return LedgerConfig.Default
        return runCatching {
            decodeLedgerConfig(raw)
        }.getOrDefault(LedgerConfig.Default)
    }

    fun saveConfig(config: LedgerConfig) {
        prefs.edit().putString(KEY_CONFIG, encodeConfig(config)).apply()
        _revision.update { it + 1 }
    }

    /** Serialize the exact configuration object as a standalone, portable JSON backup. */
    fun encodeConfig(config: LedgerConfig = config()): String =
        json.encodeToString(LedgerConfig.serializer(), config)

    /** Parse and migrate a raw configuration backup before the caller applies it. */
    fun decodeConfigBackup(raw: String): LedgerConfig = decodeLedgerConfig(raw)

    fun captureConfigBackupState(): String? = prefs.getString(KEY_CONFIG, null)

    fun restoreConfigBackupState(raw: String?) {
        val editor = prefs.edit()
        if (raw == null) editor.remove(KEY_CONFIG) else editor.putString(KEY_CONFIG, raw)
        editor.commit()
        _revision.update { it + 1 }
    }

    suspend fun record(packet: RedPacketData, settings: LedgerConfig = config()): LedgerRecordResult {
        val at = System.currentTimeMillis()
        val cleaned = cleanRemark(packet.remark, settings)
        val date = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                try {
                    val database = db.writableDatabase
                    val duplicate = LedgerDao.findDuplicate(
                        database,
                        packet.sender,
                        packet.amountCents,
                        cleaned.text,
                        at,
                        settings.dedupeWindowMillis,
                    )
                    if (duplicate != null) {
                        val day = renderLocked(database, date, settings)
                        return@withContext LedgerRecordResult(
                            accepted = true,
                            added = false,
                            day = day,
                            error = day.error,
                        )
                    }
                    val record = LedgerRecord(
                        id = 0,
                        sender = packet.sender,
                        amountCents = packet.amountCents,
                        remarkRaw = packet.remark,
                        remark = cleaned.text,
                        remarkIsDefault = cleaned.isDefault,
                        receivedAt = at,
                        receivedDate = date.toString(),
                        rawTexts = packet.texts.joinToString("\n"),
                    )
                    LedgerDao.insert(database, record)
                    _revision.update { it + 1 }
                    val day = renderLocked(database, date, settings)
                    LedgerRecordResult(
                        accepted = true,
                        added = true,
                        day = day,
                        error = day.error,
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    LedgerRecordResult(
                        accepted = false,
                        added = false,
                        day = null,
                        error = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    suspend fun snapshot(date: LocalDate, settings: LedgerConfig = config()): LedgerDay {
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                renderRecordsLocked(
                    LedgerDao.listByDate(db.writableDatabase, date.toString()), date, settings,
                )
            }
        }
    }

    private fun renderRecordsLocked(
        records: List<LedgerRecord>,
        date: LocalDate,
        settings: LedgerConfig,
        writeDailyFile: Boolean = true,
    ): LedgerDay {
        val day = LedgerRenderer.build(date, records, settings)
        if (!writeDailyFile) return day
        return runCatching { day.copy(file = LedgerRenderer.write(ledgerDir(), day, settings)) }
            .getOrElse { day.copy(error = it.message ?: it.javaClass.simpleName) }
    }

    suspend fun snapshotRange(
        startInclusive: Long,
        endExclusive: Long,
        settings: LedgerConfig = config(),
    ): LedgerDay {
        require(startInclusive < endExclusive) { "开始时间必须早于结束时间" }
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                val records = LedgerDao.listByTimeRange(db.writableDatabase, startInclusive, endExclusive)
                LedgerRenderer.buildRange(startInclusive, endExclusive, records, settings)
            }
        }
    }

    suspend fun writeRangeFile(
        startInclusive: Long,
        endExclusive: Long,
        day: LedgerDay,
    ): File {
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                val root = ledgerDir()
                val prefix = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm")
                val start = Instant.ofEpochMilli(startInclusive).atZone(ZoneId.systemDefault()).format(prefix)
                val end = Instant.ofEpochMilli(endExclusive).atZone(ZoneId.systemDefault()).format(prefix)
                val target = File(root, "${start}_到_${end}_红包区间.txt")
                if (!root.exists() && !root.mkdirs()) error("无法创建红包目录: ${root.absolutePath}")
                target.writeText(day.text, Charsets.UTF_8)
                target
            }
        }
    }

    suspend fun records(date: LocalDate): List<LedgerRecord> {
        return withContext(Dispatchers.IO) {
            LedgerDao.listByDate(db.readableDatabase, date.toString())
        }
    }

    suspend fun dates(): List<String> {
        return withContext(Dispatchers.IO) {
            LedgerDao.dates(db.readableDatabase)
        }
    }

    suspend fun updateEditableFields(
        id: Long,
        sender: String,
        remarkRaw: String,
        settings: LedgerConfig = config(),
    ): Boolean {
        val normalizedSender = normalizeText(sender)
        require(normalizedSender.isNotBlank()) { "昵称不能为空" }
        val cleaned = cleanRemark(remarkRaw, settings)
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                val database = db.writableDatabase
                val record = LedgerDao.get(database, id) ?: return@withContext false
                val updated = LedgerDao.updateEditableFields(
                    database,
                    id,
                    normalizedSender,
                    normalizeText(remarkRaw),
                    cleaned.text,
                    cleaned.isDefault,
                ) > 0
                if (updated) {
                    val date = LocalDate.parse(record.receivedDate)
                    renderLocked(database, date, settings)
                    _revision.update { it + 1 }
                }
                updated
            }
        }
    }

    suspend fun delete(id: Long): Boolean {
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                val database = db.writableDatabase
                val record = LedgerDao.get(database, id) ?: return@withContext false
                val deleted = LedgerDao.delete(database, id) > 0
                if (deleted) {
                    renderLocked(database, LocalDate.parse(record.receivedDate), config())
                    _revision.update { it + 1 }
                }
                deleted
            }
        }
    }

    fun ledgerDir(): File {
        return if (FolderUtils.isStorageReady) {
            FolderUtils.ledgerFolder
        } else {
            File(app.filesDir, "ledger").apply { mkdirs() }
        }
    }

    private fun renderLocked(
        database: android.database.sqlite.SQLiteDatabase,
        date: LocalDate,
        settings: LedgerConfig,
    ): LedgerDay {
        val records = LedgerDao.listByDate(database, date.toString())
        return createLedgerDaySnapshot(date, records, settings) { day ->
            LedgerRenderer.write(ledgerDir(), day, settings)
        }
    }
}
