package li.gkd.app.ledger

private val amountPattern = Regex("""^[¥￥]?\s*([0-9]+(?:\.[0-9]{1,2})?)\s*元?$""")
private val amountNumberPattern = Regex("""^[0-9]+(?:\.[0-9]{1,2})?$""")
private val receiptPattern = Regex("""(?:已存入|已存進|已存进|已轉入|已转入).*(?:零钱|零錢)""")
private val packetSummaryPattern = Regex("""(?:(?:已领取|已領取)\s*[0-9]|已被领完|已被領完|个红包|個紅包|红包已|紅包已|共[0-9]|總共|总共)""")
private val ignoredTexts = setOf(
    "返回", "关闭", "關閉", "微信红包", "微信紅包", "红包详情", "紅包詳情",
    "查看我的红包记录", "查看我的紅包記錄", "继续", "繼續", "开", "開",
    "红包", "紅包", "的红包", "的紅包", "元", "¥", "￥", "拼", "拼手气", "拼手氣", "已领取", "已領取",
    "手气最佳", "手氣最佳", "查看大家的手气", "查看大家的手氣", "红包记录", "紅包記錄",
)

object RedPacketParser {
    /**
     * Parse only the header and personal amount above the recipients list. Amounts in a
     * blessing, packet total or another recipient's row are never income for this user.
     * A partial page returns null so the ledger action can wait for a content update.
     */
    fun parse(texts: List<String>, config: LedgerConfig): RedPacketData? {
        val cleaned = texts.map(::normalizeText).filter(String::isNotEmpty)
        if (cleaned.isEmpty()) return null

        val receiptIndex = cleaned.indexOfFirst { receiptPattern.containsMatchIn(it) }
        val summaryIndex = cleaned.indexOfFirst { packetSummaryPattern.containsMatchIn(it) }
        val headerEnd = listOf(receiptIndex, summaryIndex).filter { it >= 0 }.minOrNull()
            ?: cleaned.size
        val header = cleaned.take(headerEnd)
        val senderMatch = findSender(header) ?: return null
        val sender = senderMatch.first.trim().trim('"', '\'', '“', '”', '‘', '’', '「', '」', '『', '』')
        if (sender.isBlank() || sender in setOf("我", "自己", "本人")) return null

        // An exhausted / expired packet without a receipt can only show totals or other people.
        if (receiptIndex < 0 && cleaned.any {
                it.contains("已被领完") || it.contains("已被領完") ||
                    it.contains("已过期") || it.contains("已過期")
            }) return null

        val amountCandidates = header.mapIndexedNotNull { index, text ->
            if (index <= senderMatch.second) return@mapIndexedNotNull null
            val match = amountPattern.matchEntire(normalizeAmount(text)) ?: return@mapIndexedNotNull null
            val cents = parseCents(match.groupValues[1]) ?: return@mapIndexedNotNull null
            val hasCurrency = text.contains('¥') || text.contains('￥') || text.endsWith("元") ||
                header.getOrNull(index - 1) in setOf("¥", "￥") || header.getOrNull(index + 1) == "元"
            // A bare number is only meaningful next to a confirmed receipt, never on its own.
            if (!hasCurrency && receiptIndex < 0) return@mapIndexedNotNull null
            Amount(index, cents)
        }
        // More than one distinct amount is ambiguous: wait rather than taking a packet total.
        if (amountCandidates.map { it.cents }.distinct().size != 1) return null
        val amount = amountCandidates.first()
        if (amount.cents !in config.minAmountCents..config.maxAmountCents) return null

        val remarkEnd = summaryIndex.takeIf { it >= 0 } ?: cleaned.size
        val remark = cleaned.take(remarkEnd).asSequence().mapIndexed { index, text -> index to text }
            .filter { (index, _) -> index > senderMatch.second && index != amount.index }
            .map { it.second }
            .filterNot { it == sender || it in ignoredTexts || receiptPattern.containsMatchIn(it) }
            .filterNot { amountPattern.matches(normalizeAmount(it)) || senderFromTitle(it) != null }
            .filter { it.length in 1..60 }
            .filterNot { it.contains("红包记录") || it.contains("紅包記錄") ||
                it.contains("手气最佳") || it.contains("手氣最佳") }
            .firstOrNull().orEmpty()

        return RedPacketData(sender, amount.cents, remark, cleaned.distinct())
    }

    private data class Amount(val index: Int, val cents: Long)

    private fun senderFromTitle(text: String): String? {
        // Match the longer suffix first; otherwise “张三发出的红包” becomes “张三发出”.
        val title = text.replace("紅包", "红包")
        val suffix = listOf("发出的红包", "發出的红包", "的红包").firstOrNull(title::endsWith)
            ?: return null
        return title.removeSuffix(suffix).trim().takeIf { it.isNotBlank() && it.length <= 80 }
    }

    private fun findSender(header: List<String>): Pair<String, Int>? {
        for ((index, text) in header.withIndex()) {
            senderFromTitle(text)?.let { return it to index }
            if (text in setOf("的红包", "的紅包", "发出的红包", "發出的紅包")) {
                val name = header.getOrNull(index - 1) ?: continue
                if (name !in ignoredTexts && !amountNumberPattern.matches(name)) return name to index
            }
        }
        return null
    }

    private fun normalizeAmount(text: String): String = buildString {
        text.forEach { char ->
            append(when (char) {
                in '０'..'９' -> '0' + (char - '０')
                '．' -> '.'
                else -> char
            })
        }
    }
}
