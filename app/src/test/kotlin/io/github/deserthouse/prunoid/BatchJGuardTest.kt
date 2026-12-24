package io.github.deserthouse.prunoid

import io.github.deserthouse.prunoid.core.engine.GuardPolicy
import io.github.deserthouse.prunoid.core.rules.SettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批己（设置与文案）的守卫：J1–J5 每条对应外部审查（2026-12-14，基线 0.34.0）的一项与一次完成判据——改回去时这里必须先红。 */
class BatchJGuardTest {

    private fun main(): File = GuardRoot.get()

    private fun kotlin(rel: String): String =
        main().resolve("kotlin/io/github/deserthouse/prunoid/$rel").readText()

    private fun res(folder: String): String = main().resolve("res/$folder/strings.xml").readText()

    /** [name] 这个成员函数的正文（到下一个同级声明之前） */
    private fun member(text: String, signature: String): String {
        val start = text.indexOf(signature)
        assertTrue("找不到 $signature", start >= 0)
        val next = text.indexOf("\n    fun ", start + signature.length).let { if (it < 0) text.length else it }
        return text.substring(start, next)
    }

    private fun kotlinSources(): List<File> =
        main().resolve("kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    // ── J1（PR06）自动重应用 ────────────────────────────────────────────────

    @Test
    fun `守护服务只在总开关开着且 Root 模式且实时档时才该跑`() {
        for (auto in listOf(true, false)) for (mode in listOf("root", "audit")) for (m in listOf("open", "realtime")) {
            val want = auto && mode == "root" && m == "realtime"
            assertEquals("auto=$auto mode=$mode reapply=$m", want, GuardPolicy.shouldRun(auto, mode, m))
        }
    }

    @Test
    fun `默认设置是打开时档——不起服务；拨到实时才起；关掉总开关即停`() {
        val d = SettingsRepository.Settings()
        assertFalse(GuardPolicy.shouldRun(d))
        assertTrue(GuardPolicy.shouldRun(d.copy(reapplyMode = "realtime")))
        assertFalse(GuardPolicy.shouldRun(d.copy(reapplyMode = "realtime", autoReapply = false)))
        assertFalse(GuardPolicy.shouldRun(d.copy(reapplyMode = "realtime", workMode = "audit")))
    }

    @Test
    fun `三元组判据只写在 GuardPolicy 一处`() {
        val inline = "s.autoReapply && s.workMode == \"root\" && s.reapplyMode == \"realtime\""
        for (f in kotlinSources()) {
            if (f.name == "GuardPolicy.kt") continue
            assertFalse("判据副本应收进 GuardPolicy：${f.name}", inline in f.readText())
        }
        // 六处使用方都在：Activity 启动、ViewModel 的设置订阅、服务的配置自检、两个接收器、执行前复核
        val users = kotlinSources().filter { "GuardPolicy.shouldRun(" in it.readText() }.map { it.name }.sorted()
        assertEquals(
            listOf("AppViewModel.kt", "AutoReapply.kt", "AutoReapplyReceiver.kt", "BootReceiver.kt", "MainActivity.kt", "RuleGuardService.kt"),
            users,
        )
    }

    @Test
    fun `总开关的 setter 不再直接起停服务`() {
        val vm = kotlin("ui/AppViewModel.kt")
        val setter = member(vm, "fun setAutoReapply(")
        assertFalse("服务的启停只经 syncGuardService", "startForegroundService" in setter || "stopService" in setter)
        assertEquals("ViewModel 里起服务只有一处", 1, Regex("""startForegroundService\(""").findAll(vm).count())
        val sync = member(vm, "private fun syncGuardService(")
        assertTrue("同步函数的判据来自设置流给出的三项条件", "shouldRun: Boolean" in sync)
        assertTrue("设置流每次发射都按 GuardPolicy 判一次", "syncGuardService(GuardPolicy.shouldRun(s))" in vm)
    }

    @Test
    fun `打开时档的对账等就绪后只做一次`() {
        val vm = kotlin("ui/AppViewModel.kt")
        assertFalse("不再每次设置发射后延时对账", "delay(2500)" in vm)
        val launch = vm.indexOf("combine(settings.settings, state)")
        assertTrue("对账等设置与界面状态都就绪", launch >= 0)
        val block = vm.substring(launch, vm.indexOf("reconcileApplied()", launch) + "reconcileApplied()".length)
        for (cond in listOf("s.autoReapply", """s.reapplyMode == "open"""", """s.workMode == "root"""",
                            "st.rootGranted", "st.apps.isNotEmpty()", "st.liveDisabled.isNotEmpty()")) {
            assertTrue("就绪条件缺 $cond", cond in block)
        }
        assertEquals("对账调用只有这一处（另一处是定义）", 1, Regex("""^\s+reconcileApplied\(\)\s*$""", RegexOption.MULTILINE).findAll(vm).count())
    }

    @Test
    fun `自动重应用的说明随总开关变且不再承诺常驻`() {
        val zh = res("values")
        val en = res("values-en")
        for ((s, word) in listOf(zh to "常驻", en to "foreground service")) {
            val on = Regex("""<string name="auto_summary">([^<]*)</string>""").find(s)!!.groupValues[1]
            assertFalse("开着时的说明不提常驻服务（档位说明里才讲）", word in on)
        }
        val card = kotlin("ui/SettingsSections.kt").substringAfter("fun AutomationBackupCard(").substringBefore("@Composable")
        assertTrue("卡片副标题按总开关取文案", "if (st.autoReapply) R.string.auto_summary else R.string.auto_summary_off" in card)
        val root = kotlin("ui/SettingsScreen.kt")
        assertTrue("设置首页那一行写明档位", "autoStateLabel(st)" in root)
        assertFalse("不再只写开/关", "R.string.common_on" in root || "R.string.common_off" in root)
        val label = kotlin("ui/SettingsSections.kt").substringAfter("fun autoStateLabel(").substringBefore("@Composable")
        for (k in listOf("auto_state_off", "auto_state_open", "auto_state_realtime")) assertTrue(k in label)
    }

    // ── J2（PR07）添加规则源 ────────────────────────────────────────────────

    @Test
    fun `规则源表单带身份——旧请求的结果只回到它自己的表单`() {
        val vm = kotlin("ui/AppViewModel.kt")
        assertTrue("表单状态在 VM 里", "data class SourceForm(" in vm && "val sourceForm: StateFlow<SourceForm?>" in vm)
        val close = member(vm, "fun closeSourceForm(")
        assertTrue("关窗先核对身份", "if (_sourceForm.value?.seq == seq)" in close)
        val submit = member(vm, "fun submitSourceForm(")
        assertTrue("结果只回到提交它的那张表单", "if (cur != null && cur.seq == f.seq)" in submit)
        assertTrue(
            "地址已有源时不新增第二条、改为刷新",
            "SourceUrl.normalize(it.url) == norm" in submit && "rules.refreshSource(existing.id, existing.url)" in submit,
        )
        assertTrue("新源的 id 由规范化后的地址生成", "SourceUrl.idFor(f.url)" in submit)
        assertFalse("按原文哈希生成 id 的旧写法已去掉", "url.hashCode()" in vm)
        val screen = kotlin("ui/SettingsScreen.kt")
        assertFalse("错误不再跟着页面保留", "addSourceError" in screen)
        val dialog = screen.substringAfter("fun AddSourceDialog(")
        assertTrue("提交中不能再点提交", "enabled = urlOk && !form.submitting" in dialog)
        assertTrue("地址规范化后才算能提交", "SourceUrl.normalize(form.url) != null" in dialog)
        assertTrue("明文提醒带图标贴在输入框下", "supportingText = {" in dialog && "Icons.Outlined.WarningAmber" in dialog)
    }

    // ── J3（PR08）备份 ──────────────────────────────────────────────────────

    @Test
    fun `份数保存读回一致才算成功且空态随开关变`() {
        val vm = kotlin("ui/AppViewModel.kt")
        val setter = member(vm, "fun setBackupKeep(")
        assertTrue("写后读回", "settings.settings.first().backupKeep == want" in setter)
        val screen = kotlin("ui/SettingsScreen.kt")
        assertTrue("读回成功才进已保存", "keepSave = if (ok) KeepSave.SAVED else KeepSave.FAILED" in screen)
        assertTrue("保存中禁重入", "enabled = keepText.toIntOrNull() != null && keepSave != KeepSave.SAVING" in screen)
        assertTrue("空态随开关", "if (bSt.backupEnabled) R.string.recovery_empty else R.string.recovery_empty_off" in screen)
        val confirm = screen.substringAfter("if (confirmRestore) {").substringBefore("R.string.backup_restore_confirm")
        assertTrue("确认框首行写选中的时间与文件名", "Text(backupTimeLabel(p), style = MaterialTheme.typography.titleSmall)" in confirm)
        assertFalse("不再点了保存就报已保存", "keepSaved = true" in screen)
    }

    // ── J4（PR09）选择与空态 ────────────────────────────────────────────────

    @Test
    fun `取消只管看得见的勾选并另给清空全部，筛选外的已选被点出来`() {
        val text = kotlin("ui/DetailScreen.kt")
        assertTrue("筛选外的已选单独数出来", "val hiddenSelected = remember(selected, visibleIds) { selected - visibleIds }" in text)
        val tools = text.substring(text.indexOf("item(key = \"tools\")"), text.indexOf("if (detailTab == 1) {"))
        for (needle in listOf(
            "R.string.select_all_filtered", "R.string.select_none", "R.string.select_clear_all",
            "onClick = { selected = selected + visibleIds }", "onClick = { selected = selected - visibleIds }",
            "onClick = { selected = emptySet() }",
        )) assertTrue(needle, needle in tools)
        assertFalse("取消不再是“减去可见集合”却不告诉人还有别的勾选", "selected - visibleSdks.map { it.ruleId }.toSet()" in text)
        assertTrue("工具条上的筛选外已选可点开名单", "hiddenSelectedLink(hiddenSelected.size) { showHiddenList = true }" in tools)
        assertTrue("收起时写明生效中的筛选", "if (!toolsOpen && filterNote.isNotEmpty()) {" in tools)
        assertTrue("底栏也点名", "R.string.hidden_selected_line, hiddenSelected.size" in text)
        val list = text.substringAfter("// 批己 J4（外部审查 PR09）：筛选之外的已选名单")
        assertTrue("名单里可以一次清空全部", "onClick = { selected = emptySet(); showHiddenList = false }" in list)
        val confirm = text.substring(
            text.indexOf("if (showApplyConfirm) {"),
            text.indexOf("// 批己 J4（外部审查 PR09）：筛选之外的已选名单"),
        )
        assertTrue("确认框先说所选里的风险项", confirm.indexOf("R.string.confirm_selected_risky") in 0 until confirm.indexOf("R.string.confirm_line"))
    }

    @Test
    fun `四处空态分开说并各自给出路`() {
        val home = kotlin("ui/ListScreen.kt")
        val empty = home.substring(home.indexOf("item(key = \"empty\")"))
        for (needle in listOf(
            "R.string.empty_filter_only", "R.string.empty_no_match", "R.string.empty_only_system", "R.string.empty_apps",
            "TextButton(onClick = { vm.clearFilters() }) { Text(stringResource(R.string.empty_clear_filters)) }",
        )) assertTrue(needle, needle in empty)
        val lib = kotlin("ui/SdkLibraryScreen.kt")
        assertTrue("库页分类筛选致空时给出口", "R.string.empty_clear_filters" in lib)
        val detail = kotlin("ui/DetailScreen.kt")
        assertTrue("SDK 视图被筛空时说清原因", "R.string.sdk_empty_filtered" in detail)
        for (needle in listOf("R.string.comp_empty", "R.string.empty_clear")) assertTrue(needle, needle in detail)
    }

    // ── J5 折行与单复数 ─────────────────────────────────────────────────────

    @Test
    fun `英文计数文案走单复数资源`() {
        val en = res("values-en")
        val zh = res("values")
        assertFalse("英文不再用“(s)”凑单复数", "(s)" in en)
        val used = mutableSetOf<String>()
        for (f in kotlinSources()) {
            Regex("""R\.plurals\.(\w+)""").findAll(f.readText()).forEach { used += it.groupValues[1] }
        }
        for (name in used) assertTrue("复数资源 $name 中英都要有", "name=\"$name\"" in en && "name=\"$name\"" in zh)
        for (one in listOf("%1${'$'}d SDK selected</item>", "View all %1${'$'}d item</item>", "%1${'$'}d component applied (%2${'$'}s)")) {
            assertTrue("英文单数：$one", one in en)
        }
        assertTrue("英文页签标签改短，避免 360dp·1.3 倍字体折行", "<string name=\"view_components\">Components</string>" in en)
        // 拼在句子后面的片段以空格开头：资源首尾的空白不加引号会被 AAPT 丢掉——
        // 2026-12-24 机上实拍 “Show remaining 2 categories(19 hits)”
        for (m in Regex("""<(?:string|item) [^>]*>(.*?)</(?:string|item)>""").findAll(en)) {
            val body = m.groupValues[1]
            if (body != body.trim()) assertTrue("英文资源首尾的空白必须加引号：${body.take(40)}", body.startsWith("\"") && body.endsWith("\""))
        }
        for (frag in listOf("\" (%1${'$'}d hits)\"", "\" (across %1${'$'}d apps)\"", "\" — failed: %1${'$'}s\"")) {
            assertTrue("拼在后面的片段带着自己的空格：$frag", frag in en)
        }
        assertTrue("中文的失败后缀同样带着空格（此前被丢成“…条已应用— 失败：…”）", "<string name=\"vm_fail_suffix\">\" — 失败：%1${'$'}s\"</string>" in zh)
    }

    @Test
    fun `底栏按钮并排放不下时上下各占一行且文字不折`() {
        val text = kotlin("ui/DetailScreen.kt")
        val bar = text.substring(text.indexOf("bottomBar = {"), text.indexOf(") { padding ->"))
        assertTrue(
            "按量出的文字宽度决定并排还是上下——并排时各占一半，每枚都要放得进自己那一半",
            "(applyTextPx + padPx + busyPx + gapPx <= half && restoreTextPx + padPx <= half)" in bar,
        )
        assertTrue("只比两枚总宽与整行宽度的旧判据已去掉（文字被按钮边界截掉）", "neededPx" !in bar)
        assertEquals("两个按钮的文字都不折行", 2, Regex("""softWrap = false""").findAll(bar).count())
        assertEquals("页签标签单行", 2, Regex("""R\.string\.view_(sdk|components)\), maxLines = 1, softWrap = false""").findAll(text).count())
    }
}
