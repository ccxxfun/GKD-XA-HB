package li.gkd.app.data

import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.util.Log
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import li.gkd.app.a11y.A11yRuntime
import li.gkd.app.a11y.A11yState
import li.gkd.app.a11y.currentTopActivity
import li.gkd.app.ledger.LedgerStore
import li.gkd.app.ledger.RedPacketParser
import li.gkd.app.ledger.canAutoBackFromLedgerResult
import li.gkd.app.ledger.collectScreenTexts
import li.gkd.app.priv.privilegeContextFlow
import li.gkd.app.priv.toHidden
import li.gkd.app.a11y.dispatchGestureAndAwait
import li.gkd.app.service.TrackService
import li.gkd.app.util.ScreenUtils
import kotlin.time.Duration.Companion.milliseconds

@Serializable
data class GkdAction(
    val selector: String,
    val fastQuery: Boolean = false,
    val action: String? = null,
    override val position: RawSubscription.Position? = null,
    override val swipeArg: RawSubscription.SwipeArg? = null,
) : RawSubscription.LocationProps

@Serializable
data class ActionResult(
    val action: String,
    val result: Boolean,
    val shell: Boolean = false,
    val position: Pair<Float, Float>? = null,
)

sealed class ActionPerformer(val action: String) {
    abstract suspend fun perform(
        node: AccessibilityNodeInfo,
        locationProps: RawSubscription.LocationProps,
    ): ActionResult

    data object ClickNode : ActionPerformer("clickNode") {
        override suspend fun perform(
            node: AccessibilityNodeInfo,
            locationProps: RawSubscription.LocationProps,
        ): ActionResult {
            TrackService.addA11yNodePosition(node)
            return ActionResult(
                action = action,
                result = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            )
        }
    }

    data object ClickCenter : ActionPerformer("clickCenter") {
        override suspend fun perform(
            node: AccessibilityNodeInfo,
            locationProps: RawSubscription.LocationProps,
        ): ActionResult {
            val rect = node.toHidden.boundsInScreen
            val p = locationProps.position?.calc(rect)
            val x = p?.first ?: ((rect.right + rect.left) / 2f)
            val y = p?.second ?: ((rect.bottom + rect.top) / 2f)
            if (!ScreenUtils.inScreen(x, y)) {
                return ActionResult(
                    action = action,
                    result = false,
                    position = x to y,
                )
            }
            TrackService.addXyPosition(x, y)
            // 特权点击也要带 tapTimeout 时长（对齐上游 c8118d0）：duration=0 时
            // CompatInputManager 走 shell 瞬时 tap，部分应用不认；带时长后走同点 swipe。
            val tapDurationMillis = ViewConfiguration.getTapTimeout().toLong()
            return ActionResult(
                action = action,
                result = if (
                    privilegeContextFlow.value?.tap(x, y, tapDurationMillis) == true
                ) {
                    true
                } else {
                    val gestureDescription = GestureDescription.Builder()
                    val path = Path()
                    path.moveTo(x, y)
                    gestureDescription.addStroke(
                        GestureDescription.StrokeDescription(
                            path, 0, tapDurationMillis
                        )
                    )
                    dispatchGestureAndAwait(gestureDescription.build())
                },
                position = x to y
            )
        }
    }

    data object Click : ActionPerformer("click") {
        override suspend fun perform(
            node: AccessibilityNodeInfo,
            locationProps: RawSubscription.LocationProps,
        ): ActionResult {
            if (node.isClickable) {
                val result = ClickNode.perform(node, locationProps)
                if (result.result) {
                    return result
                }
            }
            return ClickCenter.perform(node, locationProps)
        }
    }

    data object LongClickNode : ActionPerformer("longClickNode") {
        override suspend fun perform(
            node: AccessibilityNodeInfo,
            locationProps: RawSubscription.LocationProps,
        ): ActionResult {
            TrackService.addA11yNodePosition(node)
            return ActionResult(
                action = action,
                result = node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK).apply {
                    if (this) {
                        delay(LongClickCenter.LONG_DURATION.milliseconds)
                    }
                }
            )
        }
    }

    data object LongClickCenter : ActionPerformer("longClickCenter") {
        const val LONG_DURATION = 500L
        override suspend fun perform(
            node: AccessibilityNodeInfo,
            locationProps: RawSubscription.LocationProps,
        ): ActionResult {
            val rect = node.toHidden.boundsInScreen
            val p = locationProps.position?.calc(rect)
            val x = p?.first ?: ((rect.right + rect.left) / 2f)
            val y = p?.second ?: ((rect.bottom + rect.top) / 2f)
            // 某些系统的 ViewConfiguration.getLongPressTimeout() 返回 300 , 这将导致触发普通的 click 事件
            if (!ScreenUtils.inScreen(x, y)) {
                return ActionResult(
                    action = action,
                    result = false,
                    position = x to y,
                )
            }
            TrackService.addXyPosition(x, y)
            return ActionResult(
                action = action,
                result = if (
                    privilegeContextFlow.value?.tap(x, y, LONG_DURATION) == true
                ) {
                    true
                } else {
                    val gestureDescription = GestureDescription.Builder()
                    val path = Path()
                    path.moveTo(x, y)
                    gestureDescription.addStroke(
                        GestureDescription.StrokeDescription(
                            path, 0, LONG_DURATION
                        )
                    )
                    dispatchGestureAndAwait(gestureDescription.build())
                },
                position = x to y
            )
        }
    }

    data object LongClick : ActionPerformer("longClick") {
        override suspend fun perform(
            node: AccessibilityNodeInfo,
            locationProps: RawSubscription.LocationProps,
        ): ActionResult {
            if (node.isLongClickable) {
                val result = LongClickNode.perform(node, locationProps)
                if (result.result) {
                    return result
                }
            }
            return LongClickCenter.perform(node, locationProps)
        }
    }

    data object Back : ActionPerformer("back") {
        override suspend fun perform(
            node: AccessibilityNodeInfo,
            locationProps: RawSubscription.LocationProps,
        ): ActionResult {
            return ActionResult(
                action = action,
                result = A11yRuntime.performActionBack()
            )
        }
    }

    data object None : ActionPerformer("none") {
        override suspend fun perform(
            node: AccessibilityNodeInfo,
            locationProps: RawSubscription.LocationProps,
        ): ActionResult {
            return ActionResult(
                action = action,
                result = true
            )
        }
    }

    /**
     * 红包入账：读取当前窗口文本，解析发送人/金额/备注，写入本地账本并生成当日文件。
     *
     * 规则示例见 LedgerPage 的“复制自动领取入账规则”。仅从领取结果头部提取发送人和本人金额，
     * 兼容姓名、后缀、金额与单位拆分的节点。解析失败返回 false，等待后续页面更新重试。
     */
    data object Ledger : ActionPerformer("ledger") {
        override suspend fun perform(
            node: AccessibilityNodeInfo,
            locationProps: RawSubscription.LocationProps,
        ): ActionResult {
            val triggerActivity = currentTopActivity
            if (!canAutoBackFromLedgerResult(triggerActivity.appId, triggerActivity.activityId)) {
                return ActionResult(action = action, result = false)
            }
            val config = runCatching { LedgerStore.config() }.getOrNull()
                ?: return ActionResult(action = action, result = false)
            if (currentTopActivity != triggerActivity) return ActionResult(action = action, result = false)
            val texts = runCatching { collectScreenTexts(node) }.getOrNull()
                ?: return ActionResult(action = action, result = false)
            val afterRead = currentTopActivity
            if (afterRead != triggerActivity) return ActionResult(action = action, result = false)
            val packet = RedPacketParser.parse(texts, config)
            if (packet == null) {
                Log.w("GkdLedger", "红包页面解析失败，屏幕文本=${texts.joinToString(" | ")}")
                return ActionResult(action = action, result = false)
            }
            Log.i(
                "GkdLedger",
                "解析红包成功：sender=${packet.sender}, amountCents=${packet.amountCents}, remark=${packet.remark}",
            )
            val result = LedgerStore.record(packet, config)
            if (!result.accepted) {
                if (result.error != null) {
                    Log.e("GkdLedger", "红包入账失败: ${result.error}")
                }
                return ActionResult(action = action, result = false)
            }
            if (result.error != null) {
                Log.w("GkdLedger", result.error)
            }
            Log.i(
                "GkdLedger",
                "红包入账完成：added=${result.added}, count=${result.day?.count}, total=${result.day?.total}",
            )
            val resultActivity = triggerActivity
            if (config.autoBack && canAutoBackFromLedgerResult(resultActivity.appId, resultActivity.activityId)) {
                delay(350.milliseconds)
                // The ledger write can outlive its result page. Re-check app/activity identity
                // before sending global Back. Activity generation can advance on accessibility
                // refreshes even though the same LuckyMoney result page is still foregrounded.
                val backResult = A11yState.withTopActivityIdentityIfMatches(resultActivity) {
                    if (canAutoBackFromLedgerResult(resultActivity.appId, resultActivity.activityId)) {
                        A11yRuntime.performActionBack()
                    } else {
                        false
                    }
                }
                // Keep this action retryable if the result page is still current but the
                // global Back action failed. LedgerStore deduplicates the already-written packet.
                if (backResult == false) {
                    Log.w("GkdLedger", "红包已入账，但自动返回动作失败；保留规则额度等待重试")
                    return ActionResult(action = action, result = false)
                }
            }
            return ActionResult(action = action, result = true)
        }
    }

    data object Swipe : ActionPerformer("swipe") {
        override suspend fun perform(
            node: AccessibilityNodeInfo,
            locationProps: RawSubscription.LocationProps,
        ): ActionResult {
            val rect = node.toHidden.boundsInScreen
            val swipeArg = locationProps.swipeArg ?: return ActionResult(
                action = action,
                result = false,
            )
            val startP = swipeArg.start.calc(rect)
            val endP = swipeArg.end?.calc(rect) ?: startP
            if (startP == null || endP == null) {
                return ActionResult(
                    action = action,
                    result = false,
                )
            }
            val startX = startP.first
            val startY = startP.second
            val endX = endP.first
            val endY = endP.second
            if (!(ScreenUtils.inScreen(startX, startY) && ScreenUtils.inScreen(endX, endY))) {
                return ActionResult(
                    action = action,
                    result = false,
                    position = endX to endY,
                )
            }
            TrackService.addSwipePosition(startX, startY, endX, endY, swipeArg.duration)
            return if (
                privilegeContextFlow.value?.swipe(
                    startX,
                    startY,
                    endX,
                    endY,
                    swipeArg.duration,
                ) == true
            ) {
                ActionResult(
                    action = action,
                    result = true,
                    shell = true,
                    position = endX to endY,
                )
            } else {
                val gestureDescription = GestureDescription.Builder()
                val path = Path()
                path.moveTo(startX, startY)
                path.lineTo(endX, endY)
                gestureDescription.addStroke(
                    GestureDescription.StrokeDescription(
                        path, 0, swipeArg.duration
                    )
                )
                ActionResult(
                    action = action,
                    result = dispatchGestureAndAwait(gestureDescription.build()),
                    position = endX to endY,
                )
            }
        }
    }

    companion object {
        private val allSubObjects by lazy {
            arrayOf(
                ClickNode,
                ClickCenter,
                Click,
                LongClickNode,
                LongClickCenter,
                LongClick,
                Back,
                None,
                Ledger,
                Swipe,
            )
        }

        fun getAction(action: String?): ActionPerformer {
            return allSubObjects.find { it.action == action } ?: Click
        }
    }
}
