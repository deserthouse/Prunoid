package io.github.deserthouse.prunoid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 资源格式参数守卫（批戊，2027-01-01）：stringResource / pluralStringResource 调用点给的格式参数个数，
 *  必须够资源文案里的参数用——位置参数（%2$d）从格式参数算起，不含 count。
 *  批戊候选包里四处复数写成了 %2$ / %3$，编译与 lint 都没报，上机一点开确认框就崩
 *  （MissingFormatArgumentException: Format specifier '%3$d'）。 */
class ResourceFormatGuardTest {

    private fun main(): File = GuardRoot.get()

    /** Kotlin 源码里每次 `name(` 调用的顶层参数列表（括号配对、跨行；引号内的内容整体跳过） */
    private fun calls(text: String, name: String): List<List<String>> {
        val out = mutableListOf<List<String>>()
        var i = 0
        while (true) {
            i = text.indexOf("$name(", i)
            if (i < 0) return out
            if (i > 0 && (text[i - 1].isLetterOrDigit() || text[i - 1] == '_')) {
                i += name.length + 1
                continue
            }
            var j = i + name.length + 1
            var start = j
            var depth = 1
            var inStr = false
            val args = mutableListOf<String>()
            while (j < text.length) {
                val c = text[j]
                if (inStr) {
                    if (c == '\\') j++ else if (c == '"') inStr = false
                } else when (c) {
                    '"' -> inStr = true
                    '(', '{' -> depth++
                    ')', '}' -> {
                        depth--
                        if (depth == 0) {
                            args += text.substring(start, j).trim()
                            break
                        }
                    }
                    ',' -> if (depth == 1) {
                        args += text.substring(start, j).trim()
                        start = j + 1
                    }
                }
                j++
            }
            // 末尾逗号留下的空参数不算（Kotlin 常见写法；算进去会让格式参数虚增一个）
            if (args.lastOrNull() == "") args.removeAt(args.lastIndex)
            out += args
            i = j
        }
    }

    private val resDef = Regex("""<(string|plurals) name="([^"]+)"(.*?)</\1>""", RegexOption.DOT_MATCHES_ALL)
    private val resItem = Regex("""<item[^>]*>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)
    private val spec = Regex("""%(\d+)\$[sd]|%[sd]""")

    /** 资源各条文案（string 本体 / plurals 的每个 item）里用到的最大参数序号；未定义返回 null */
    private fun need(text: String, name: String): Int? {
        val m = resDef.findAll(text).firstOrNull { it.groupValues[2] == name } ?: return null
        val bodies = if (m.groupValues[1] == "plurals") resItem.findAll(m.groupValues[3]).map { it.groupValues[1] }.toList()
        else listOf(m.groupValues[3])
        return bodies.maxOf { b -> spec.findAll(b).maxOfOrNull { if (it.groupValues[1].isEmpty()) 1 else it.groupValues[1].toInt() } ?: 0 }
    }

    private fun sources(): List<File> =
        main().resolve("kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test
    fun `每个调用点给的格式参数都够资源文案用`() {
        val zh = main().resolve("res/values/strings.xml").readText()
        val en = main().resolve("res/values-en/strings.xml").readText()
        val ref = Regex("""R\.(string|plurals)\.([A-Za-z0-9_]+)""")
        val bad = mutableListOf<String>()
        var checked = 0
        for (f in sources()) {
            val text = f.readText()
            for ((fn, fixed) in listOf("stringResource" to 1, "pluralStringResource" to 2)) {
                for (args in calls(text, fn)) {
                    if (args.size < fixed) continue
                    val names = ref.findAll(args[0]).map { it.groupValues[2] }.toList()
                    if (names.isEmpty()) continue
                    val given = args.size - fixed
                    for (n in names) {
                        checked++
                        for ((lang, res) in listOf("zh" to zh, "en" to en)) {
                            val need = need(res, n)
                            if (need == null) {
                                bad += "$lang 资源未定义：$n（${f.name}）"
                                continue
                            }
                            if (need > given) bad += "${f.name}: $fn($n) 给了 $given 个格式参数，$lang 文案用到第 $need 个"
                        }
                    }
                }
            }
        }
        println("resource format guard: checked $checked resource uses in ${sources().size} files")
        assertTrue("检查到的调用点太少（${checked}），解析多半失效", checked > 150)
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun `解析器认得跨行调用、括号与引号里的逗号`() {
        val src = """
            val a = stringResource(R.string.x, 1, "a,b")
            val b = pluralStringResource(
                R.plurals.y, n,
                label, n,
            )
            val c = stringResource(if (ok) R.string.p else R.string.q)
            val d = foo_stringResource(R.string.z, 1, 2)
        """.trimIndent()
        // 三处 stringResource( 里，foo_stringResource 前面是标识符字符，不算
        val s = calls(src, "stringResource")
        assertEquals(2, s.size)
        assertEquals(listOf("R.string.x", "1", "\"a,b\""), s[0])
        assertEquals(listOf("if (ok) R.string.p else R.string.q"), s[1])
        val p = calls(src, "pluralStringResource")
        assertEquals(1, p.size)
        assertEquals(4, p[0].size)
    }

}
