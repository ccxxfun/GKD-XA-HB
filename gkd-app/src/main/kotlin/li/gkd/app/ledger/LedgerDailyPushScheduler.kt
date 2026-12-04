package li.gkd.app.ledger

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

object LedgerDailyPushScheduler {
    private const val ACTION = "li.gkd.app.ledger.DAILY_WECOM_PUSH"
    private const val REQUEST_CODE = 91770

    fun reschedule(context: Context) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(
            context, REQUEST_CODE, Intent(context, LedgerDailyPushReceiver::class.java).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarmManager.cancel(intent)
        val config = LedgerStore.config()
        if (!config.wecomEnabled || config.wecomWebhook.isBlank()) return
        val time = runCatching { LocalTime.parse(config.wecomDailyTime) }.getOrElse { LocalTime.of(20, 0) }
        val now = LocalDateTime.now()
        var next = now.toLocalDate().atTime(time)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val triggerAt = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, intent)
    }

    internal fun isPushIntent(intent: Intent?): Boolean = intent?.action == ACTION
}

class LedgerDailyPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (!LedgerDailyPushScheduler.isPushIntent(intent)) {
            LedgerDailyPushScheduler.reschedule(context)
            return
        }
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val config = LedgerStore.config()
                val today = java.time.LocalDate.now(ZoneId.systemDefault()).toString()
                if (config.wecomEnabled && config.wecomWebhook.isNotBlank() && config.wecomLastSentSlot != "$today ${config.wecomDailyTime}") {
                    val now = LocalDateTime.now(ZoneId.systemDefault())
                    val day = LedgerStore.snapshotForPush(now.toLocalDate(), config)
                    val at = now.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                    val header = "红包账本日报\n统计日期：${now.toLocalDate()}\n统计截止：$at（设备本地时间）\n统计区间：${now.toLocalDate()} 00:00 至 ${now.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))}（结束时刻不包含）"
                    val slot = "$today ${config.wecomDailyTime}"
                    val result = sendWeComTextMessages(config.wecomWebhook, listOf(header, day.text.trimEnd()))
                    val status = if (result.isSuccess) "成功" else "失败"
                    val detail = result.fold({ "${it} 条消息" }, { it.message ?: it.javaClass.simpleName })
                    LedgerStore.appendWeComHistory(
                        WeComSendRecord(date = today, sentAt = at, slot = slot, status = status, detail = detail),
                    )
                    result.onSuccess {
                        LedgerStore.saveConfig(LedgerStore.config().copy(wecomLastSentSlot = slot))
                    }.onFailure { Log.w("LedgerDailyPush", "每日红包日报推送失败", it) }
                }
            } catch (error: Exception) {
                Log.w("LedgerDailyPush", "每日红包日报任务失败", error)
            } finally {
                LedgerDailyPushScheduler.reschedule(context)
                pendingResult.finish()
            }
        }
    }
}
