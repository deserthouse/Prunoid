package io.github.deserthouse.prunoid.ui

import io.github.deserthouse.prunoid.BuildConfig

import kotlinx.coroutines.launch

import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.deserthouse.prunoid.R
import io.github.deserthouse.prunoid.core.engine.DisableEngine
import io.github.deserthouse.prunoid.core.engine.Engine
import io.github.deserthouse.prunoid.core.rules.Safety
import io.github.deserthouse.prunoid.core.scanner.ScannedApp

/** 列表排序模式（E1 查找力批） */
enum class AppSort(val labelRes: Int) {
    DEFAULT(R.string.sort_default),
    SDK_DESC(R.string.sort_sdk_desc),
    COMPONENT_DESC(R.string.sort_comp_desc),
    RECENT(R.string.sort_recent),
    NAME(R.string.sort_name)
}
// ─────────────────────────── 列表屏 ───────────────────────────

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun AppListScreen(
    vm: AppViewModel,
    // 批FF4（七审 AV05）：查询/排序状态提升至根路由层（Crossfade 分支销毁不丢）
    queryState: MutableState<String>,
    onQueryChange: (String) -> Unit,
    sortNameState: MutableState<String>,
    onSortNameChange: (String) -> Unit,
    onOpen: (ScannedApp) -> Unit,
    onOpenSettings: () -> Unit,
    listStateState: androidx.compose.foundation.lazy.LazyListState,
    onOpenLibrary: () -> Unit
) {
    val st by vm.state.collectAsState()
    val dark = isDark()
    val snackbar = rememberSnackbar()
    var subMsg by remember { mutableStateOf<String?>(null) }
    // 批FF4（七审 AV05）：查询跨配置重建保留（旋转）；筛选族本就在 VM 会话态（批T8）
    var query by queryState
    // 批乙 B4：标题旁的订阅状态点移走（空心点没有文字也没有图例）——规则来源的当前状态
    // 改在设置的「规则来源」行交代

    // 0.35.1（批丁 D5）：状态通道的消息只弹一次——回首页不再把扫描失败/对账差额重弹
    SnackbarOnceEffect(snackbar, st.message, st.msgSeq) { seq -> vm.claimMessage(seq) }
    SnackbarEffect(snackbar, subMsg)
    // 批A1 首启引导；批F2/PD3：搜索聚焦即收卡，失焦+空词恢复（OptIcon C2 同款）
    var searchFocused by remember { mutableStateOf(false) }
    val showGuide = !st.guided && st.apps.isNotEmpty() && !searchFocused

    // E1 查找力：筛选/排序状态与结果列表提升到 Scaffold 之上，bottomBar 汇总与列表共用同一份
    // 批T8/G2c：筛选族统一入 VM 会话态（AppUiState.filters），导航往返保留
    val catSel = st.filters.catSel
    val safetySel = st.filters.safety
    val appliedOnly = st.filters.appliedOnly
    // 批FF4（七审 AV05）：排序跨配置重建保留（enum 存名解析，避免 Bundle 直存 enum）
    var sortName by sortNameState
    val sortMode = AppSort.entries.firstOrNull { it.name == sortName } ?: AppSort.DEFAULT
    var showFilterSheet by remember { mutableStateOf(false) }
    val apps = remember(st.apps, st.filters.showSystem, st.filters.hitsOnly, query, catSel, safetySel, appliedOnly, sortName, st.applied) {
        st.apps
            .filter { st.filters.showSystem || !it.isSystem }
            .filter { !st.filters.hitsOnly || it.matchedSdks.isNotEmpty() }
            .filter { !appliedOnly || st.applied.containsKey(it.packageName) }
            .filter { catSel.isEmpty() || it.matchedSdks.any { m -> m.category in catSel } }
            .filter { safetySel == null || it.matchedSdks.any { m -> m.safety == safetySel } }
            .filter {
                query.isBlank() || it.label.contains(query, true) ||
                    it.packageName.contains(query, true) ||
                    it.matchedSdks.any { s -> s.name.contains(query, true) }
            }
            .let { list ->
                when (sortMode) {
                    AppSort.DEFAULT -> list
                    AppSort.SDK_DESC -> list.sortedByDescending { it.matchedSdks.size }
                    AppSort.COMPONENT_DESC -> list.sortedByDescending { app -> app.matchedSdks.sumOf { it.matchedComponents.size } }
                    AppSort.RECENT -> list.sortedByDescending { it.lastUpdateTime }
                    AppSort.NAME -> list.sortedBy { it.label.lowercase() }
                }
            }
    }
    // 生效中的筛选项数：筛选钮的角标与空态提示（批己 J4）共用
    val activeFilterCount = catSel.size + (if (safetySel != null) 1 else 0) + (if (appliedOnly) 1 else 0) +
        (if (st.filters.hitsOnly) 1 else 0) + (if (st.filters.showSystem) 1 else 0)

    // 批V4（ME-02）：state 自根路由传入（tab 往返保持滚动位）
    val listState = listStateState
    // 批乙：清空查询后回顶。LazyColumn 按包名作 key，查询清空时它把“当前第一个可见项”（原来的首个
    // 命中）钉在原位，排在它前面的应用全留在视口上方，搜索栏也因为列表“已滚动”而收起——要向上滑
    // 才回来（0.33.2 起如此，2026-12-12 用官方包对照确认）。requestScrollToItem 在下一次测量时
    // 生效，与列表内容的变化同帧，不会先闪一帧停在原位。初值取进入本页时的查询状态：tab 往返后
    // 本页重组，带着未清的查询回来再清空，同样要回顶。
    val queryBlank = query.isBlank()
    val lastQueryBlank = remember { booleanArrayOf(queryBlank) }
    if (queryBlank && !lastQueryBlank[0]) listState.requestScrollToItem(0)
    lastQueryBlank[0] = queryBlank
    val scope = rememberCoroutineScope()
    // 批庚 G3（外部审查 PR10）：横屏判定屏级——头部排成一行、汇总条留白减半都看它
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    // 批I1（OptIcon 样板）：serif 艺术字 wordmark + stage 版本徽章；点标题回顶
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.small)
                            .clickable {
                                scope.launch { listState.animateScrollToItem(0) }
                            }
                    ) {
                        Text(
                            "Prunoid",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Serif
                        )
                        Spacer(Modifier.width(10.dp))
                        // 版本徽章：stage 变色（alpha=tertiary / beta=secondary / 正式=primary）
                        val stage = BuildConfig.VERSION_NAME.substringAfter('-', "")
                        val (badgeBg, badgeFg) = when (stage) {
                            "alpha" -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
                            "beta" -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                            else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                        }
                        Surface(shape = MaterialTheme.shapes.small, color = badgeBg) {
                            Text(
                                "v" + BuildConfig.VERSION_NAME,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = badgeFg,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        // 批#21：audit 模式全局可读标识
                        if (st.workMode.id.name == "AUDIT") {
                            Text(
                                stringResource(R.string.audit_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .background(
                                        MaterialTheme.colorScheme.surfaceVariant,
                                        androidx.compose.foundation.shape.CircleShape
                                    )
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                },
                actions = {
                    // F1 顶栏精简：库/订阅/恢复入口由底部 tab 与设置页承担；重扫改下拉刷新
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.menu_settings))
                    }
                }
            )
        },
        bottomBar = {
            val hits = apps.count { it.matchedSdks.isNotEmpty() }
            Surface(tonalElevation = 2.dp) {
                Text(
                    if (st.apps.isEmpty()) stringResource(R.string.indexing)
                    // 批U（审查U-4）：应用数走 plurals（EN "1 user app"/"N user apps"）
                    else pluralStringResource(R.plurals.list_summary, hits, pluralStringResource(R.plurals.list_apps_count, apps.size, apps.size), hits),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = if (landscape) 8.dp else 12.dp)
                )
            }
        }
    ) { padding ->
        // F1：下拉刷新取代顶栏重扫按钮（重扫进度仍由波浪进度/汇总条呈现）
        PullToRefreshBox(
            isRefreshing = st.scanning,
            onRefresh = { vm.rescan() },
            modifier = Modifier.padding(padding).fillMaxSize()
        ) {
        Column(Modifier.fillMaxSize()) {
            if (!st.rootGranted) {
                // 批R5（审计 P-8）：共享警示横幅统一两页视觉
                WarnBanner(stringResource(R.string.vm_no_root), Modifier.fillMaxWidth())
            }
            if (showGuide) {
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.guide_title), style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.guide_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        TextButton(onClick = { vm.dismissGuide() }) {
                            Text(stringResource(R.string.guide_got_it))
                        }
                    }
                }
            }
            // 批L2：滚动收起搜索区（上滑即回，OptIcon 同款语义）
            val scrollUp by remember { derivedStateOf { listState.scrollingUp } }
            val headerVisible by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 || scrollUp } }
            AnimatedVisibility(
                visible = headerVisible,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                // 批庚 G3（外部审查 PR10）：横屏时搜索、筛选、排序排成一行——竖屏的两行头部在横屏
                // （约 914×411dp）把首屏挤成一条完整记录；竖屏布局不变
                // 批L1：筛选收敛为两入口——Filter（sheet）+ Sort（menu），不再横滚找排序
                var sortMenu by remember { mutableStateOf(false) }
                if (landscape) {
                    // 上下不留白：横屏每一行高度都算数（留 4dp 时第二条记录被汇总条切掉末行）
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SearchField(
                            value = query,
                            onValueChange = { onQueryChange(it) },
                            modifier = Modifier.weight(1f).onFocusChanged { searchFocused = it.isFocused }
                        )
                        ListControls(
                            activeFilterCount = activeFilterCount,
                            sortMode = sortMode,
                            sortMenu = sortMenu,
                            onSortMenu = { sortMenu = it },
                            onSort = { sortName = it.name },
                            onFilter = { showFilterSheet = true }
                        )
                    }
                } else {
                Column {
            SearchField(
                value = query,
                onValueChange = { onQueryChange(it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .onFocusChanged { searchFocused = it.isFocused }
            )
            ListControls(
                activeFilterCount = activeFilterCount,
                sortMode = sortMode,
                sortMenu = sortMenu,
                onSortMenu = { sortMenu = it },
                onSort = { sortName = it.name },
                onFilter = { showFilterSheet = true },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            )
            }  // AnimatedVisibility Column end（批L2）
                }
            }  // AnimatedVisibility end（批L2）
            if (showFilterSheet) {
                ModalBottomSheet(onDismissRequest = { showFilterSheet = false }) {
                    Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 12.dp).verticalScroll(rememberScrollState())) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.filter_label), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            TextButton(onClick = { vm.clearListFilters() }) { Text(stringResource(R.string.filter_clear)) }
                        }
                        SectionLabel(stringResource(R.string.filter_scope))
                        // 批S3：Row→FlowRow，三 chip 溢出不再把末位压成逐字断行
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                            FilterChip(selected = st.filters.hitsOnly, onClick = { vm.toggleHitsOnly() }, label = { Text(stringResource(R.string.chip_hits_only)) })
                            FilterChip(selected = st.filters.showSystem, onClick = { vm.toggleShowSystem() }, label = { Text(stringResource(R.string.chip_show_system)) })
                            FilterChip(selected = appliedOnly, onClick = { vm.toggleListAppliedOnly() }, label = { Text(stringResource(R.string.chip_applied)) })
                        }
                        Spacer(Modifier.height(8.dp))
                        SectionLabel(stringResource(R.string.filter_safety))
                        // FlowRow 换行：四 chip 一行挤不下导致末位竖排塌陷（judge 抓出）
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                            Safety.entries.forEach { sf ->
                                FilterChip(
                                    selected = safetySel == sf,
                                    onClick = { vm.toggleListSafety(sf) },
                                    label = { Text(safetyLabel(sf)) }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        SectionLabel(stringResource(R.string.filter_category))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                            ALL_CATEGORIES.forEach { c ->
                                FilterChip(
                                    selected = c in catSel,
                                    onClick = { vm.toggleListCat(c) },
                                    label = { Text(categoryLabel(c)) }
                                )
                            }
                        }
                    }
                }
            }
            if (st.scanning) {
                LinearWavyProgressIndicator(Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            }
            // 批R3（审计 B-2）：空态并入 LazyColumn（fillParentMaxSize 居中）——旧实现空态 Column 整体替换
            // 列表宿主，嵌套滚动链断裂导致空列表下拉扫描必死（首启即空态，而引导卡第一步宣传的恰是下拉）
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 8.dp)
            ) {
                if (apps.isEmpty() && !st.scanning) {
                    item(key = "empty") {
                        Box(
                            Modifier.fillParentMaxSize().padding(bottom = 64.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Outlined.Search,
                                    contentDescription = null,
                                    modifier = Modifier.size(40.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(8.dp))
                                // 批己 J4（外部审查 PR09）：空态分开说。只有筛选致空时下拉重扫解决不了——
                                // 此前提示的是“下拉刷新开始扫描”，照着做只会白刷新一遍；现在给“清除筛选”
                                val onlySystem = st.apps.isNotEmpty() && activeFilterCount == 0 && query.isBlank()
                                val filterOnly = query.isBlank() && activeFilterCount > 0
                                Text(
                                    when {
                                        filterOnly -> stringResource(R.string.empty_filter_only)
                                        query.isNotBlank() -> stringResource(R.string.empty_no_match)
                                        onlySystem -> stringResource(R.string.empty_only_system)
                                        else -> stringResource(R.string.empty_apps)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                when {
                                    filterOnly -> {
                                        Spacer(Modifier.height(12.dp))
                                        TextButton(onClick = { vm.clearFilters() }) { Text(stringResource(R.string.empty_clear_filters)) }
                                    }
                                    query.isNotBlank() -> {
                                        // 批FF-B4 补（方案B S2c/D06）：搜索/筛选致空——就地恢复动作（U02 模式）
                                        Spacer(Modifier.height(12.dp))
                                        TextButton(onClick = {
                                            onQueryChange("")
                                            vm.clearFilters()
                                        }) { Text(stringResource(R.string.empty_clear)) }
                                    }
                                    // 只有系统应用时重扫也不会多出应用——不给“下拉扫描”的指引，筛选里可以选显示系统应用
                                    onlySystem -> {}
                                    else -> {
                                        // 批R3（审计 B-5）：空态补操作指引（此前空态用户无路可走）
                                        Spacer(Modifier.height(12.dp))
                                        Text(
                                            stringResource(R.string.empty_hint),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    items(apps, key = { it.packageName }) { app ->
                        val icon = st.icons[app.packageName]
                        val appliedEntry = st.applied[app.packageName]
                        // 命中集最严重风险级 → 风险符号（RISKY > UNKNOWN > CAUTION > SAFE）
                        val worst = listOf(Safety.RISKY, Safety.UNKNOWN, Safety.CAUTION, Safety.SAFE)
                            .firstOrNull { w -> app.matchedSdks.any { it.safety == w } }
                        val adsN = app.matchedSdks.count { it.category == "ads" }
                        val pushN = app.matchedSdks.count { it.category == "push" }
                        val composition = if (adsN + pushN > 0) {
                            pluralStringResource(R.plurals.badge_ads_n, adsN, adsN) + " · " +
                                pluralStringResource(R.plurals.badge_push_n, pushN, pushN)
                        } else null
                        // 批庚 G1（外部审查 PR10；改写批V6 VV-04 的窄屏取舍，用户 2027-01-02 拍板）：
                        // 窄屏（内容宽 <380dp）的广告/推送构成换到包名下一行——包名仍独占整行不被挤，
                        // 构成数留在名单上（原先窄屏只留 SDK 数，要点进应用才看得到）
                        val wide = LocalConfiguration.current.screenWidthDp >= 380
                        // 批庚 G1（外部审查 PR10）：风险标识从 8dp 色点改为“符号 + 文字”——红点挨着应用名
                        // 像恶意软件评级，看不出说的是禁用风险。风险高/未知 = 圆圈叹号，谨慎 = 三角叹号；
                        // 文字用与详情页同一套四档安全文案，作为右栏末行；只命中“可安全禁用”的不标。
                        // 读屏：行可点击，语义合并后文字随行朗读，符号本身不单独描述。
                        val flagged = worst != null && worst != Safety.SAFE
                        ListItem(
                            headlineContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(app.label.ifEmpty { app.packageName }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (app.isSystem) {
                                        Spacer(Modifier.width(6.dp))
                                        // 白名单命中 = 框架/核心层（硬拦截），其余系统 app = 普通系统层
                                        val framework = DisableEngine.isForbidden(app.packageName)
                                        Surface(
                                            color = if (framework) MaterialTheme.colorScheme.errorContainer
                                            else MaterialTheme.colorScheme.surfaceVariant,
                                            contentColor = if (framework) MaterialTheme.colorScheme.onErrorContainer
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            shape = MaterialTheme.shapes.small
                                        ) {
                                            Text(
                                                if (framework) stringResource(R.string.badge_framework) else stringResource(R.string.badge_system),
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                    if (appliedEntry != null) {
                                        Spacer(Modifier.width(6.dp))
                                        Icon(
                                            Icons.Outlined.CheckCircle,
                                            contentDescription = stringResource(R.string.cd_applied),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            },
                            supportingContent = {
                                Column {
                                    Text(
                                        app.packageName,
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (composition != null && !wide) {
                                        Text(
                                            composition,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    // 批P1#7：搜索命中原因（SDK 名命中时提示，避免"搜 tencent 出 6 个 app"困惑）
                                    if (query.length >= 3 && app.label?.contains(query, true) != true &&
                                        !app.packageName.contains(query, true)
                                    ) {
                                        val via = app.matchedSdks.firstOrNull { it.name.contains(query, true) }
                                        if (via != null) {
                                            Text(
                                                stringResource(R.string.matched_via, via.name),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            },
                            leadingContent = {
                                AppIconImage(icon, Modifier.size(44.dp))
                            },
                            trailingContent = {
                                if (app.matchedSdks.isNotEmpty()) {
                                    // 批R2（V01）：命中数与广告/推送降为次级文本——原 tonal 数字块
                                    // 形成与应用名称争夺视线的第二焦点；应用是行主角，统计只作背景。
                                    Column(horizontalAlignment = Alignment.End) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (flagged) {
                                                // 批V3（VV-01）的亮暗可见性结论沿用：实心色取 onContainer，两主题均可辨
                                                Icon(
                                                    if (worst == Safety.CAUTION) Icons.Outlined.WarningAmber else Icons.Outlined.ErrorOutline,
                                                    contentDescription = null,
                                                    tint = safetyColors(worst, dark).onContainer,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(Modifier.width(5.dp))
                                            }
                                            Text(
                                                pluralStringResource(R.plurals.badge_sdks, app.matchedSdks.size, app.matchedSdks.size),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (composition != null && wide) {
                                            Text(
                                                composition,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (flagged) {
                                            Text(
                                                safetyLabel(worst),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = safetyColors(worst, dark).onContainer
                                            )
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                // 批甲 A14：输入期间关掉逐项的淡入/淡出/位移动画。animateItem 适合排序与同一集合
                                // 内的位置变化；用作"按查询过滤"时，旧结果要多淡一拍才走（2026-12-11 录屏约 0.3 秒），
                                // 新命中已经出现、旧项还在下面留影。查询清空后恢复默认动画，列表回填仍有过渡。
                                .then(
                                    if (query.isNotBlank()) Modifier.animateItem(
                                        fadeInSpec = null,
                                        fadeOutSpec = null,
                                        placementSpec = null
                                    ) else Modifier.animateItem()
                                )
                                .clickable { onOpen(app) }
                        )
                    }
                }
            }
        }
        }
    }

}

/** 筛选与排序两个入口（批L1：筛选收敛为两入口；批庚 G3：抽出来给竖屏两行、横屏一行两种排布共用） */
@Composable
private fun ListControls(
    activeFilterCount: Int,
    sortMode: AppSort,
    sortMenu: Boolean,
    onSortMenu: (Boolean) -> Unit,
    onSort: (AppSort) -> Unit,
    onFilter: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // 批AA6（M3E 评审 E06）：控制区紧凑化——按钮按内容取宽（原 weight(1f) 等宽双钮
        // 在宽屏拉伸为两条大按钮，视觉重量盖过下方列表）
        FilledTonalButton(onClick = onFilter) {
            Icon(Icons.Outlined.FilterList, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (activeFilterCount > 0) stringResource(R.string.filter_label_n, activeFilterCount)
                 else stringResource(R.string.filter_label))
        }
        Box {
            FilledTonalButton(onClick = { onSortMenu(true) }) {
                Icon(Icons.Outlined.Sort, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(sortMode.labelRes), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Outlined.ExpandMore, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            // 批审查#3：排序钮加下拉尾标，与筛选钮区分
            DropdownMenu(expanded = sortMenu, onDismissRequest = { onSortMenu(false) }) {
                AppSort.entries.forEach { m ->
                    DropdownMenuItem(
                        text = { Text(stringResource(m.labelRes)) },
                        onClick = { onSort(m); onSortMenu(false) },
                        trailingIcon = {
                            if (sortMode == m) Icon(Icons.Outlined.Check, contentDescription = null)
                        }
                    )
                }
            }
        }
    }
}

