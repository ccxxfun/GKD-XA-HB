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
    val pending: Boolean = false,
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

    fun wecomHistory(): List<WeComSendRecord> = config().wecomHistory

    suspend fun appendWeComHistory(record: WeComSendRecord) {
        val current = config()
        saveConfig(current.copy(wecomHistory = (current.wecomHistory + record).takeLast(1000)))
    }

    suspend fun saveConfig(config: LedgerConfig) {
        mutex.withLock {
            withContext(Dispatchers.IO) {
                check(prefs.edit().putString(KEY_CONFIG, encodeConfig(config)).commit()) {
                    "红包账本配置保存失败"
                }
            }
        }
        _revision.update { it + 1 }
        LedgerDailyPushScheduler.reschedule(app)
    }

    suspend fun captureBackupEntries(includeRecords: Boolean): Map<String, String> = mutex.withLock {
        withContext(Dispatchers.IO) {
            captureLedgerBackupEntries(encodeConfig(), includeRecords) { db.readableDatabase }
        }
    }

    fun validateRecordsBackupJson(raw: String): LedgerRecordsBackup {
        val backup = json.decodeFromString(LedgerRecordsBackup.serializer(), raw)
        require(backup.formatVersion in LedgerRecordsBackup.LEGACY_FORMAT_VERSION..LedgerRecordsBackup.CURRENT_FORMAT_VERSION) {
            "不支持的红包记录备份版本：${backup.formatVersion}"
        }
        require(backup.formatVersion < LedgerRecordsBackup.CURRENT_FORMAT_VERSION || backup.pendingRecords != null) {
            "红包记录备份缺少待确认记录列表"
        }
        require(backup.records.map { it.id }.distinct().size == backup.records.size) {
            "红包记录备份中包含重复记录 ID"
        }
        backup.records.forEach { record ->
            validateBackupRecord(record, "红包记录备份")
        }
        backup.pendingRecords.orEmpty().forEach { pending ->
            validateBackupRecord(pending.record, "待确认红包备份")
            require(pending.createdAt >= 0) { "待确认红包备份包含无效创建时间" }
        }
        require(backup.pendingRecords.orEmpty().map { it.record.id }.distinct().size == backup.pendingRecords.orEmpty().size) {
            "待确认红包备份中包含重复记录 ID"
        }
        return backup
    }

    private fun validateBackupRecord(record: LedgerRecord, label: String) {
        require(record.id > 0 && record.amountCents > 0 && record.sender.isNotBlank()) {
            "${label}包含无效记录"
        }
        require(runCatching { LocalDate.parse(record.receivedDate) }.isSuccess) {
            "${label}包含无效日期"
        }
    }

    internal suspend fun <T> withBackupRestore(
        config: LedgerConfig?,
        records: LedgerRecordsBackup?,
        block: suspend (applyLedger: suspend () -> Unit) -> T,
    ): T = try {
        withLedgerBackupRestore(
            mutex = mutex,
            preferences = prefs,
            configKey = KEY_CONFIG,
            database = { db.writableDatabase },
            config = config?.let(::encodeConfig),
            records = records,
            block = block,
        )
    } finally {
        if (config != null || records != null) {
            _revision.update { it + 1 }
            LedgerDailyPushScheduler.reschedule(app)
        }
    }

    /** Serialize the exact configuration object as a standalone, portable JSON backup. */
    fun encodeConfig(config: LedgerConfig = config()): String =
        json.encodeToString(LedgerConfig.serializer(), config)

    /** Parse and migrate a raw configuration backup before the caller applies it. */
    fun decodeConfigBackup(raw: String): LedgerConfig = decodeLedgerConfig(raw)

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
                    val pendingDuplicate = LedgerDao.findPendingDuplicate(
                        database,
                        packet.sender,
                        packet.amountCents,
                        cleaned.text,
                        at,
                        settings.dedupeWindowMillis,
                    )
                    if (duplicate != null || pendingDuplicate != null) {
                        val day = renderLocked(database, date, settings)
                        return@withContext LedgerRecordResult(
                            accepted = true,
                            added = false,
                            pending = pendingDuplicate != null,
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
                    val isPending = settings.pendingThresholdCents?.let { packet.amountCents >= it } == true
                    if (isPending) {
                        LedgerDao.insertPending(database, record, at)
                    } else {
                        LedgerDao.insert(database, record)
                    }
                    _revision.update { it + 1 }
                    val day = renderLocked(database, date, settings)
                    LedgerRecordResult(
                        accepted = true,
                        added = !isPending,
                        pending = isPending,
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

    suspend fun sendWeComTest(webhook: String): Result<Int> = withContext(Dispatchers.IO) {
        val at = java.time.LocalDateTime.now(ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
        sendWeComTextMessages(
            webhook,
            listOf("红包账本推送测试\n测试时间：$at（设备本地时间）", "如果你收到此消息，机器人 Webhook 配置可用。"),
        )
    }

    suspend fun sendWeComDailyNow(): Result<Int> = withContext(Dispatchers.IO) {
        val config = config()
        val now = java.time.LocalDateTime.now(ZoneId.systemDefault())
        val day = snapshotForPush(now.toLocalDate(), config)
        val at = now.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
        val header = "红包账本日报\n统计日期：${now.toLocalDate()}\n统计截止：$at（设备本地时间）\n统计区间：${now.toLocalDate()} 00:00 至 ${now.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))}（结束时刻不包含）"
        sendWeComTextMessages(config.wecomWebhook, listOf(header, day.text.trimEnd()))
    }

    suspend fun snapshotForPush(date: LocalDate, settings: LedgerConfig = config()): LedgerDay = mutex.withLock {
        withContext(Dispatchers.IO) {
            LedgerRenderer.build(date, LedgerDao.listByDate(db.writableDatabase, date.toString()), settings)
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

    suspend fun pendingRecords(): List<LedgerRecord> = withContext(Dispatchers.IO) {
        LedgerDao.listPending(db.readableDatabase)
    }

    suspend fun confirmPending(id: Long): Boolean {
        return mutex.withLock {
            withContext(Dispatchers.IO) {
                val database = db.writableDatabase
                val pending = LedgerDao.getPending(database, id) ?: return@withContext false
                database.beginTransaction()
                try {
                    LedgerDao.insert(database, pending.copy(id = 0))
                    LedgerDao.deletePending(database, id)
                    database.setTransactionSuccessful()
                } finally {
                    database.endTransaction()
                }
                renderLocked(database, LocalDate.parse(pending.receivedDate), config())
                _revision.update { it + 1 }
                true
            }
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
