package li.gkd.app.ledger

import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Serializable
data class ReplaceText(
    val from: String = "",
    val to: String = "",
)

@Serializable
data class WeComSendRecord(
    val date: String,
    val sentAt: String,
    val slot: String,
    val status: String,
    val detail: String = "",
)

@Serializable
data class LedgerConfig(
    val appName: String = "微信",
    val defaultTexts: List<String> = listOf(
        "恭喜发财，大吉大利",
        "恭喜发财,大吉大利",
        "恭喜发财 大吉大利",
        "恭喜发财",
        "大吉大利",
        "日行一善",
    ),
    val stripTexts: List<String> = listOf(
        "恭喜发财，大吉大利",
        "恭喜发财,大吉大利",
        "恭喜发财 大吉大利",
        "恭喜发财",
        "大吉大利",
        "日行一善",
    ),
    val replaceTexts: List<ReplaceText> = emptyList(),
    val fallbackText: String = "",
    val itemTemplate: String = "{name} {amount}元",
    val separator: String = "、",
    val oneItemPerLine: Boolean = true,
    val preferRemarkAsName: Boolean = true,
    val textTemplate: String = "今日红包\n{items}\n今日红包合计{total}元。",
    val emptyTemplate: String = "今日暂无红包。",
    val filenameTemplate: String = "{date}_红包记录.txt",
    val groupBySender: Boolean = false,
    /** Versioned one-time migration; set after forcing the historical default-on value off. */
    val groupBySenderOffMigrationV1: Boolean = true,
    val autoBack: Boolean = true,
    val maxRemarkLength: Int = 50,
    val minAmountCents: Long = 1,
    val maxAmountCents: Long = 20_000_000,
    val dedupeWindowMillis: Long = 60_000,
    /** 金额达到该值（分）时先进入待确认；null 表示关闭。 */
    val pendingThresholdCents: Long? = null,
    val wecomEnabled: Boolean = false,
    val wecomWebhook: String = "",
    val wecomDailyTime: String = "20:00",
    val wecomLastSentDate: String = "",
    val wecomLastSentSlot: String = "",
    val wecomHistory: List<WeComSendRecord> = emptyList(),
) {
    companion object {
        val Default = LedgerConfig()
    }
}

@Serializable
data class LedgerPendingBackup(
    val record: LedgerRecord,
    val createdAt: Long,
)

@Serializable
data class LedgerRecordsBackup(
    @Required val formatVersion: Int = CURRENT_FORMAT_VERSION,
    @Required val records: List<LedgerRecord> = emptyList(),
    /** Null only for legacy v1 backups, which did not contain pending confirmations. */
    val pendingRecords: List<LedgerPendingBackup>? = null,
) {
    companion object {
        const val LEGACY_FORMAT_VERSION = 1
        const val CURRENT_FORMAT_VERSION = 2
    }
}

private val ledgerConfigJson = Json { ignoreUnknownKeys = true }

/** Upgrade the old built-in layout once, preserving custom templates and word lists. */
fun decodeLedgerConfig(raw: String): LedgerConfig {
    val fields = ledgerConfigJson.parseToJsonElement(raw).jsonObject
    val config = ledgerConfigJson.decodeFromJsonElement(LedgerConfig.serializer(), fields)
    val hasCurrentLayout = "oneItemPerLine" in fields
    val hasCurrentRedPacketDefaults =
        config.textTemplate == LedgerConfig.Default.textTemplate &&
            config.emptyTemplate == LedgerConfig.Default.emptyTemplate &&
            config.filenameTemplate == LedgerConfig.Default.filenameTemplate
    val migrateLegacyLayout = !hasCurrentLayout && !hasCurrentRedPacketDefaults
    // The historical default was merge=true. The legacy settings screen had no affordance
    // to change it, so a true value from before this migration is the old default. Explicit
    // post-migration choices are protected by the versioned marker.
    val mergeMigrationApplied = "groupBySenderOffMigrationV1" in fields
    val dailyTime = runCatching { java.time.LocalTime.parse(config.wecomDailyTime) }.getOrNull()
    return config.copy(
        wecomDailyTime = if (dailyTime != null) config.wecomDailyTime else "20:00",
        wecomWebhook = runCatching { validateWeComWebhook(config.wecomWebhook) }.getOrDefault(""),
        wecomHistory = config.wecomHistory.takeLast(1000),
        groupBySender = if (!mergeMigrationApplied) false else config.groupBySender,
        groupBySenderOffMigrationV1 = true,
        textTemplate = when {
            config.textTemplate == "今日善款 {items}，今日合计功德善款{total}元。" ||
                config.textTemplate == "今日善款\n{items}\n今日合计功德善款{total}元。" -> LedgerConfig.Default.textTemplate
            else -> config.textTemplate
        },
        emptyTemplate = if (config.emptyTemplate == "今日暂无善款。") LedgerConfig.Default.emptyTemplate else config.emptyTemplate,
        filenameTemplate = if (config.filenameTemplate == "{date}_功德善款.txt") LedgerConfig.Default.filenameTemplate else config.filenameTemplate,
        defaultTexts = if (migrateLegacyLayout) (config.defaultTexts + "日行一善").distinct() else config.defaultTexts,
        stripTexts = if (migrateLegacyLayout) (config.stripTexts + "日行一善").distinct() else config.stripTexts,
    )
}

data class RedPacketData(
    val sender: String,
    val amountCents: Long,
    val remark: String,
    val texts: List<String>,
)

fun canAutoBackFromLedgerResult(appId: String, activityId: String?): Boolean =
    appId == "com.tencent.mm" && activityId?.startsWith("com.tencent.mm.plugin.luckymoney.ui.LuckyMoney") == true

@Serializable
data class LedgerRecord(
    val id: Long,
    val sender: String,
    val amountCents: Long,
    val remarkRaw: String,
    val remark: String,
    val remarkIsDefault: Boolean,
    val receivedAt: Long,
    val receivedDate: String,
    val rawTexts: String,
) {
    val amount: String get() = formatCents(amountCents)
    val time: String
        get() = Instant.ofEpochMilli(receivedAt).atZone(ZoneId.systemDefault())
            .toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))
}

data class CleanedRemark(
    val text: String,
    val isDefault: Boolean,
)

fun formatCents(cents: Long): String {
    val value = BigDecimal(cents).movePointLeft(2).stripTrailingZeros()
    return value.toPlainString()
}

fun parseCents(raw: String): Long? {
    val text = buildString {
        for (char in raw) {
            append(
                when (char) {
                    in '０'..'９' -> '0' + (char - '０')
                    '．' -> '.'
                    '，' -> ','
                    else -> char
                },
            )
        }
    }.replace(",", "").trim()
    val decimal = text.toBigDecimalOrNull() ?: return null
    if (decimal <= BigDecimal.ZERO) return null
    return runCatching {
        decimal.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact()
    }.getOrNull()?.takeIf { it > 0 }
}

fun normalizeText(raw: String): String {
    return raw.replace('\u00a0', ' ').replace('\u3000', ' ')
        .replace("\u200b", "").replace("\ufeff", "")
        .replace(Regex("[\\s]+"), " ")
        .trim()
}

fun matchKey(raw: String): String {
    return normalizeText(raw).replace(
        Regex("[\\s，,。.；;、!！?？~～:：\"'“”‘’]+"),
        "",
    )
}

fun cleanRemark(raw: String, config: LedgerConfig): CleanedRemark {
    var text = normalizeText(raw)
    val defaultKeys = config.defaultTexts.map(::matchKey).filter { it.isNotEmpty() }.toSet()
    val isDefault = matchKey(text).isNotEmpty() && matchKey(text) in defaultKeys

    config.replaceTexts.forEach { replace ->
        if (replace.from.isNotEmpty()) {
            text = text.replace(replace.from, replace.to)
        }
    }

    val strips = config.stripTexts.filter { it.isNotBlank() }.sortedByDescending { it.length }
    var changed = true
    var guard = 0
    while (changed && guard++ < 6) {
        changed = false
        for (token in strips) {
            if (text.contains(token)) {
                text = text.replace(token, " ")
                changed = true
            }
        }
        text = normalizeText(text)
    }

    text = text.trim { it.isWhitespace() || it in "，,。.；;、!！?？~～" }
    text = normalizeText(text)
    text = text.trim { it.isWhitespace() || it in "，,。.；;、!！?？~～" }

    if (text.isEmpty() && isDefault) {
        text = config.fallbackText.trim()
    }
    if (text.length > config.maxRemarkLength) {
        text = text.take(config.maxRemarkLength).trim()
    }
    return CleanedRemark(text = text, isDefault = isDefault)
}

fun todayString(): String = LocalDate.now().toString()
