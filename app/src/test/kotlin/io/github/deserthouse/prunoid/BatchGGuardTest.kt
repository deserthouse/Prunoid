package io.github.deserthouse.prunoid

import io.github.deserthouse.prunoid.core.rules.hasHan
import io.github.deserthouse.prunoid.ui.percentLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批庚（视觉打磨，0.37.0）的守卫：G1–G5 每条对应外部审查（2026-12-14，基线 0.34.0）的一项与一次完成判据——改回去时这里必须先红。 */
class BatchGGuardTest {

    private fun main(): File = GuardRoot.get()

    private fun kotlin(rel: String): String =
        main().resolve("kotlin/io/github/deserthouse/prunoid/$rel").readText()

    private fun res(folder: String): String = main().resolve("res/$folder/strings.xml").readText()

    /** [text] 里从 [from] 到 [to] 之间的一段（含两端）；任一端找不到都直接失败 */
    private fun between(text: String, from: String, to: String): String {
        val a = text.indexOf(from)
        assertTrue("找不到 $from", a >= 0)
        val b = text.indexOf(to, a + from.length)
        assertTrue("找不到 $to", b >= 0)
        return text.substring(a, b + to.length)
    }

    // ── 纯函数 ────────────────────────────────────────────────────────────

    @Test
    fun `汉字判定只认汉字`() {
        assertTrue(hasHan("腾讯广告联盟"))
        assertTrue(hasHan("Getui 个推 SDK"))
        assertFalse(hasHan("。，、；：（）"))   // 中文标点在 Unicode 里是 Common 脚本，不算汉字
        assertFalse(hasHan("Google Analytics"))
        assertFalse(hasHan("com.tencent.mm 2026-01-02 (v3.2)"))
        assertFalse(hasHan("ひらがな カタカナ"))
        assertFalse(hasHan("한국어"))
        assertFalse(hasHan(""))
    }

    @Test
    fun `占比被取整成零的非零类显示小于百分之一`() {
        assertEquals("<1%", percentLabel(1, 0))
        assertEquals("0%", percentLabel(0, 0))
        assertEquals("2%", percentLabel(5, 2))
        assertEquals("100%", percentLabel(272, 100))
    }

    // ── G1 首页（PR10） ────────────────────────────────────────────────────

    @Test
    fun `首页风险标识是符号加文字且窄屏的构成换到包名下`() {
        val home = kotlin("ui/ListScreen.kt")
        val trailing = between(home, "trailingContent = {", "// 批甲 A14：输入期间关掉逐项的淡入/淡出/位移动画")
        assertTrue("末行文字用四档安全文案", "safetyLabel(worst)" in trailing)
        assertTrue("符号不单独描述（文字随行朗读）", Regex(
            """Icon\(\s*if \(worst == Safety\.CAUTION\) Icons\.Outlined\.WarningAmber else Icons\.Outlined\.ErrorOutline,\s*contentDescription = null,\s*tint = safetyColors\(worst, dark\)\.onContainer"""
        ).containsMatchIn(trailing))
        assertFalse("旧的 8dp 色点已撤", ".size(8.dp)" in trailing)
        assertTrue("只命中可安全禁用的不标", "val flagged = worst != null && worst != Safety.SAFE" in home)
        val supporting = between(home, "supportingContent = {", "leadingContent = {")
        assertTrue("窄屏的构成在包名下", "if (composition != null && !wide)" in supporting)
        assertTrue("右栏只在宽屏给构成", "if (composition != null && wide)" in trailing)
        assertTrue("窄宽分界仍是 380dp", "LocalConfiguration.current.screenWidthDp >= 380" in home)
        val header = between(home, "visible = headerVisible,", "if (showFilterSheet) {")
        assertTrue("横屏搜索与筛选排序同一行", "if (landscape) {" in header && "ListControls(" in header)
        assertEquals("按钮只在一处定义", 1, Regex("""FilledTonalButton\(onClick = onFilter\)""").findAll(home).count())
    }

    // ── G5 横屏详情页 ───────────────────────────────────────────────────────

    @Test
    fun `横屏详情页头部只留一行且页签并入工具条`() {
        val detail = kotlin("ui/DetailScreen.kt")
        val header = between(detail, "private fun DetailHeaderCard(", "private fun LiveLine(")
        assertTrue("竖屏现场行常驻", "if (!landscape && (liveN >= 0 || appliedEntry != null))" in header)
        assertTrue("横屏现场行只在技术详情展开时出现", "if (landscape && (liveN >= 0 || appliedEntry != null))" in header)
        val list = between(detail, "val navBarBottom = WindowInsets.navigationBars", "item(key = \"comp-filter\")")
        assertTrue("横屏 SDK 视图不再单独给页签一行", "if (!(landscape && detailTab == 0)) {" in list)
        assertTrue("页签并入工具条行", Regex("""if \(landscape\) \{\s*DetailTabs\(""").containsMatchIn(list))
        assertEquals("页签只定义一次", 1, Regex("""SingleChoiceSegmentedButtonRow\(modifier\)""").findAll(detail).count())
        assertTrue("底栏按钮行留白横屏减半", "vertical = if (landscape) 4.dp else 12.dp" in detail)
    }

    // ── G2 档案卡与库页（PR11） ─────────────────────────────────────────────

    @Test
    fun `档案卡用途只放一遍两项判断分开资料区组件优先且可复制`() {
        val sheet = kotlin("ui/ArchiveSheet.kt")
        val usage = between(sheet, "ArchiveFieldCard(stringResource(R.string.sheet_usage_title))", "// ── 资料区")
        assertTrue("整段按需展开", "TextButton(" in usage && "descOpen = !descOpen" in usage)
        assertTrue("导语与全文不同时出现", "if (descOpen) fullDesc!! else lead" in usage)
        assertFalse("旧的并排重复已撤", "Text(fullDesc, style = MaterialTheme.typography.bodySmall)" in usage)
        assertTrue("规则原文标注", "R.string.sheet_rule_text" in usage && "hasHan(fullDesc!!)" in usage)
        assertTrue("第二项是规则标注的禁用风险", "R.string.sheet_risk" in usage && "safetyLabel(hit.safety)" in usage)
        assertFalse("旧的“可安全禁用：是/否”已撤", "info?.safeToBlock == true" in usage)
        val data = between(sheet, "// ── 资料区", "Spacer(Modifier.height(ArchiveBodyBottom))")
        assertTrue("组件分组在最前", data.indexOf("typeLabel(t)") < data.indexOf("R.string.sheet_links"))
        assertTrue("类名点一下复制", "CopyableName(c, 0.dp to 0.dp)" in data)
        assertTrue("地址可复制", "Icons.Outlined.ContentCopy" in data && "R.string.cd_copy_link" in data)
        assertTrue("未检出的说明", "libraryContext && scanHitApps == 0" in data && "R.string.sheet_undetected" in data)
        val libLine = between(sheet, "val hitComps = scanHitCount ?: 0", "Spacer(Modifier.height(10.dp))")
        for (needle in listOf("R.plurals.lib_apps_n", "R.plurals.lib_hit_comps", "R.plurals.lib_anchor_n", "R.plurals.sheet_lib_undetected")) {
            assertTrue(needle, needle in libLine)
        }
    }

    @Test
    fun `库页图标区分并带排序短标签与三个数`() {
        val lib = kotlin("ui/SdkLibraryScreen.kt")
        assertTrue("筛选用漏斗", "Icons.Outlined.FilterAlt" in lib)
        assertTrue("排序用上下箭头", "Icons.Outlined.ImportExport" in lib)
        assertFalse("两枚横线图标已撤", "Icons.Outlined.FilterList" in lib || "outlined.Sort" in lib)
        assertTrue("副标题带当前顺序", "stringResource(R.string.lib_summary, all.size) + \" · \"" in lib)
        assertTrue("档案卡拿到在机命中应用数", "scanHitApps = row.hitApps" in lib)
    }

    // ── G3 统计页（PR12） ──────────────────────────────────────────────────

    @Test
    fun `统计页底轨收细数据条加粗展开后可收起排行行有箭头`() {
        val stats = kotlin("ui/StatsScreen.kt")
        val bars = between(stats, "visibleCats.forEach { (cat, n) ->", "if (restTotal > 0) {")
        assertTrue(".height(3.dp)" in bars && ".height(8.dp)" in bars)
        assertTrue("占比文字走 percentLabel", "percentLabel(n, catPct[cat] ?: 0)" in bars)
        val toggle = between(stats, "if (restTotal > 0) {", "if (rows.isNotEmpty()) Card(")
        assertTrue("展开后能收起", "showAllCats = !showAllCats" in toggle && "R.plurals.stats_cats_fewer_n" in toggle)
        val rank = between(stats, "rows.take(10).forEachIndexed", "// 未识别前缀 Top（跨 app 聚合；引导提交规则仓）")
        assertTrue("排行行至少 48dp", ".heightIn(min = 48.dp)" in rank)
        assertTrue("行尾箭头", "Icons.AutoMirrored.Outlined.KeyboardArrowRight" in rank)
        val prefix = between(stats, "prefixTop.forEach { (prefix, n) ->", "// 批S2（V08）")
        assertTrue("计数前留 12dp", "Spacer(Modifier.width(12.dp))" in prefix)
        assertTrue("前缀与计数并成一个读屏项", "semantics(mergeDescendants = true) {}" in prefix)
    }

    // ── 文案 ──────────────────────────────────────────────────────────────

    @Test
    fun `批庚新文案中英齐备旧文案已清`() {
        val zh = res("values")
        val en = res("values-en")
        for (k in listOf("sheet_risk", "sheet_rule_text", "sheet_undetected", "cd_copy_link")) {
            assertTrue("zh 缺 $k", "name=\"$k\"" in zh)
            assertTrue("en 缺 $k", "name=\"$k\"" in en)
        }
        for (k in listOf("sheet_lib_undetected", "lib_apps_n", "lib_hit_comps", "lib_anchor_n", "stats_cats_fewer_n")) {
            assertTrue("zh 缺复数 $k", "<plurals name=\"$k\">" in zh)
            assertTrue("en 缺复数 $k", "<plurals name=\"$k\">" in en)
        }
        for (k in listOf("yes", "sheet_safe", "no_caution")) {
            assertFalse("zh 残留 $k", "name=\"$k\"" in zh)
            assertFalse("en 残留 $k", "name=\"$k\"" in en)
        }
    }
}
