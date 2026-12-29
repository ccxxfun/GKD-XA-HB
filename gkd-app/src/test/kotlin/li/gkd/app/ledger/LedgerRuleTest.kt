package li.gkd.app.ledger

import kotlinx.coroutines.runBlocking
import li.gkd.app.a11y.RuleActionOutcome
import li.gkd.app.a11y.performRuleAction
import li.gkd.app.a11y.lastTriggerRule
import li.gkd.app.data.ActionResult
import li.gkd.app.data.ActionPerformer
import li.gkd.app.data.AppRule
import li.gkd.app.data.ResolvedAppGroup
import li.gkd.app.data.RuleStatus
import li.gkd.app.data.SubscriptionInputParser
import li.gkd.app.feature.ledger.LEDGER_RULE_EXAMPLE
import li.gkd.db.SubsItem
import org.junit.Assert.*
import org.junit.Test

class LedgerRuleTest {
    // [GKD-HB:红包账本] 防止规则解析有 ledger 动作名但执行器注册遗漏。
    @Test
    fun ledgerActionNameResolvesToRegisteredPerformer() {
        assertEquals("ledger", ActionPerformer.getAction("ledger").action)
    }

    @Test
    fun importsAsAnAppOrInsideWechatAndCoversNewDetailActivity() {
        val parser = SubscriptionInputParser.parse(LEDGER_RULE_EXAMPLE)
        val app = parser.parseApp()
        assertEquals("com.tencent.mm", app.id)
        val rawGroup = parser.parseAppGroups(app.id).single()
        val group = ResolvedAppGroup(rawGroup,
            li.gkd.app.data.RawSubscription(id = -2, name = "Local", version = 0, apps = listOf(app)),
            SubsItem(id = -2, enable = true, order = 0), null, app, true)
        val ledger = AppRule(rawGroup.rules[2], group, null)
        val back = AppRule(rawGroup.rules[3], group, null)
        assertEquals("ledger", ledger.rule.action)
        assertEquals(1, ledger.rule.actionMaximum)
        assertTrue(ledger.rule.preKeys.isNullOrEmpty())
        assertEquals("back", back.rule.action)
        assertEquals(listOf(3), back.rule.preKeys)
        assertEquals(800L, back.rule.actionDelay)
        assertTrue(ledger.rule.matchRoot == true)
        assertEquals(500L, app.groups.single().rules[0].actionDelay)
        assertEquals(1000L, app.groups.single().rules[1].actionDelay)
        assertNull(app.groups.single().rules[0].matchDelay)
        assertNull(app.groups.single().rules[1].matchDelay)
        assertNull(ledger.rule.matchTime)
        assertEquals(1, ledger.rule.priorityActionMaximum)
        assertEquals(30000L, ledger.rule.priorityTime)
        assertEquals("match", ledger.rule.resetMatch)
        assertTrue(ledger.matchActivity(app.id, "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI"))
        assertFalse(ledger.matchActivity(app.id, "com.tencent.mm.ui.LauncherUI"))
        assertFalse(ledger.matchActivity("other.app", "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI"))
    }

    @Test
    fun manualResultCanBeRecordedWithoutAutomaticPrerequisite() = runBlocking {
        val app = SubscriptionInputParser.parse(LEDGER_RULE_EXAMPLE).parseApp()
        val rawGroup = app.groups.single()
        val subscription = li.gkd.app.data.RawSubscription(id = -2, name = "Local", version = 0, apps = listOf(app))
        val group = ResolvedAppGroup(rawGroup, subscription,
            SubsItem(id = -2, enable = true, order = 0), null, app, true)
        val rules = rawGroup.rules.map { AppRule(it, group, null) }
        rules.forEach { it.bindGroupRules(mapOf(rawGroup to rules)) }
        val ledger = rules[2]
        val previous = lastTriggerRule
        try {
            lastTriggerRule = null
            ledger.resetState(1000)
            val result = performRuleAction(ledger, { true }, { 1001 }) {
                ActionResult("ledger", true)
            }
            assertTrue((result as RuleActionOutcome.Performed).result.result)
        } finally {
            lastTriggerRule = previous
        }
    }

    @Test
    fun matchResetWakesOnceOnlyLedgerRuleWhenReenteringResultMatch() {
        val app = SubscriptionInputParser.parse(LEDGER_RULE_EXAMPLE).parseApp()
        val rawGroup = app.groups.single()
        val subscription = li.gkd.app.data.RawSubscription(id = -2, name = "Local", version = 0, apps = listOf(app))
        val group = ResolvedAppGroup(rawGroup, subscription,
            SubsItem(id = -2, enable = true, order = 0), null, app, true)
        val rules = rawGroup.rules.map { AppRule(it, group, null) }
        rules.forEach { it.bindGroupRules(mapOf(rawGroup to rules)) }
        val ledger = rules[2]
        ledger.resetState(1000)
        assertTrue(ledger.commitAction(ledger.beginAction(), 1001))
        assertEquals(RuleStatus.Status1, ledger.statusAt(1002))

        // WeChat may reuse the same LuckyMoney Activity class for subsequent envelopes.
        ledger.resetOnActivityChange(t = 1100, appChangedAt = 0, wasMatching = false)
        assertEquals(RuleStatus.StatusOk, ledger.statusAt(1100))
        assertTrue(ledger.commitAction(ledger.beginAction(), 1101))
        assertEquals(RuleStatus.Status1, ledger.statusAt(1102))
    }

    @Test
    fun failedParsingKeepsQuotaForRetryAndSuccessfulWriteConsumesIt() = runBlocking {
        val app = SubscriptionInputParser.parse(LEDGER_RULE_EXAMPLE).parseApp()
        val rawGroup = app.groups.single()
        val subscription = li.gkd.app.data.RawSubscription(id = -2, name = "Local", version = 0, apps = listOf(app))
        val group = ResolvedAppGroup(rawGroup, subscription,
            SubsItem(id = -2, enable = true, order = 0), null, app, true)
        val rules = rawGroup.rules.map { AppRule(it, group, null) }
        rules.forEach { it.bindGroupRules(mapOf(rawGroup to rules)) }
        val ledger = rules[2]
        val previous = lastTriggerRule
        try {
            lastTriggerRule = rules[1]
            ledger.resetState(1000)
            var attempts = 0
            val failed = performRuleAction(ledger, { true }, { 1001 }) {
                attempts++
                ActionResult("ledger", false)
            }
            assertFalse((failed as RuleActionOutcome.Performed).result.result)
            assertEquals(RuleStatus.StatusOk, ledger.statusAt(1002))
            val succeeded = performRuleAction(ledger, { true }, { 1002 }) {
                attempts++
                ActionResult("ledger", true)
            }
            assertTrue((succeeded as RuleActionOutcome.Performed).result.result)
            assertEquals(RuleStatus.Status1, ledger.statusAt(5000))
            assertEquals(RuleActionOutcome.SkipRule, performRuleAction(ledger, { true }, { 5000 }) {
                attempts++
                ActionResult("ledger", true)
            })
            assertEquals(2, attempts)
            ledger.resetState(6000)
            assertEquals(RuleStatus.StatusOk, ledger.statusAt(6000))
        } finally {
            lastTriggerRule = previous
        }
    }
}
