package li.gkd.app.ledger

import java.net.HttpURLConnection
import java.net.URL

internal const val WECOM_TEXT_MAX_BYTES = 2048

internal fun validateWeComWebhook(value: String): String {
    val webhook = value.trim()
    require(webhook.isEmpty() || webhook.startsWith("https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=")) {
        "Webhook 格式错误，请填写企业微信机器人地址"
    }
    return webhook
}

internal fun splitWeComText(text: String, maxBytes: Int = WECOM_TEXT_MAX_BYTES): List<String> {
    require(maxBytes > 64)
    val result = mutableListOf<String>()
    var remaining = text
    while (remaining.isNotEmpty()) {
        if (remaining.toByteArray(Charsets.UTF_8).size <= maxBytes) {
            result += remaining
            break
        }
        var bytes = 0
        var cut = 0
        for ((index, char) in remaining.withIndex()) {
            val size = char.toString().toByteArray(Charsets.UTF_8).size
            if (bytes + size > maxBytes - 32) break
            bytes += size
            cut = index + 1
        }
        require(cut > 0) { "消息中包含无法分割的字符" }
        val newline = remaining.lastIndexOf('\n', cut - 1)
        if (newline > cut / 2) cut = newline + 1
        result += remaining.substring(0, cut)
        remaining = remaining.substring(cut)
    }
    if (result.size <= 1) return result.ifEmpty { listOf(" ") }
    val total = result.size
    return result.mapIndexed { index, chunk ->
        val prefix = "（${index + 1}/$total）\n"
        val budget = maxBytes - prefix.toByteArray(Charsets.UTF_8).size
        val safeChunk = if (chunk.toByteArray(Charsets.UTF_8).size <= budget) chunk else chunk.takeWhileUtf8(budget)
        prefix + safeChunk
    }
}

internal fun sendWeComTextMessages(webhook: String, messages: List<String>): Result<Int> = runCatching {
    val target = validateWeComWebhook(webhook)
    require(target.isNotBlank()) { "请先填写企业微信机器人 Webhook" }
    require(messages.isNotEmpty()) { "至少需要一条推送消息" }
    val parts = messages.flatMap(::splitWeComText)
    parts.forEachIndexed { index, part ->
        val body = """{"msgtype":"text","text":{"content":${jsonQuote(part)}}}"""
            .toByteArray(Charsets.UTF_8)
        val connection = (URL(target).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 15_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            connection.outputStream.use { it.write(body) }
            val response = (if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            check(connection.responseCode in 200..299) { "企业微信 HTTP ${connection.responseCode}: $response" }
            val code = Regex("\\\"errcode\\\"\\s*:\\s*(-?\\d+)").find(response)?.groupValues?.get(1)?.toIntOrNull()
            check(code == 0) { "企业微信返回错误 ${code ?: "未知"}: ${Regex("\\\"errmsg\\\"\\s*:\\s*\\\"([^\\\"]*)").find(response)?.groupValues?.get(1).orEmpty()}" }
        } finally {
            connection.disconnect()
        }
        if (index < parts.lastIndex) Thread.sleep(1000)
    }
    parts.size
}

private fun String.takeWhileUtf8(maxBytes: Int): String {
    var size = 0
    var cut = 0
    for ((index, char) in withIndex()) {
        val charBytes = char.toString().toByteArray(Charsets.UTF_8).size
        if (size + charBytes > maxBytes) break
        size += charBytes
        cut = index + 1
    }
    return substring(0, cut)
}

private fun jsonQuote(value: String): String = buildString {
    append('"')
    value.forEach { char ->
        when (char) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (char.code < 0x20) append("\\u%04x".format(char.code)) else append(char)
        }
    }
    append('"')
}
