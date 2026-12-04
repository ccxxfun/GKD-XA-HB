package li.gkd.app.ledger

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

internal class LedgerDb(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    "gongde_ledger.db",
    null,
    1,
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE records (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                sender TEXT NOT NULL,
                amount_cents INTEGER NOT NULL,
                remark_raw TEXT NOT NULL DEFAULT '',
                remark TEXT NOT NULL DEFAULT '',
                remark_is_default INTEGER NOT NULL DEFAULT 0,
                received_at INTEGER NOT NULL,
                received_date TEXT NOT NULL,
                raw_texts TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_ledger_date ON records(received_date)")
        db.execSQL("CREATE INDEX idx_ledger_sender ON records(sender)")
        db.execSQL("CREATE INDEX idx_ledger_time ON records(received_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
}

internal object LedgerDao {
    fun insert(db: SQLiteDatabase, record: LedgerRecord): Long {
        val values = ContentValues().apply {
            if (record.id > 0) put("id", record.id)
            put("sender", record.sender)
            put("amount_cents", record.amountCents)
            put("remark_raw", record.remarkRaw)
            put("remark", record.remark)
            put("remark_is_default", if (record.remarkIsDefault) 1 else 0)
            put("received_at", record.receivedAt)
            put("received_date", record.receivedDate)
            put("raw_texts", record.rawTexts)
        }
        return db.insertOrThrow("records", null, values)
    }

    fun findDuplicate(
        db: SQLiteDatabase,
        sender: String,
        amountCents: Long,
        remark: String,
        at: Long,
        windowMillis: Long,
    ): LedgerRecord? {
        if (windowMillis <= 0) return null
        db.query(
            "records",
            null,
            "sender = ? AND amount_cents = ? AND remark = ? AND received_at BETWEEN ? AND ?",
            arrayOf(
                sender,
                amountCents.toString(),
                remark,
                (at - windowMillis).toString(),
                (at + windowMillis).toString(),
            ),
            null,
            null,
            "ABS(received_at - $at) ASC",
            "1",
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.toLedgerRecord() else null
        }
    }

    fun listByDate(db: SQLiteDatabase, date: String): List<LedgerRecord> {
        return queryRecords(db, "received_date = ?", arrayOf(date))
    }

    fun listByTimeRange(db: SQLiteDatabase, startInclusive: Long, endExclusive: Long): List<LedgerRecord> {
        require(startInclusive < endExclusive) { "开始时间必须早于结束时间" }
        return queryRecords(
            db,
            "received_at >= ? AND received_at < ?",
            arrayOf(startInclusive.toString(), endExclusive.toString()),
        )
    }

    private fun queryRecords(
        db: SQLiteDatabase,
        selection: String,
        selectionArgs: Array<String>,
    ): List<LedgerRecord> {
        val result = mutableListOf<LedgerRecord>()
        db.query(
            "records", null, selection, selectionArgs, null, null,
            "received_at ASC, id ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) result.add(cursor.toLedgerRecord())
        }
        return result
    }

    fun dates(db: SQLiteDatabase): List<String> {
        val result = mutableListOf<String>()
        db.query(
            true,
            "records",
            arrayOf("received_date"),
            null,
            null,
            null,
            null,
            "received_date ASC",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) result.add(cursor.getString(0))
        }
        return result
    }

    fun get(db: SQLiteDatabase, id: Long): LedgerRecord? {
        db.query("records", null, "id = ?", arrayOf(id.toString()), null, null, null).use { cursor ->
            return if (cursor.moveToFirst()) cursor.toLedgerRecord() else null
        }
    }

    fun updateEditableFields(
        db: SQLiteDatabase,
        id: Long,
        sender: String,
        remarkRaw: String,
        remark: String,
        remarkIsDefault: Boolean,
    ): Int {
        require(sender.isNotBlank()) { "昵称不能为空" }
        return db.update(
            "records",
            ContentValues().apply {
                put("sender", sender)
                put("remark_raw", remarkRaw)
                put("remark", remark)
                put("remark_is_default", if (remarkIsDefault) 1 else 0)
            },
            "id = ?",
            arrayOf(id.toString()),
        )
    }

    fun delete(db: SQLiteDatabase, id: Long): Int {
        return db.delete("records", "id = ?", arrayOf(id.toString()))
    }

    fun listAll(db: SQLiteDatabase): List<LedgerRecord> {
        val records = mutableListOf<LedgerRecord>()
        db.query("records", null, null, null, null, null, "id ASC").use { cursor ->
            while (cursor.moveToNext()) records += cursor.toLedgerRecord()
        }
        return records
    }

    fun replaceAll(db: SQLiteDatabase, records: List<LedgerRecord>) {
        db.beginTransaction()
        try {
            db.delete("records", null, null)
            records.forEach { record ->
                require(record.id > 0) { "红包记录 ID 无效" }
                insert(db, record)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun Cursor.toLedgerRecord(): LedgerRecord {
        return LedgerRecord(
            id = getLong(getColumnIndexOrThrow("id")),
            sender = getString(getColumnIndexOrThrow("sender")),
            amountCents = getLong(getColumnIndexOrThrow("amount_cents")),
            remarkRaw = getString(getColumnIndexOrThrow("remark_raw")),
            remark = getString(getColumnIndexOrThrow("remark")),
            remarkIsDefault = getInt(getColumnIndexOrThrow("remark_is_default")) != 0,
            receivedAt = getLong(getColumnIndexOrThrow("received_at")),
            receivedDate = getString(getColumnIndexOrThrow("received_date")),
            rawTexts = getString(getColumnIndexOrThrow("raw_texts")),
        )
    }
}
