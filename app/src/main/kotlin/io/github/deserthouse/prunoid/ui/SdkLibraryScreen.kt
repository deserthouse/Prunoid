package io.github.deserthouse.prunoid.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.deserthouse.prunoid.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.ImportExport
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.deserthouse.prunoid.core.rules.Safety
import io.github.deserthouse.prunoid.core.rules.safety
import io.github.deserthouse.prunoid.core.rules.SdkRule
import io.github.deserthouse.prunoid.core.scanner.ScannedApp
import io.github.deserthouse.prunoid.core.scanner.SdkHit

// SDK 库浏览页（Blocker Found/Not found 模式，#7）：
// 全量规则库按stringResource(R.string.lib_subtitle)两段浏览；点入 = SDK 档案卡弹层。
// 数据 = 内置快照 + 订阅合并后的全量规则（vm.allRules），命中计数来自最近一次扫描。

private data class LibRow(
    val rule: SdkRule,
    val hitApps: Int,
    val hitComponents: Int,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SdkLibraryScreen(
    vm: AppViewModel,
    // 批M5（F04）：浏览上下文外提——query/scope/sort/滚动由根路由持有（分支内 remember
    // 随 Crossfade 销毁，管理往返即丢查询——028→030 实证）；默认参数保持旧调用可用
    queryState: androidx.compose.runtime.MutableState<String> = androidx.compose.runtime.mutableStateOf(""),
    libTabState: androidx.compose.runtime.MutableState<Int> = androidx.compose.runtime.mutableStateOf(0),
    sortByNameState: androidx.compose.runtime.MutableState<Boolean> = androidx.compose.runtime.mutableStateOf(false),
    listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    // 批CC4→批M5：排行联动改 ruleId 直达——打开该实体档案卡（原仅转名称 contains 搜索，
    // 同名实体身份精度欠账）
    pendingRuleId: String? = null,
    onConsumePendingRule: () -> Unit = {},
    // 批X5（M19）：分类筛选提升至根路由——返回保留合同（原分支内 remember 随 Crossfade 重置）
    libCatState: androidx.compose.runtime.MutableState<Set<String>> = androidx.compose.runtime.mutableStateOf(emptySet()),
    // 批Z2（第五轮审查 R5-07）：上次生效的筛选键（外提保存，管理页/详情往返不变→滚动位保留）
    libFilterKeyState: androidx.compose.runtime.MutableState<String> = androidx.compose.runtime.mutableStateOf(""),
    // 批FF-B3（AA3）：SDK 管理目的地入口（档案卡内按钮回调）
    onOpenManage: (String) -> Unit = {},
) {
    val st by vm.state.collectAsState()
    val snackbar = rememberSnackbar()
    val query = queryState.value
    val onQueryChange: (String) -> Unit = { queryState.value = it }
    var tab = libTabState.value
    val setTab: (Int) -> Unit = { libTabState.value = it }
    // 批X1（M06）：直接读提升态（组合期订阅，变化即重组）——原 var 快照+分支内 remember
    // 双层遮蔽使按钮/菜单/列表全部消费恒初值，排序点击无任何视觉反馈
    val libSortByName = sortByNameState.value
    val setSortByName: (Boolean) -> Unit = { sortByNameState.value = it }
    val libCat = libCatState.value
    val setLibCat: (Set<String>) -> Unit = { libCatState.value = it }
    // 批Z2（第五轮审查 R5-07）：筛选/作用域/排序/查询变化时回顶。滚动位是按索引持久化的提升态，
    // 内容变了还停在旧索引——短列表直接贴底，筛选结果看起来"只剩几条"。键不变（往返）则不动
    val filterKey = "$tab\u0001$query\u0001${libCat.sorted().joinToString(",")}\u0001$libSortByName"
    // 回顶要和数据换序同帧（与首页清空查询同款）：LazyColumn 按条目键保持滚动位，换序后的头一帧先停在
    // “旧首项在新顺序里的位置”，等下面的 LaunchedEffect 再跳回顶部就晚一帧——切换排序时闪一下错位的
    // 窗口（2026-12-13 录屏）。外提的筛选键在这里只读，仍由 LaunchedEffect 落值
    if (libFilterKeyState.value != filterKey) listState.requestScrollToItem(0)
    androidx.compose.runtime.LaunchedEffect(tab, query, libCat, libSortByName) {
        if (libFilterKeyState.value != filterKey) {
            libFilterKeyState.value = filterKey
            listState.scrollToItem(0)
        }
    }
    var sheetRow by remember { mutableStateOf<LibRow?>(null) }
    // 批FF-B3（AA3）：批量执行与结果行已迁至 SDK 管理目的地（本屏档案卡回归纯阅读）

    // ruleId → (命中 app 数, 命中组件数)。口径=在机检出（全量 apps，与统计页排行一致）；
    // 白名单系统应用的排除由禁用引擎在执行层兜底，展示层不重复过滤——
    // 曾因 eligible 过滤出现库徽标 17 vs 档案卡/统计页 74 的同 SDK 三处口径不一（judge 抓出）
    val hitMap = remember(st.apps) {
        val m = HashMap<String, IntArray>()
        st.apps.forEach { app ->
            app.matchedSdks.forEach { hit ->
                val a = m.getOrPut(hit.ruleId) { IntArray(2) }
                a[0] += 1
                a[1] += hit.matchedComponents.size
            }
        }
        m
    }
    val all = remember(st.sources) { vm.allRules() }
    val foundCount = remember(all, hitMap) { all.count { (hitMap[it.id] ?: IntArray(2))[0] > 0 } }
    // 批M5（F04）：排行 ruleId 直达——定位到实体并打开档案卡（不再只灌名称搜索词，
    // 同名实体身份精度欠账清偿）
    androidx.compose.runtime.LaunchedEffect(pendingRuleId, all, hitMap) {
        if (!pendingRuleId.isNullOrBlank()) {
            val rule = all.firstOrNull { it.id == pendingRuleId }
            if (rule != null) {
                val h = hitMap[rule.id] ?: intArrayOf(0, 0)
                sheetRow = LibRow(rule, h[0], h[1])
            }
            onConsumePendingRule()
        }
    }

    SnackbarEffect(snackbar, st.message)

    var libFilterSheet by remember { mutableStateOf(false) }
    var libSortMenu by remember { mutableStateOf(false) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.lib_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
                        // 批庚 G2（外部审查 PR11）：副标题带当前顺序的短标签——原先只有一枚排序图标，
                        // 列表按什么排得点开菜单才看得到
                        Text(
                            if (st.scanning) stringResource(R.string.lib_scanning)
                            else stringResource(R.string.lib_summary, all.size) + " · " + stringResource(
                                if (libSortByName) R.string.lib_sort_name else R.string.lib_sort_hits
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                // 批甲 A6：筛选（已选分类挂数量徽标）与排序放顶栏操作区。原设计是放范围选项行尾，
                // 但 360dp 宽时两枚芯片（119+113dp）加两个 48dp 图标按钮共需 360dp、内容区只有 328dp，
                // 实测排序按钮被挤到第二行（2026-12-12 基线机）；顶栏在任何宽度、语言、字号下都不换行。
                // 批S2：Filter（sheet）+ Sort（menu，带当前项勾选）；批X1（M06）：排序消费上方提升态；
                // 批X5（M19）：libCat 由根路由传入（返回保留合同）
                // 批庚 G2（外部审查 PR11）：两枚图标区分开——筛选用漏斗、排序用上下箭头
                //（原先筛选是三横线、排序也是三横线，只差朝向）
                actions = {
                    IconButton(onClick = { libFilterSheet = true }) {
                        BadgedBox(badge = {
                            if (libCat.isNotEmpty()) Badge { Text(libCat.size.toString()) }
                        }) {
                            Icon(
                                Icons.Outlined.FilterAlt,
                                contentDescription = if (libCat.isNotEmpty())
                                    stringResource(R.string.filter_label_n, libCat.size)
                                else stringResource(R.string.filter_label),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Box {
                        val sortName = stringResource(
                            if (libSortByName) R.string.lib_sort_name else R.string.lib_sort_hits
                        )
                        IconButton(onClick = { libSortMenu = true }) {
                            Icon(
                                Icons.Outlined.ImportExport,
                                contentDescription = stringResource(R.string.lib_sort_cd, sortName),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        DropdownMenu(expanded = libSortMenu, onDismissRequest = { libSortMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.lib_sort_hits)) },
                                trailingIcon = { if (!libSortByName) Icon(Icons.Outlined.Check, contentDescription = null) },
                                onClick = { setSortByName(false); libSortMenu = false }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.lib_sort_name)) },
                                trailingIcon = { if (libSortByName) Icon(Icons.Outlined.Check, contentDescription = null) },
                                onClick = { setSortByName(true); libSortMenu = false }
                            )
                        }
                    }
                },
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SearchField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text(stringResource(R.string.lib_search_hint)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            )
            // 批甲 A6：范围选项一行——"在机检出 N"只在范围选项上出现一次（顶栏副标题只报全库条数）；
            // 筛选与排序在顶栏操作区（见上）
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = tab == 0,
                    onClick = { setTab(0) },
                    label = { Text(stringResource(R.string.lib_tab_found, foundCount)) }
                )
                FilterChip(
                    selected = tab == 1,
                    onClick = { setTab(1) },
                    label = { Text(stringResource(R.string.lib_tab_missing, all.size - foundCount)) }
                )
            }
            if (libFilterSheet) {
                ModalBottomSheet(onDismissRequest = { libFilterSheet = false }) {
                    Column(
                        Modifier.padding(horizontal = 20.dp).navigationBarsPadding()
                            .padding(bottom = 12.dp).verticalScroll(rememberScrollState())
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.filter_label), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            TextButton(onClick = { setLibCat(emptySet()) }) { Text(stringResource(R.string.filter_clear)) }
                        }
                        SectionLabel(stringResource(R.string.filter_category))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                            ALL_CATEGORIES.forEach { c ->
                                FilterChip(
                                    selected = c in libCat,
                                    onClick = { setLibCat(if (c in libCat) libCat - c else libCat + c) },
                                    label = { Text(categoryLabel(c)) }
                                )
                            }
                        }
                    }
                }
            }
            val rows = remember(all, hitMap, tab, query, libCat, libSortByName) {
                all.map { r ->
                    val h = hitMap[r.id] ?: IntArray(2)
                    LibRow(r, h[0], h[1])
                }
                    .filter { if (tab == 0) it.hitApps > 0 else it.hitApps == 0 }
                    .filter { libCat.isEmpty() || it.rule.category in libCat }
                    .filter {
                        // 批库链修复⑤：组内别名并入搜索索引（Getui/Aurora 等英文名可命中规范名实体）
                        query.isBlank() || it.rule.name.contains(query, true) ||
                            it.rule.company.contains(query, true) ||
                            vm.aliasTextFor(it.rule.name).contains(query, true)
                    }
                    .let { l ->
                        if (libSortByName) l.sortedBy { it.rule.name.lowercase() }
                        else l.sortedWith(compareByDescending<LibRow> { it.hitApps }.thenBy { it.rule.name })
                    }
            }
            if (libCat.isNotEmpty() || query.isNotBlank()) {
                // 批Z5（第五轮审查 R5-18）：筛选/查询生效时给出结果条数（标题里的"在机检出 N"不随筛选变）
                Text(
                    pluralStringResource(R.plurals.lib_filtered_count, rows.size, rows.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }
            if (rows.isEmpty()) {
                // 批FF4（七审 U02）：Found 作用域搜不到时给作用域引导——切换不清查询词
                // 批M2（F10）：空态文字限宽+横向安全边距（原说明行贴屏缘、跨行几乎占满宽度）
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            stringResource(R.string.lib_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (query.isNotBlank() && tab == 0) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.lib_empty_found_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = { setTab(1) }) {
                                Text(stringResource(R.string.lib_empty_found_switch))
                            }
                        }
                        // 批己 J4（外部审查 PR09）：分类筛选（连同查询词）致空时给出口——原先只有“在机检出”
                        // 页签的作用域引导，选了分类搜不到时没有下一步
                        if (libCat.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = {
                                setLibCat(emptySet())
                                if (query.isNotBlank()) onQueryChange("")
                            }) { Text(stringResource(if (query.isNotBlank()) R.string.empty_clear else R.string.empty_clear_filters)) }
                        }
                    }
                }
            } else {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 8.dp)) {
                    items(rows, key = { it.rule.id }) { row ->
                        ListItem(
                            headlineContent = {
                                Text(row.rule.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            supportingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        (row.rule.company.ifBlank { categoryLabel(row.rule.category) }) +
                                            " · " + categoryLabel(row.rule.category),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    // 批T5：Not found 页不显风险徽标（不在机谈不到禁用风险）
                                    if (tab == 0) SafetyBadge(row.rule.safety())
                                }
                            },
                            leadingContent = {
                                SdkMonogram(row.rule.id, row.rule.name)
                            },
                            trailingContent = {
                                // 批U2：计数去胶囊降密度（语义色留给安全徽标）
                                if (row.hitApps > 0) {
                                    Text(
                                        pluralStringResource(R.plurals.badge_apps, row.hitApps, row.hitApps),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            modifier = Modifier.clickable {
                                // 构造档案卡所需的 SdkHit 视图（锚点即全量组件类名）
                                sheetRow = row
                            }
                        )
                    }
                }
            }
        }
    }

    sheetRow?.let { row ->
        SdkArchiveSheet(
            hit = SdkHit(
                ruleId = row.rule.id,
                name = row.rule.name,
                category = row.rule.category,
                // 库页无 app 上下文，四级安全派生与详情页一致（R1-P1⑦ 补修）
                safety = row.rule.safety(),
                matchedComponents = row.rule.components.map { it.`class` },
                componentTypes = row.rule.components.associate { it.`class` to it.type }
            ),
            libraryContext = true,
            app = ScannedApp(
                packageName = "", label = "", isSystem = false, matchedSdks = emptyList()
            ),
            vm = vm,
            appliedEntry = null,
            checked = false,
            onToggle = { },
            onDismiss = { sheetRow = null },
            // 批FF3（七审 AV04）：在机扫描命中（跨应用去重），供档案标题区分锚点/命中口径
            scanHitCount = st.apps.flatMap { a ->
                a.matchedSdks.filter { it.ruleId == row.rule.id }.flatMap { it.matchedComponents }
            }.toSet().size,
            // 批庚 G2（外部审查 PR11）：在机命中的应用数（跨应用去重，与行尾计数同源）
            scanHitApps = row.hitApps,
            // 批FF-B3（AA3）：管理职责移至独立目的地
            onOpenManage = { onOpenManage(row.rule.id) },
        )
    }
}
