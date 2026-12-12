package io.github.deserthouse.prunoid.ui
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import io.github.deserthouse.prunoid.R
import io.github.deserthouse.prunoid.core.engine.AppliedRulesStore
import io.github.deserthouse.prunoid.core.rules.Safety
import io.github.deserthouse.prunoid.core.rules.descriptionLead
import io.github.deserthouse.prunoid.core.scanner.ScannedApp
import io.github.deserthouse.prunoid.core.scanner.SdkHit
import io.github.deserthouse.prunoid.ui.SearchField

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SdkArchiveSheet(
    hit: SdkHit,
    app: ScannedApp,
    vm: AppViewModel,
    appliedEntry: AppliedRulesStore.AppliedEntry?,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    libraryContext: Boolean = false,
    // 批FF3（七审 AV04）：库上下文的在机扫描命中数（跨应用去重）——锚点数不再冒充现场命中数
    scanHitCount: Int? = null,
    // 批FF-B3（AA3）：管理职责移至独立目的地——档案弹层回归阅读，此回调打开管理页
    onOpenManage: (() -> Unit)? = null
) {
    val info = remember(hit.ruleId) { vm.ruleInfo(hit.ruleId) }
    // 批N3（F05）：三分口径数据行——在机命中/现场禁用/本工具账本同屏对照
    //（原仅"已禁用 K"按账本口径，与详情页现场行 11 并置时被误读为现场回读）
    val liveSet = vm.state.collectAsState().value.liveDisabled[app.packageName]
    val liveN = if (libraryContext) -1
        else liveSet?.count { c -> hit.matchedComponents.any { it == c } } ?: -1
    val ledgerN = appliedEntry?.components?.count { c -> hit.matchedComponents.any { it == c } } ?: 0
    val groups = remember(hit.ruleId) {
        hit.matchedComponents.groupBy { cn ->
            hit.componentTypes[cn] ?: when {
                cn.endsWith("Activity") -> "activity"
                cn.endsWith("Service") -> "service"
                cn.endsWith("Receiver") -> "receiver"
                cn.endsWith("Provider") -> "provider"
                else -> "other"
            }
        }
    }
    // 批N3（F11）：资料区折叠——来源/维护者/组件清单让位"用途与影响"阅读主轴
    var dataOpen by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.Start
        ) {
            // ── 头部（批S1/V05）：紧凑左对齐身份行——原 56dp 居中 monogram+多行堆叠占据
            // 首屏主轴；现身份一行（图标+名称/类别+安全徽标），别名降入资料折叠区。
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SdkMonogram(hit.ruleId, hit.name, Modifier.size(40.dp), vm.ruleInfo(hit.ruleId)?.iconUrl, iconSize = 24.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(hit.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        categoryLabel(hit.category),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // judge 拉通重审补：档案卡头部四级安全徽标（详情 SDK 行一致性）
                SafetyBadge(hit.safety)
            }
            Spacer(Modifier.height(10.dp))
            // ── 数据行（批N3/F05）：三分口径同屏对照 ──
            if (!libraryContext) {
                if (liveN >= 0) {
                    Text(
                        stringResource(R.string.sheet_onsite_line, hit.matchedComponents.size, liveN, ledgerN),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    // live 未加载（扫描未覆盖该 app 现场）——如实只给两口径，不伪装
                    Text(
                        stringResource(R.string.sheet_ledger_line, hit.matchedComponents.size, ledgerN),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                Text(
                    // 批FF3（七审 AV04）：库上下文区分两口径——在机扫描命中 vs 规则显式锚点
                    stringResource(R.string.sheet_matched_scan, scanHitCount ?: 0, hit.matchedComponents.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(10.dp))
            // ── 用途与影响（批N3/F11）：描述+安全依据+副作用优先于来源/维护信息 ──
            // 批甲 A7：阅读顺序=用途一句话 → 禁用影响 → 完整说明。长描述（如 Jetpack App Startup 四句
            // 167 字）不再把"副作用／可安全禁用"压到卡片末尾；描述只有一句时与改版前一样
            ArchiveFieldCard(stringResource(R.string.sheet_usage_title)) {
                Column {
                    val fullDesc = info?.description?.takeIf { it.isNotBlank() }
                    val lead = remember(fullDesc) { fullDesc?.let { descriptionLead(it) } }
                    if (lead.isNullOrBlank()) {
                        Text(stringResource(R.string.unknown), style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text(
                            lead,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.sheet_sideeffect) + ": " +
                            (info?.sideEffect?.takeIf { it.isNotBlank() && !it.equals("unknown", true) && it != "未知" }
                                ?: stringResource(R.string.unknown)),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.sheet_safe) + ": " +
                            if (info?.safeToBlock == true) stringResource(R.string.yes) else stringResource(R.string.no_caution),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (fullDesc != null && lead != null && lead != fullDesc.trim()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.sheet_full_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(fullDesc, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            // ── 动作区（阅读主轴之后）──
            if (!libraryContext) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.sheet_toggle), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = checked, onCheckedChange = onToggle)
                }
            }
            if (libraryContext) {
                // 批FF-B3（AA3）：管理职责移至独立目的地——档案弹层回归阅读 + 管理入口行
                Spacer(Modifier.height(12.dp))
                val st0 = vm.state.collectAsState().value
                val userApps = st0.apps.filter { a -> a.matchedSdks.any { it.ruleId == hit.ruleId } }
                Button(
                    onClick = { onOpenManage?.invoke() },
                    enabled = onOpenManage != null && userApps.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.manage_open, userApps.size))
                }
            }
            Spacer(Modifier.height(12.dp))
            // ── 资料区折叠（批N3/F11）：来源/维护者/组件清单进二级 ──
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { dataOpen = !dataOpen }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.sheet_data_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
            AnimatedVisibility(
                visible = dataOpen,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column {
                    // 批S1（V05）：别名自首屏头部降入资料区（合并实体的另一名字）
                    vm.aliasesFor(hit.name).takeIf { it.isNotBlank() }?.let { alias ->
                        ArchiveFieldCard(stringResource(R.string.sheet_alias)) {
                            Text(alias, style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    info?.sourceLink?.takeIf { it.isNotBlank() }?.let { link ->
                        // 批R5（审计 P-11）：sourceLink 改可点（原 tertiary 色形似链接却只读不可点；CreditEntry 同款触达）
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        ArchiveFieldCard(stringResource(R.string.sheet_links)) {
                            Text(
                                link,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clickable {
                                        runCatching {
                                            ctx.startActivity(
                                                android.content.Intent(android.content.Intent.ACTION_VIEW, link.toUri())
                                            )
                                        }
                                    }
                                    .padding(vertical = 2.dp)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    ArchiveFieldCard(stringResource(R.string.sheet_dev)) {
                        Text(
                            listOf(
                                info?.devTeam?.ifBlank { info?.company }?.takeIf { it.isNotBlank() },
                                info?.confidence?.let { stringResource(R.string.conf_label, confidenceLabel(it)) }
                            ).filterNotNull().joinToString(" · ").ifBlank { stringResource(R.string.unknown) },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    info?.contributors?.takeIf { it.isNotEmpty() }?.let { c ->
                        ArchiveFieldCard(stringResource(R.string.sheet_contributors)) {
                            Text(c.joinToString("、"), style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    ArchiveFieldCard(
                        // 批FF3（七审 AV04）：库上下文区分两口径——在机扫描命中 vs 规则显式锚点
                        if (scanHitCount != null) stringResource(R.string.sheet_matched_scan, scanHitCount, hit.matchedComponents.size)
                        else stringResource(R.string.sheet_matched, hit.matchedComponents.size)
                    ) {
                        Column {
                            val typeOrder = listOf("activity", "service", "receiver", "provider", "other")
                            typeOrder.forEach { t ->
                                val comps = groups[t] ?: return@forEach
                                Spacer(Modifier.height(6.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text(
                                        "${typeLabel(t)} × ${comps.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                                comps.forEach { c ->
                                    Text(
                                        c,
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.bodySmall,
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
}
