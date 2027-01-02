package io.github.deserthouse.prunoid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批辛（对话框窗口，0.37.1）的守卫：X1 确认框换成自带遮罩的全屏窗口（修关闭后状态栏闪白）、
 * X2 备份面板返回一次就关——改回去时这里必须先红。
 */
class BatchXGuardTest {

    private fun main(): File = GuardRoot.get()

    private fun kotlin(rel: String): String =
        main().resolve("kotlin/io/github/deserthouse/prunoid/$rel").readText()

    private fun res(rel: String): String = main().resolve("res/$rel").readText()

    private fun uiFiles(): List<File> =
        main().resolve("kotlin/io/github/deserthouse/prunoid/ui").walkTopDown()
            .filter { it.extension == "kt" }.toList()

    // ── X1 确认框窗口 ──────────────────────────────────────────────────────

    @Test
    fun `确认框的宿主换成全屏自绘遮罩的窗口`() {
        val d = kotlin("ui/Dialogs.kt")
        assertTrue("对象实现 M3 的覆盖接口", "object ScrimAlertDialogOverride : BasicAlertDialogOverride" in d)
        assertTrue("窗口铺满：不用平台默认宽度、内容铺到系统栏之下",
            "usePlatformDefaultWidth = false" in d && "decorFitsSystemWindows = false" in d)
        assertTrue("全屏窗口里平台没有“外部”可点，关闭交给遮罩层", "dismissOnClickOutside = false" in d)
        assertTrue("返回键与安全策略沿用调用方给的属性",
            "dismissOnBackPress = properties.dismissOnBackPress" in d && "securePolicy = properties.securePolicy" in d)
        assertTrue("遮罩自己画", "background(ScrimColor)" in d && "Color.Black.copy(alpha = 0.32f)" in d)
        assertTrue("点遮罩关闭（调用方关掉这项时就不关）",
            Regex("""if \(properties\.dismissOnClickOutside\) detectTapGestures \{ onDismissRequest\(\) \}""").containsMatchIn(d))
        assertTrue("面板上的点按被面板盒子吃掉（不穿到遮罩层）；全屏层不拦点按，遮罩才收得到",
            Regex("""maxWidth = PreferredDialogWidth\)\s*\.pointerInput\(Unit\) \{ detectTapGestures \{ \} \}""").containsMatchIn(d)
                && "fillMaxSize().safeDrawingPadding()" in d)
        assertTrue("面板宽度沿用平台首选宽度 320dp", "maxWidth = PreferredDialogWidth" in d && "320.dp" in d)
        assertFalse("不再让系统暗化", "setFlags(" in d)
    }

    @Test
    fun `确认框窗口去掉系统的暗化并显式设置状态栏图标明暗`() {
        val d = kotlin("ui/Dialogs.kt")
        assertTrue("去掉窗口主题带来的 DIM_BEHIND",
            Regex("""clearFlags\(WindowManager\.LayoutParams\.FLAG_DIM_BEHIND\)""").containsMatchIn(d))
        assertTrue("每次重组都再设一遍（insets 状态变化时系统会重置）",
            Regex("""SideEffect \{[^}]*clearFlags\(WindowManager\.LayoutParams\.FLAG_DIM_BEHIND\)""").containsMatchIn(d))
        assertTrue("图标明暗跟主窗口一致", "isAppearanceLightStatusBars = !dark" in d && "isAppearanceLightNavigationBars = !dark" in d)
        assertTrue("窗口动画只做淡入淡出", "setWindowAnimations(R.style.AppDialogAnimation)" in d)
        // 动画：进入淡入、退出淡出，没有位移与缩放（整窗缩放会把遮罩一起缩进去，边上露出没暗化的底）
        val style = res("values/themes.xml")
        assertTrue(style.contains("<style name=\"AppDialogAnimation\">"))
        assertTrue(style.contains("<item name=\"android:windowEnterAnimation\">@anim/app_dialog_enter</item>"))
        assertTrue(style.contains("<item name=\"android:windowExitAnimation\">@anim/app_dialog_exit</item>"))
        for (anim in listOf("app_dialog_enter.xml", "app_dialog_exit.xml")) {
            val a = res("anim/$anim")
            assertTrue("$anim 只有透明度", a.contains("<alpha ") && "scale" !in a && "translate" !in a)
        }
    }

    @Test
    fun `主题把覆盖接进全应用且调用点不把窗口参数改回去`() {
        val theme = kotlin("ui/Theme.kt")
        assertTrue("LocalBasicAlertDialogOverride provides ScrimAlertDialogOverride" in theme)
        for (f in uiFiles()) {
            val s = f.readText()
            assertFalse("${f.name} 不该把窗口改回平台宽度", "usePlatformDefaultWidth = true" in s)
            assertFalse("${f.name} 不该把窗口改回按内容定高", "decorFitsSystemWindows = true" in s)
            assertFalse("${f.name} 不该自己再设 DIM_BEHIND", "FLAG_DIM_BEHIND" in s && f.name != "Dialogs.kt")
        }
        // 面板标题两份文案齐备
        for (folder in listOf("values", "values-en")) {
            assertTrue(folder, "a11y_dialog_pane" in res("$folder/strings.xml"))
        }
    }

    // ── X2 备份面板 ────────────────────────────────────────────────────────

    @Test
    fun `备份面板没有半高态返回一次就关`() {
        val s = kotlin("ui/SettingsScreen.kt")
        val sheet = between(s, "fun BackupDialog(", "fun AddSourceDialog(")
        assertTrue("备份面板跳过半高态", "rememberModalBottomSheetState(skipPartiallyExpanded = true)" in sheet)
        assertEquals("别处没有顺手改掉面板的半高态", 1, Regex("skipPartiallyExpanded").findAll(s).count())
    }

    private fun between(text: String, from: String, to: String): String {
        val a = text.indexOf(from)
        assertTrue("找不到 $from", a >= 0)
        val b = text.indexOf(to, a + from.length)
        assertTrue("找不到 $to", b >= 0)
        return text.substring(a, b + to.length)
    }
}
