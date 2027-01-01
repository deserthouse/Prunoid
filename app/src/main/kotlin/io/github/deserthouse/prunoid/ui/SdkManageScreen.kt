package io.github.deserthouse.prunoid.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.deserthouse.prunoid.R
import io.github.deserthouse.prunoid.core.engine.Engine
import io.github.deserthouse.prunoid.core.engine.RuleActionPlan
import io.github.deserthouse.prunoid.core.engine.RuleActionPlanner
import io.github.deserthouse.prunoid.core.engine.SkipReason
import io.github.deserthouse.prunoid.ui.operations.OperationKind

/** 批FF-B3（AA3/方案B S2b）：SDK 跨应用管理目的地——从档案弹层抽出的完整管理面：全量应用清单（可检索、无上限）、
 *  逐应用动作、批量禁用与结果（Operation ruleId 键控，AV01 语义由协议层保证）。档案弹层回归纯阅读。
 *
 *  批戊（管理页重排，2027-01；外部审查 PR04、PR05 与审查报告 ①–⑤，示意图经用户批准）：自上而下 搜索 → 范围 →
 *  计划卡 → 回执 → 名单，放在同一个可滚动容器里（短屏、横屏不用在固定区里挤）；顶栏只留 SDK 名与应用数，三项计数
 *  不再在顶栏和计划卡各出现一次；范围是互斥的单选，查询词与范围成对保存（查询在计划卡下方却决定计划对什么生效，
 *  是 PR04 的根源）；回执固定一行摘要、展开后按应用分组；行上是明确的动作，不再用开关暗示“这个工具能撤销”。
 *  数字与分组怎么来都在 ManageModel.kt（纯函数，JVM 可测），这里只负责画。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SdkManageScreen(
    vm: AppViewModel,
    ruleId: String,
    // 批戊（PR04）：查询词与范围由根路由按 ruleId 成对持有（旋转、切语言重建页面不丢；离开页面即清）
    query: String = "",
    allScope: Boolean = true,
    onQueryChange: (String) -> Unit = {},
    onScopeChange: (Boolean) -> Unit = {},
    onBack: () -> Unit,
) {
    val st by vm.state.collectAsState()
    val snackbar = rememberSnackbar()
    val ruleName = remember(ruleId) { vm.allRules().firstOrNull { it.id == ruleId }?.name ?: ruleId }
    val userApps = st.apps.filter { a -> a.matchedSdks.any { it.ruleId == ruleId } }
    val searching = query.isNotBlank()
    val filteredApps = if (!searching) userApps else userApps.filter {
        it.label.contains(query, true) || it.packageName.contains(query, true)
    }
    // 批M3（F02）：批量动作消费不可变执行计划——按钮/确认/执行同源。范围决定计划落在哪些应用上：
    // 选“全部命中”时名单仍显示筛选结果（下面注明还有几个没显示），计划按全部命中算
    val planSource = if (searching && !allScope) filteredApps else userApps
    val plan = remember(ruleId, st.apps, st.engine, planSource, vm.rulesGeneration) {
        RuleActionPlanner.planRuleAction(ruleId, st.engine, planSource, vm.rulesGeneration)
    }
    val hiddenApps = if (searching && allScope) userApps.size - filteredApps.size else 0
    val canWrite = st.workMode.capabilities.disablePerApp && st.rootGranted
    val liveMap = st.liveDisabled
    val appliedMap = st.applied
    // 批HH2（S3）：行模型派生化——key 掺入现场读数与可恢复数，live 或账本变化必触发行重组
    val rowModels = remember(filteredApps, ruleId, liveMap, appliedMap, st.engine) {
        filteredApps.map { manageRowModel(it, ruleId, liveMap[it.packageName], appliedMap[it.packageName], st.engine) }
    }
    val labelOf = remember(userApps) {
        { pkg: String -> userApps.firstOrNull { it.packageName == pkg }?.label?.ifEmpty { pkg } ?: pkg }
    }
    // 确认对话框在组合顶层引用
    var confirmEverywhere by remember { mutableStateOf(false) }
    // 逐应用动作的说明走行内状态（写路径的回执文本；非 Composable 回调不能直接调 Composable）
    var rowStatus by remember { mutableStateOf<String?>(null) }
    var showResultSheet by remember { mutableStateOf(false) }
    // 回执展开态与“列出了哪些应用的失败组件”
    var receiptOpen by rememberSaveable(ruleId) { mutableStateOf(false) }
    var expandedFails by rememberSaveable(ruleId) { mutableStateOf(setOf<String>()) }
    val bulkOperation by vm.opCenter.operations.collectAsState()
    val bulkOp = bulkOperation.lastOrNull {
        it.kind == OperationKind.DISABLE_EVERYWHERE && it.target == ruleId
    }
    val receipt = bulkOp?.let { remember(it) { Receipt.of(it) } }
    // 有没记账的应用或没写成的组件时自动展开回执：全部成功只留一行摘要
    LaunchedEffect(bulkOp?.id) { if (receipt != null && receipt.role != Receipt.Role.DONE) receiptOpen = true }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(ruleName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // 批戊（E1）：顶栏只报“多少个应用使用它”——随筛选变化的三项计数只留在计划卡里
                        Text(
                            pluralStringResource(R.plurals.manage_apps_using, userApps.size, userApps.size),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(key = "search") {
                SearchField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = { Text(stringResource(R.string.search_app_hint)) },
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp)
                )
            }
            if (searching) {
                item(key = "scope") {
                    // 批戊（E2）：两个范围互斥——单选分段控件一眼看出选的是哪个（此前是两个筛选片）
                    SingleChoiceSegmentedButtonRow(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp)
                    ) {
                        SegmentedButton(
                            selected = !allScope,
                            onClick = { onScopeChange(false) },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                        ) {
                            Text(
                                stringResource(R.string.bulk_scope_filtered, filteredApps.size),
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        SegmentedButton(
                            selected = allScope,
                            onClick = { onScopeChange(true) },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                        ) {
                            Text(
                                stringResource(R.string.bulk_scope_all, userApps.size),
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (hiddenApps > 0) {
                    item(key = "hidden") {
                        Text(
                            pluralStringResource(R.plurals.manage_hidden_apps, hiddenApps, hiddenApps),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp)
                        )
                    }
                }
            }
            item(key = "plan") {
                PlanCard(
                    plan = plan,
                    hiddenApps = hiddenApps,
                    busy = st.busy,
                    canWrite = canWrite,
                    audit = !st.workMode.capabilities.disablePerApp,
                    rootGranted = st.rootGranted,
                    onBlock = { confirmEverywhere = true },
                    onSwitchEngine = { vm.selectEngine(Engine.PM) },
                )
            }
            if (bulkOp != null && receipt != null) {
                // 批U1（C03）：结果与计划身份对账——planId 不匹配 = 历史结果（范围/引擎/规则已变化），标出来防止误读为本次结论
                val isCurrent = bulkOp.planId == plan.planId
                stickyHeader(key = "bulk-receipt") {
                    ReceiptCard(receipt, isCurrent, receiptOpen) { receiptOpen = !receiptOpen }
                }
                if (receiptOpen) {
                    receiptItems(
                        model = receipt,
                        labelOf = labelOf,
                        expanded = expandedFails,
                        onToggle = { pkg ->
                            expandedFails = if (pkg in expandedFails) expandedFails - pkg else expandedFails + pkg
                        },
                        onViewAll = { showResultSheet = true },
                    )
                }
            }
            rowStatus?.let { msg ->
                item(key = "row-status") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        shape = MaterialTheme.shapes.extraSmall,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Text(
                            msg, style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
            if (rowModels.isEmpty()) {
                item(key = "empty") {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.empty_no_match), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { onQueryChange("") }) { Text(stringResource(R.string.empty_clear)) }
                    }
                }
            }
            items(
                rowModels,
                key = { it.app.packageName + ":" + it.disabled + ":" + it.restorable + ":" + it.loaded },
            ) { row ->
                ManageAppRow(
                    row = row,
                    // 行上的“应用”写明当前引擎（与详情页底栏的引擎入口同一口径）
                    applyLabel = stringResource(R.string.manage_row_apply, engineLabel(st.engine)),
                    canWrite = canWrite,
                    busy = st.busy,
                    onApply = { vm.setSdkForApp(row.app.packageName, ruleId, true) { msg -> rowStatus = msg.ifBlank { null } } },
                    onRestore = { vm.setSdkForApp(row.app.packageName, ruleId, false) { msg -> rowStatus = msg.ifBlank { null } } },
                )
            }
        }
    }
    bulkOp?.let { op ->
        if (showResultSheet) {
            OpResultSheet(op = op, labelOf = labelOf) { showResultSheet = false }
        }
    }
    if (confirmEverywhere) {
        // 批M3（F02）：确认消费同一份计划快照；批戊（E2）：写明 SDK、应用数、组件数与引擎——
        // 选“全部命中”时名单上只有筛出的几行，确认框把真正的目标数说清楚
        AlertDialog(
            onDismissRequest = { confirmEverywhere = false },
            title = {
                Text(pluralStringResource(R.plurals.manage_confirm_head, plan.eligibleCount, ruleName, plan.eligibleCount))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        pluralStringResource(
                            R.plurals.manage_confirm_counts, plan.totalComponents,
                            plan.totalComponents, engineLabel(plan.engine), plan.skipped.size,
                        )
                    )
                    if (plan.skipped.isNotEmpty()) {
                        Text(skippedBreakdown(plan), style = MaterialTheme.typography.bodySmall)
                    }
                    if (hiddenApps > 0) {
                        Text(pluralStringResource(R.plurals.manage_confirm_hidden, hiddenApps, hiddenApps))
                    }
                    Text(stringResource(R.string.manage_confirm_tail))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmEverywhere = false
                        // 批Q1（B01）：把确认所见的那份计划冻结传给执行（原只传 ruleId，VM 全量重算
                        // 致"当前筛选"扩回全部命中、PM 计划暗走 IFW）。执行回执经 OperationCenter
                        // 呈现（executed→""，不与回执重复）；前置拒绝（根/账本/代次过期/零目标）
                        // 返回原因文本 → rowStatus 就地展示（批Q4/B04）。
                        vm.disableSdkEverywhere(plan) { msg ->
                            rowStatus = msg.ifBlank { null }
                        }
                    }
                ) { Text(stringResource(R.string.risk_continue), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmEverywhere = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
private fun skippedBreakdown(plan: RuleActionPlan): String = stringResource(
    R.string.manage_plan_skipped,
    plan.skipped.size,
    plan.skipCount(SkipReason.PROTECTED),
    plan.skipCount(SkipReason.SYSTEM),
    plan.skipCount(SkipReason.NO_WRITABLE_COMPONENTS),
)

/** 计划卡（E3）：第一行说作用于几个应用，第二行是组件数、引擎与跳过数；按钮写明目标，在各宽度都独占一行靠右
 *  （与按钮同排会多出“刚好放得下却截字”的边界；360dp 下原计划文案就在“43 个组/件”处折断）。
 *  没有可操作项时不留禁用按钮，原位说明原因；IFW 下因“无可写组件”跳过的，给换引擎的入口。 */
@Composable
private fun PlanCard(
    plan: RuleActionPlan,
    hiddenApps: Int,
    busy: Boolean,
    canWrite: Boolean,
    audit: Boolean,
    rootGranted: Boolean,
    onBlock: () -> Unit,
    onSwitchEngine: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)) {
            Text(
                pluralStringResource(R.plurals.manage_plan_apps, plan.eligibleCount, plan.eligibleCount),
                style = MaterialTheme.typography.titleMedium
            )
            if (plan.eligibleCount > 0) {
                Text(
                    pluralStringResource(
                        R.plurals.manage_plan_comps, plan.totalComponents,
                        plan.totalComponents, engineLabel(plan.engine), plan.skipped.size,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (plan.skipped.isNotEmpty()) {
                Text(
                    skippedBreakdown(plan),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (hiddenApps > 0) {
                // 批戊（E2）：范围在“全部命中”而名单只有筛出的几行时，计划卡上再说一遍目标不止名单上这些
                Text(
                    pluralStringResource(R.plurals.manage_plan_hidden, hiddenApps, hiddenApps),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (plan.eligibleCount > 0) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    FilledTonalButton(
                        onClick = onBlock,
                        // 批M3（F02）：按钮计数 = 执行口径（可操作的应用数）
                        enabled = canWrite && !busy
                    ) {
                        Text(
                            pluralStringResource(R.plurals.manage_block_n, plan.eligibleCount, plan.eligibleCount),
                            textAlign = TextAlign.Center
                        )
                    }
                }
                when {
                    // 按钮置灰时说明为什么：审计模式只读、或没有 root 授权
                    audit -> PlanReason(R.string.exec_audit_note)
                    !rootGranted -> PlanReason(R.string.apply_need_root)
                }
            } else {
                Text(stringResource(R.string.manage_zero_plan), style = MaterialTheme.typography.bodyMedium)
                if (plan.skipCount(SkipReason.NO_WRITABLE_COMPONENTS) > 0 && plan.engine == Engine.IFW) {
                    OutlinedButton(onClick = onSwitchEngine) { Text(stringResource(R.string.manage_switch_engine)) }
                }
            }
        }
    }
}

@Composable
private fun PlanReason(res: Int) {
    Text(stringResource(res), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
}

// ── 回执（E4 / 外部审查 PR05）────────────────────────────────────────────────

private data class ReceiptStyle(
    val icon: ImageVector,
    val accent: Color,
    val container: Color,
    val content: Color,
)

/** 角色靠图标与文字分清，不只靠颜色。历史结果（不是当前计划的）用中性色——范围/引擎/规则已经变了。 */
@Composable
private fun receiptStyle(role: Receipt.Role, isCurrent: Boolean): ReceiptStyle {
    val c = MaterialTheme.colorScheme
    val icon = when (role) {
        Receipt.Role.DONE -> Icons.Outlined.CheckCircle
        Receipt.Role.PARTIAL -> Icons.Outlined.WarningAmber
        Receipt.Role.NOT_DONE -> Icons.Outlined.ErrorOutline
    }
    if (!isCurrent) return ReceiptStyle(icon, c.onSurfaceVariant, c.surfaceVariant, c.onSurfaceVariant)
    return when (role) {
        // 部分完成沿用结果卡的既有配色（批I2 F6：PARTIAL 用 secondary，不占数据强调的 tertiary）
        Receipt.Role.DONE -> ReceiptStyle(icon, c.primary, c.surfaceVariant, c.onSurfaceVariant)
        Receipt.Role.PARTIAL -> ReceiptStyle(icon, c.onSecondaryContainer, c.secondaryContainer, c.onSecondaryContainer)
        Receipt.Role.NOT_DONE -> ReceiptStyle(icon, c.onErrorContainer, c.errorContainer, c.onErrorContainer)
    }
}

/** 回执的摘要文字：展示时按界面语言生成。此前用的是执行当时记下的一句话（切了语言还显示旧语言）。 */
@Composable
private fun receiptSummary(m: Receipt.Model): String = when (m.role) {
    // 结局词与详情页结果卡同源（成功／部分完成／失败），图标之外文字上也说清是哪一种
    Receipt.Role.DONE ->
        stringResource(R.string.result_success) + " · " + pluralStringResource(R.plurals.receipt_done_apps, m.recorded.size, m.recorded.size)
    Receipt.Role.PARTIAL ->
        stringResource(R.string.result_partial) + " · " + when {
            m.notDone == 0 -> pluralStringResource(R.plurals.receipt_partial_comps, m.failedTotal, m.failedTotal)
            m.allUndone -> pluralStringResource(R.plurals.receipt_partial_undone, m.recorded.size, m.recorded.size, m.notDone)
            else -> pluralStringResource(R.plurals.receipt_partial_mixed, m.recorded.size, m.recorded.size, m.notDone)
        }
    Receipt.Role.NOT_DONE ->
        stringResource(R.string.result_failed) + " · " + if (m.allUndone) {
            pluralStringResource(R.plurals.receipt_none_undone, m.notDone, m.notDone)
        } else {
            pluralStringResource(R.plurals.receipt_none_failed, m.notDone, m.notDone)
        }
}

/** 回执固定一行摘要（吸顶），点一行展开/收起。 */
@Composable
private fun ReceiptCard(model: Receipt.Model, isCurrent: Boolean, open: Boolean, onToggle: () -> Unit) {
    val s = receiptStyle(model.role, isCurrent)
    Surface(
        color = s.container,
        contentColor = s.content,
        shape = MaterialTheme.shapes.extraSmall,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Column(Modifier.padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)) {
            Text(
                stringResource(if (isCurrent) R.string.manage_result_current else R.string.manage_result_history),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(start = 8.dp, top = 4.dp)
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable(onClick = onToggle)
                    .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(s.icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = s.accent)
                Spacer(Modifier.width(8.dp))
                // 摘要长时折成两行，给右侧的“展开/收起”留出间隔（实拍：没写成 50 个时紧贴着“收起”）
                Text(
                    receiptSummary(model), style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f).padding(end = 12.dp)
                )
                Text(
                    stringResource(if (open) R.string.receipt_collapse else R.string.receipt_expand),
                    style = MaterialTheme.typography.labelSmall
                )
                Icon(
                    Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp).rotate(if (open) 180f else 0f)
                )
            }
        }
    }
}

/** 展开后的回执：按结局分组的应用行；带失败组件的行点开列出组件（全页合计不超过 [Receipt.INLINE_MAX] 行），
 *  末尾给全量明细与“复制完整清单”。失败一律可打开——不再按“超过三个应用/原因超过三行”才给入口。 */
private fun LazyListScope.receiptItems(
    model: Receipt.Model,
    labelOf: (String) -> String,
    expanded: Set<String>,
    onToggle: (String) -> Unit,
    onViewAll: () -> Unit,
) {
    var budget = Receipt.INLINE_MAX
    var hidden = 0

    fun emit(titleRes: Int, tag: String, lines: List<Receipt.AppLine>) {
        if (lines.isEmpty()) return
        item(key = "receipt-group-$tag") {
            Text(
                pluralStringResource(titleRes, lines.size, lines.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 28.dp, top = 6.dp)
            )
        }
        items(lines, key = { "receipt-line-$tag-" + it.pkg }) { line ->
            ReceiptAppLine(line, labelOf, line.pkg in expanded) { onToggle(line.pkg) }
        }
        val (rows, cut) = Receipt.inlineFailed(lines, expanded, budget)
        budget -= rows.size
        hidden += cut
        if (rows.isNotEmpty()) {
            items(rows, key = { (pkg, c) -> "receipt-fail-$tag-$pkg-$c" }) { (_, c) ->
                Text(
                    c,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(start = 44.dp, end = 16.dp)
                )
            }
        }
    }

    emit(R.plurals.receipt_done_apps, "recorded", model.recorded)
    emit(R.plurals.receipt_group_undone, "undone", model.undone)
    emit(R.plurals.receipt_group_incomplete, "incomplete", model.incomplete)
    emit(R.plurals.receipt_group_failed, "failed", model.failed)

    if (hidden > 0 || model.failedTotal > 0 || model.notDone > 0) {
        item(key = "receipt-foot") {
            val shown = Receipt.INLINE_MAX - budget
            val notListed = model.notDone + model.recorded.count { it.hasFailures }
            val clipboard = LocalClipboardManager.current
            // 复制的文本在组合时生成（按钮回调里不能调 @Composable）
            val plain = receiptPlainText(model, labelOf)
            Column(Modifier.fillMaxWidth().padding(start = 28.dp, end = 16.dp, bottom = 8.dp)) {
                if (hidden > 0) {
                    Text(
                        stringResource(R.string.receipt_truncated, shown, shown + hidden),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onViewAll) {
                        Text(
                            pluralStringResource(R.plurals.result_view_all, notListed, notListed),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    if (model.failedTotal > 0) {
                        TextButton(onClick = { clipboard.setText(AnnotatedString(plain)) }) {
                            Text(stringResource(R.string.receipt_copy_all), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

/** 回执里的一个应用：“应用名 · N 个组件”或“应用名 · 原因”；有没写成的组件时可点开列出。 */
@Composable
private fun ReceiptAppLine(line: Receipt.AppLine, labelOf: (String) -> String, expanded: Boolean, onToggle: () -> Unit) {
    val label = labelOf(line.pkg)
    val text = if (line.kind == Receipt.Kind.RECORDED && !line.hasFailures) {
        pluralStringResource(R.plurals.receipt_app_comps, line.components, label, line.components)
    } else {
        stringResource(R.string.receipt_app_reason, label, operationDetailText(line.reason))
    }
    val n = line.failed.size + line.remainder
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (line.hasFailures) Modifier.clickable(onClick = onToggle) else Modifier)
            .padding(start = 28.dp, end = 16.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (line.hasFailures) {
            Text(
                pluralStringResource(R.plurals.receipt_show_failed, n, n),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Icon(
                Icons.Outlined.ExpandMore,
                contentDescription = null,
                modifier = Modifier.size(16.dp).rotate(if (expanded) 180f else 0f)
            )
        }
    }
}

// ── 应用行（E5）────────────────────────────────────────────────────────────

/** 以“·”分隔的几段说明：窄屏放不下时整段换到下一行，不把一个词从中间拆开（360dp · 1.3 倍字体实测：
 *  “设备已禁用 47/55 · 部分禁用”原来断在“部分”与“禁用”之间）。门禁按“同一行窗口里的文字用空格拼接”读数，
 *  各段仍在同一窗口里。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DotParts(parts: List<String>, color: Color) {
    FlowRow(horizontalArrangement = Arrangement.Start) {
        parts.forEachIndexed { i, part ->
            Text(
                if (i == 0) part else "· $part",
                style = MaterialTheme.typography.labelSmall,
                color = color,
                modifier = if (i == 0) Modifier else Modifier.padding(start = 8.dp)
            )
        }
    }
}

/** 主行应用名；第二行是设备现状（批M4 F03：部分禁用显式可见）；第三行分开说账本记着本工具能恢复多少、
 *  现场有多少不是本工具写的；右侧是明确的动作——有可恢复项是“恢复 N 项”，否则是“应用 IFW”，受保护的只读。 */
@Composable
private fun ManageAppRow(
    row: ManageRowModel,
    applyLabel: String,
    canWrite: Boolean,
    busy: Boolean,
    onApply: () -> Unit,
    onRestore: () -> Unit,
) {
    val a = row.app
    val scheme = MaterialTheme.colorScheme
    val pad = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
    ListItem(
        headlineContent = { Text(a.label.ifEmpty { a.packageName }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(MaterialTheme.shapes.small),
        supportingContent = {
            Column {
                if (!row.loaded) {
                    Text(stringResource(R.string.manage_not_loaded), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                } else {
                    val state = when {
                        row.disabled <= 0 -> stringResource(R.string.sheet_app_pending)
                        row.disabled >= row.total -> stringResource(R.string.row_live_full)
                        else -> stringResource(R.string.row_live_partial)
                    }
                    DotParts(
                        listOf(stringResource(R.string.manage_row_device, row.disabled, row.total), state),
                        if (row.disabled > 0) scheme.tertiary else scheme.onSurfaceVariant,
                    )
                }
                if (row.restorable + row.foreign + row.keptByOtherRule > 0) {
                    // 没有可恢复的记录时不写“本工具可恢复 0 项”——只说归属待核的那部分
                    val parts = listOfNotNull(
                        if (row.restorable > 0) stringResource(R.string.manage_row_restorable, row.restorable) else null,
                        if (row.foreign > 0) stringResource(R.string.manage_row_foreign, row.foreign) else null,
                        if (row.keptByOtherRule > 0) stringResource(R.string.manage_row_kept, row.keptByOtherRule) else null,
                    )
                    DotParts(parts, scheme.onSurfaceVariant)
                }
                if (row.protectedTarget) {
                    Text(stringResource(R.string.manage_protected), style = MaterialTheme.typography.labelSmall, color = scheme.outline)
                }
            }
        },
        trailingContent = {
            when (row.action) {
                RowAction.READ_ONLY -> Text(
                    stringResource(R.string.manage_read_only),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant
                )
                RowAction.RESTORE -> FilledTonalButton(onClick = onRestore, enabled = canWrite && !busy, contentPadding = pad) {
                    Text(
                        pluralStringResource(R.plurals.manage_row_restore, row.restorable, row.restorable),
                        style = MaterialTheme.typography.labelLarge, maxLines = 1
                    )
                }
                RowAction.APPLY -> OutlinedButton(
                    onClick = onApply,
                    enabled = canWrite && !busy && row.loaded && row.writable,
                    contentPadding = pad,
                ) {
                    Text(applyLabel, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        },
        colors = ListItemDefaults.colors(
            containerColor = if (row.loaded && row.total > 0 && row.disabled >= row.total) scheme.secondaryContainer
            else scheme.surfaceContainerLow
        ),
    )
}
