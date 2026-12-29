package li.gkd.app.feature.ledger

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import li.gkd.app.MainViewModel
import li.gkd.app.ledger.LedgerConfig
import li.gkd.app.ledger.LedgerRenderer
import li.gkd.app.ledger.LedgerStore
import li.gkd.app.ledger.formatCents
import li.gkd.app.ledger.parseCents
import li.gkd.app.ui.component.GkFormTextField
import li.gkd.app.ui.component.GkPageBottomSpace
import li.gkd.app.ui.component.GkPageScaffold
import li.gkd.app.ui.component.PerfIcon
import li.gkd.app.ui.component.PerfIconButton
import li.gkd.app.ui.component.PreferenceGroup
import li.gkd.app.ui.component.TextSwitch
import li.gkd.app.util.ToastUtils.toast

@Composable
fun LedgerSettingsPage() {
    val mainVm = MainViewModel.requireCurrent()
    val scope = rememberCoroutineScope()
    val initial = remember { LedgerStore.config() }

    var textTemplate by rememberSaveable { mutableStateOf(initial.textTemplate) }
    var itemTemplate by rememberSaveable { mutableStateOf(initial.itemTemplate) }
    var separator by rememberSaveable { mutableStateOf(initial.separator) }
    var oneItemPerLine by rememberSaveable { mutableStateOf(initial.oneItemPerLine) }
    var preferRemarkAsName by rememberSaveable { mutableStateOf(initial.preferRemarkAsName) }
    var emptyTemplate by rememberSaveable { mutableStateOf(initial.emptyTemplate) }
    var filenameTemplate by rememberSaveable { mutableStateOf(initial.filenameTemplate) }
    var defaultTexts by rememberSaveable { mutableStateOf(initial.defaultTexts.joinToString("\n")) }
    var stripTexts by rememberSaveable { mutableStateOf(initial.stripTexts.joinToString("\n")) }
    var fallbackText by rememberSaveable { mutableStateOf(initial.fallbackText) }
    var groupBySender by rememberSaveable { mutableStateOf(initial.groupBySender) }
    var pendingThreshold by rememberSaveable {
        mutableStateOf(initial.pendingThresholdCents?.let(::formatCents) ?: "")
    }

    fun save() {
        val threshold = pendingThreshold.trim().takeIf { it.isNotEmpty() }?.let(::parseCents)
        if (pendingThreshold.trim().isNotEmpty() && (threshold == null || threshold <= 0)) {
            toast("请输入有效的金额阈值")
            return
        }
        val config = initial.copy(
            textTemplate = textTemplate,
            itemTemplate = itemTemplate,
            separator = separator,
            oneItemPerLine = oneItemPerLine,
            preferRemarkAsName = preferRemarkAsName,
            emptyTemplate = emptyTemplate,
            filenameTemplate = filenameTemplate,
            defaultTexts = splitLines(defaultTexts),
            stripTexts = splitLines(stripTexts),
            fallbackText = fallbackText,
            groupBySender = groupBySender,
            pendingThresholdCents = threshold,
        )
        val check = runCatching { LedgerRenderer.validate(config) }
        if (check.isFailure) {
            toast("模板错误：" + (check.exceptionOrNull()?.message ?: "未知错误"))
            return
        }
        scope.launch {
            try {
                LedgerStore.saveConfig(config)
                toast("模板已保存")
                mainVm.popPage()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                toast(error.message ?: "保存失败")
            }
        }
    }

    GkPageScaffold(
        title = "红包账本设置",
        navigationIcon = {
            PerfIconButton(
                imageVector = PerfIcon.ArrowBack,
                contentDescription = "返回",
                onClick = mainVm::popPage,
            )
        },
        actions = {
            PerfIconButton(
                imageVector = PerfIcon.Save,
                contentDescription = "保存",
                onClick = ::save,
            )
        },
    ) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(contentPadding),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            item(key = "template") {
                PreferenceGroup(title = "红包日报模板") {
                    GkFormTextField(
                        value = textTemplate,
                        onValueChange = { textTemplate = it },
                        label = "整段文本",
                        placeholder = "今日红包\n{items}\n今日红包合计{total}元。",
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    GkFormTextField(
                        value = itemTemplate,
                        onValueChange = { itemTemplate = it },
                        label = "每条明细",
                        placeholder = "{name} {amount}元{remark_suffix}",
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    TextSwitch(
                        title = "每条明细自动换行",
                        subtitle = "预览和导出的 TXT 均每条一行；关闭后使用分隔符",
                        checked = oneItemPerLine,
                        onCheckedChange = { oneItemPerLine = it },
                    )
                    GkFormTextField(
                        value = pendingThreshold,
                        onValueChange = { pendingThreshold = it },
                        label = "高额红包待确认阈值（元）",
                        placeholder = "留空表示关闭，例如 100",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    Text(
                        text = "金额达到或超过此值的红包会先进入待确认列表，确认后才计入红包账本。",
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                    GkFormTextField(
                        value = separator,
                        onValueChange = { separator = it },
                        label = "条目分隔符（关闭自动换行时使用）",
                        placeholder = "、",
                        singleLine = true,
                        enabled = !oneItemPerLine,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    GkFormTextField(
                        value = emptyTemplate,
                        onValueChange = { emptyTemplate = it },
                        label = "没有记录时",
                        placeholder = "今日暂无红包。",
                        minLines = 1,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    GkFormTextField(
                        value = filenameTemplate,
                        onValueChange = { filenameTemplate = it },
                        label = "文件名",
                        placeholder = "{date}_红包记录.txt",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            item(key = "clean") {
                PreferenceGroup(title = "祝福语与剔除词库") {
                    TextSwitch(
                        title = "优先使用祝福语作为导出名称",
                        subtitle = "先剔除词库中的文字；没有有效文字时使用微信昵称",
                        checked = preferRemarkAsName,
                        onCheckedChange = { preferRemarkAsName = it },
                    )
                    GkFormTextField(
                        value = defaultTexts,
                        onValueChange = { defaultTexts = it },
                        label = "默认祝福语（每行一条）",
                        placeholder = "恭喜发财，大吉大利",
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    GkFormTextField(
                        value = stripTexts,
                        onValueChange = { stripTexts = it },
                        label = "剔除词库（每行一条，历史记录重新导出时也生效）",
                        placeholder = "日行一善\n恭喜发财\n大吉大利",
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    GkFormTextField(
                        value = fallbackText,
                        onValueChange = { fallbackText = it },
                        label = "默认祝福语的兜底文字",
                        placeholder = "留空则不补；可填“随喜”",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            item(key = "behavior") {
                PreferenceGroup(title = "行为") {
                    TextSwitch(
                        title = "同一发送人合并",
                        subtitle = "当天同一人的多个红包合并为一行，金额相加",
                        checked = groupBySender,
                        onCheckedChange = { groupBySender = it },
                    )
                    Text(
                        text = "红包结果页返回由本地规则控制，可在结算规则中设置 actionDelay。此设置仅影响入账，不再触发返回。",
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            item(key = "help") {
                PreferenceGroup(title = "可用占位符") {
                    GkFormTextField(
                        value = HELPER_TEXT,
                        onValueChange = {},
                        label = "说明",
                        enabled = false,
                        minLines = 10,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            item(key = "bottom") { GkPageBottomSpace(height = 24.dp) }
        }
    }
}

private fun splitLines(value: String): List<String> {
    return value.lines().map { it.trim() }.filter { it.isNotEmpty() }
}

private const val HELPER_TEXT = """整段：{date} {date_cn} {weekday} {items} {lines} {total} {count} {donor_count} {names} {app_name}
条目：{index} {name} {sender} {amount} {remark} {remark_suffix} {packets} {time}
{name}：优先使用剔除后的祝福语；{sender}：原微信昵称。
同一发送人合并时，多个不同祝福语用 / 连接，金额相加。
{items}：按自动换行开关或分隔符连接；{lines}：始终每条一行。
示例：今日红包
{items}
今日红包合计{total}元。
词库保存后，打开相应日期即可按新词库重新生成 TXT。
备注：字面量花括号暂不支持。"""
