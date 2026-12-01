package li.gkd.app.ledger

import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class LedgerGroup(
    val name: String,
    val amountCents: Long,
    val packets: Int,
    val remarks: List<String>,
    val firstAt: Long,
    val ids: List<Long>,
    val remarkNames: List<String> = emptyList(),
) {
    val amount: String get() = formatCents(amountCents)

    fun displayName(config: LedgerConfig): String {
        return if (config.preferRemarkAsName && remarkNames.isNotEmpty()) {
            remarkNames.joinToString(" / ")
        } else {
            name
        }
    }
}

data class LedgerDay(
    val date: LocalDate,
    val records: List<LedgerRecord>,
    val groups: List<LedgerGroup>,
    val text: String,
    val totalCents: Long,
    val file: File? = null,
    val error: String? = null,
) {
    val total: String get() = formatCents(totalCents)
    val count: Int get() = records.size
    val donorCount: Int get() = groups.size
}

object LedgerRenderer {
    // Android uses ICU regex; both literal braces must be escaped (the JVM accepts a bare '}').
    private val placeholders = Regex("\\{([a-zA-Z_][a-zA-Z0-9_]*)\\}")
    private val weekdays = arrayOf("星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日")
    private val fileDate = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    fun validate(config: LedgerConfig) {
        val date = LocalDate.now()
        val at = date.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val sample = LedgerRecord(
            id = 1,
            sender = "测试",
            amountCents = 100,
            remarkRaw = "",
            remark = "",
            remarkIsDefault = false,
            receivedAt = at,
            receivedDate = date.toString(),
            rawTexts = "",
        )
        build(date, listOf(sample), config)
        build(date, emptyList(), config)
        fileName(date, config)
    }

    fun build(
        date: LocalDate,
        records: List<LedgerRecord>,
        config: LedgerConfig,
    ): LedgerDay = buildInternal(date, records, config, null)

    fun buildRange(
        startInclusive: Long,
        endExclusive: Long,
        records: List<LedgerRecord>,
        config: LedgerConfig,
    ): LedgerDay {
        require(startInclusive < endExclusive) { "开始时间必须早于结束时间" }
        val zone = ZoneId.systemDefault()
        val start = Instant.ofEpochMilli(startInclusive).atZone(zone)
        val end = Instant.ofEpochMilli(endExclusive).atZone(zone)
        val date = start.toLocalDate()
        return buildInternal(
            date,
            records.filter { it.receivedAt >= startInclusive && it.receivedAt < endExclusive },
            config,
            "统计区间：${start.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))} 至 ${end.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))}（结束时刻不包含）",
        )
    }

    private fun buildInternal(
        date: LocalDate,
        records: List<LedgerRecord>,
        config: LedgerConfig,
        rangeLabel: String?,
    ): LedgerDay {
        val sorted = records.sortedWith(compareBy({ it.receivedAt }, { it.id }))
        val groups = group(sorted, config)
        val totalCents = sorted.sumOf { it.amountCents }
        val separator = if (config.oneItemPerLine) "\n" else config.separator
        val base = baseValues(date, config).toMutableMap().apply {
            put("count", sorted.size.toString())
            put("donor_count", groups.size.toString())
            put("total", formatCents(totalCents))
            put("names", groups.joinToString(separator) { it.displayName(config) })
        }

        val itemTexts = groups.mapIndexed { index, group ->
            renderTemplate(
                config.itemTemplate,
                base + itemValues(index + 1, group, config),
                "一条记录的模板",
            )
        }
        base["items"] = itemTexts.joinToString(separator)
        base["lines"] = itemTexts.joinToString("\n")

        val reportBody = if (sorted.isEmpty()) {
            renderTemplate(config.emptyTemplate, base, "空红包模板")
        } else {
            renderTemplate(config.textTemplate, base, "红包日报模板")
        }
        val normalizedReportBody = reportBody
            .replace("今日合计功德善款", "今日红包合计")
            .replace("今日善款", "今日红包")
            .replace("功德善款", "红包")
            .replace("今日暂无善款", "今日暂无红包")
        val report = listOfNotNull(rangeLabel, normalizedReportBody).joinToString("\n")
        val text = if (report.endsWith("\n")) report else "$report\n"

        return LedgerDay(
            date = date,
            records = sorted,
            groups = groups,
            text = text,
            totalCents = totalCents,
        )
    }

    fun write(root: File, day: LedgerDay, config: LedgerConfig): File {
        val name = renderTemplate(
            config.filenameTemplate,
            baseValues(day.date, config),
            "文件名模板",
        )
        val safeName = name.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), "_").trim().trim('.')
        require(safeName.isNotEmpty()) { "文件名模板渲染结果为空" }
        val target = File(root, safeName)
        val parent = target.parentFile ?: root
        if (!parent.exists() && !parent.mkdirs()) {
            error("无法创建红包目录: ${parent.absolutePath}")
        }
        val temp = File.createTempFile("ledger-", ".tmp", parent)
        try {
            temp.writeText(day.text, Charsets.UTF_8)
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
        return target
    }

    fun fileName(date: LocalDate, config: LedgerConfig): String {
        return renderTemplate(
            config.filenameTemplate,
            baseValues(date, config),
            "文件名模板",
        )
    }

    private fun group(records: List<LedgerRecord>, config: LedgerConfig): List<LedgerGroup> {
        val groups = LinkedHashMap<Any, LedgerGroup>()
        for (record in records) {
            // Reapply the current word list so historical exports update without rewriting the ledger.
            val cleaned = cleanRemark(record.remarkRaw, config)
            val remark = cleaned.text
            val remarkName = remark.takeIf { it.isNotEmpty() && !cleaned.isDefault }
            val key: Any = if (config.groupBySender) record.sender else record.id
            val existing = groups[key]
            if (existing == null) {
                groups[key] = LedgerGroup(
                    name = record.sender,
                    amountCents = record.amountCents,
                    packets = 1,
                    remarks = listOfNotNull(remark.takeIf { it.isNotEmpty() }),
                    firstAt = record.receivedAt,
                    ids = listOf(record.id),
                    remarkNames = listOfNotNull(remarkName),
                )
            } else {
                groups[key] = existing.copy(
                    amountCents = existing.amountCents + record.amountCents,
                    packets = existing.packets + 1,
                    remarks = if (remark.isNotEmpty() && remark !in existing.remarks) {
                        existing.remarks + remark
                    } else {
                        existing.remarks
                    },
                    ids = existing.ids + record.id,
                    remarkNames = if (remarkName != null && remarkName !in existing.remarkNames) {
                        existing.remarkNames + remarkName
                    } else {
                        existing.remarkNames
                    },
                )
            }
        }
        return groups.values.sortedBy { it.firstAt }
    }

    private fun baseValues(date: LocalDate, config: LedgerConfig): Map<String, String> {
        return mapOf(
            "date" to date.format(fileDate),
            "date_cn" to "${date.year}年${date.monthValue}月${date.dayOfMonth}日",
            "year" to date.year.toString(),
            "month" to date.monthValue.toString(),
            "day" to date.dayOfMonth.toString(),
            "weekday" to weekdays[date.dayOfWeek.value - 1],
            "app_name" to config.appName,
        )
    }

    private fun itemValues(index: Int, group: LedgerGroup, config: LedgerConfig): Map<String, String> {
        val remark = group.remarks.joinToString(" / ")
        return mapOf(
            "index" to index.toString(),
            "name" to group.displayName(config),
            "sender" to group.name,
            "amount" to group.amount,
            "remark" to remark,
            "remark_suffix" to if (remark.isEmpty()) "" else "（$remark）",
            "packets" to group.packets.toString(),
            "count" to group.packets.toString(),
            "time" to Instant.ofEpochMilli(group.firstAt).atZone(ZoneId.systemDefault())
                .toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm")),
            "date" to Instant.ofEpochMilli(group.firstAt).atZone(ZoneId.systemDefault())
                .toLocalDate().format(fileDate),
        )
    }

    private fun renderTemplate(template: String, values: Map<String, String>, label: String): String {
        val missing = placeholders.findAll(template)
            .map { it.groupValues[1] }
            .filter { it !in values }
            .toSet()
        require(missing.isEmpty()) {
            "$label 使用了未知占位符: " + missing.joinToString { "{$it}" } +
                "（字面量花括号暂不支持）"
        }
        return placeholders.replace(template) { match ->
            values[match.groupValues[1]].orEmpty()
        }
    }
}
