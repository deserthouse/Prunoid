package io.github.deserthouse.prunoid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 批乙（0.34.0）的守卫：设置首页改目录、偏好行改单选面板、首页标题与图标、档案弹层。
 *  每条都对应一次已发生的回归或一份已拍板的取舍——改回去时这里必须先红。 */
class SettingsCatalogGuardTest {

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
    fun `设置首页是目录——四个入口都在根页的分区里`() {
        val text = kotlin("ui/SettingsScreen.kt")
        val from = text.indexOf("SettingsSection(stringResource(R.string.sec_general))")
        val to = text.indexOf("when (page)")
        assertTrue("找不到根页分区", from >= 0 && to > from)
        val root = text.substring(from, to)
        for (page in listOf("PAGE_EXEC", "PAGE_SOURCES", "PAGE_RECOVERY", "PAGE_ABOUT")) {
            assertTrue("根页必须能进入 $page", "page = $page" in root)
        }
        // 恢复入口常驻根页（0.26.2 修过“整块救援区不可见”的回归）：它必须在「管理」分区里
        val manage = Regex(
            """SettingsSection\(stringResource\(R\.string\.sec_manage\)\) \{(.*?)// 「关于 Prunoid」单独一行""",
            RegexOption.DOT_MATCHES_ALL,
        ).find(text) ?: throw AssertionError("找不到「管理」分区")
        assertTrue("恢复入口必须在「管理」分区里", "PAGE_RECOVERY" in manage.groupValues[1])
        // 根页只放入口行：表单、应急命令全文、致谢各在二级页
        assertFalse("根页不应再直接展开规则来源表单", "SubscriptionsCard(" in root)
        assertFalse("根页不应再直接展开恢复卡", "RecoveryCards(" in root)
        assertFalse("根页不应再直接展开致谢", "CreditsSection(" in root)
    }

    @Test
    fun `所在的二级页随页面重建保留`() {
        assertTrue(
            "二级页必须是 rememberSaveable——旋转、切语言后仍停在原页",
            Regex("""var page by rememberSaveable""").containsMatchIn(kotlin("ui/SettingsScreen.kt")),
        )
    }

    @Test
    fun `清除全部 IFW 在审计模式与未授权时置灰并说明原因`() {
        val recovery = funBody(kotlin("ui/SettingsSections.kt"), "RecoveryCards")
        assertTrue("置灰条件必须同时看审计模式与 root 授权", "val blocked = auditMode || rootMissing" in recovery)
        assertTrue("按钮必须受 blocked 约束", "enabled = !st.busy && !blocked" in recovery)
        assertTrue("必须说明原因", "R.string.recovery_clear_audit_hint else R.string.recovery_clear_root_hint" in recovery)
    }

    @Test
    fun `语言与工作模式是单选面板而不是分段按钮`() {
        val text = kotlin("ui/SettingsSections.kt")
        for (name in listOf("LanguageRow", "WorkModeRow")) {
            val body = funBody(text, name)
            assertTrue("$name 必须用 SingleChoiceSheet", "SingleChoiceSheet(" in body)
            assertFalse("$name 不能再用分段按钮（那是切换正文用的控件）", "SegmentedButton" in body)
            assertTrue("$name 标题必须带当前值", "R.string.row_title_value" in body)
        }
        // 切回“跟随系统”而系统语种恰是中文时界面文字不变、Activity 不重建：只靠配置变化重读会停在旧值
        // （候选包 #1 上机实测）。选中后必须直接用选中的值。
        val lang = funBody(text, "LanguageRow")
        assertTrue("选中的值要落进状态", "var picked by remember { mutableStateOf<String?>(null) }" in lang)
        assertTrue("行里的当前值优先取选中的值", "currentLanguageOption(picked ?: fromConfig)" in lang)
        assertTrue("选中时写入状态", "picked = tag" in lang)
    }

    @Test
    fun `未授权时的红字副标题不截断而行里的模式说明用短文案`() {
        val body = funBody(kotlin("ui/SettingsSections.kt"), "WorkModeRow")
        assertTrue("恢复路径要读得全", "subtitleMaxLines = if (rootMissing) 4 else 2" in body)
        assertTrue("行里用短副标题", "R.string.wm_root_sub" in body && "R.string.wm_audit_sub" in body)
        assertFalse("完整说明只放在单选面板里", "else -> R.string.wm_audit_desc" in body)
    }

    @Test
    fun `关于只有一行入口不配分区标题`() {
        val text = kotlin("ui/SettingsScreen.kt")
        assertFalse("分区标题不再与行同名（排期 B1）", "SettingsSection(stringResource(R.string.sec_about))" in text)
    }

    @Test
    fun `关于卡片的爪印提示显示在关于页`() {
        // 消息此前发进状态通道，而设置页不显示这个通道：点卡片时关于页没有反馈，
        // 退回应用列表后才在首页底部弹出来（0.7.0 起如此，2026-12-13 上机连拍坐实）
        val vm = kotlin("ui/AppViewModel.kt")
        val tap = vm.substring(vm.indexOf("fun onAboutCardTapped(")).let { it.substring(0, it.indexOf("/** 批I：手动语言")) }
        assertTrue("提示交给调用方的提示条", "fun onAboutCardTapped(onMessage: (String) -> Unit)" in tap)
        assertTrue("爪印计数交给提示条", "onMessage(\"🐾\".repeat(aboutTapCount))" in tap)
        assertTrue("解锁提示交给提示条", "onMessage(\"🐺\")" in tap)
        assertFalse("不再发进状态通道", "setMessage(" in tap || "message = \"🐺\"" in tap)
        val card = funBody(kotlin("ui/SettingsSections.kt"), "AboutCard")
        assertTrue("卡片把提示条交给 ViewModel", "onClick = { vm.onAboutCardTapped(onMessage) }" in card)
        assertTrue("关于页把二级页的提示条传给卡片", "AboutCard(st, vm, onMessage)" in kotlin("ui/SettingsScreen.kt"))
    }

    @Test
    fun `通知权限行只在被拒绝时出现`() {
        val body = funBody(kotlin("ui/SettingsSections.kt"), "NotifPermRow")
        assertTrue("必须在未授权时才渲染该行", Regex("""if \(!granted\) \{""").containsMatchIn(body))
    }

    @Test
    fun `首页标题保留版本徽章与只读徽标且不再有订阅状态点`() {
        val text = kotlin("ui/ListScreen.kt")
        val title = Regex("""title = \{(.*?)actions = \{""", RegexOption.DOT_MATCHES_ALL)
            .find(text)?.groupValues?.get(1) ?: throw AssertionError("找不到首页标题区")
        assertTrue("版本徽章保留（用户 2026-12-01 拍板不动）", "\"v\" + BuildConfig.VERSION_NAME" in title)
        assertTrue("只读模式徽标保留", "R.string.audit_badge" in title)
        assertFalse("订阅状态点已移走（状态改在设置的规则来源行）", "Box(" in title)
    }

    @Test
    fun `清空查询后列表回顶`() {
        val text = kotlin("ui/ListScreen.kt")
        assertTrue("清空查询时必须请求回到第 0 项", "listState.requestScrollToItem(0)" in text)
        assertTrue("初值取进入本页时的查询状态（tab 往返后带着查询回来）", Regex("""booleanArrayOf\(queryBlank\)""").containsMatchIn(text))
    }

    @Test
    fun `库页换排序或筛选时回顶与内容变化同帧`() {
        // LazyColumn 按条目键保持滚动位：换序后的头一帧先停在“旧首项在新顺序里的位置”，
        // 等 LaunchedEffect 再跳回顶部就晚一帧——切换排序时闪一下错位的窗口（2026-12-13 录屏）
        val text = kotlin("ui/SdkLibraryScreen.kt")
        val from = text.indexOf("批Z2（第五轮审查 R5-07）：筛选/作用域/排序/查询变化时回顶")
        val to = text.indexOf("var sheetRow by remember")
        assertTrue("找不到库页回顶的代码段", from >= 0 && to > from)
        val block = text.substring(from, to)
        assertTrue(
            "组合期就请求回顶（与数据变化同帧）",
            "if (libFilterKeyState.value != filterKey) listState.requestScrollToItem(0)" in block,
        )
        assertTrue("外提的筛选键仍由 LaunchedEffect 落值", "libFilterKeyState.value = filterKey" in block)
    }

    @Test
    fun `失败行的读屏描述不写死标点`() {
        val row = kotlin("ui/FailureItemRow.kt")
        assertFalse("读屏描述里的分隔符必须来自资源（英文界面会读到中文标点）", "\"，\"" in row)
        assertTrue("必须用 result_item_failed_a11y", "R.string.result_item_failed_a11y" in row)
    }

    @Test
    fun `档案的折叠行贴在面板露出部分的底边且箭头随状态翻转`() {
        val text = kotlin("ui/ArchiveSheet.kt")
        val sheet = text.substring(text.indexOf("ModalBottomSheet("))
        assertTrue("正文与折叠行必须由骨架排布", "ArchiveSheetFrame(" in sheet)
        // 骨架在文件末尾；它的参数表里就有 @Composable，不能用 funBody 截
        val frame = text.substring(text.indexOf("fun ArchiveSheetFrame("))
        // 面板高度随内容变过一次（候选包 #1 上机：半高停泊位只露出内容的上半，折叠行被切到屏外）——
        // 正文高度必须跟着面板此刻的位置走，骨架总高恒定
        assertTrue("骨架要在布局阶段读面板位置", "runCatching { sheetState.requireOffset() }.getOrNull()" in frame)
        assertTrue("骨架总高取自 archiveFrame", "layout(width, frame.heightPx)" in frame)
        assertTrue("骨架按正文自然高度定面板高度——内容矮时贴着内容取高", "avail, full, offset, foot.height, naturalBodyPx," in frame)
        assertTrue("正文自然高度由内容自己报上来", "Modifier.onSizeChanged { naturalBodyPx = it.height }" in sheet)
        // 同一个 Measurable 一趟只能量一次：先松后紧量两遍在机上直接崩（候选包 #4）
        assertEquals("不能对正文量两次", 1, Regex(Regex.escape("measurables[0].measure")).findAll(frame).count())
        // 不按“停在半高”撑高骨架：material3 1.5 的停泊位规则是矮面板两个停泊位重合、分家即升到放大，
        // 撑高与它相冲——矮面板按返回键被撑到半屏又弹回，关不掉（候选包 #8 上机实测）
        assertFalse("不再按停在半高撑高骨架", "heldAtHalf" in text)
        // 骨架总高刚变过的那一趟：面板位置还是上一帧的，不能照它排（候选包 #6/#7 录屏：折叠行上跳 214px）
        assertTrue(
            "骨架总高刚变的那一趟按整张可见排布",
            "measured.heightPx != lastHeight[0]" in frame && "wholeVisible = true" in frame &&
                "archiveWholeVisible(full, avail, measured.heightPx, lastHeight[0], sheetState.targetValue)" in frame,
        )
        assertTrue("上一趟总高只是布局阶段的自用缓存，不进快照", "val lastHeight = remember { intArrayOf(Int.MIN_VALUE) }" in text)
        // 返回键按面板高矮分流：material3 自带的处理带预测返回手势的动画，但只看“有没有半高停泊位”，
        // 矮面板（两个停泊位重合）第一次返回原地空转——矮面板关掉它、由面板内容里自己的 BackHandler 直接关
        assertTrue("面板高时留给 material3 自带的返回处理", "ModalBottomSheetProperties(shouldDismissOnBackPress = tall.value)" in text)
        assertTrue("矮面板由面板内容里的 BackHandler 接管", "BackHandler(enabled = sheetState.isVisible && !tall.value)" in sheet)
        assertTrue(
            "直接关，关完通知外层",
            "scope.launch { sheetState.hide() }" in sheet &&
                ".invokeOnCompletion { if (!sheetState.isVisible) onDismiss() }" in sheet,
        )
        assertTrue("面板高不高由骨架回报", "tall.value = (full - avail) + measured.heightPx > full / 2" in frame)
        assertTrue("正文高度由骨架给定", "minHeight = frame.bodyPx, maxHeight = frame.bodyPx" in frame)
        assertTrue(
            "折叠行按骨架给的位置放，在正文之后",
            frame.indexOf("main.place(0, 0)").let { it >= 0 && frame.indexOf("foot.place(0, frame.footerTopPx)") > it },
        )
        assertTrue("箭头随状态翻转", "if (dataOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore" in sheet)
        // 收回后正文回到开头：面板高度不再随内容变，正文比半高视口长时滚动值停在末尾、抬头被裁掉
        //（候选包 #6 录屏）
        assertTrue(
            "收回时滚回正文开头",
            Regex("""if \(!dataOpen\) \{\s*scroll\.animateScrollTo\(0\)""").containsMatchIn(text),
        )
        assertTrue("首次进入不算一次切换", "if (dataOpen == settledOpen) return@LaunchedEffect" in text)
        // 动作行（开关／管理入口）与折叠行一起固定在底部。放回滚动区的话，半高时它正卡在折叠行后面，
        // 只露出一条边（候选包 #2 上机实测）
        val pinned = sheet.substring(sheet.indexOf("footer = {"), sheet.indexOf("// 正文：视口高度由骨架给定"))
        assertTrue("开关在底部固定区", "Switch(checked = checked, onCheckedChange = onToggle)" in pinned)
        // 批己 J5：计数文案改走复数资源（英文 “Manage 1 app”）
        assertTrue("管理入口在底部固定区", "pluralStringResource(R.plurals.manage_open, userApps.size, userApps.size)" in pinned)
        assertFalse("整张面板不能再随内容量取高", "verticalScroll(rememberScrollState())" in sheet)
        assertFalse("正文不再用 weight 取高", "Modifier.weight(1f, fill = false)" in sheet)
        // 没有半高停泊位时（横屏）面板直接开到八成屏高：两个停泊位由 enabledValues 决定
        assertTrue("横屏不设半高停泊位", "enabledValues = if (landscape) setOf(SheetValue.Hidden, SheetValue.Expanded)" in text)
    }

    @Test
    fun `满底色应用图标内缩且不裁形`() {
        val body = funBody(kotlin("ui/Components.kt"), "AppIconImage")
        assertTrue("满底色图标必须在占位里内缩", "Modifier.fillMaxSize(FullBleedIconScale)" in body)
        assertFalse("保留品牌轮廓——不裁角", "clip(" in body)
    }

    @Test
    fun `目录用到的新文案中英都有且键一致`() {
        val zh = res("values")
        val en = res("values-en")
        fun keys(s: String): Set<String> =
            Regex("""<(string|plurals) name="([^"]+)"""").findAll(s).map { it.groupValues[2] }.toSet()
        assertEquals("中英文字符串键必须一一对应", keys(zh), keys(en))
        for (key in listOf(
            "sec_manage", "nav_sources_title", "nav_recovery_title", "nav_about_title",
            "lang_title", "lang_system", "lang_zh", "lang_en", "wm_title", "wm_panel_title",
            "row_title_value", "result_item_failed_a11y", "exec_audit_note", "wm_root_sub", "wm_audit_sub",
        )) {
            assertTrue("中文字符串缺 $key", "name=\"$key\"" in zh)
            assertTrue("英文字符串缺 $key", "name=\"$key\"" in en)
        }
    }

    @Test
    fun `查看全部明细的入口按数量分单复数`() {
        // 英文界面留证时读到 “View all 1 items”（2026-12-13，批乙）：一条明细也要用单数
        val zh = res("values")
        val en = res("values-en")
        assertTrue("中文不分单复数，文案不变", Regex("""<plurals name="result_view_all"><item quantity="other">查看全部 %1.d 项明细</item></plurals>""") in zh)
        assertTrue("英文单数", Regex("""<item quantity="one">View all %1.d item</item>""") in en)
        assertTrue("英文复数", Regex("""<item quantity="other">View all %1.d items</item>""") in en)
        for (f in listOf("ui/SdkManageScreen.kt", "ui/DetailScreen.kt")) {
            assertTrue("两处入口都走复数资源（$f）", "pluralStringResource(R.plurals.result_view_all," in kotlin(f))
        }
    }
}
