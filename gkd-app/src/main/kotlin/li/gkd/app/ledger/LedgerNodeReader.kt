package li.gkd.app.ledger

import android.view.accessibility.AccessibilityNodeInfo

/**
 * 从规则命中的节点向上找到窗口根节点，按文档顺序收集所有 text / content-desc。
 * 只读取，不回收节点：目标节点由 GKD 的规则缓存持有。
 */
internal fun collectScreenTexts(node: AccessibilityNodeInfo): List<String> {
    var root = node
    var guard = 0
    while (guard++ < 64) {
        val parent = runCatching { root.parent }.getOrNull() ?: break
        root = parent
    }

    val result = LinkedHashSet<String>()
    val stack = ArrayDeque<AccessibilityNodeInfo>()
    stack.addLast(root)
    var visited = 0
    while (stack.isNotEmpty() && visited < 3000) {
        val current = stack.removeLast()
        visited++
        runCatching { current.text?.toString() }
            .getOrNull()?.let { text ->
                val value = normalizeText(text)
                if (value.isNotEmpty()) result.add(value)
            }
        runCatching { current.contentDescription?.toString() }
            .getOrNull()?.let { desc ->
                val value = normalizeText(desc)
                if (value.isNotEmpty()) result.add(value)
            }
        val childCount = runCatching { current.childCount }.getOrDefault(0)
        for (index in childCount - 1 downTo 0) {
            runCatching { current.getChild(index) }.getOrNull()?.let(stack::addLast)
        }
    }
    return result.toList()
}
