package li.gkd.app.ledger

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.time.LocalDate

class LedgerExportTest {
    @Test
    fun legacyDefaultTemplateMigratesAndAddsTheNewWord() {
        val raw = """
            {
              "defaultTexts": ["旧默认"],
              "stripTexts": ["旧剔除"],
              "textTemplate": "今日善款 {items}，今日合计功德善款{total}元。"
            }
        """.trimIndent()

        val migrated = decodeLedgerConfig(raw)

        assertEquals(LedgerConfig.Default.textTemplate, migrated.textTemplate)
        assertTrue(migrated.defaultTexts.contains("旧默认"))
        assertTrue(migrated.stripTexts.contains("旧剔除"))
        assertEquals(1, migrated.defaultTexts.count { it == "日行一善" })
        assertEquals(1, migrated.stripTexts.count { it == "日行一善" })
        assertTrue(migrated.oneItemPerLine)
        assertTrue(migrated.preferRemarkAsName)
    }

    @Test
    fun savedBuiltinLegacyTemplateAndFilenameUpgradeButCustomTemplateRemains() {
        val legacy = LedgerConfig.Default.copy(
            textTemplate = "今日善款\n{items}\n今日合计功德善款{total}元。",
            emptyTemplate = "今日暂无善款。",
            filenameTemplate = "{date}_功德善款.txt",
        )
        val serialized = Json { encodeDefaults = true }
            .encodeToString(LedgerConfig.serializer(), legacy)
        val upgraded = decodeLedgerConfig(serialized)
        assertEquals(LedgerConfig.Default.textTemplate, upgraded.textTemplate)
        assertEquals(LedgerConfig.Default.emptyTemplate, upgraded.emptyTemplate)
        assertEquals(LedgerConfig.Default.filenameTemplate, upgraded.filenameTemplate)

        val legacyText = "今日善款\\n{items}\\n今日合计功德善款{total}元。"
        val custom = decodeLedgerConfig(serialized.replace(legacyText, "自定义红包：{items}"))
        assertEquals("自定义红包：{items}", custom.textTemplate)
    }

    @Test
    fun legacyCustomTemplateIsPreservedDuringWordListMigration() {
        val raw = """
            {
              "defaultTexts": ["用户默认"],
              "stripTexts": ["用户剔除"],
              "textTemplate": "用户模板：{items}"
            }
        """.trimIndent()

        val migrated = decodeLedgerConfig(raw)

        assertEquals("用户模板：{items}", migrated.textTemplate)
        assertEquals(listOf("用户默认", "日行一善"), migrated.defaultTexts)
        assertEquals(listOf("用户剔除", "日行一善"), migrated.stripTexts)
    }

    @Test
    fun currentSerializedConfigPreservesAnEditedWordList() {
        val config = LedgerConfig.Default.copy(
            defaultTexts = listOf("用户默认"),
            stripTexts = listOf("用户剔除"),
            oneItemPerLine = false,
            preferRemarkAsName = false,
            separator = " | ",
            textTemplate = "用户模板：{items}",
        )
        val json = Json { encodeDefaults = true }
        val raw = json.encodeToString(LedgerConfig.serializer(), config)

        val decoded = decodeLedgerConfig(raw)

        assertEquals(config, decoded)
        assertTrue(raw.contains("\"oneItemPerLine\""))
    }

    @Test
    fun sameSenderMergeDefaultsToOffButStoredUserChoiceIsPreserved() {
        assertFalse(LedgerConfig.Default.groupBySender)

        val explicitOn = Json { encodeDefaults = true }
            .encodeToString(LedgerConfig.serializer(), LedgerConfig.Default.copy(groupBySender = true))
        assertTrue(decodeLedgerConfig(explicitOn).groupBySender)

        val legacyBackupWithoutMergeField = """{"appName":"微信"}"""
        assertFalse(decodeLedgerConfig(legacyBackupWithoutMergeField).groupBySender)

        val legacyBackupWithHistoricalDefault = """{"appName":"微信","groupBySender":true}"""
        val migratedLegacy = decodeLedgerConfig(legacyBackupWithHistoricalDefault)
        assertFalse(migratedLegacy.groupBySender)
        assertTrue(migratedLegacy.groupBySenderOffMigrationV1)

        val configAfterUserChange = LedgerConfig.Default.copy(groupBySender = true, groupBySenderOffMigrationV1 = true)
        val explicitlyEnabledAfterMigration = Json { encodeDefaults = true }
            .encodeToString(LedgerConfig.serializer(), configAfterUserChange)
        assertTrue(decodeLedgerConfig(explicitlyEnabledAfterMigration).groupBySender)
    }

    @Test
    fun rawConfigBackupRoundTripsEveryConfigField() {
        val config = LedgerConfig.Default.copy(
            appName = "自定义应用",
            defaultTexts = listOf("默认甲", "默认乙"),
            stripTexts = listOf("剔除词"),
            replaceTexts = listOf(ReplaceText("旧", "新")),
            fallbackText = "兜底",
            itemTemplate = "{sender}|{amount}",
            separator = " / ",
            oneItemPerLine = false,
            preferRemarkAsName = false,
            textTemplate = "自定义日报 {items}",
            emptyTemplate = "暂无",
            filenameTemplate = "{date}_自定义.txt",
            groupBySender = false,
            autoBack = false,
            maxRemarkLength = 31,
            minAmountCents = 5,
            maxAmountCents = 9000,
            dedupeWindowMillis = 1234,
            wecomEnabled = true,
            wecomWebhook = "https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=test",
            wecomDailyTime = "21:35",
            wecomLastSentDate = "2026-12-04",
            wecomLastSentSlot = "2026-12-04 21:35",
            wecomHistory = listOf(WeComSendRecord("2026-12-04", "2026-12-04 21:35:02", "2026-12-04 21:35", "成功", "2 条消息")),
        )
        val raw = Json { encodeDefaults = true; prettyPrint = true }
            .encodeToString(LedgerConfig.serializer(), config)
        assertEquals(config, decodeLedgerConfig(raw))
    }

    @Test
    fun ledgerRecordsBackupRoundTripsRecordsAndRejectsUnsupportedFormat() {
        val date = LocalDate.of(2026, 11, 30)
        val record = LedgerRecord(
            id = 42,
            sender = "张三",
            amountCents = 250,
            remarkRaw = "供花",
            remark = "供花",
            remarkIsDefault = false,
            receivedAt = date.atTime(12, 30).atZone(java.time.ZoneId.of("Asia/Shanghai"))
                .toInstant().toEpochMilli(),
            receivedDate = date.toString(),
            rawTexts = "张三的红包\\n2.50元\\n供花",
        )
        val json = Json { encodeDefaults = true }
        val serialized = json.encodeToString(
            LedgerRecordsBackup.serializer(),
            LedgerRecordsBackup(records = listOf(record), pendingRecords = emptyList()),
        )
        val decoded = json.decodeFromString(LedgerRecordsBackup.serializer(), serialized)
        assertEquals(LedgerRecordsBackup.CURRENT_FORMAT_VERSION, decoded.formatVersion)
        assertEquals(listOf(record), decoded.records)
        assertEquals(emptyList<LedgerPendingBackup>(), decoded.pendingRecords)
        val invalidRecord = record.copy(sender = " ")
        val invalidRecordJson = json.encodeToString(
            LedgerRecordsBackup.serializer(),
            LedgerRecordsBackup(records = listOf(invalidRecord)),
        )
        assertThrows(IllegalArgumentException::class.java) {
            LedgerStore.validateRecordsBackupJson(invalidRecordJson)
        }

        val invalidVersion = json.encodeToString(
            LedgerRecordsBackup.serializer(),
            LedgerRecordsBackup(formatVersion = LedgerRecordsBackup.CURRENT_FORMAT_VERSION + 1, records = listOf(record)),
        )
        assertThrows(IllegalArgumentException::class.java) {
            LedgerStore.validateRecordsBackupJson(invalidVersion)
        }
    }

    @Test
    fun exportNameUsesCleanRemarkButSenderPlaceholderKeepsWechatNickname() {
        val date = LocalDate.of(2026, 11, 30)
        val config = LedgerConfig.Default.copy(
            itemTemplate = "{name}|{sender}|{amount}元",
            textTemplate = "{items}\n{lines}",
            oneItemPerLine = false,
            separator = "、",
        )
        val day = LedgerRenderer.build(
            date,
            listOf(
                record(1, "张三", 100, "供花", date),
                record(2, "李四", 50, "日行一善", date),
            ),
            config,
        )

        assertEquals(
            "供花|张三|1元、李四|李四|0.5元\n供花|张三|1元\n李四|李四|0.5元\n",
            day.text,
        )
    }

    @Test
    fun historicalRecordUsesCurrentWordListAndWritesUtf8() {
        val date = LocalDate.of(2026, 11, 30)
        val record = record(
            id = 1,
            sender = "李东",
            cents = 100,
            remarkRaw = "日行一善 供花",
            date = date,
            storedRemark = "日行一善 供花",
            storedDefault = false,
        )
        val config = LedgerConfig.Default.copy(
            stripTexts = LedgerConfig.Default.stripTexts + "供花",
        )
        val day = LedgerRenderer.build(date, listOf(record), config)
        val output = Files.createTempDirectory("ledger-export").toFile()
        try {
            val file = LedgerRenderer.write(output, day, config)
            assertEquals(record, day.records.single())
            assertEquals("李东", day.groups.single().displayName(config))
            assertTrue(day.text.contains("李东 1元"))
            assertFalse(day.text.contains("供花"))
            assertEquals(day.text, String(file.readBytes(), StandardCharsets.UTF_8))
        } finally {
            output.deleteRecursively()
        }
    }

    @Test
    fun defaultBlessingFallbackIsNotUsedAsExportName() {
        val date = LocalDate.of(2026, 11, 30)
        val config = LedgerConfig.Default.copy(fallbackText = "随喜")
        val day = LedgerRenderer.build(
            date,
            listOf(record(1, "张三", 100, "日行一善", date)),
            config,
        )

        assertEquals("张三", day.groups.single().displayName(config))
        assertTrue(day.text.contains("张三 1元"))
        assertFalse(day.text.contains("随喜 1元"))
    }

    private fun record(
        id: Long,
        sender: String,
        cents: Long,
        remarkRaw: String,
        date: LocalDate,
        storedRemark: String = cleanRemark(remarkRaw, LedgerConfig.Default).text,
        storedDefault: Boolean = cleanRemark(remarkRaw, LedgerConfig.Default).isDefault,
    ): LedgerRecord {
        val at = date.atTime(9, 15).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        return LedgerRecord(
            id = id,
            sender = sender,
            amountCents = cents,
            remarkRaw = remarkRaw,
            remark = storedRemark,
            remarkIsDefault = storedDefault,
            receivedAt = at,
            receivedDate = date.toString(),
            rawTexts = "",
        )
    }
}
