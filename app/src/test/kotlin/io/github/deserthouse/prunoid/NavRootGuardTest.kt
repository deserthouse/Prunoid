package io.github.deserthouse.prunoid

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 批甲 A8：根导航的守卫（2026-11-30 同机对照与 2026-12-11 视觉打磨审查实证的旧账）。
 *  ① 根 Scaffold 的 padding 必须配 consumeWindowInsets——三个根页各自的 TopAppBar 默认再留一次
 *     状态栏，少了它根页顶栏比二级页低一截、换页时上下跳；
 *  ② 渐变键不含 tab 且 Crossfade 显式用 MotionTokens.fastFloat——此前 tab 在键里且没传规格，
 *     走库默认 300 ms 的交叉渐变，切 tab 时新旧两页正文叠读；
 *  ③ 管理页的查询词与范围由根路由成对持有——页面重建后范围不能悄悄变宽，离开再进来不能词在范围不在。 */
class NavRootGuardTest {

    private fun main(): String =
        GuardRoot.get().resolve("kotlin/io/github/deserthouse/prunoid/MainActivity.kt").readText()

    @Test
    fun `根 Scaffold 的 padding 消费了 insets`() {
        val text = main()
        assertTrue(
            "根 Scaffold 的内容 Box 必须是 Modifier.padding(padding).consumeWindowInsets(padding)",
            Regex("""Modifier\.padding\(padding\)\s*\.consumeWindowInsets\(padding\)""").containsMatchIn(text),
        )
    }

    @Test
    fun `渐变键不含 tab 且显式用 150 毫秒规格`() {
        val text = main()
        val navTarget = Regex("""data class NavTarget\(([^)]*)\)""").find(text)
            ?: throw AssertionError("找不到 NavTarget 声明")
        assertFalse("tab 不能进 Crossfade 的导航键（根页正文直接切换）", Regex("""\btab\b""").containsMatchIn(navTarget.groupValues[1]))
        val crossfade = Regex("""Crossfade\((.*?)\)\s*\{\s*nav\s*->""", RegexOption.DOT_MATCHES_ALL).find(text)
            ?: throw AssertionError("找不到根导航的 Crossfade")
        assertTrue("根导航必须显式传 animationSpec = MotionTokens.fastFloat", "animationSpec = MotionTokens.fastFloat" in crossfade.groupValues[1])
    }

    @Test
    fun `管理页的检索词与范围由根路由成对持有`() {
        val main = main()
        val screen = GuardRoot.get().resolve("kotlin/io/github/deserthouse/prunoid/ui/SdkManageScreen.kt").readText()
        // 范围决定"批量禁用"落在哪些应用上：页面重建（旋转、切语言）后必须还是用户选的那一档
        //（2026-12-12 基线机实证：原来是 remember，选了"当前筛选"一旋转就回到"全部命中"）。
        // 批戊（E2 / 外部审查 PR04）：词与范围必须在同一处持有——此前词在根路由、范围在页面里，
        // 离开页面再进来时词还在、范围却回到"全部命中"：名单只剩筛出的几行，计划按全部命中算。
        assertTrue("根路由按 ruleId 持有成对的检索状态", "mutableStateOf<Map<String, ManageSearch>>(emptyMap())" in main)
        assertTrue("范围与查询词都由页面参数传入", "allScope: Boolean = true," in screen && "query: String = \"\"," in screen)
        assertFalse(
            "页面里不得再自己保存范围",
            Regex("""rememberSaveable\s*\{\s*mutableStateOf\((true|false)\)""").containsMatchIn(screen),
        )
        assertTrue("进入管理页时清掉该 ruleId 上次的检索状态", "manageSearch.value = manageSearch.value - it" in main)
        assertTrue("范围变化写回同一份状态", "(manageSearch.value[id] ?: ManageSearch()).copy(allScope = all)" in main)
        assertTrue("查询词变化经 ManageSearch.edited 成对更新", "ManageSearch.edited(manageSearch.value[id] ?: ManageSearch(), q)" in main)
        assertFalse("旧的只存查询词的写法不得残留", "manageQueries" in main)
    }
}
