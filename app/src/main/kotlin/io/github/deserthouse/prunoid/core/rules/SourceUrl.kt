package io.github.deserthouse.prunoid.core.rules

/** 规则源地址的规范化（批己 J2，外部审查 PR07）。只用于两件事：判断“是不是同一个地址”、生成源 id。
 *  实际请求与保存的仍是用户填的地址（去首尾空白）。
 *
 *  此前 id 按原文字符串的哈希生成：同一个地址多一个空格、主机名换个大小写、末尾多一个斜杠，
 *  就会变成两条——地址不同、id 却可能撞上，移除时两条一起消失。 */
object SourceUrl {
    private val PATTERN = Regex("""^(?i)(https?)://([^/?#]*)([^#]*)""")

    /** 规范化后的地址：scheme 与主机小写、去掉默认端口与末尾斜杠、不带 fragment。
     *  不是 http/https 地址，或没有主机名 → null。 */
    fun normalize(raw: String): String? {
        val m = PATTERN.find(raw.trim()) ?: return null
        val scheme = m.groupValues[1].lowercase()
        val hostPort = m.groupValues[2].substringAfterLast('@')   // 去掉 userinfo
        // IPv6 字面量带方括号，端口写在 "]" 之后
        val host: String
        val port: String?
        if (hostPort.startsWith("[")) {
            host = (hostPort.substringBefore("]") + "]").lowercase()
            port = hostPort.substringAfter("]:", "").ifEmpty { null }
        } else {
            host = hostPort.substringBefore(':').lowercase()
            port = hostPort.substringAfter(':', "").ifEmpty { null }
        }
        if (host.isEmpty() || host == "[]") return null
        val portPart = when (port) {
            null -> ""
            "80" -> if (scheme == "http") "" else ":80"
            "443" -> if (scheme == "https") "" else ":443"
            else -> ":$port"
        }
        val rest = m.groupValues[3].trimEnd('/')
        return "$scheme://$host$portPart$rest"
    }

    /** 明文 HTTP（提示用）：只看 scheme，不要求地址能解析 */
    fun isPlainHttp(raw: String): Boolean = raw.trim().startsWith("http://", ignoreCase = true)

    /** 源 id：由规范化后的地址生成——同一个地址不论怎么写，id 相同 */
    fun idFor(raw: String): String = "src_" + (normalize(raw) ?: raw.trim()).hashCode().let { if (it < 0) -it else it }
}
