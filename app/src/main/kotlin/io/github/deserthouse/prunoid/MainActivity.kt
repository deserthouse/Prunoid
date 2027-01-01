package io.github.deserthouse.prunoid

import androidx.compose.ui.res.stringResource
import io.github.deserthouse.prunoid.ui.SdkManageScreen
import io.github.deserthouse.prunoid.R
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import io.github.deserthouse.prunoid.core.engine.RuleGuardService
import io.github.deserthouse.prunoid.core.scanner.ScannedApp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import io.github.deserthouse.prunoid.ui.AppDetailScreen
import io.github.deserthouse.prunoid.ui.AppListScreen
import io.github.deserthouse.prunoid.ui.AppViewModel
import io.github.deserthouse.prunoid.ui.ManageSearch
import io.github.deserthouse.prunoid.ui.SdkLibraryScreen
import io.github.deserthouse.prunoid.ui.SdkPrunerTheme
import io.github.deserthouse.prunoid.ui.SettingsScreen
import io.github.deserthouse.prunoid.ui.StatsScreen
import io.github.deserthouse.prunoid.ui.MotionTokens

class MainActivity : androidx.appcompat.app.AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ensureRuleGuard()
        setContent {
            SdkPrunerTheme {
                SdkPrunerApp()
            }
        }
    }

    private fun ensureRuleGuard() {
        // M3-R8：规则守护前台服务（保持进程活跃以接收包更新广播）
        val channel = android.app.NotificationChannel(
            RuleGuardService.CHANNEL_ID, getString(R.string.guard_channel),
            android.app.NotificationManager.IMPORTANCE_MIN
        )
        getSystemService(android.app.NotificationManager::class.java).createNotificationChannel(channel)
        // 自动重应用开关（设置）：关=不启动规则守护（A15+ 收不到包事件，需手动重扫）
        // 异步读 DataStore（不阻塞主线程冷启动）；启动前短暂空窗可接受——服务自身幂等
        lifecycleScope.launch {
            val repo = io.github.deserthouse.prunoid.core.rules.SettingsRepository(this@MainActivity)
            val cfg = repo.settings.first()
            // F1：权限请求放 DataStore 读取之后——需要"用户点过 Don't allow"这个记忆
            // 才能决定弹不弹。弹窗本身触发 activity 重建→onCreate 再跑，无记忆=无限循环
            // （R10 F-P1 实锤：3s 一轮，用户唯一逃逸是系统设置手动授权）。
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
                !cfg.notifPermDenied
            ) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
            }
            // 批己 J1（外部审查 PR06）：判据与 ViewModel、服务的配置自检共用 GuardPolicy
            val guard = io.github.deserthouse.prunoid.core.engine.GuardPolicy.shouldRun(cfg)
            android.util.Log.d("SdkPruner", "ensureRuleGuard: guard=$guard mode=${cfg.workMode}/${cfg.reapplyMode}")
            if (guard) startForegroundService(Intent(this@MainActivity, RuleGuardService::class.java))
            else stopService(Intent(this@MainActivity, RuleGuardService::class.java))
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 1) return
        lifecycleScope.launch {
            // 授予→清标志；拒绝→置位永不再自动弹（设置页入口随时反悔）
            io.github.deserthouse.prunoid.core.rules.SettingsRepository(this@MainActivity)
                .setNotifPermDenied(grantResults.firstOrNull() != android.content.pm.PackageManager.PERMISSION_GRANTED)
        }
    }
}

/** 批P0-1：导航状态快照——Crossfade 退场期间持有旧状态，不再读活状态。
 *  批EE4（六审 B04）：selected 降为包名——普通 remember 持整个 ScannedApp 无生命周期契约，
 *  旋转/进程恢复丢详情位；对象从 VM 事实源按包名派生。
 *  批FF-B1③/B3（AA3）：新增 SDK 管理目的地（manageRuleId）。
 *  批甲 A1（2026-12-12）：去掉 tab——根页三个 tab 的正文直接切换，不进 Crossfade（见下方注释）。 */
private data class NavTarget(
    val inSettings: Boolean,
    val selectedPkg: String?,
    val manageRuleId: String?
)

// 三屏切换（列表/详情/设置），各自持有 Scaffold；外层只做选中状态管理
@Composable
fun SdkPrunerApp() {
    val vm: AppViewModel = viewModel()
    // 批EE4（六审 B04）：路由键 rememberSaveable——配置变更/进程恢复后详情位保留
    var selectedPkg by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var inSettings by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }   // 0=应用 1=SDK 库 2=统计
    // 批CC4：统计排行 → SDK 库联动；批M5（F04）：联动改传 ruleId 直达档案卡
    var pendingLibQuery by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    // 批FF4（七审 AV05）：列表查询/排序提升至根路由层——tab 往返与详情往返都保留
    //（分支内 rememberSaveable 会随 Crossfade 分支销毁而丢，只有顶层稳定）
    val listQuery = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val listSortName = androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(io.github.deserthouse.prunoid.ui.AppSort.DEFAULT.name)
    }
    // 批V4（ME-02）：列表滚动位同款提升——tab 往返保持（原 rememberLazyListState 在
    // tab 分支内，分支切换即销毁回顶；库页 libListState 已有先例）
    val listListState = androidx.compose.runtime.saveable.rememberSaveable(
        saver = androidx.compose.foundation.lazy.LazyListState.Saver
    ) { androidx.compose.foundation.lazy.LazyListState() }
    // 批X5（M19）：库页分类筛选提升（Set 经 ArrayList 序列化进 Bundle）
    val libCatState = androidx.compose.runtime.saveable.rememberSaveable(
        stateSaver = androidx.compose.runtime.saveable.Saver<Set<String>, ArrayList<String>>(
            save = { ArrayList(it) },
            restore = { it.toSet() }
        )
    ) { androidx.compose.runtime.mutableStateOf(emptySet<String>()) }
    // 批Z2（第五轮审查 R5-07）：库页筛选键外提——变化时回顶，导航往返不回顶
    val libFilterKey = androidx.compose.runtime.saveable.rememberSaveable {
        androidx.compose.runtime.mutableStateOf("")
    }
    // 批M5（F04）：库页浏览上下文同款外提——查询/作用域/排序/滚动位（028→030 丢失实证）
    val libQuery = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val libTab = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    val libSortByName = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val libListState = androidx.compose.runtime.saveable.rememberSaveable(
        saver = androidx.compose.foundation.lazy.LazyListState.Saver
    ) { androidx.compose.foundation.lazy.LazyListState() }
    // 批M5（F04）→批戊（E2 / 外部审查 PR04，2027-01）：管理页的检索状态按 ruleId 隔离保存，查询词与范围成对——
    // 此前只在这里存查询词、范围留在页面里随页面销毁，离开再进来时词还在、范围却回到“全部命中”，
    // 名单只剩筛出的几行、计划却按全部命中算。进入管理页时清掉该 ruleId 的旧状态（页面存续期间重建不丢）。
    val manageSearch = androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf<Map<String, ManageSearch>>(emptyMap())
    }
    // 批FF-B1③/B3（AA3）：SDK 管理目的地路由（从库页档案卡入口进入）
    var manageRuleId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    // 详情对象从 UiState 事实源按包名派生——apps 未加载（进程恢复早期）时为 null，自然回落列表页不崩
    val st = vm.state.collectAsState().value
    val selected = selectedPkg?.let { pkg -> st.apps.firstOrNull { it.packageName == pkg } }
    // 详情/设置/管理屏系统返回 = 回上级，不退出 app
    BackHandler(enabled = selectedPkg != null || inSettings || manageRuleId != null) {
        when {
            manageRuleId != null -> manageRuleId = null
            inSettings -> inSettings = false
            else -> selectedPkg = null
        }
    }
    // 批P0-1 修复：Crossfade target 持有导航键（退场期间按键派生旧对象渲染，不读可空活状态）。
    // 旧实现 target 存 selected?.packageName、内容读活状态 selected!!——返回动画期间
    // selected 已置 null 而旧内容仍被组合 → NPE 必崩（0.12.0/0.13.0 均受影响）
    // 批甲 A1（2026-12-12）：导航键不再含 tab，渐变规格显式取 MotionTokens.fastFloat（150 ms）。
    // 主题注释自批V8 起写的就是"根 tab 瞬切、目的地进出才渐变"，但代码一直是 tab 在渐变键里、
    // 且没传规格——走库默认 300 ms 的交叉渐变，切 tab 时新旧两页正文叠读约 0.25 秒（2026-12-11 录屏）。
    // 现在根 Scaffold 与底部导航常驻，只有进出详情／设置／管理页才渐变；根页分支读活 tab（非空）。
    androidx.compose.animation.Crossfade(
        targetState = NavTarget(inSettings, selectedPkg, manageRuleId),
        animationSpec = MotionTokens.fastFloat,
        label = "nav",
    ) { nav ->
        val navApp = nav.selectedPkg?.let { pkg -> st.apps.firstOrNull { it.packageName == pkg } }
        when {
            nav.inSettings -> SettingsScreen(vm, onBack = { inSettings = false })
            nav.manageRuleId != null -> {
                val id = nav.manageRuleId
                val search = manageSearch.value[id] ?: ManageSearch()
                SdkManageScreen(
                    vm, id,
                    query = search.text,
                    allScope = search.allScope,
                    // 回调里按当时的值算，不用组合时捕获的 search——连续输入时两次变化可能落在同一帧
                    onQueryChange = { q ->
                        manageSearch.value = manageSearch.value +
                            (id to ManageSearch.edited(manageSearch.value[id] ?: ManageSearch(), q))
                    },
                    onScopeChange = { all ->
                        manageSearch.value = manageSearch.value +
                            (id to (manageSearch.value[id] ?: ManageSearch()).copy(allScope = all))
                    },
                    onBack = { manageRuleId = null },
                )
            }
            navApp != null -> AppDetailScreen(navApp, vm, onBack = { selectedPkg = null })
            else -> Scaffold(
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        icon = { Icon(Icons.Outlined.Apps, contentDescription = null) },
                        label = { Text(stringResource(R.string.tab_apps)) }
                    )
                    NavigationBarItem(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        icon = { Icon(Icons.Outlined.LibraryBooks, contentDescription = null) },
                        label = { Text(stringResource(R.string.menu_library)) }
                    )
                    NavigationBarItem(
                        selected = tab == 2,
                        onClick = { tab = 2 },
                        icon = { Icon(Icons.Outlined.BarChart, contentDescription = null) },
                        label = { Text(stringResource(R.string.tab_stats)) }
                    )
                }
            }
            ) { padding ->
                // 批甲 A1：消费 insets——三个根页各自的 TopAppBar 默认会再留一次状态栏，
                // 此前上下各留一层（420dpi 下根页标题比二级页低 128px，换页时顶栏上下跳）。
                // 状态栏区域改由根 Scaffold 的底色绘制。NavRootGuardTest 守卫。
                Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
                    when (tab) {
                        0 -> AppListScreen(
                            vm,
                            listStateState = listListState,
                            queryState = listQuery,
                            onQueryChange = { listQuery.value = it },
                            sortNameState = listSortName,
                            onSortNameChange = { listSortName.value = it },
                            onOpen = { selectedPkg = it.packageName },
                            onOpenSettings = { inSettings = true },
                            onOpenLibrary = { tab = 1 }
                        )
                        1 -> SdkLibraryScreen(
                            vm,
                            libCatState = libCatState,
                            libFilterKeyState = libFilterKey,
                            queryState = libQuery,
                            libTabState = libTab,
                            sortByNameState = libSortByName,
                            listState = libListState,
                            pendingRuleId = pendingLibQuery,
                            onConsumePendingRule = { pendingLibQuery = null },
                            // 批戊（E2）：进入时清掉这个 ruleId 上次的检索状态——词与范围只在页面存续期间有效。
                            // 不在离开时清：退场动画里的旧页面还会按 ruleId 读它，清了会闪一下未筛选的名单
                            onOpenManage = {
                                manageSearch.value = manageSearch.value - it
                                manageRuleId = it
                            },
                        )
                        else -> StatsScreen(vm, onOpenSdk = { name ->
                            pendingLibQuery = name
                            tab = 1
                        })
                    }
                }
            }
        }
    }
}
