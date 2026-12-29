package li.gkd.app.feature.ledger

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import li.gkd.app.ledger.LedgerStore
import li.gkd.app.ledger.validateWeComWebhook
import li.gkd.app.ui.component.GkFormTextField
import li.gkd.app.ui.component.GkPageBottomSpace
import li.gkd.app.ui.component.GkPageScaffold
import li.gkd.app.ui.component.PerfIcon
import li.gkd.app.ui.component.PerfIconButton
import li.gkd.app.ui.component.PreferenceGroup
import li.gkd.app.ui.component.TextSwitch
import li.gkd.app.util.ToastUtils.toast
import top.yukonga.miuix.kmp.basic.TextButton

@Composable
fun LedgerWeComSettingsPage() {
    val mainVm = MainViewModel.requireCurrent()
    val scope = rememberCoroutineScope()
    val initial = remember { LedgerStore.config() }
    val revision by LedgerStore.revision.collectAsStateWithLifecycle()
    val history = remember(revision) { LedgerStore.wecomHistory() }
    var enabled by rememberSaveable { mutableStateOf(initial.wecomEnabled) }
    var webhook by rememberSaveable { mutableStateOf(initial.wecomWebhook) }
    var dailyTime by rememberSaveable { mutableStateOf(initial.wecomDailyTime) }
    var testing by rememberSaveable { mutableStateOf(false) }

    fun save() {
        val check = runCatching {
            require(dailyTime.matches(Regex("([01]\\d|2[0-3]):[0-5]\\d"))) { "每日推送时间须为 HH:mm" }
            validateWeComWebhook(webhook)
            if (enabled) require(webhook.isNotBlank()) { "启用推送前请填写 Webhook" }
        }
        if (check.isFailure) {
            toast(check.exceptionOrNull()?.message ?: "推送配置错误")
            return
        }
        scope.launch {
            try {
                LedgerStore.saveConfig(
                    LedgerStore.config().copy(
                        wecomEnabled = enabled,
                        wecomWebhook = webhook.trim(),
                        wecomDailyTime = dailyTime.trim(),
                    ),
                )
                toast("企业微信推送设置已保存")
                mainVm.popPage()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                toast(error.message ?: "保存失败")
            }
        }
    }

    GkPageScaffold(
        title = "企业微信机器人推送",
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
            item(key = "wecom") {
                PreferenceGroup(title = "每日推送") {
                    TextSwitch(
                        title = "每日推送红包日报",
                        subtitle = "按设备本地时间推送当天账本统计；修改推送时间后，新时间到达时再次发送",
                        checked = enabled,
                        onCheckedChange = { enabled = it },
                    )
                    GkFormTextField(
                        value = webhook,
                        onValueChange = { webhook = it },
                        label = "机器人 Webhook",
                        placeholder = "https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=…",
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    GkFormTextField(
                        value = dailyTime,
                        onValueChange = { dailyTime = it },
                        label = "每日推送时间（HH:mm）",
                        placeholder = "20:00",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    GkFormTextField(
                        value = "每次发送会记录时间、日期、统计区间及结果。配置随应用原生备份和恢复保存，Webhook 属于敏感信息，请妥善保管备份文件。",
                        onValueChange = {},
                        label = "说明",
                        enabled = false,
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    TextButton(
                        text = if (testing) "正在发送测试消息…" else "发送测试消息",
                        enabled = !testing && webhook.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        onClick = {
                            testing = true
                            scope.launch {
                                try {
                                    val result = LedgerStore.sendWeComTest(webhook)
                                    result.onSuccess { toast("测试消息发送成功") }
                                        .onFailure { toast("测试推送失败：${it.message}") }
                                } finally {
                                    testing = false
                                }
                            }
                        },
                    )
                }
            }
            item(key = "history") {
                PreferenceGroup(title = "发送记录") {
                    history.takeLast(30).asReversed().forEach { entry ->
                        GkFormTextField(
                            value = "${entry.sentAt}  ${entry.status}  ${entry.detail}",
                            onValueChange = {},
                            label = entry.date,
                            enabled = false,
                            minLines = 1,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                    if (history.isEmpty()) {
                        GkFormTextField(
                            value = "每日推送的发送结果会显示在这里",
                            onValueChange = {},
                            label = "暂无发送记录",
                            enabled = false,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            item(key = "bottom") { GkPageBottomSpace(height = 24.dp) }
        }
    }
}
