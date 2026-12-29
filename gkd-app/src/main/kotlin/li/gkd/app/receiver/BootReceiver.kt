package li.gkd.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import li.gkd.app.platform.lifecycle.RuntimeStateSynchronizer
import li.gkd.app.priv.CrashRecovery

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && !CrashRecovery.isRecoveryBlocked) {
            // [GKD-HB:红包账本] 系统重启后恢复每日企业微信推送的精确闹钟。
            li.gkd.app.ledger.LedgerDailyPushScheduler.reschedule(context)
            RuntimeStateSynchronizer.requestSync(loc = "boot")
        }
    }
}
