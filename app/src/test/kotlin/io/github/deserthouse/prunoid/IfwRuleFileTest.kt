package io.github.deserthouse.prunoid

import io.github.deserthouse.prunoid.core.engine.IfwRuleFile
import io.github.deserthouse.prunoid.core.engine.IfwXmlBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.35.1（批丁 D1 / 外部审查 PR01）：IFW 规则文件无损编辑的回归。
 *
 *  外部审查的探针（R1）证明旧做法会把别的工具写的 `block="false"` 规则在重建时改成 `true`。
 *  这里锁定：规范文件（本工具自己写的）下增删结果与旧重建逐字节一致；文件里有外来内容时，
 *  除本工具自己的条目外一字不改；认不出的结构不改写。 */
class IfwRuleFileTest {

    private val pkg = "demo.app"

    private fun canonical(vararg groups: Pair<String, List<String>>): String =
        IfwXmlBuilder.buildByTag(groups.associate { it.first to it.second.map { "$pkg/$it" }.toSet() })!!

    /** 旧做法：解析出名字 → 整文件按本工具格式重建 */
    private fun legacyMerge(existing: String, add: Map<String, List<String>>): String? {
        val merged = linkedMapOf<String, MutableSet<String>>()
        IfwXmlBuilder.parse(existing).forEach { (t, s) -> merged.getOrPut(t) { linkedSetOf() }.addAll(s) }
        add.forEach { (t, cs) -> merged.getOrPut(t) { linkedSetOf() }.addAll(cs.map { "$pkg/$it" }) }
        return IfwXmlBuilder.buildByTag(merged)
    }

    /** 别的工具写的规则文件：只记录不拦截的规则、带条件的规则、注释、4 空格缩进、无尾换行 */
    private val foreign = listOf(
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>",
        "<rules>",
        "    <!-- written by another tool -->",
        "    <activity block=\"false\" log=\"true\">",
        "        <component-filter name=\"demo.app/demo.analytics.SampleService\" />",
        "    </activity>",
        "    <service block=\"true\" log=\"false\">",
        "        <component-filter name=\"demo.app/demo.OtherService\" />",
        "        <intent-filter>",
        "            <action name=\"android.intent.action.VIEW\" />",
        "        </intent-filter>",
        "    </service>",
        "    <broadcast block=\"true\" log=\"true\">",
        "        <component-filter name=\"demo.app/demo.OurReceiver\" />",
        "    </broadcast>",
        "</rules>",
    ).joinToString("\n")

    private val oursReceiverBlock = listOf(
        "    <broadcast block=\"true\" log=\"true\">",
        "        <component-filter name=\"demo.app/demo.OurReceiver\" />",
        "    </broadcast>",
    ).joinToString("\n")

    @Test
    fun `builder header and footer are what the editor assumes`() {
        val xml = IfwXmlBuilder.buildByTag(mapOf("activity" to setOf("p/A")))!!
        assertTrue(xml.startsWith("<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?>\n<rules>\n"))
        assertTrue(xml.endsWith("\n</rules>\n"))
    }

    @Test
    fun `remove on a canonical file is byte-identical to the old rebuild`() {
        val base = canonical(
            "activity" to listOf("a.A1", "a.A2", "a.A3"),
            "service" to listOf("s.S1", "s.S2"),
            "receiver" to listOf("r.R1"),
        )
        val doc = IfwRuleFile.parse(base)!!
        val cases = listOf(
            setOf("a.A2"),
            setOf("s.S1", "s.S2"),                 // 整块删空
            setOf("a.A1", "a.A3"),
            setOf("a.A2", "s.S2", "r.R1"),
            setOf("a.A1", "a.A2", "a.A3", "s.S1", "s.S2", "r.R1"),   // 全删 = 文件该删
        )
        for (names in cases) {
            val edit = doc.remove(pkg, names)
            val legacy = IfwXmlBuilder.buildByTag(
                IfwXmlBuilder.parse(base).mapValues { (_, s) -> s.filterNot { it.removePrefix("$pkg/") in names }.toSet() }
            )
            assertEquals(names.toString(), legacy, edit.text)
            assertEquals(names.toString(), names, edit.removed)
            assertTrue(names.toString(), edit.skipped.isEmpty())
        }
    }

    @Test
    fun `add on a canonical file is byte-identical to the old rebuild`() {
        val base = canonical("activity" to listOf("a.A1", "a.A3"), "service" to listOf("s.S1"))
        val doc = IfwRuleFile.parse(base)!!
        val adds = listOf(
            mapOf("activity" to listOf("a.A2")),
            mapOf("service" to listOf("s.S1"), "receiver" to listOf("r.R1")),   // 已有的不重复，新类型追加
            mapOf("activity" to listOf("a.A0", "a.A4"), "service" to listOf("s.S0", "s.S2")),
            mapOf("provider" to listOf("p.P1"), "native" to listOf("n.N1")),    // IFW 不支持的类型不写
            mapOf("receiver" to listOf("r.R1"), "activity" to listOf("a.A2")),  // 追加顺序跟随入参
        )
        for (a in adds) assertEquals(a.toString(), legacyMerge(base, a), doc.add(pkg, a).text)
        // 只请求已有的条目：原文原样返回，不报新增
        val same = doc.add(pkg, mapOf("activity" to listOf("a.A1", "a.A3")))
        assertSame(base, same.text)
        assertTrue(same.names.isEmpty())
    }

    @Test
    fun `foreign entries keep their bytes when our entry is removed`() {
        val text = foreign
        val edit = IfwRuleFile.parse(text)!!.remove(pkg, setOf("demo.OurReceiver"))
        // 外部审查探针的反例：block="false" 的条目与带条件的规则块原样都在
        assertEquals(text.replace("\n$oursReceiverBlock", ""), edit.text)
        assertEquals(setOf("demo.OurReceiver"), edit.removed)
        assertTrue(edit.text!!.contains("<activity block=\"false\" log=\"true\">"))
        assertTrue(edit.text!!.contains("<action name=\"android.intent.action.VIEW\" />"))
    }

    @Test
    fun `removing only foreign entries leaves the file untouched`() {
        // 账本没有记录的条目：调用方不该把它们交给引擎；即便交了，引擎只认类名——这里锁定“读不出来源时
        // 文件内容不会因为一次空操作被规范化”
        val text = foreign
        val edit = IfwRuleFile.parse(text)!!.remove(pkg, emptySet())
        assertSame(text, edit.text)
        assertTrue(edit.removed.isEmpty())
    }

    @Test
    fun `the last filter of a conditional block is skipped`() {
        // demo.OtherService 是带 intent-filter 的规则块里唯一的组件清单：清空它，条件会放大成拦截全部服务
        val text = foreign
        val edit = IfwRuleFile.parse(text)!!.remove(pkg, setOf("demo.OtherService", "demo.OurReceiver"))
        assertEquals(setOf("demo.OtherService"), edit.skipped)
        assertEquals(setOf("demo.OurReceiver"), edit.removed)
        assertEquals(text.replace("\n$oursReceiverBlock", ""), edit.text)
    }

    @Test
    fun `a conditional block that keeps another filter can lose one`() {
        val text = foreign.replace(
            "        <intent-filter>",
            "        <component-filter name=\"demo.app/demo.ThirdService\" />\n        <intent-filter>",
        )
        val edit = IfwRuleFile.parse(text)!!.remove(pkg, setOf("demo.OtherService"))
        assertEquals(setOf("demo.OtherService"), edit.removed)
        assertTrue(edit.skipped.isEmpty())
        assertEquals(
            text.replace("\n        <component-filter name=\"demo.app/demo.OtherService\" />", ""),
            edit.text,
        )
    }

    @Test
    fun `adding to a foreign file appends new blocks and leaves the rest untouched`() {
        val text = foreign
        val add = IfwRuleFile.parse(text)!!.add(
            pkg, mapOf("service" to listOf("demo.NewService", "demo.OtherService")),
        )
        // 已有的 demo.OtherService 不重复写；新条目进一个新的本工具格式的块
        assertEquals(listOf("$pkg/demo.NewService"), add.names)
        val appended = listOf(
            "  <service block=\"true\" log=\"true\">",
            "    <component-filter name=\"demo.app/demo.NewService\" />",
            "  </service>",
        ).joinToString("\n")
        assertEquals(text.replace("</rules>", "$appended\n</rules>"), add.text)
        // 外来内容逐字节都在（包括注释、block="false"、条件）
        for (line in text.lines().dropLast(1)) assertTrue(line, add.text!!.contains(line))
    }

    @Test
    fun `a block in our own format is merged in place inside a foreign file`() {
        // 本工具的块与外来内容共处一个文件：再写同类型条目时并入本工具的块，外来块不动
        val text = foreign.replace("</rules>", "  <activity block=\"true\" log=\"true\">\n" +
            "    <component-filter name=\"demo.app/a.Old\" />\n  </activity>\n</rules>")
        val add = IfwRuleFile.parse(text)!!.add(pkg, mapOf("activity" to listOf("a.New")))
        assertEquals(listOf("$pkg/a.New"), add.names)
        assertTrue(add.text!!.contains(
            "  <activity block=\"true\" log=\"true\">\n" +
                "    <component-filter name=\"demo.app/a.New\" />\n" +
                "    <component-filter name=\"demo.app/a.Old\" />\n  </activity>",
        ))
        assertTrue(add.text!!.contains("    <activity block=\"false\" log=\"true\">"))
        // 外来的同类型块（activity block="false"）没有被并入
        assertEquals(1, add.text!!.split("demo.app/a.New").size - 1)
    }

    @Test
    fun `entries of another package or another spelling are not matched`() {
        val text = canonical("activity" to listOf("a.A1")).replace(
            "</rules>",
            "  <service block=\"true\" log=\"true\">\n" +
                "    <component-filter name=\"other.pkg/a.A1\" />\n" +
                "    <component-filter name=\"demo.app/.A1\" />\n" +
                "  </service>\n</rules>",
        )
        val doc = IfwRuleFile.parse(text)!!
        // 缩写条目按原样返回：本工具写的都是全名，不会与它混淆（目标名来自 manifest，不会是 ".A1"）
        assertEquals(setOf("a.A1", ".A1"), doc.componentsOf(pkg))
        assertEquals(setOf("$pkg/a.A1", "other.pkg/a.A1", "$pkg/.A1"), doc.filterNames())
        val edit = doc.remove(pkg, setOf("a.A1"))
        // activity 块里只有这一条：删空后整块删除，后面的外来块原样跟上
        assertEquals(
            text.replace(
                "\n  <activity block=\"true\" log=\"true\">\n" +
                    "    <component-filter name=\"demo.app/a.A1\" />\n  </activity>", "",
            ),
            edit.text,
        )
    }

    @Test
    fun `unrecognized documents are rejected instead of rewritten`() {
        assertNull(IfwRuleFile.parse(""))
        assertNull(IfwRuleFile.parse("   \n"))
        assertNull(IfwRuleFile.parse("garbage"))
        assertNull(IfwRuleFile.parse("<rules><activity block=\"true\"></rules>"))      // 标签不配对
        assertNull(IfwRuleFile.parse("<rules><activity block=\"true\">"))             // 未闭合
        assertNull(IfwRuleFile.parse("<a/><b/>"))                                     // 多个根
        assertNull(IfwRuleFile.parse("<notrules><activity/></notrules>"))             // 根不是 rules
        assertNull(IfwRuleFile.parse("<rules><activity block=\"true\">oops</activity>")) // 没有结束标签
    }

    @Test
    fun `comments and attributes with a bracket sign survive a round trip`() {
        val text = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<rules>\n" +
            "<!-- a > b -->\n" +
            "  <activity block=\"true\" log=\"true\" note=\"a>b\">\n" +
            "    <component-filter name=\"demo.app/a.A1\" />\n" +
            "    <component-filter name=\"demo.app/a.A2\" />\n" +
            "  </activity>\n</rules>"
        val edit = IfwRuleFile.parse(text)!!.remove(pkg, setOf("a.A2"))
        assertEquals(text.replace("\n    <component-filter name=\"demo.app/a.A2\" />", ""), edit.text)
    }

    @Test
    fun `self-closing rules root gains a real root on add`() {
        val add = IfwRuleFile.parse("<rules/>")!!.add(pkg, mapOf("activity" to listOf("a.A1")))
        assertEquals(
            "<rules>\n  <activity block=\"true\" log=\"true\">\n" +
                "    <component-filter name=\"demo.app/a.A1\" />\n  </activity>\n</rules>",
            add.text,
        )
    }

    @Test
    fun `removing an unknown or absent component is a no-op`() {
        val base = canonical("activity" to listOf("a.A1"))
        val doc = IfwRuleFile.parse(base)!!
        assertSame(base, doc.remove(pkg, setOf("a.Missing")).text)
        assertSame(base, doc.remove(pkg, emptySet()).text)
    }

    // ── 0.35.1（批丁 D6c）：接收器规则的标签 <receiver> → 系统认的 <broadcast> ──

    /** 0.35.0 及以前写出的文件：接收器在 <receiver> 下（系统不认，等于没写） */
    private fun legacy(text: String): String = text.replace("<broadcast", "<receiver").replace("</broadcast>", "</receiver>")

    @Test
    fun `legacy receiver blocks are detected and renamed without touching anything else`() {
        val text = legacy(canonical("activity" to listOf("a.A1"), "receiver" to listOf("r.R1", "r.R2"))) +
            "\n<!-- trailing note -->"
        val doc = IfwRuleFile.parse(text)!!
        assertTrue(doc.hasLegacyReceiverRules())
        assertEquals(text.replace("<receiver", "<broadcast").replace("</receiver>", "</broadcast>"), doc.migrateReceiverRules())
        assertEquals(setOf("a.A1", "r.R1", "r.R2"), doc.componentsOf(pkg))
        val fresh = IfwRuleFile.parse(canonical("receiver" to listOf("r.R1")))!!
        assertTrue(!fresh.hasLegacyReceiverRules())
        assertEquals(canonical("receiver" to listOf("r.R1")), fresh.migrateReceiverRules())
        val none = IfwRuleFile.parse(canonical("activity" to listOf("a.A1")))!!
        assertTrue(!none.hasLegacyReceiverRules())
    }

    @Test
    fun `only own-shaped legacy blocks are renamed`() {
        // 别的工具写的 <receiver> 块（缩进、属性与本工具不同）不动——它们在系统上同样不生效，但不是本工具的条目；
        // 本工具格式的块夹在外来内容之间才换名。两个名字不等长（receiver 8 → broadcast 9），每换一处后面的
        // 位置都会挪：两个本工具的块中间隔着自闭合的外来块
        val header = "<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?>\n<rules>\n"
        val footer = "\n</rules>\n"
        val own1 = legacy(canonical("receiver" to listOf("r.R1"))).removePrefix(header).removeSuffix(footer)
        val own2 = legacy(canonical("receiver" to listOf("r.R2"))).removePrefix(header).removeSuffix(footer)
        assertTrue(own1.startsWith("  <receiver") && own1.endsWith("</receiver>"))
        val text = listOf(
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>",
            "<rules>",
            "    <!-- other tool -->",
            "    <receiver block=\"false\" log=\"false\">",
            "        <component-filter name=\"demo.app/r.X1\" />",
            "    </receiver>",
            own1,
            "    <receiver/>",
            own2,
            "    <receiver block=\"true\" log=\"true\">",
            "        <component-filter name=\"demo.app/r.X2\" />",
            "    </receiver>",
            "</rules>",
        ).joinToString("\n")
        val doc = IfwRuleFile.parse(text)!!
        assertTrue(doc.hasLegacyReceiverRules())
        val renamed = text
            .replace(own1, own1.replace("<receiver", "<broadcast").replace("</receiver>", "</broadcast>"))
            .replace(own2, own2.replace("<receiver", "<broadcast").replace("</receiver>", "</broadcast>"))
        assertEquals(renamed, doc.migrateReceiverRules())
        assertEquals(3, Regex("<receiver").findAll(renamed).count())   // 三块外来的照旧
    }

    @Test
    fun `a file with only foreign receiver blocks is left alone`() {
        val text = listOf(
            "<rules>",
            "    <receiver block=\"true\" log=\"true\">",
            "        <component-filter name=\"demo.app/r.R1\" />",
            "    </receiver>",
            "    <receiver block=\"true\" log=\"true\">",
            "        <component-filter name=\"demo.app/r.R2\" />",
            "    </receiver>",
            "</rules>",
        ).joinToString("\n") + "\n<!-- trailing note -->"
        val doc = IfwRuleFile.parse(text)!!
        assertTrue(!doc.hasLegacyReceiverRules())
        assertEquals(text, doc.migrateReceiverRules())
        // 往这个文件里加本工具的条目：外来的 <receiver> 块照旧，只追加新块
        val add = doc.add(pkg, mapOf("receiver" to listOf("r.R3")))
        assertTrue(add.text!!.contains("<receiver block=\"true\" log=\"true\">"))
        assertTrue(add.text!!.contains("<broadcast block=\"true\" log=\"true\">"))
        assertEquals(listOf("$pkg/r.R3"), add.names)
    }

    @Test
    fun `adding receivers merges into a legacy receiver block and renames it`() {
        val text = legacy(canonical("activity" to listOf("a.A1"), "receiver" to listOf("r.R1")))
        val add = IfwRuleFile.parse(text)!!.add(pkg, mapOf("receiver" to listOf("r.R0")))
        assertEquals(listOf("$pkg/r.R0"), add.names)
        // 与“整文件重建”一致：接收器块改名、条目排序
        assertEquals(legacyMerge(text, mapOf("receiver" to listOf("r.R0"))), add.text)
        assertTrue(!add.text!!.contains("<receiver"))
    }

    @Test
    fun `adding other types leaves a legacy receiver block alone`() {
        // 换名由调用方（引擎的 parseUpToDate）负责：编辑器只做增删，不顺手改别的块
        val text = legacy(canonical("activity" to listOf("a.A1"), "receiver" to listOf("r.R1")))
        val add = IfwRuleFile.parse(text)!!.add(pkg, mapOf("activity" to listOf("a.A2")))
        assertEquals(
            text.replace(
                "    <component-filter name=\"demo.app/a.A1\" />",
                "    <component-filter name=\"demo.app/a.A1\" />\n    <component-filter name=\"demo.app/a.A2\" />",
            ),
            add.text,
        )
        assertTrue(add.text!!.contains("<receiver block=\"true\" log=\"true\">"))
    }

    @Test
    fun `removing works the same inside a legacy receiver block`() {
        val text = legacy(canonical("activity" to listOf("a.A1"), "receiver" to listOf("r.R1", "r.R2")))
        val doc = IfwRuleFile.parse(text)!!
        assertEquals(
            text.replace("\n    <component-filter name=\"demo.app/r.R2\" />", ""),
            doc.remove(pkg, setOf("r.R2")).text,
        )
        val all = doc.remove(pkg, setOf("r.R1", "r.R2"))
        assertEquals(text.replace("\n  <receiver block=\"true\" log=\"true\">\n" +
            "    <component-filter name=\"demo.app/r.R1\" />\n    <component-filter name=\"demo.app/r.R2\" />\n  </receiver>", ""), all.text)
    }
}
