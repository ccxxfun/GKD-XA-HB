package li.gkd.app.feature.ledger

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipData
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import li.gkd.app.MainActivity
import li.gkd.app.MainViewModel
import li.gkd.app.feature.ledger.LedgerWeComSettingsRoute
import li.gkd.app.app
import li.gkd.app.ledger.LedgerRecord
import li.gkd.app.ui.component.GkAlertDialog
import li.gkd.app.ui.component.GkFormTextField
import li.gkd.app.ui.component.GkPageBottomSpace
import li.gkd.app.ui.component.GkPageScaffold
import li.gkd.app.ui.component.GkSettingItem
import li.gkd.app.ui.component.PerfIcon
import li.gkd.app.ui.component.PerfIconButton
import li.gkd.app.ui.component.GkOutlinedTextField
import li.gkd.app.ui.component.PreferenceGroup
import li.gkd.app.util.ToastUtils.toast
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val rangeDateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

@Composable
private fun RangeDateTimeField(
    value: String,
    label: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
) {
    val activity = LocalActivity.current as MainActivity
    GkOutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = MiuixTheme.textStyles.footnote1) },
        placeholder = { Text(placeholder, style = MiuixTheme.textStyles.main) },
        trailingIcon = {
            TextButton(text = "选择", onClick = {
                val initial = runCatching { LocalDateTime.parse(value, rangeDateTimeFormatter) }
                    .getOrElse { LocalDateTime.now() }
                DatePickerDialog(
                    activity,
                    { _, year, month, day ->
                        TimePickerDialog(
                            activity,
                            { _, hour, minute ->
                                onValueChange(
                                    LocalDateTime.of(year, month + 1, day, hour, minute)
                                        .format(rangeDateTimeFormatter),
                                )
                            },
                            initial.hour,
                            initial.minute,
                            true,
                        ).show()
                    },
                    initial.year,
                    initial.monthValue - 1,
                    initial.dayOfMonth,
                ).show()
            })
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
    )
}

@Composable
fun LedgerPage() {
    val mainVm = MainViewModel.requireCurrent()
    val vm = viewModel<LedgerVm>()
    val state by vm.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current as MainActivity
    val scope = rememberCoroutineScope()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (state.rangeMode) vm.loadRange() else vm.load()
    }

    GkPageScaffold(
        title = "红包账本",
        navigationIcon = {
            PerfIconButton(
                imageVector = PerfIcon.ArrowBack,
                contentDescription = "返回",
                onClick = mainVm::popPage,
            )
        },
        actions = {
            PerfIconButton(
                imageVector = PerfIcon.Autorenew,
                contentDescription = "刷新",
                onClick = { if (state.rangeMode) vm.loadRange() else vm.load() },
            )
            PerfIconButton(
                imageVector = PerfIcon.Share,
                contentDescription = "分享当日文件",
                enabled = state.file != null,
                onClick = {
                    state.file?.let { activity.shareFile(it, "分享红包日报") }
                },
            )
        },
    ) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(contentPadding),
            contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
        ) {
            item(key = "date") {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            TextButton(
                                text = "按天统计",
                                onClick = { vm.setRangeMode(false) },
                            )
                            TextButton(
                                text = "按时间段统计",
                                onClick = { vm.setRangeMode(true) },
                            )
                        }
                        if (state.rangeMode) {
                            Text(
                                text = "可手动输入或点击选择起止时间（本机时区，格式 yyyy-MM-dd HH:mm；结束时间不包含在区间内）",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                            )
                            RangeDateTimeField(
                                value = state.rangeStartText,
                                onValueChange = vm::setRangeStart,
                                label = "开始时间",
                                placeholder = "2026-11-30 20:00",
                            )
                            RangeDateTimeField(
                                value = state.rangeEndText,
                                onValueChange = vm::setRangeEnd,
                                label = "结束时间",
                                placeholder = "2026-12-01 19:00",
                            )
                            TextButton(
                                text = if (state.rangeLoading) "正在统计…" else "查询区间并生成文件",
                                enabled = !state.rangeLoading,
                                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp),
                                onClick = vm::loadRange,
                            )
                            Text(
                                text = "合计 ${state.rangeTotal} 元 · ${state.rangeRecords.size} 笔 · ${state.rangeDonorCount} 人",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextButton(
                                    text = "复制区间统计",
                                    enabled = !state.rangeLoading && state.rangeRecords.isNotEmpty(),
                                    onClick = {
                                        app.clipboardManager.setPrimaryClip(
                                            ClipData.newPlainText("红包时间段统计", state.rangeText),
                                        )
                                        toast("红包统计已复制，可直接粘贴发送")
                                    },
                                )
                                TextButton(
                                    text = "保存到下载目录",
                                    enabled = !state.rangeLoading && state.rangeFile != null,
                                    onClick = {
                                        state.rangeFile?.let { file ->
                                            scope.launch { activity.saveFileToDownloads(file) }
                                        }
                                    },
                                )
                            }
                            Text(
                                text = state.rangeText.trimEnd().ifEmpty { "该时间段暂无红包" },
                                style = MiuixTheme.textStyles.body1,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            if (state.rangeLoading) {
                                Text("正在读取区间记录…", style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                            state.rangeError?.let { error ->
                                Text(error, style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.error,
                                    modifier = Modifier.padding(top = 6.dp))
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                TextButton(
                                    text = "前一天",
                                    onClick = { vm.setDate(state.date.minusDays(1)) },
                                )
                                Text(
                                    text = state.date.toString(),
                                    style = MiuixTheme.textStyles.title3,
                                )
                                TextButton(
                                    text = "后一天",
                                    enabled = state.date < java.time.LocalDate.now(),
                                    onClick = { vm.setDate(state.date.plusDays(1)) },
                                )
                            }
                            TextButton(
                                text = "复制",
                                enabled = !state.loading && state.error == null && state.file != null,
                                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp),
                                onClick = {
                                    app.clipboardManager.setPrimaryClip(
                                        ClipData.newPlainText("红包日报", state.text),
                                    )
                                    toast("日报已复制，可直接粘贴发送")
                                },
                            )
                            Text(
                                text = "合计 ${state.total} 元 · ${state.records.size} 笔 · ${state.donorCount} 人",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Text(
                                text = state.text.trimEnd().ifEmpty { "暂无红包" },
                                style = MiuixTheme.textStyles.body1,
                                modifier = Modifier.padding(top = 12.dp),
                            )
                            if (state.loading) {
                                Text(
                                    text = "正在读取…",
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                            state.error?.let { error ->
                                Text(
                                    text = error,
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.error,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (state.rangeMode) {
                item(key = "range-summary") {
                    PreferenceGroup(title = "区间红包明细") {
                        GkSettingItem(
                            title = if (state.rangeLoading) "正在统计区间红包…"
                                else "区间合计 ${state.rangeTotal} 元 · ${state.rangeRecords.size} 笔 · ${state.rangeDonorCount} 人",
                            subtitle = state.rangeError ?: if (state.rangeRecords.isEmpty()) "查询后显示该时间段的红包明细" else "统计成功；下方为该时间段的记录",
                            onClick = null,
                        )
                    }
                }
                if (state.rangeRecords.isEmpty() && !state.rangeLoading && state.rangeError == null) {
                    item(key = "range-empty") {
                        PreferenceGroup(title = "区间明细") {
                            GkSettingItem(title = "该时间段没有红包", onClick = null)
                        }
                    }
                } else {
                    items(items = state.rangeRecords, key = { "range-${it.id}" }) { record ->
                        LedgerRecordCard(
                            record = record,
                            onDelete = { vm.delete(record.id) },
                            onSave = { sender, remark -> vm.updateEditableFields(record.id, sender, remark) },
                        )
                    }
                }
            } else if (state.loading && state.records.isEmpty()) {
                item(key = "loading") {
                    PreferenceGroup(title = "红包明细") {
                        GkSettingItem(title = "正在读取红包明细…", onClick = null)
                    }
                }
            } else if (state.records.isEmpty() && state.pendingRecords.isEmpty() && state.error != null) {
                item(key = "records-error") {
                    PreferenceGroup(title = "红包明细") {
                        GkSettingItem(title = "读取红包明细失败", subtitle = state.error, onClick = null)
                    }
                }
            } else if (state.records.isEmpty() && state.pendingRecords.isEmpty() && !state.loading && state.error == null) {
                item(key = "empty") {
                    PreferenceGroup(title = "红包明细") {
                        GkSettingItem(
                            title = "这一天还没有红包",
                            subtitle = "请先导入并启用下方的微信规则，领取红包后会自动入账",
                            onClick = null,
                        )
                    }
                }
            } else {
                if (state.pendingRecords.isNotEmpty()) {
                    item(key = "pending-title") {
                        PreferenceGroup(title = "待确认红包（${state.pendingRecords.size}笔）") {
                            GkSettingItem(
                                title = "金额达到阈值的红包暂未计入账本",
                                subtitle = "请逐笔确认后入账",
                                onClick = null,
                            )
                        }
                    }
                    items(items = state.pendingRecords, key = { "pending-${it.id}" }) { record ->
                        PendingRecordCard(record = record, onConfirm = { vm.confirmPending(record.id) })
                    }
                }
                items(items = state.records, key = { "credited-${it.id}" }) { record ->
                    LedgerRecordCard(
                        record = record,
                        onDelete = { vm.delete(record.id) },
                        onSave = { sender, remark -> vm.updateEditableFields(record.id, sender, remark) },
                    )
                }
            }

            item(key = "settings") {
                PreferenceGroup(title = "设置") {
                    GkSettingItem(
                        title = "模板与文字清洗",
                        subtitle = "日报格式、默认祝福语、删除词、自动返回",
                        onClick = { mainVm.navigatePage(LedgerSettingsRoute) },
                    )
                    GkSettingItem(
                        title = "企业微信机器人推送",
                        subtitle = "推送时间、机器人地址、发送记录",
                        onClick = { mainVm.navigatePage(LedgerWeComSettingsRoute) },
                    )
                    GkSettingItem(
                        title = "复制自动领取入账规则",
                        subtitle = "完整微信应用规则；导入后停用旧的结算页返回规则",
                        imageVector = PerfIcon.ContentCopy,
                        onClick = {
                            app.clipboardManager.setPrimaryClip(
                                ClipData.newPlainText("GKD 善款规则", LEDGER_RULE_EXAMPLE),
                            )
                            toast("示例规则已复制")
                        },
                    )
                    GkSettingItem(
                        title = "保存到下载目录",
                        subtitle = state.file?.name ?: "先生成一笔记录",
                        imageVector = PerfIcon.Share,
                        onClick = {
                            state.file?.let { file ->
                                scope.launch { activity.saveFileToDownloads(file) }
                            }
                        },
                    )
                }
            }

            item(key = "bottom") { GkPageBottomSpace(height = 32.dp) }
        }
    }
}

@Composable
private fun PendingRecordCard(record: LedgerRecord, onConfirm: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(text = "${record.sender}  ${record.amount}元", style = MiuixTheme.textStyles.headline1)
            Text(
                text = listOf(record.time, record.remark.ifBlank { "默认祝福语" }, "待确认").joinToString(" · "),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            TextButton(text = "确认并入账", onClick = onConfirm, modifier = Modifier.align(Alignment.End))
        }
    }
}

@Composable
private fun LedgerRecordCard(
    record: LedgerRecord,
    onDelete: () -> Unit,
    onSave: (sender: String, remarkRaw: String) -> Unit,
) {
    var showEditor by remember(record.id) { mutableStateOf(false) }
    var sender by remember(record.id) { mutableStateOf(record.sender) }
    var remark by remember(record.id) { mutableStateOf(record.remarkRaw) }

    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .padding(start = 16.dp, top = 10.dp, end = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${record.sender}  ${record.amount}元",
                    style = MiuixTheme.textStyles.headline1,
                )
                Text(
                    text = listOf(
                        record.time,
                        record.remark.ifBlank { "默认祝福语" },
                    ).joinToString(" · "),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            PerfIconButton(
                imageVector = PerfIcon.Edit,
                contentDescription = "编辑昵称和祝福语",
                onClick = {
                    sender = record.sender
                    remark = record.remarkRaw
                    showEditor = true
                },
            )
            PerfIconButton(
                imageVector = PerfIcon.Delete,
                contentDescription = "删除这条记录",
                onClick = onDelete,
            )
        }
    }

    if (showEditor) {
        GkAlertDialog(
            onDismissRequest = { showEditor = false },
            title = { Text("编辑红包记录") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GkFormTextField(
                        value = sender,
                        onValueChange = { sender = it },
                        label = "昵称",
                        singleLine = true,
                        isError = sender.isBlank(),
                        errorMessage = "昵称不能为空",
                    )
                    GkFormTextField(
                        value = remark,
                        onValueChange = { remark = it },
                        label = "祝福语 / 备注",
                        placeholder = "可以留空",
                        minLines = 2,
                    )
                    Text(
                        text = "金额和收款时间保持不变；保存后日报、区间统计和导出会使用新内容。",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            },
            dismissButton = {
                TextButton(text = "取消", onClick = { showEditor = false })
            },
            confirmButton = {
                TextButton(
                    text = "保存",
                    enabled = sender.isNotBlank(),
                    onClick = {
                        onSave(sender, remark)
                        showEditor = false
                    },
                )
            },
        )
    }
}
