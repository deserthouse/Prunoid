package io.github.deserthouse.prunoid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 批丙（0.35.0）C1 的守卫：详情页静态压缩。每条都对应一项完成判据或一份保留合同——改回去时这里必须先红。 */
class DetailCompactGuardTest {

    private fun kotlin(rel: String): String =
        GuardRoot.get().resolve("kotlin/io/github/deserthouse/prunoid/$rel").readText()

    private fun res(folder: String): String =
        GuardRoot.get().resolve("res/$folder/strings.xml").readText()

    /** [name] 这个组合函数的正文（到下一个 @Composable 之前） */
    private fun funBody(text: String, name: String): String {
        val start = text.indexOf("fun $name(")
        assertTrue("找不到函数 $name", start >= 0)
        val end = text.indexOf("@Composable", start)
        return text.substring(start, if (end < 0) text.length else end)
    }

    @Test
    fun `头部并为一行且两项事实保留`() {
        val header = funBody(kotlin("ui/DetailScreen.kt"), "DetailHeaderCard")
        // 摘要只剩“vX · N 个 SDK”：已识别组件数挪进技术详情
        assertTrue("摘要走复数资源", "R.plurals.detail_summary, app.matchedSdks.size, versionName, app.matchedSdks.size" in header)
        assertFalse("摘要不再带已识别组件数", "app.matchedSdks.sumOf { it.matchedComponents.size }),\n                                    style = MaterialTheme.typography.labelMedium" in header)
        assertTrue("现场口径（含本工具外来源）这句保留", "R.string.live_line, liveN" in header)
        assertTrue("本工具管理的记录保留", "R.string.applied_line, e.components.size, e.engine" in header)
        // 两项事实并成一段：有才占高度
        assertTrue("if (liveN >= 0 || appliedEntry != null) {" in header)
        // 技术详情的开关挪到行尾，标签还在（读屏仍读得出“技术详情”）
        assertTrue("contentDescription = stringResource(R.string.detail_tech)" in header)
        assertFalse("头部不再单独占一行写“技术详情”", "Text(\n                                stringResource(R.string.detail_tech)" in header)
        assertTrue("已识别组件数在技术详情里", "R.plurals.detail_component_count" in header)
    }

    @Test
    fun `计数与零预选说明并成一行且说明全文保留`() {
        val text = kotlin("ui/DetailScreen.kt")
        val from = text.indexOf("item(key = \"tools\")")
        val tools = text.substring(from, text.indexOf("if (detailTab == 1) {", from))
        assertTrue("工具条之后才是组件视图", tools.length in 1..6000)
        assertTrue("同一段文字里既有计数也有说明", "R.plurals.showing_sdks, visibleSdks.size, visibleSdks.size" in tools && "R.string.precheck_note" in tools)
        assertEquals("说明只出现一次（不再另起一行）", 1, Regex("R\\.string\\.precheck_note").findAll(tools).count())
        // 英文这句并进同一行后要在常规宽度下收得住：原句 46 个字符会折出只剩一个词的第二行（2026-12-13 实测）
        val note = Regex("""<string name="precheck_note">([^<]*)</string>""").find(res("values-en"))!!.groupValues[1]
        assertTrue("英文零预选说明不超过 36 个字符（现 ${note.length}）", note.replace("\\u00A0", " ").length <= 36)
        // 360dp 下要折行时 “review first” 两个词一起走，第二行不会只剩一个词（2026-12-13 实测折出过孤行）
        assertTrue("review 与 first 之间是不换行空格", "review\\u00A0first" in note)
        assertTrue("计数走单复数资源", Regex("""<item quantity="one">Showing %1${'$'}d SDK</item>""", RegexOption.LITERAL) in res("values-en"))
    }

    @Test
    fun `SDK 行是连续列表且整行色面只给已选`() {
        val text = kotlin("ui/DetailScreen.kt")
        val rows = text.substring(text.indexOf("itemsIndexed(visibleSdks"), text.indexOf("// 未识别组件"))
        assertFalse("SDK 行不再是独立灰卡", "Card(" in rows)
        assertTrue("已选才有整行色面", "if (checked) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent" in rows)
        assertTrue("普通行之间有分隔线，最后一行下面不画", "if (!checked && !nextChecked && !lastRow) {" in rows && "HorizontalDivider(" in rows)
        assertTrue("列表条目之间不再统一留 12dp", "verticalArrangement = Arrangement.spacedBy(12.dp)" !in text)
        // 保留合同
        assertTrue("整行点击仍是选择", ".clickable(enabled = !st.busy) {" in rows)
        // 行高是首屏行数判据的来源（实测 68dp 一行）：上下内边距回到 10dp 就会掉到 5 行
        assertTrue("行的上下内边距 6dp", ".padding(start = 4.dp, top = 6.dp, bottom = 6.dp)," in rows)
        assertTrue("行尾档案按钮保留", "contentDescription = stringResource(R.string.cd_open_sheet)" in rows)
        assertTrue("风险徽标保留", "SafetyBadge(hit.safety)" in rows)
        assertTrue("头像仍带“SDK: 名称”描述的发版门禁定位点", "SdkMonogram(hit.ruleId, hit.name" in rows)
    }

    @Test
    fun `详情页的查询与筛选随页面重建保留`() {
        val text = kotlin("ui/DetailScreen.kt")
        // toolsOpen 也要保留：查询词留着而工具条收起，列表就被一个看不见的查询词筛着
        for (name in listOf("catFilter", "detailTab", "compTypeFilter", "sdkQuery", "compQuery", "toolsOpen")) {
            assertTrue("$name 必须是 rememberSaveable", Regex("var $name by rememberSaveable\\(app\\.packageName\\)").containsMatchIn(text))
        }
    }

    @Test
    fun `详情页的新文案中英都有且键一致`() {
        val zh = res("values")
        val en = res("values-en")
        fun keys(s: String): Set<String> =
            Regex("""<(string|plurals) name="([^"]+)"""").findAll(s).map { it.groupValues[2] }.toSet()
        assertEquals("中英文字符串键必须一一对应", keys(zh), keys(en))
        // 占位符里的 $ 在正则里是行尾锚点，按字面量匹配
        assertTrue("英文摘要分单复数", Regex("""<item quantity="one">v%1${'$'}s · %2${'$'}d SDK</item>""", RegexOption.LITERAL) in en)
        assertTrue("英文组件数分单复数", Regex("""<item quantity="one">%1${'$'}d matched component</item>""", RegexOption.LITERAL) in en)
    }
}
