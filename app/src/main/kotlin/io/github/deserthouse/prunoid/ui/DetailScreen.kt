package io.github.deserthouse.prunoid.ui
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.deserthouse.prunoid.ui.operations.OperationKind
import io.github.deserthouse.prunoid.ui.operations.OperationOutcome
import io.github.deserthouse.prunoid.R
import io.github.deserthouse.prunoid.core.engine.DisableEngine
import io.github.deserthouse.prunoid.core.engine.Engine
import io.github.deserthouse.prunoid.core.rules.Safety
import io.github.deserthouse.prunoid.core.scanner.ScannedApp
import io.github.deserthouse.prunoid.core.scanner.SdkHit
import java.util.Date
import kotlinx.coroutines.delay

// ─────────────────────────── 详情屏 ───────────────────────────

@Composable
fun AppDetailScreen(app: ScannedApp, vm: AppViewModel, onBack: () -> Unit) {
    val snackbar = rememberSnackbar()
    var msg by remember { mutableStateOf<String?>(null) }
    // 批FF1（七审 AV06）：seq 参与 key——同文本连续两次操作各弹一次反馈（与 EE3 库页同机制）
    var msgSeq by remember { mutableStateOf(0) }
    var showApplyConfirm by remember { mutableStateOf(false) }
    var showRestoreConfirm by remember { mutableStateOf(false) }
    // 批E1：未识别勾选提升至屏级——有勾选时底部 SDK 操作栏让位（两套勾选不再并存误触）
    // 批E1/P0-2：未识别勾选集屏级持有，计数由组合直接派生
    // （旧实现 LaunchedEffect(map.size) 在取消勾选时 size 不变 → 计数闩死、底部栏永不恢复）
    val unmatchedSel = remember(app.packageName) { mutableStateMapOf<String, Boolean>() }
    val unmatchedSelCount = unmatchedSel.values.count { it }
    val st by vm.state.collectAsState()
    val pm = LocalContext.current.packageManager
    // 批J1：默认零预选——勾选完全由用户自主（2026-09-26 用户明令撤销 SAFE 预勾）
    // 批FF4（七审 AV05）：选择草稿跨配置重建保留（旋转/语言切换）；目的地退出即弃（返回不复活旧草稿）
    var selected by rememberSaveable(
        app.packageName,
        stateSaver = listSaver(save = { s: Set<String> -> s.toList() }, restore = { it.toSet() })
    ) { mutableStateOf(emptySet<String>()) }
    // 批FF-B1②（方案B S1）：选择草稿同步至 VM——绑定规则代次，规则刷新后提示重审
    val draft by vm.draft.collectAsState()
    val draftStale = draft?.let {
        it.packageName == app.packageName && it.ruleIds == selected && it.rulesGeneration != vm.rulesGeneration
    } == true
    LaunchedEffect(selected, st.engine) {
        vm.syncDraft(app.packageName, selected, st.engine)
    }
    // 分类筛选：null = 全部
    // 批P1#14：列表级 SDK 分类筛选传导进详情（用户"只关心广告"的意图不丢失；详情内可再改）
    // 批丙 C1：查询词、分类筛选与视图页签随页面重建保留（旋转、切换深色模式、切换语言后不必重筛）；
    // 离开详情页即弃，与勾选草稿同一规则。此前是普通 remember，转一下屏幕筛选就没了
    var catFilter by rememberSaveable(app.packageName) {
        mutableStateOf(st.filters.catSel.singleOrNull())
    }
    // SDK 档案卡弹层（Blocker/LibChecker 模式）：点卡片打开
    var sheetFor by remember { mutableStateOf<SdkHit?>(null) }
    var detailTab by rememberSaveable(app.packageName) { mutableStateOf(0) }   // 0=SDK 视图 1=组件视图
    // 批庚 G5：横屏紧凑的开关（头部、页签/工具条、底栏三处共用；竖屏一律走原布局）
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    var compTypeFilter by rememberSaveable(app.packageName) { mutableStateOf<String?>(null) }  // 组件视图类型过滤
    val appliedEntry = st.applied[app.packageName]
    // 安全分层：白名单命中（框架/核心）= 硬拦截；批X1（审查 R03）：其余系统预装包也一律硬拦
    // （真实包属性判定在引擎执行层 isBlockedTarget，此处 UI 同步收紧——"警告后可操作"路线废除）
    val framework = DisableEngine.isForbidden(app.packageName)
    val systemWarn = app.isSystem && !framework
    // 批丙 C2：底栏显示什么。常驻的只有系统只读横幅、结果卡与“只读/未授权”的原因提示；
    // 已选计数、引擎入口、应用按钮随勾选出现（正在执行时也留着：恢复操作期间勾选已清空，
    // 进度指示在应用按钮上）；“恢复”在本工具有记录时保留。都没有时整栏收起、不占高度
    val ops by vm.opCenter.operations.collectAsState()
    val lastOp = ops.lastOrNull { it.target == app.packageName }
    val hasRecord = appliedEntry != null
    val showApply = selected.isNotEmpty() || st.busy
    val noteRoot = !framework && !st.rootGranted
    val noteAudit = !framework && !systemWarn && !st.workMode.capabilities.disablePerApp
    val barShown = framework || systemWarn || unmatchedSelCount > 0 || lastOp != null || showApply || hasRecord
        || noteRoot || noteAudit
    // 批丙 C2：最近一次勾选的行。底栏因这次勾选长高时，这一行如果被新长出来的部分盖住，
    // 列表跟着滚一点，刚选的行始终留在视口里（滚到列表底部再勾选时尤其如此）；
    // 取消勾选后解除，之后的高度变化不再牵动列表
    var pinnedRuleId by remember(app.packageName) { mutableStateOf<String?>(null) }
    fun toggle(ruleId: String, on: Boolean) {
        selected = if (on) selected + ruleId else selected - ruleId
        pinnedRuleId = if (on) ruleId else null
    }

    val versionName = remember(app.packageName) {
        runCatching {
            pm.getPackageInfo(app.packageName, 0).versionName
        }.getOrNull()
    }.let { if (it.isNullOrBlank()) stringResource(R.string.no_version) else it }

    SnackbarEffect(snackbar, msg, msgSeq)

    // 分类筛选后的可见 SDK 与勾选摘要（批L3：加视图内搜索）
    var sdkQuery by rememberSaveable(app.packageName) { mutableStateOf("") }
    // 批丙 C1：工具条的展开状态也随页面重建保留——查询词已经保留了，工具条却在重建后收起的话，
    // 列表会被一个看不见的查询词筛着（2026-12-13 切深色时实测抓出）。提升到屏级声明，
    // 不跟着懒列表里的那一条目一起被回收
    var toolsOpen by rememberSaveable(app.packageName) { mutableStateOf(false) }
    val visibleSdks = remember(app.matchedSdks, catFilter, sdkQuery) {
        app.matchedSdks
            .let { l -> if (catFilter == null) l else l.filter { it.category == catFilter } }
            .filter { sdkQuery.isBlank() || it.name.contains(sdkQuery, true) }
    }
    val categories = remember(app.matchedSdks) {
        app.matchedSdks.map { it.category }.distinct()
    }
    // 批己 J4（外部审查 PR09）：筛选之外的已选——它们不在名单里，却会计入提交。此前的“全不选”只取消
    // 看得见的，筛选之外留着的勾选照样随提交生效，确认框只报总数。这里把它们数出来并给名单
    val visibleIds = remember(visibleSdks) { visibleSdks.map { it.ruleId }.toSet() }
    val hiddenSelected = remember(selected, visibleIds) { selected - visibleIds }
    val filterActive = catFilter != null || sdkQuery.isNotBlank()
    var showHiddenList by remember { mutableStateOf(false) }
    // 工具条收起时，名单可能正被看不见的条件筛着——在工具条上写明是哪个筛选
    val filterCat = catFilter
    val filterNote = when {
        filterCat != null && sdkQuery.isNotBlank() -> stringResource(R.string.tools_filter_both, categoryLabel(filterCat), sdkQuery)
        filterCat != null -> stringResource(R.string.tools_filter_cat, categoryLabel(filterCat))
        sdkQuery.isNotBlank() -> stringResource(R.string.tools_filter_query, sdkQuery)
        else -> ""
    }

    // 量化确认摘要（以当前勾选与引擎为准）。
    // 批BB RV-08：单份执行计划——底栏计数/确认框/引擎写入/记账同源；
    // IFW 剔除 provider/native，共享组件按身份去重
    val selHits = app.matchedSdks.filter { it.ruleId in selected }
    val selComponents = selHits.flatMap { it.matchedComponents }
    val effSelComponents = if (st.engine == Engine.IFW) {
        selHits.flatMap { h ->
            h.matchedComponents.filter { c ->
                val t = h.componentTypes[c] ?: ""
                t != "provider" && t != "native"
            }
        }.distinct()
    } else selComponents.distinct()
    // 批C2：按类别归纳影响（组合期预算字符串，供确认句引用）
    // 批FF3（七审 AV07）：按有效计划聚合（provider/native 剔除+共享组件去重后）——
    // 分类明细与主计数同源，不再混用原始命中数
    val effCategoryOf: Map<String, String> = buildMap {
        selHits.forEach { h -> h.matchedComponents.forEach { c -> putIfAbsent(c, h.category) } }
    }
    val selBreakdown = effSelComponents.groupBy { effCategoryOf[it] ?: "other" }
        .mapValues { (_, v) -> v.size }
        .entries.map { (c, n) -> categoryLabel(c) to n }
        .joinToString(" · ") { (label, n) -> "$label × $n" }
    val excludedRisky = app.matchedSdks.count {
        it.safety == Safety.RISKY && it.ruleId !in selected
    }
    // 批己 J4（外部审查 PR09）：所选里的风险项数——确认框先说它
    val selRisky = selHits.count { it.safety == Safety.RISKY }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(app.label.ifEmpty { app.packageName }) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
            )
        },
        bottomBar = {
            // 批T5：组件视图无选择控件，操作栏不显示（Apply 作用对象不明）
            // 批M2（F09）：导航栏避让——按钮/只读原因行此前贴入手势区
            //（ListScreen/SdkLibraryScreen 同款先例；app 为 edge-to-edge）
            // 批丙 C2：执行区随选择出现。常驻的只有系统只读横幅、结果卡和“只读/未授权”的原因提示；
            // 已选计数、引擎入口、应用按钮在有勾选（或正在执行）时才出现，“恢复”在本工具有记录时保留。
            // 没有任何可显示的内容时整栏收起、不占高度——此前底栏没勾选时也常驻，横屏下约占 148dp，
            // 首屏一条 SDK 行都放不下。整栏带纵向过渡；栏内的高度变化走尺寸过渡，应用按钮另有横向过渡
            if (detailTab == 0) Surface(tonalElevation = 2.dp) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = barShown,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    // 导航栏避让放在过渡内容里：跟着内容一起长出来，收起后不留一条空的色带
                    Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                        if (framework) {
                            // 框架/核心层：安全层硬拦截，永不可操作
                            Text(
                                stringResource(R.string.framework_banner),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        } else if (systemWarn) {
                            // 批X1（审查 R03）：系统预装包一律硬拦（原"警告后可操作"路线废除）；横幅复用共享组件
                            WarnBanner(stringResource(R.string.sys_block_banner), Modifier.fillMaxWidth(), horizontalPadding = 16.dp)
                        }
                        if (unmatchedSelCount > 0) {
                            // 批E1：未识别勾选进行中——SDK 操作栏让位，防误触另一套操作
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                Text(
                                    stringResource(R.string.unmatched_pending_hint),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        } else Column(Modifier.fillMaxWidth().animateContentSize(MotionTokens.fastSize)) {
                            // 批丙 C2：执行区随勾选出现或收起时，这一栏的高度变化走 150ms 的尺寸过渡（与结果卡同一个令牌）
                            // 批FF-B2（方案B S2）：结果卡——操作结果归属操作本身（AA7：离开不抹去、
                            // 失败项可持续查看、APPLY 可重试）；重试走同一 VM 提交路径（单一执行入口）
                            lastOp?.let { op ->
                                // 批U2（C05）+批X5（M19）：折叠态/明细底表声明唯一化于 let 顶层
                                //（展开头在 Column 内、明细底表触发在 let 层——两作用域共用一份状态；
                                //  原 Column 内重复声明遮蔽外层=底表永不触发的真重复，已删）
                                var resultOpen by remember { mutableStateOf(false) }
                                var showResultSheet by remember { mutableStateOf(false) }
                                val (color, icon) = when (op.outcome) {
                                    OperationOutcome.SUCCESS ->
                                        MaterialTheme.colorScheme.primary to Icons.Outlined.CheckCircle
                                    OperationOutcome.PARTIAL ->
                                        // 批I2（F6）：结果状态色独立——PARTIAL 改 secondary，不再复用 tertiary 数据强调色
                                        MaterialTheme.colorScheme.secondary to Icons.Outlined.WarningAmber
                                    OperationOutcome.FAILED ->
                                        MaterialTheme.colorScheme.error to Icons.Outlined.ErrorOutline
                                    OperationOutcome.UNVERIFIED ->
                                        MaterialTheme.colorScheme.onSurfaceVariant to Icons.Outlined.HelpOutline
                                }
                                Surface(
                                    color = if (op.outcome == OperationOutcome.FAILED) MaterialTheme.colorScheme.errorContainer
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                    // 批I2（F5）：FAILED 配对 onErrorContainer（M3 容器配对规范）
                                    contentColor = if (op.outcome == OperationOutcome.FAILED) MaterialTheme.colorScheme.onErrorContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    shape = MaterialTheme.shapes.extraSmall,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp)
                                        // 批I2（F7）：结果卡内容变化平滑过渡（M3E 状态呈现）
                                        .animateContentSize(MotionTokens.fastSize)
                                ) {
                                    Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                        // 批U2（C04/C05）：底栏高度预算——结果卡默认折叠为单行状态
                                        // （失败明细与重试收进展开区，固定区不再随失败数量无限增高）；
                                        // 逐项全量明细走共享 OpResultSheet（原 take(3) 截断）
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(MaterialTheme.shapes.small)
                                                .clickable { resultOpen = !resultOpen },
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = color)
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                // 批甲 A3：标题行文案统一出自 OperationText.kt（与明细底表同源）
                                                operationTitle(op),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = color,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Icon(
                                                Icons.Outlined.ExpandMore,
                                                contentDescription = null,
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .graphicsLayer { rotationZ = if (resultOpen) 180f else 0f }
                                            )
                                        }
                                        androidx.compose.animation.AnimatedVisibility(visible = resultOpen) {
                                            Column {
                                        val fails = op.items.filter { !it.ok }
                                        fails.take(3).forEach { f ->
                                            // 批V2（ME-03）：共享失败行构件（HH3 矢量图标方案收编为共享件）
                                            FailureItemRow(f)
                                        }
                                        // 批戊（E4 / 外部审查 PR05）：有失败就给全量明细入口——此前“超过三条”才出现，
                                        // 一到三条时折叠区显示的就是全部，但没法滚动着看、也没法单独核对某一条
                                        if (fails.isNotEmpty()) {
                                            // 批U2（C05）：截断改全量明细入口（共享 OpResultSheet）
                                            TextButton(onClick = { showResultSheet = true }) {
                                                Text(
                                                    pluralStringResource(R.plurals.result_view_all, fails.size, fails.size),
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            }
                                        }
                                        if (op.kind == OperationKind.APPLY && op.retryRuleIds.isNotEmpty()) {
                                            TextButton(
                                                // 重试=恢复当时的提交集并走确认框（单次确认裁决保持，参数可见）
                                                onClick = {
                                                    selected = op.retryRuleIds
                                                    showApplyConfirm = true
                                                },
                                                enabled = !st.busy && st.workMode.capabilities.disablePerApp && st.rootGranted
                                            ) { Text(stringResource(R.string.result_retry)) }
                                        }
                                            }
                                        }
                                    }
                                }
                                if (showResultSheet) {
                                    // 批U2（C05）：全量明细底表
                                    OpResultSheet(op = op) { showResultSheet = false }
                                }
                            }
                            // 批丙 C2：已选计数与引擎入口只在有勾选（或正在执行）时出现。这里用条件渲染，
                            // 长出来与收回去的高度变化交给外层栏的尺寸过渡。它和下面的“应用按钮行”、三条原因提示
                            // 是同级：零选择而本工具有记录、或处于只读/未授权状态时，下面几块必须还在。
                            //（2026-12-14 上机抓出过这里少一个收尾括号、把下面几块括了进去的缺陷：括号总数仍平衡、
                            // 编译照过，有勾选时都在、零选择时整组消失。守卫测试按括号深度盯着这一条）
                            if (showApply) {
                                Column {
                                    // 批AA7（M3E 评审 E11）：选择计数随勾选持续可见——滚动后仍知道选了什么；
                                    // M=当前引擎实际支持组件数（IFW 剔除 provider/native，与 Y2 记账口径同源）
                                    if (selected.isNotEmpty()) {
                                        Text(
                                            pluralStringResource(R.plurals.sel_count_sdks, selHits.size, selHits.size) + " · " +
                                                pluralStringResource(R.plurals.sel_count_comps, effSelComponents.size, effSelComponents.size),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp)
                                        )
                                        // 批己 J4（外部审查 PR09）：有一部分已选不在当前筛选的名单里——点名，点一下看名单
                                        if (hiddenSelected.isNotEmpty()) {
                                            Text(
                                                stringResource(R.string.hidden_selected_line, hiddenSelected.size),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.tertiary,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable { showHiddenList = true }
                                                    .padding(horizontal = 16.dp)
                                            )
                                        }
                                        // 批FF-B1②（方案B S1）：规则库刷新后草稿过期——提示重审，不自动改选
                                        if (draftStale) {
                                            Text(
                                                stringResource(R.string.draft_stale),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp)
                                            )
                                        }
                                    }
                                    // 批R1（V02）：引擎=提交计划区的低一级入口——当前引擎可见可改，
                                    // 机制说明随菜单按需展开（原列表内全宽段选已移除）
                                    var engineMenuOpen by remember { mutableStateOf(false) }
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            stringResource(R.string.engine_entry_label),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Box {
                                            TextButton(
                                                onClick = { engineMenuOpen = true },
                                                enabled = !st.busy,
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                            ) {
                                                Text(engineLabel(st.engine), style = MaterialTheme.typography.labelLarge)
                                                Icon(
                                                    Icons.Outlined.ExpandMore,
                                                    contentDescription = stringResource(R.string.cd_engine_select),
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                            DropdownMenu(expanded = engineMenuOpen, onDismissRequest = { engineMenuOpen = false }) {
                                                Engine.entries.forEach { e ->
                                                    DropdownMenuItem(
                                                        text = {
                                                            Column(Modifier.padding(vertical = 4.dp)) {
                                                                Text(engineLabel(e), style = MaterialTheme.typography.labelLarge)
                                                                Text(
                                                                    stringResource(if (e == Engine.IFW) R.string.ifw_desc else R.string.pm_desc),
                                                                    style = MaterialTheme.typography.bodySmall,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                                )
                                                            }
                                                        },
                                                        onClick = {
                                                            vm.selectEngine(e)
                                                            engineMenuOpen = false
                                                        },
                                                        enabled = !st.busy
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            // 批丙 C2：“恢复”在本工具有记录时一直在；应用按钮随勾选出现，
                            // 与“恢复”并排时各占一半。二者都没有时这一行不占高度
                            if (showApply || hasRecord) {
                                // 批丙 C2：“恢复”在本工具有记录时一直在；应用按钮随勾选出现，与“恢复”并排时各占一半。
                                // 批己 J5：并排放不下时文字会折行（360dp·1.3 倍字体下“应用所选 N 项”折成两行、
                                // 末行只剩“项”）——按实际量出的文字宽度决定并排还是上下各占一行，按钮文字一律不折
                                val applyLabel = if (selected.isNotEmpty()) stringResource(R.string.apply_selected, selected.size)
                                                 else stringResource(R.string.apply_rules)
                                val restoreLabel = stringResource(R.string.restore)
                                val textMeasurer = rememberTextMeasurer()
                                val labelStyle = MaterialTheme.typography.labelLarge
                                val applyTextPx = remember(applyLabel, labelStyle) {
                                    textMeasurer.measure(AnnotatedString(applyLabel), labelStyle).size.width
                                }
                                val restoreTextPx = remember(restoreLabel, labelStyle) {
                                    textMeasurer.measure(AnnotatedString(restoreLabel), labelStyle).size.width
                                }
                                // 批庚 G5：横屏下按钮行的上下留白减半（12→4dp），列表多出两行的高度
                                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (landscape) 4.dp else 12.dp)) {
                                    // 并排时“恢复”占一半，“应用所选”占一半再减 12dp 间隔。一枚按钮放得下 = 文字宽 +
                                    // 左右内边距 48dp（进行中再加 24dp 的进度圈）不超过它分到的那一半。
                                    // 只拿两枚的总宽去比整行宽度不够：每枚各自只有一半，2026-12-24 实测两枚的文字
                                    // 都被按钮边界截掉（“Apply select”“应用所选 1 ”）
                                    val padPx = with(LocalDensity.current) { 48.dp.roundToPx() }
                                    val busyPx = with(LocalDensity.current) { (if (st.busy) 24.dp else 0.dp).roundToPx() }
                                    val gapPx = with(LocalDensity.current) { 12.dp.roundToPx() }
                                    val half = constraints.maxWidth / 2
                                    val sideBySide = !hasRecord ||
                                        (applyTextPx + padPx + busyPx + gapPx <= half && restoreTextPx + padPx <= half)
                                    val applyButton: @Composable (Modifier) -> Unit = { m ->
                                        androidx.compose.animation.AnimatedVisibility(
                                            visible = showApply,
                                            enter = expandHorizontally() + fadeIn(),
                                            exit = shrinkHorizontally() + fadeOut()
                                        ) {
                                            // 横向展开默认从右缘长出：按钮贴着并排的“恢复”出现，“恢复”随之让出位置
                                            Box(m) {
                                                Button(
                                                    onClick = { showApplyConfirm = true },
                                                    enabled = !framework && !systemWarn && !st.busy && selected.isNotEmpty()
                                                        && effSelComponents.isNotEmpty()
                                                        && st.workMode.capabilities.disablePerApp && st.rootGranted,
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    if (st.busy) {
                                                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                                        Spacer(Modifier.width(8.dp))
                                                    }
                                                    Text(applyLabel, maxLines = 1, softWrap = false)
                                                }
                                            }
                                        }
                                    }
                                    val restoreButton: @Composable (Modifier) -> Unit = { m ->
                                        OutlinedButton(
                                            // 批D1：全量回滚补确认
                                            onClick = { showRestoreConfirm = true },
                                            enabled = !framework && !systemWarn && !st.busy
                                                && st.workMode.capabilities.disablePerApp && st.rootGranted,
                                            modifier = m
                                        ) { Text(restoreLabel, maxLines = 1, softWrap = false) }
                                    }
                                    if (sideBySide) {
                                        Row(Modifier.fillMaxWidth()) {
                                            applyButton(
                                                Modifier
                                                    .fillMaxWidth(if (hasRecord) 0.5f else 1f)
                                                    .padding(end = if (hasRecord) 12.dp else 0.dp)
                                            )
                                            if (hasRecord) restoreButton(Modifier.weight(1f))
                                        }
                                    } else {
                                        Column(Modifier.fillMaxWidth()) {
                                            applyButton(Modifier.fillMaxWidth())
                                            if (hasRecord) {
                                                Spacer(Modifier.height(8.dp))
                                                restoreButton(Modifier.fillMaxWidth())
                                            }
                                        }
                                    }
                                }
                            }
                            // 批R1（审计 B-1）：禁用态必须给原因——零反馈死按钮是走查最高优先缺陷
                            if (!framework && !st.rootGranted) {
                                Text(
                                    stringResource(R.string.apply_need_root),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                        .padding(bottom = 10.dp)
                                )
                            }
                            // 批FF3（七审 AV07）：已选但当前引擎无有效目标——说明原因，不邀请确认空操作
                            if (!framework && !systemWarn && selected.isNotEmpty() && effSelComponents.isEmpty()) {
                                Text(
                                    stringResource(R.string.apply_zero_targets, st.engine.name),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                        .padding(bottom = 10.dp)
                                )
                            }
                            // 批FF4（七审 U01）：只审计模式下禁用不可用的就地原因
                            if (!framework && !systemWarn && !st.workMode.capabilities.disablePerApp) {
                                Text(
                                    stringResource(R.string.apply_audit_only),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                        .padding(bottom = 10.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        var compQuery by rememberSaveable(app.packageName) { mutableStateOf("") }
        val compRows = remember(app, compTypeFilter, compQuery) {
            app.matchedSdks.flatMap { sdk ->
                sdk.matchedComponents.mapNotNull { cn ->
                    val t = sdk.componentTypes[cn]
                        ?: when {
                            cn.endsWith("Activity") -> "activity"
                            cn.endsWith("Service") -> "service"
                            cn.endsWith("Receiver") -> "receiver"
                            cn.endsWith("Provider") -> "provider"
                            else -> "other"
                        }
                    if (compTypeFilter != null && t != compTypeFilter) return@mapNotNull null
                    if (compQuery.isNotBlank() && !cn.contains(compQuery, true) && !sdk.name.contains(compQuery, true)) return@mapNotNull null
                    Triple(cn, t, sdk)
                }
            }.sortedBy { it.first }
        }
        val detailListState = rememberLazyListState()
        // 批丙 C2：底栏高度变了（执行区长出来或收回去）之后，刚勾选的那一行如果落到了视口之外，
        // 跟着滚回来。底栏的过渡是一帧一帧改变高度的，这里每一帧都查一次；只在这一行确实被遮住时
        // 才滚——屏幕中部的行勾选时列表不动。viewportEndOffset 就是列表组件的底边（含底部内边距）
        val barBottom = padding.calculateBottomPadding()
        val density = LocalDensity.current
        // 0.35.1（批丁 D4）：严重卡顿时底栏会一帧长出很多，刚勾选的行整行掉出视口，只看“可见项”就
        // 找不到它、也就不让位了（0.35.0 发版验证时录屏复现）。行还可见时记下它的下沿和当时的滚动
        // 位置；底栏高度再变而行已不可见时，滚动位置没变（用户没滚，只是视口变矮）才按记下的下沿让位。
        var lastSeen by remember(pinnedRuleId) {
            mutableStateOf<Triple<Int, Int, Int>?>(null)
        }
        LaunchedEffect(detailListState, pinnedRuleId) {
            snapshotFlow { detailListState.layoutInfo }.collect { info ->
                val id = pinnedRuleId ?: return@collect
                val first = info.visibleItemsInfo.firstOrNull() ?: return@collect
                val item = info.visibleItemsInfo.firstOrNull { it.key == id } ?: return@collect
                lastSeen = Triple(first.index, first.offset, item.offset + item.size)
            }
        }
        LaunchedEffect(barBottom, pinnedRuleId, selected) {
            val id = pinnedRuleId ?: return@LaunchedEffect
            if (id !in selected) return@LaunchedEffect
            val info = detailListState.layoutInfo
            val limit = info.viewportEndOffset - with(density) { 8.dp.roundToPx() }
            val bottom = info.visibleItemsInfo.firstOrNull { it.key == id }?.let { it.offset + it.size }
                ?: lastSeen
                    ?.takeIf { (fi, fo, _) ->
                        info.visibleItemsInfo.firstOrNull()?.let { it.index == fi && it.offset == fo } == true
                    }
                    ?.third
                ?: return@LaunchedEffect
            val overflow = bottom - limit
            if (overflow > 0) detailListState.scrollBy(overflow.toFloat())
        }
        // 批丙 C1：条目之间不再统一留 12dp——SDK 行要连成一张表，间距由各块自己给
        // 批丙 C2：底栏收起时列表自己避让导航栏（底栏在的时候由它避让）
        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        // 批庚 G5（横屏紧凑，用户 2027-01-02 看示意图后拍板）：横屏下头部与页签各收一行、页签并入
        // 工具条、底栏按钮行的上下留白减半——竖屏（约 914×411dp 的横屏此前头部三行加页签、工具条占去
        // 近六成屏高，列表只剩一条缝）布局不变
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            state = detailListState,
            contentPadding = PaddingValues(
                start = 16.dp, top = if (landscape) 2.dp else 16.dp, end = 16.dp,
                bottom = 16.dp + if (barShown) 0.dp else navBarBottom
            )
        ) {
            item(key = "header") {
                // 批R1（V02）：头部卡去重压缩——应用名归顶栏（原卡内 titleMedium 与顶栏重复）
                Box(Modifier.padding(bottom = if (landscape) 0.dp else 12.dp)) {
                    DetailHeaderCard(app, st, appliedEntry, pm, versionName) { sheetFor = it }
                }
            }
            // 批R1（V02）：引擎选择自列表主路径移除——原全宽段选与视图切换同排同强轮廓，
            // 策略与导航争夺同一级注意力；引擎降为底部提交计划区的低一级入口（见 bottomBar），
            // 机制说明随菜单按需展开（原单行折叠摘要一并移除）。
            // 分类筛选：按 category 过滤 + 批量勾选操作
            // 横屏的 SDK 视图：页签并入下面的工具条行，这里不再单独占一行
            if (!(landscape && detailTab == 0)) {
            item(key = "tabs") {
                DetailTabs(detailTab, { detailTab = it }, Modifier.fillMaxWidth().padding(bottom = 12.dp))
            }
            }
            if (detailTab == 0) {
                item(key = "tools") {
                    // 批N1（F01）：清单工具收合——搜索/分类/全选默认折为工具条（原三块占 ~500px，
                    // 360dp 首条 SDK 行被切出首屏）。零预选说明保持全文可见（验收：含义完整可读）。
                    // 批丙 C1：计数与零预选说明并成一行（原上下两行），放不下时自然折行
                    // （工具条的展开状态提升在屏级声明，见 toolsOpen）
                    Column(Modifier.padding(bottom = if (landscape) 0.dp else 4.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (landscape) {
                            DetailTabs(detailTab, { detailTab = it }, Modifier.weight(0.32f))
                            Spacer(Modifier.width(12.dp))
                        }
                        Row(
                            Modifier
                                .weight(1f)
                                .clip(MaterialTheme.shapes.small)
                                .clickable { toolsOpen = !toolsOpen }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.FilterList,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(8.dp))
                            val noteColor = MaterialTheme.colorScheme.onSurfaceVariant
                            val noteSize = MaterialTheme.typography.labelSmall
                            Text(
                                buildAnnotatedString {
                                    append(pluralStringResource(R.plurals.showing_sdks, visibleSdks.size, visibleSdks.size))
                                    // 批己 J4（外部审查 PR09）：收起时写明生效中的筛选；筛选之外的已选给出数字，点一下看名单
                                    if (!toolsOpen && filterNote.isNotEmpty()) {
                                        append(" · ")
                                        append(filterNote)
                                    }
                                    append(" · ")
                                    withStyle(SpanStyle(color = noteColor, fontSize = noteSize.fontSize)) {
                                        append(stringResource(R.string.precheck_note))
                                    }
                                    if (hiddenSelected.isNotEmpty()) {
                                        append(" · ")
                                        append(hiddenSelectedLink(hiddenSelected.size) { showHiddenList = true })
                                    }
                                },
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                Icons.Outlined.ExpandMore,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(16.dp)
                                    .graphicsLayer { rotationZ = if (toolsOpen) 180f else 0f }
                            )
                        }
                        }  // 横屏：页签 + 工具条同一行（竖屏只有工具条，占满整行）
                        androidx.compose.animation.AnimatedVisibility(visible = toolsOpen) {
                            Column {
                                Spacer(Modifier.height(8.dp))
                                SearchField(
                                    value = sdkQuery,
                                    onValueChange = { sdkQuery = it },
                                    placeholder = { Text(stringResource(R.string.search_sdk_in_app)) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = catFilter == null,
                                        onClick = { catFilter = null },
                                        label = { Text(stringResource(R.string.filter_all)) }
                                    )
                                    categories.forEach { c ->
                                        FilterChip(
                                            selected = catFilter == c,
                                            onClick = { catFilter = if (catFilter == c) null else c },
                                            label = { Text(categoryLabel(c)) }
                                        )
                                    }
                                }
                                // 批己 J4（外部审查 PR09）：三个动作把话说全。原来的“全不选”只取消看得见的，筛选之外
                                // 留着的勾选照样随提交生效；现在它是“取消筛选内的勾选”，另给“清空全部勾选”。
                                // 窄屏一行放不下时整体换行，按钮文字不折
                                FlowRow(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    TextButton(
                                        onClick = { selected = selected + visibleIds },
                                        enabled = visibleSdks.isNotEmpty() && !st.busy
                                    ) { Text(stringResource(R.string.select_all_filtered), maxLines = 1) }
                                    TextButton(
                                        onClick = { selected = selected - visibleIds },
                                        enabled = visibleSdks.any { it.ruleId in selected } && !st.busy
                                    ) { Text(stringResource(R.string.select_none), maxLines = 1) }
                                    TextButton(
                                        onClick = { selected = emptySet() },
                                        enabled = selected.isNotEmpty() && !st.busy
                                    ) { Text(stringResource(R.string.select_clear_all), maxLines = 1) }
                                }
                            }
                        }
                    }
                }
            }
            if (detailTab == 1) {
                item(key = "comp-filter") {
                    // 组件视图类型过滤
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 8.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = compTypeFilter == null,
                            onClick = { compTypeFilter = null },
                            label = { Text(stringResource(R.string.type_all)) }
                        )
                        listOf("activity" to stringResource(R.string.type_activity), "service" to stringResource(R.string.type_service), "receiver" to stringResource(R.string.type_receiver), "provider" to stringResource(R.string.type_provider)).forEach { (t, l) ->
                            val has = app.matchedSdks.any { sdk ->
                                sdk.matchedComponents.any { cn -> (sdk.componentTypes[cn] ?: "") == t }
                            }
                            if (has) FilterChip(
                                selected = compTypeFilter == t,
                                onClick = { compTypeFilter = if (compTypeFilter == t) null else t },
                                label = { Text(l) }
                            )
                        }
                    }
                }
                item(key = "comp-search") {
                    // 批L3：组件视图搜索（批Q4 统一组件）
                    SearchField(
                        value = compQuery,
                        onValueChange = { compQuery = it },
                        placeholder = { Text(stringResource(R.string.search_comp_hint)) },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                    )
                }
                // 批HH3（S8）：组件视图空态——过滤致空给就地恢复动作（空态统一，D06/U02 模式）
                if (compRows.isEmpty()) {
                    item(key = "comp-empty") {
                        Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    stringResource(R.string.comp_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (compQuery.isNotBlank() || compTypeFilter != null) {
                                    Spacer(Modifier.height(8.dp))
                                    TextButton(onClick = {
                                        compQuery = ""
                                        compTypeFilter = null
                                    }) { Text(stringResource(R.string.empty_clear)) }
                                }
                            }
                        }
                    }
                } else {
                items(compRows, key = { it.first + it.third.ruleId }) { (cn, t, sdk) ->
                    ListItem(
                        headlineContent = {
                            Text(cn.substringAfterLast('.'), style = MaterialTheme.typography.bodyMedium)
                        },
                        // 批丙 C1：条目间不再统一留 12dp，组件行自己留（SDK 行才连成一张表）
                        modifier = Modifier.padding(bottom = 12.dp),
                        supportingContent = {
                            Text(
                                cn,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingContent = {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    typeLabel(t),
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        },
                        trailingContent = {
                            SdkMonogram(sdk.ruleId, sdk.name)
                        }
                    )
                }
                } // 批HH3（S8）：else compRows 非空分支闭合
            }
            // 批己 J4（外部审查 PR09）：SDK 视图被筛空时说清原因并给出口——此前名单直接空着，只剩工具条上的数字
            if (detailTab == 0 && visibleSdks.isEmpty() && filterActive) {
                item(key = "sdk-empty") {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            stringResource(R.string.sdk_empty_filtered),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = { catFilter = null; sdkQuery = "" }) { Text(stringResource(R.string.empty_clear)) }
                    }
                }
            }
            if (detailTab == 0) itemsIndexed(visibleSdks, key = { _, it -> it.ruleId }) { index, hit ->
                val checked = hit.ruleId in selected
                // 批丙 C1（0.35.0）：SDK 行由独立灰卡改连续列表（12-11 视觉打磨报告的详情行稿）——
                // 普通行之间用分隔线，整行色面只给已选。行距实测从 93dp（81dp 的卡 + 12dp 间隔）收到 68dp
                //（头像 32dp + 徽标行 24dp + 上下各 6dp；勾选框 48dp 的触区仍在行内）：常规屏首屏
                // 放得下 6 条完整的 SDK 行（原 4 条），360dp·1.3 倍字体·深色下 4 条（原 2 条）。
                // 行高不随选中变化（只换背景）：勾选与取消时，同一行的视口位置不跳。
                // 批丙 C2 之后有一处例外：底栏随勾选长高时，贴着屏幕底部的行会被带着往上滚一点，
                // 好留在视口里（见 pinnedRuleId）；其余的行不动。
                // 最后一行下面不画线（列表末尾不留悬空的分隔线）。
                val nextChecked = visibleSdks.getOrNull(index + 1)?.ruleId in selected
                val lastRow = index == visibleSdks.lastIndex
                Box(Modifier.fillMaxWidth().animateItem()) {
                    // 批AA2（M3E 评审 E02 方案一）：整行点击=选择（常用动作优先），行尾独立图标进
                    // SDK 档案（原 ExpandMore 暗示原地展开而实为模态档案，图标语义一并修正）；
                    // 选中态 tonal 容器持续可见——滚动中可辨认已选集合；风险徽标保持语义色不参与选择反馈
                    Row(
                        // 批EE2（六审 B02）：busy 期锁选择面——执行中改选不再进入会被成功回调误清的草稿
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (checked) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
                            )
                            .clickable(enabled = !st.busy) { toggle(hit.ruleId, !checked) }
                            .padding(start = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 批FF4（七审 AV08）：窄宽度（<380dp）两层布局——名称+Info 上层、分类/风险下层；
                        // 对象身份优先可读，分类不再拆孤字；选择触达仍覆盖整行（整行点击不变）
                        val liveSet = st.liveDisabled[app.packageName]
                        val disN = liveSet?.count { c ->
                            hit.matchedComponents.any { it == c || (app.packageName + "/" + it) == c }
                        } ?: 0
                        val metaText = if (disN > 0) categoryLabel(hit.category) + " · " + stringResource(R.string.disabled_count, disN)
                            else categoryLabel(hit.category)
                        val metaColor = if (disN > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                        // 批R1（V03）：SDK 行统一两层合同——首行=名称+Info（身份优先），次行=类别·现场状态+安全
                        // 徽标（风险语义与元数据分离）。原 <380dp 分支造成 411dp 单行拥挤与 360dp 行高跳变
                        // 两套阅读节奏；全宽度同构后触区不变（整行选择+Info 独立）。
                        // 批U4（C08）：共享文本轨道——名称与元数据同一 weight 文本列（原第二层
                        // 硬编码 start50 形成双轨道）；Checkbox/Info 固定前后列，整行选择语义不变
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { on -> if (!st.busy) toggle(hit.ruleId, on) },
                            enabled = !st.busy
                        )
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                SdkMonogram(hit.ruleId, hit.name, Modifier.padding(end = 8.dp), vm.ruleInfo(hit.ruleId)?.iconUrl)
                                Text(
                                    hit.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(Modifier.padding(start = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    metaText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = metaColor,
                                    modifier = Modifier.weight(1f)
                                )
                                SafetyBadge(hit.safety)
                            }
                        }
                        IconButton(onClick = { sheetFor = hit }) {
                            Icon(
                                Icons.Outlined.Info,
                                contentDescription = stringResource(R.string.cd_open_sheet),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (!checked && !nextChecked && !lastRow) {
                        HorizontalDivider(
                            Modifier.fillMaxWidth().align(Alignment.BottomStart),
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                    }
                }
            }
            // 未识别组件（LibChecker "Unmarked library" 语义）：只读展示，供人审与规则仓 PR
            if (detailTab == 0 && app.unmatched.isNotEmpty()) {
                item(key = "unmatched") {
                    Box(Modifier.padding(top = 12.dp)) {
                        UnmatchedCard(app, unmatchedSel, detailListState, vm) { msg = it; msgSeq++ }
                    }
                }
            }
        }
    }

    if (showRestoreConfirm) {
        AlertDialog(
            onDismissRequest = { showRestoreConfirm = false },
            title = { Text(stringResource(R.string.restore)) },
            text = { Text(stringResource(R.string.restore_app_confirm)) },
            confirmButton = {
                // 批J2：单次确认（用户明令拆除倒计时）
                TextButton(
                    onClick = {
                        showRestoreConfirm = false
                        vm.restoreApp(app) { msg = it; msgSeq++ }
                    }
                ) { Text(stringResource(R.string.restore), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showRestoreConfirm = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    sheetFor?.let { hit ->
        SdkArchiveSheet(
            hit = hit,
            app = app,
            vm = vm,
            appliedEntry = appliedEntry,
            checked = hit.ruleId in selected,
            onToggle = { on -> toggle(hit.ruleId, on) },
            onDismiss = { sheetFor = null }
        )
    }

    if (showApplyConfirm) {
        AlertDialog(
            onDismissRequest = { showApplyConfirm = false },
            title = {
                // 批P5：M3 对话框标题左对齐（judge ⑬）；批X1：systemWarn 分支移除（系统包已被硬拦到不了这里）
                Text(
                    stringResource(R.string.apply_rules),
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Start
                )
            },
            text = {
                Column {
                    // 批己 J4（外部审查 PR09）：先说所选里的风险项，再说将禁用什么；没勾选的风险项退到最后
                    if (selRisky > 0) {
                        Text(
                            stringResource(R.string.confirm_selected_risky, selRisky, selHits.size),
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        stringResource(R.string.confirm_line, selHits.size, effSelComponents.size) +
                            stringResource(R.string.engine_line, st.engine.name)
                    )
                    if (selBreakdown.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            selBreakdown,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (excludedRisky > 0) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            pluralStringResource(R.plurals.excluded_line, excludedRisky, excludedRisky),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                // 批J2：单次确认（用户明令拆除倒计时）
                TextButton(
                    onClick = {
                        showApplyConfirm = false
                        // 批X2（审查 PN-06）：成功才清空选择——失败保留重试入口
                        // 批EE2（六审 B02）：只从当前选择移除本次提交集——busy 窗口内新增的勾选保留
                        val committed = selected
                        vm.applyRules(app, committed) { ok, m ->
                            msg = m
                            msgSeq++
                            if (ok) selected = selected - committed
                        }
                    }
                ) { Text(stringResource(R.string.apply), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showApplyConfirm = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    // 批己 J4（外部审查 PR09）：筛选之外的已选名单——点工具条或底栏上的数字打开。在这里可以一次清空全部勾选
    if (showHiddenList) {
        AlertDialog(
            onDismissRequest = { showHiddenList = false },
            title = { Text(stringResource(R.string.hidden_selected_title, hiddenSelected.size)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        stringResource(R.string.hidden_selected_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    app.matchedSdks.filter { it.ruleId in hiddenSelected }.forEach { h ->
                        Text(h.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            categoryLabel(h.category),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selected = emptySet(); showHiddenList = false }) {
                    Text(stringResource(R.string.select_clear_all), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showHiddenList = false }) { Text(stringResource(R.string.close)) }
            }
        )
    }
}

/** 批己 J4（外部审查 PR09）：工具条里“筛选外已选 N”这个可点的片段 */
@Composable
private fun hiddenSelectedLink(n: Int, onClick: () -> Unit): AnnotatedString {
    // 主题色只能在组合期取（buildAnnotatedString 的 lambda 不是组合作用域）
    val linkColor = MaterialTheme.colorScheme.primary
    return buildAnnotatedString {
        withLink(
            LinkAnnotation.Clickable(
                tag = "hidden-selected",
                styles = TextLinkStyles(style = SpanStyle(color = linkColor, fontWeight = FontWeight.Medium)),
                linkInteractionListener = { onClick() },
            )
        ) { append(stringResource(R.string.hidden_selected_n, n)) }
    }
}

@Composable
private fun DetailHeaderCard(
    app: ScannedApp,
    st: AppUiState,
    appliedEntry: io.github.deserthouse.prunoid.core.engine.AppliedRulesStore.AppliedEntry?,
    pm: android.content.pm.PackageManager,
    versionName: String,
    onOpenSheet: (SdkHit) -> Unit
) {
    // 批AA1（M3E 评审 E01）：技术元数据（Target/Min/体积/时间/快捷头像）折叠——
    // 首屏让位给"对象+识别范围+当前状态"，选择任务优先
    // 批丙：展开状态随页面重建保留（切深色、切宽度后不收回）
    var techOpen by rememberSaveable(app.packageName) { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        // 批R1（V02）：头部卡去重压缩——应用名归顶栏（原卡内 titleMedium 与顶栏重复），
        // 图标 52→40dp、内边距 16→12dp；保留两项有标签事实（现场禁用/本工具管理）
        // 与技术详情折叠，首屏高度让位 SDK 工作区。
        // 批丙 C1（0.35.0）：头部并为一行——图标、包名、“vX · N 个 SDK”，技术详情的开关挪到行尾；
        // 两项事实并成一段，有才占高度；已识别组件数挪进技术详情。此前连事实行与技术详情行
        // 约占 150dp，常规屏首屏只放得下 4 条完整的 SDK 行。
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val icon = st.icons[app.packageName]
                AppIconImage(icon, Modifier.size(40.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        app.packageName,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        pluralStringResource(
                            R.plurals.detail_summary, app.matchedSdks.size, versionName, app.matchedSdks.size
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    // 批AA1：Target/Min/体积/安装时间折叠进"技术详情"（首屏让位选择任务）
                }
                // 技术详情的开关在行尾；批CC（R5）：箭头随展开旋转——展开方向可读
                IconButton(onClick = { techOpen = !techOpen }) {
                    Icon(
                        Icons.Outlined.ExpandMore,
                        contentDescription = stringResource(R.string.detail_tech),
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer { rotationZ = if (techOpen) 180f else 0f }
                    )
                }
            }
            // 批N1（F01）：安全分布图例移入技术详情折叠区——360dp 首屏让位 SDK 行
            //（等级信息仍逐行有 SafetyBadge，不以色代义不丢失）
            // 批AA1：已检出 SDK 快捷条折叠进技术详情（与下方列表功能重复，档案入口由
            // 选择行行尾图标承担）
            // 批G：现场口径独立于 applied 记账显示（IFW+pm 两处，来源不限本应用）
            val liveN = st.liveDisabled[app.packageName]?.size ?: -1
            // 批庚 G5（横屏紧凑，用户 2027-01-02 看示意图后拍板）：横屏下头部只留一行——现场/记账
            // 这一行收进技术详情的展开区（竖屏不变）
            val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
            if (!landscape && (liveN >= 0 || appliedEntry != null)) {
                LiveLine(liveN, appliedEntry, Modifier.fillMaxWidth().padding(top = 2.dp))
            }
            if (techOpen) {
                Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    if (landscape && (liveN >= 0 || appliedEntry != null)) {
                        LiveLine(liveN, appliedEntry, Modifier.fillMaxWidth())
                    }
                    Text(
                        pluralStringResource(
                            R.plurals.detail_component_count, app.matchedSdks.sumOf { it.matchedComponents.size },
                            app.matchedSdks.sumOf { it.matchedComponents.size },
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // 批N1（F01）：安全分布图例（自首屏移入——数字+文字图例不靠猜色）
                    if (app.matchedSdks.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Safety.entries.forEach { s ->
                                val n = app.matchedSdks.count { it.safety == s }
                                if (n > 0) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            Modifier
                                                .size(8.dp)
                                                .background(safetyColors(s, isDark()).container, RoundedCornerShape(50))
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Text(
                                            "$n " + safetyLabel(s),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    val appInfo = remember(app.packageName) {
                        runCatching { pm.getApplicationInfo(app.packageName, 0) }.getOrNull()
                    }
                    val apkSizeMb = remember(app.packageName) {
                        appInfo?.sourceDir?.let {
                            runCatching { java.io.File(it).length() / 1048576 }.getOrNull()
                        }
                    }
                    Text(
                        buildString {
                            append("Target ${appInfo?.targetSdkVersion ?: "?"} · Min ${appInfo?.minSdkVersion ?: "?"}")
                            if (apkSizeMb != null) append(" · ${apkSizeMb} MB")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (app.lastUpdateTime > 0L) {
                        val fmt = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT) }
                        Text(
                            buildString {
                                append(stringResource(R.string.installed_at, fmt.format(java.util.Date(app.firstInstallTime))))
                                if (app.lastUpdateTime != app.firstInstallTime) {
                                    append(" · ")
                                    append(stringResource(R.string.updated_at, fmt.format(java.util.Date(app.lastUpdateTime))))
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    // 已检出 SDK 快捷条（点头像直达档案卡）
                    if (app.matchedSdks.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            app.matchedSdks.take(10).forEach { hit ->
                                // 批F2/PD2：48dp 最小触达 + clip(CircleShape) 修圆头像方波纹
                                SdkMonogram(
                                    hit.ruleId, hit.name,
                                    Modifier
                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                        .clickable { onOpenSheet(hit) }
                                        .padding(8.dp)
                                )
                            }
                            val rest = app.matchedSdks.size - 10
                            if (rest > 0) {
                                Text(
                                    "+$rest",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

}

/** 头部卡里的现场/记账一行（批庚 G5：抽出来，竖屏常驻在头部行下、横屏只在技术详情展开时出现） */
@Composable
private fun LiveLine(
    liveN: Int,
    appliedEntry: io.github.deserthouse.prunoid.core.engine.AppliedRulesStore.AppliedEntry?,
    modifier: Modifier = Modifier
) {
    Text(
        buildAnnotatedString {
            if (liveN >= 0) {
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.tertiary)) {
                    append(stringResource(R.string.live_line, liveN))
                }
            }
            appliedEntry?.let { e ->
                if (liveN >= 0) append(" · ")
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) {
                    append(
                        pluralStringResource(R.plurals.applied_line, e.components.size, e.components.size, e.engine) +
                            if (e.at > 0) " · ${fmtTime(e.at)}" else ""
                    )
                }
            }
        },
        style = MaterialTheme.typography.labelSmall,
        modifier = modifier
    )
}

/** SDK / 组件两个页签（批庚 G5：抽出来，竖屏单独一行、横屏并入工具条同一行） */
@Composable
private fun DetailTabs(tab: Int, onTab: (Int) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier) {
        SegmentedButton(
            selected = tab == 0,
            onClick = { onTab(0) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
        // 批己 J5：页签标签一律单行——英文 “Components view” 在 360dp·1.3 倍字体下折成两行，
        // 两个页签高度不齐（英文标签同时改短，见 view_components）
        ) { Text(stringResource(R.string.view_sdk), maxLines = 1, softWrap = false) }
        SegmentedButton(
            selected = tab == 1,
            onClick = { onTab(1) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
        ) { Text(stringResource(R.string.view_components), maxLines = 1, softWrap = false) }
    }
}

/** 未识别组件卡（批G2b 自 AppDetailScreen 抽出）：展开滚动定位/卡内搜索/疑似筛选/
 *  勾选批量禁用（error 语义色）/组件清单分享。勾选集屏级持有（底部栏让位逻辑共用）。 */
@Composable
private fun UnmatchedCard(
    app: ScannedApp,
    unmatchedSel: SnapshotStateMap<String, Boolean>,
    detailListState: androidx.compose.foundation.lazy.LazyListState,
    vm: AppViewModel,
    onMessage: (String) -> Unit
) {
                    var unmatchedOpen by remember { mutableStateOf(false) }
                    // 批R2（审计 P-3）：批量禁用未识别组件与 Apply 同级风险，补单次确认
                    var confirmUnmatched by remember { mutableStateOf(false) }
                    // 批X4（审查 PN-20）：能力/忙碌门控所需状态
                    val unmatchedState by vm.state.collectAsState()
                    // 展开时卡体常整体落在视口折叠线下（卡顶近屏底），用户只见卡头+分隔线、
                    // 展开体看似"没渲染"——若卡顶已在视口下半区，把卡顶滚动到视口顶。
                    LaunchedEffect(unmatchedOpen) {
                        if (!unmatchedOpen) return@LaunchedEffect
                        val info = detailListState.layoutInfo.visibleItemsInfo
                            .firstOrNull { it.key == "unmatched" } ?: return@LaunchedEffect
                        val viewport = detailListState.layoutInfo.viewportEndOffset -
                            detailListState.layoutInfo.viewportStartOffset
                        if (info.offset > viewport * 0.35f) {
                            // 等展开尺寸动画收敛再滚：目标项生长中时 animateScrollToItem 会被打断而中途停（实测 42ms 即返回）
                            var last = -1
                            var guard = 0
                            while (guard++ < 20) {
                                val h = detailListState.layoutInfo.visibleItemsInfo
                                    .firstOrNull { it.key == "unmatched" }?.size ?: break
                                if (h == last) break
                                last = h
                                delay(50)
                            }
                            detailListState.animateScrollToItem(info.index)
                            // 断言落点：动画若再被打断则瞬时校正到卡顶
                            val after = detailListState.layoutInfo.visibleItemsInfo
                                .firstOrNull { it.key == "unmatched" }
                            if (after != null && after.offset > 2) {
                                detailListState.scrollToItem(info.index)
                            }
                        }
                    }
                    // 动效对齐 Blocker 克制区间（tween 100~200ms，FastOutSlowIn）
                    val rot by animateFloatAsState(
                        targetValue = if (unmatchedOpen) 180f else 0f,
                        animationSpec = MotionTokens.fastFloat,
                        label = "unmatchedArrow"
                    )
                    val total = app.unmatchedTotalComponents
                    val groupsTruncated = app.unmatchedTotalGroups > app.unmatched.size
                    Card(
                        onClick = { unmatchedOpen = !unmatchedOpen },
                        Modifier
                            .fillMaxWidth()
                            .animateContentSize(MotionTokens.fastSize)
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(R.string.unmatched_total, total), style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        stringResource(R.string.unmatched_desc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    // P1⑨：unmatched 只带前 20 组，组数超限时明示口径防"少报"误读
                                    if (groupsTruncated) {
                                        Text(
                                            pluralStringResource(R.plurals.unmatched_truncated, app.unmatchedTotalGroups, app.unmatched.size, app.unmatchedTotalGroups),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                }
                                // 批E2：勾选后卡头就近禁用（免滚 20 行找按钮）
                                val selN = unmatchedSel.count { it.value }
                                val unmatchedBusy = unmatchedState.busy
                                val unmatchedAllowed = unmatchedState.rootGranted && unmatchedState.workMode.capabilities.disablePerApp && !unmatchedBusy
                                if (unmatchedOpen && selN > 0) {
                                    // 批N2①：批量禁用属危险操作，用 error 语义色
                                    Button(
                                        onClick = { confirmUnmatched = true },
                                        enabled = unmatchedAllowed,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                                        ),
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                    ) {
                                        Text(stringResource(R.string.disable_selected_n, selN), style = MaterialTheme.typography.labelSmall)
                                    }
                                    Spacer(Modifier.width(6.dp))
                                }
                                Icon(
                                    Icons.Outlined.ExpandMore,
                                    contentDescription = if (unmatchedOpen) stringResource(R.string.collapse) else stringResource(R.string.expand),
                                    modifier = Modifier
                                        .padding(start = 6.dp)
                                        .rotate(rot)
                                )
                            }
                            if (unmatchedOpen) {
                                Spacer(Modifier.height(8.dp))
                                HorizontalDivider()
                                Spacer(Modifier.height(8.dp))
                                // 批L4：搜索 + 疑似筛选 + 可勾选禁用（默认全不选——未验证组件人拍板）
                                var unmatchedQuery by remember { mutableStateOf("") }
                                var suspiciousOnly by remember { mutableStateOf(false) }
                                val visibleGroups = app.unmatched.filter { g ->
                                    (unmatchedQuery.isBlank() || g.prefix.contains(unmatchedQuery, true)) &&
                                        (!suspiciousOnly || g.suspicious)
                                }
                                SearchField(
                                    value = unmatchedQuery,
                                    onValueChange = { unmatchedQuery = it },
                                    placeholder = { Text(stringResource(R.string.search_prefix_hint)) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = suspiciousOnly,
                                        onClick = { suspiciousOnly = !suspiciousOnly },
                                        label = { Text(stringResource(R.string.suspicious)) }
                                    )
                                }
                                visibleGroups.forEach { g ->
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = unmatchedSel[g.prefix] == true,
                                            onCheckedChange = { unmatchedSel[g.prefix] = it }
                                        )
                                        Text(
                                            g.prefix,
                                            fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (g.suspicious) {
                                                Surface(
                                                    color = safetyColors(Safety.CAUTION, isDark()).container,
                                                    contentColor = safetyColors(Safety.CAUTION, isDark()).onContainer,
                                                    shape = RoundedCornerShape(50)
                                                ) {
                                                Text(
                                                    stringResource(R.string.suspicious),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            // 批N2②：改全词（Activity×3），用屏级 lookup 表避免 lambda 内调 composable
                                            buildString {
                                                g.componentTypes.values.groupingBy { it }.eachCount()
                                                    .entries.sortedByDescending { it.value }
                                                    .forEachIndexed { idx, (t, n) ->
                                                        if (idx > 0) append(" ")
                                                        append(tagText(t))
                                                        append("×")
                                                        append(n)
                                                    }
                                                append(" · ")
                                                append(g.count)
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            // 批U（审查U-3）：前缀省略号顶满 weight(1f) 时与行尾标签零间距，加固定间隙
                                            modifier = Modifier.padding(start = 6.dp)
                                        )
                                    }
                                }
                                // 批E2：禁用操作已就近移至卡头（勾选即可见）
                                // 批O：组件清单分享（系统分享器出 JSON，零上传零 token）
                                val ctxShare = androidx.compose.ui.platform.LocalContext.current
                                OutlinedButton(
                                    onClick = {
                                        val json = vm.exportComponentReport(app.packageName)
                                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                            type = "application/json"
                                            putExtra(android.content.Intent.EXTRA_TEXT, json)
                                            putExtra(android.content.Intent.EXTRA_SUBJECT, "Prunoid component report: " + app.label)
                                        }
                                        runCatching {
                                            ctxShare.startActivity(android.content.Intent.createChooser(send, null))
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                                ) {
                                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.share_report))
                                }
                            }
                        }
                    }
                    if (confirmUnmatched) {
                        val selGroups = app.unmatched.filter { unmatchedSel[it.prefix] == true }
                        val selCompN = selGroups.flatMap { g -> g.componentTypes.values }.size
                        AlertDialog(
                            onDismissRequest = { confirmUnmatched = false },
                            title = { Text(stringResource(R.string.disable_selected_n, selGroups.size)) },
                            text = {
                                Text(
                                    stringResource(
                                        R.string.unmatched_confirm_body,
                                        selGroups.size, selCompN, app.label.ifEmpty { app.packageName }
                                    )
                                )
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        confirmUnmatched = false
                                        val byType = selGroups.flatMap { g ->
                                            g.componentTypes.entries.map { (cn, t) -> t to cn }
                                        }.groupBy({ it.first }, { it.second })
                                        // 批X2（审查 PN-06）：失败保留选择重试
                                        vm.disableUnmatched(app.packageName, byType) { ok, m ->
                                            onMessage(m)
                                            if (ok) unmatchedSel.clear()
                                        }
                                    }
                                ) { Text(stringResource(R.string.risk_continue), color = MaterialTheme.colorScheme.error) }
                            },
                            dismissButton = { TextButton(onClick = { confirmUnmatched = false }) { Text(stringResource(R.string.cancel)) } }
                        )
                    }
}
