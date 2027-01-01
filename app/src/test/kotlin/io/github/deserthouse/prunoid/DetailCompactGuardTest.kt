package io.github.deserthouse.prunoid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 批丙（0.35.0）的守卫：C1 详情页静态压缩、C2 执行区随选择出现。每条都对应一项完成判据或一份保留合同——改回去时这里必须先红。 */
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
        // 批庚 G5（横屏紧凑）：两项事实的这一行抽成 LiveLine——竖屏常驻在头部行下，
        // 横屏只在技术详情展开时出现
        val facts = funBody(kotlin("ui/DetailScreen.kt"), "LiveLine")
        assertTrue("现场口径（含本工具外来源）这句保留", "R.string.live_line, liveN" in facts)
        // 批己 J5：计数文案改走复数资源（英文 “1 component applied”）
        assertTrue("本工具管理的记录保留", "R.plurals.applied_line, e.components.size, e.components.size, e.engine" in facts)
        // 两项事实并成一段：有才占高度；竖屏照常渲染
        assertTrue("if (!landscape && (liveN >= 0 || appliedEntry != null)) {" in header)
        assertTrue("竖屏渲染 LiveLine", "LiveLine(liveN, appliedEntry, Modifier.fillMaxWidth().padding(top = 2.dp))" in header)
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
        // 批己 J4（PR09）：工具条多了“取消筛选内的勾选 / 清空全部勾选”两个动作与筛选外已选的提示，上限放宽
        assertTrue("工具条之后才是组件视图", tools.length in 1..8000)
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
        for (name in listOf("catFilter", "detailTab", "compTypeFilter", "sdkQuery", "compQuery", "toolsOpen", "techOpen")) {
            assertTrue("$name 必须是 rememberSaveable", Regex("var $name by rememberSaveable\\(app\\.packageName\\)").containsMatchIn(text))
        }
    }

    @Test
    fun `底栏的执行区随选择出现而结果与原因常驻`() {
        val text = kotlin("ui/DetailScreen.kt")
        val bar = text.substring(text.indexOf("bottomBar = {"), text.indexOf(") { padding ->"))
        // 整栏随“有没有可显示的内容”出现与收起；没有任何内容时不占高度
        assertEquals("整栏只有一个过渡开关 barShown", 1, Regex("visible = barShown,").findAll(bar).count())
        // 执行区挂在 showApply 上的只有应用按钮这一处过渡；计数与引擎行用条件渲染，高度变化交给外层栏的尺寸过渡
        assertEquals("showApply 的过渡只有应用按钮一处", 1, Regex("visible = showApply,").findAll(bar).count())
        assertTrue("计数与引擎行是条件渲染", "if (showApply) {" in bar)
        assertTrue("高度变化走外层栏的尺寸过渡", "else Column(Modifier.fillMaxWidth().animateContentSize(MotionTokens.fastSize)) {" in bar)
        val result = bar.indexOf("lastOp?.let { op ->")
        val applyCount = bar.indexOf("if (showApply) {")
        val applyButton = bar.indexOf("visible = showApply,")
        val restore = bar.indexOf("if (hasRecord) {")
        val noteRoot = bar.indexOf("R.string.apply_need_root")
        val noteZero = bar.indexOf("R.string.apply_zero_targets")
        val noteAudit = bar.indexOf("R.string.apply_audit_only")
        // 顺序即结构：结果卡 → 执行区 → 恢复按钮 → 三条原因提示（都在执行区之外，常驻）
        assertTrue("结果卡在执行区之前", result in 0 until applyCount)
        assertTrue("应用按钮在计数与引擎行之后",
            applyCount < applyButton && applyButton < restore && restore < noteRoot && noteRoot < noteZero && noteZero < noteAudit)
        assertTrue("恢复按钮只在本工具有记录时出现", "if (hasRecord) {" in bar)
        // 进行中也留着执行区（恢复操作期间勾选已清空，进度指示在应用按钮上）
        assertTrue("showApply = 勾选或进行中", "val showApply = selected.isNotEmpty() || st.busy" in text)
        assertTrue("横屏下那个常驻底栏的来源已去掉", "modifier = Modifier.navigationBarsPadding())" !in bar)
        // 应用按钮随选择出现后才找得到：勾选入口统一走 toggle，记下最近勾选的行
        assertTrue("整行点击", ".clickable(enabled = !st.busy) { toggle(hit.ruleId, !checked) }" in text)
        assertTrue("勾选框", "onCheckedChange = { on -> if (!st.busy) toggle(hit.ruleId, on) }," in text)
        assertTrue("档案卡里的开关", "onToggle = { on -> toggle(hit.ruleId, on) }," in text)
        assertFalse("三处入口不再直接改 selected", "selected = if (checked) selected - hit.ruleId else selected + hit.ruleId" in text)
        // 刚选的行被长高的底栏盖住时跟着滚：底栏高度（Scaffold 的底部 padding）每变一次查一次
        assertTrue("LaunchedEffect(barBottom, pinnedRuleId, selected) {" in text && "detailListState.scrollBy(overflow.toFloat())" in text)
        // 底栏收起时列表自己避让导航栏
        assertTrue("bottom = 16.dp + if (barShown) 0.dp else navBarBottom" in text)
    }

    @Test
    fun `底栏的恢复行与原因提示和执行区同级而不是它的子项`() {
        val text = kotlin("ui/DetailScreen.kt")
        val bar = text.substring(text.indexOf("bottomBar = {"), text.indexOf(") { padding ->"))
        // 2026-12-14 上机抓出：if (showApply) 少一个收尾括号，“恢复”那一行与三条原因提示被括了进去——
        // 有勾选时都在、零选择时整组消失（有记录却没有“恢复”，审计与未授权没有原因提示）。
        // 括号总数平衡，编译照过，按字符串写的断言也拦不住；这里按括号深度盯层级
        val marks = listOf(
            "lastOp?.let { op ->", "if (showApply) {", "if (showApply || hasRecord) {",
            "if (!framework && !st.rootGranted) {",
            "if (!framework && !systemWarn && selected.isNotEmpty() && effSelComponents.isEmpty()) {",
            "if (!framework && !systemWarn && !st.workMode.capabilities.disablePerApp) {",
        )
        var depth = 0
        val seen = mutableListOf<Pair<String, Int>>()
        for (line in bar.lines()) {
            val code = line.substringBefore("//")
            marks.firstOrNull { line.trim().startsWith(it) }?.let { seen += it to depth }
            depth += code.count { it == '{' } - code.count { it == '}' }
        }
        assertEquals("底栏这段的括号配平", 0, depth)
        assertEquals("六处各出现一次、顺序如上", marks, seen.map { it.first })
        assertEquals("结果卡、执行区、应用按钮行与原因提示是同级", 1, seen.map { it.second }.toSet().size)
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
