package io.github.deserthouse.prunoid.ui
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import io.github.deserthouse.prunoid.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.deserthouse.prunoid.core.engine.WorkModeId

// 设置页（E3 对齐 OptIcon 版式）：SectionTitle + SettingsCard 分组结构。
// 键值事实源在 SettingsRepository（DataStore），此处只做读写呈现。
// 批乙 B1（2026-12-13）：首页改成目录。此前首页把导航行与配置表单铺在同一层——「执行与自动化」
// 连着当分区标题和入口标题，往下直接是快照日期、完整源地址、应急命令全文（2026-11-30 同机对照）。
// 现在三个分区只放入口行与当前值；规则来源表单、应急命令全文与「清除全部 IFW」的影响范围和确认、
// 关于与致谢各在二级页（原地切换，返回键回上级——批V7 的执行页同款）。
// 既有合同不动：恢复入口常驻首页；审计模式与未授权时入口可见，「清除全部 IFW」在二级页里置灰并说明原因。

/** 二级页的名字（[SettingsScreen] 里 page 的取值；可保存，旋转与切语言后仍停在原页） */
private const val PAGE_EXEC = "exec"
private const val PAGE_SOURCES = "sources"
private const val PAGE_RECOVERY = "recovery"
private const val PAGE_ABOUT = "about"

/** 批己 J3（外部审查 PR08）：恢复点文件名 → 人可读时间（backup_yyyyMMdd-HHmmss.tar.gz → "yyyy-MM-dd HH:mm:ss"）；
 *  名字不合这个格式时返回文件名本身。列表与恢复确认框共用——确认框首行写的就是选中的时间与文件名。 */
internal fun backupTimeLabel(path: String): String {
    val fname = path.substringAfterLast("/")
    val m = Regex("""backup_(\d{8})-(\d{6})\.tar\.gz""").find(fname) ?: return fname
    val (d, t) = m.destructured
    return "${d.substring(0, 4)}-${d.substring(4, 6)}-${d.substring(6, 8)} " +
        "${t.substring(0, 2)}:${t.substring(2, 4)}:${t.substring(4, 6)}"
}

/** 备份保留份数的保存状态（批己 J3）：读回一致才进 SAVED */
private enum class KeepSave { IDLE, SAVING, SAVED, FAILED }

@Composable
fun SettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val st by vm.state.collectAsState()
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    androidx.activity.compose.BackHandler(enabled = page != null) { page = null }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            // 批J1（S01）：组间距 24dp（原 12dp 与 SectionTitle top16 叠加出 28dp 大空隙）；
            // 分区经 SettingsSection 包装后整组占一个间距槽
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Spacer(Modifier.height(4.dp))

            SettingsSection(stringResource(R.string.sec_general)) {
                // 批乙 B2/B3：两个偏好各是一行“标题 · 当前值”，点开底部单选面板
                SettingsCard {
                    Column {
                        WorkModeRow(st, vm)
                        RowDivider()
                        LanguageRow()
                    }
                }
            }

            SettingsSection(stringResource(R.string.sec_manage)) {
                SettingsCard {
                    Column {
                        val audit = st.workMode.id == WorkModeId.AUDIT
                        SettingRow(
                            icon = Icons.Outlined.Tune,
                            title = stringResource(R.string.sec_exec),
                            subtitle = if (audit) stringResource(R.string.exec_nav_sub_audit) else stringResource(
                                R.string.exec_nav_sub,
                                engineLabel(st.defaultEngine),
                                // 批己 J1（外部审查 PR06）：这一行写明是哪一档，不再只是“开/关”
                                autoStateLabel(st)
                            ),
                            onClick = { page = PAGE_EXEC }
                        ) { Chevron() }
                        RowDivider()
                        // 规则来源的当前状态在这里交代（批乙 B4：首页标题旁的订阅点随之移走）
                        val fetched = st.sources.filter { it.lastFetched.isNotBlank() }
                        SettingRow(
                            icon = Icons.Outlined.CloudDownload,
                            title = stringResource(R.string.nav_sources_title),
                            subtitle = if (fetched.isEmpty()) stringResource(R.string.nav_sources_sub_snapshot)
                                       else pluralStringResource(
                                           R.plurals.nav_sources_sub_fetched,
                                           st.sources.size,
                                           st.sources.size,
                                           fmtFetched(fetched.maxOf { it.lastFetched })
                                       ),
                            onClick = { page = PAGE_SOURCES }
                        ) { Chevron() }
                        // 通知权限只在被拒绝时出现，紧挨着依赖它的自动重应用；授权后不占位
                        NotifPermRow()
                        RowDivider()
                        SettingRow(
                            icon = Icons.Outlined.Build,
                            title = stringResource(R.string.nav_recovery_title),
                            subtitle = when {
                                st.ledgerCorrupted -> stringResource(R.string.nav_recovery_sub_corrupt)
                                st.ifwTotal > 0 -> stringResource(R.string.nav_recovery_sub_ifw, st.ifwTotal)
                                else -> stringResource(R.string.nav_recovery_sub)
                            },
                            subtitleColor = if (st.ledgerCorrupted) MaterialTheme.colorScheme.error
                                            else androidx.compose.ui.graphics.Color.Unspecified,
                            onClick = { page = PAGE_RECOVERY }
                        ) { Chevron() }
                    }
                }
            }

            // 「关于 Prunoid」单独一行，不配分区标题——排期 B1：分区标题不再与行同名
            SettingsCard {
                SettingRow(
                    icon = Icons.Outlined.Info,
                    title = stringResource(R.string.nav_about_title),
                    subtitle = stringResource(R.string.nav_about_sub, io.github.deserthouse.prunoid.BuildConfig.VERSION_NAME),
                    onClick = { page = PAGE_ABOUT }
                ) { Chevron() }
            }

            Spacer(Modifier.height(8.dp))
        }
    }

    when (page) {
        PAGE_EXEC -> SettingsExecScreen(
            vm = vm,
            onBack = { page = null }
        )

        PAGE_SOURCES -> SettingsSubPage(stringResource(R.string.nav_sources_title), onBack = { page = null }) { onMessage ->
            val form by vm.sourceForm.collectAsState()
            SubscriptionsCard(st, vm, onShowAddSource = { vm.openSourceForm() }, onMsg = onMessage)
            // 批己 J2（外部审查 PR07）：表单与它的错误都放在 VM（带身份）——每次打开是新表单，
            // 关掉即清；一次提交的结果只回到提交它的那张表单
            form?.let { f ->
                AddSourceDialog(
                    form = f,
                    onEdit = { name, url -> vm.editSourceForm(f.seq, name, url) },
                    onSubmit = { vm.submitSourceForm(onMessage) },
                    onDismiss = { vm.closeSourceForm(f.seq) },
                )
            }
        }

        PAGE_RECOVERY -> SettingsSubPage(stringResource(R.string.nav_recovery_title), onBack = { page = null }) { onMessage ->
            RecoveryCards(st, vm, onMsg = onMessage)
        }

        PAGE_ABOUT -> SettingsSubPage(stringResource(R.string.nav_about_title), onBack = { page = null }) { onMessage ->
            AboutCard(st, vm, onMessage)
            CreditsSection()
        }
    }
}

/** 二级页的公共外壳：自己的顶栏与 Snackbar——根页被本页盖住，根页的 Snackbar 在这里看不见。
 *  [content] 拿到 onMessage，用来在本页报结果。 */
@Composable
private fun SettingsSubPage(
    title: String,
    onBack: () -> Unit,
    content: @Composable ColumnScope.(onMessage: (String) -> Unit) -> Unit
) {
    val snackbar = rememberSnackbar()
    var msg by remember { mutableStateOf<String?>(null) }
    var msgSeq by remember { mutableStateOf(0) }
    SnackbarEffect(snackbar, msg, msgSeq)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Spacer(Modifier.height(4.dp))
            content { m -> msg = m; msgSeq++ }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupDialog(vm: AppViewModel, onMessage: (String) -> Unit, onDismiss: () -> Unit) {
    // F3：备份=可选机制。批S3（V09）：自 AlertDialog 改任务底表——十份时间戳文件/路径说明/
    // 份数编辑超出对话框承载量（长说明把控件推到末尾）；底表顶部=份数与保留摘要，
    // 列表=人可读日期主行+文件名次级，存储说明折叠进"存储详情"，恢复动作绑定所选。
    // 批R4（审计 P-6）：LaunchedEffect 异步加载（备份多时不再卡主线程）
    var backups by remember { mutableStateOf<List<String>>(emptyList()) }
    // 批U3（C06）+批X2（M07）：三态真实贯通——VM 不再吞错，错误态可达且带重试
    var loadState by remember { mutableStateOf("loading") }  // loading/ready/error
    var loadAttempt by remember { mutableStateOf(0) }
    LaunchedEffect(loadAttempt) {
        loadState = "loading"
        vm.listBackups().fold(
            onSuccess = { backups = it; loadState = "ready" },
            onFailure = { loadState = "error" },
        )
    }
    // 批J#3：备份快照是全量状态，多选恢复语义不成立——改单选（最后选中者生效）
    var selected by remember { mutableStateOf<String?>(null) }
    // 批J2（S06）：显示与存储同口径——存量 0（未设置过）按生效值 1 呈现，不再显示 0 存 1
    var keepText by remember { mutableStateOf(vm.state.value.backupKeep.coerceAtLeast(1).toString()) }
    var confirmRestore by remember { mutableStateOf(false) }
    var storeOpen by remember { mutableStateOf(false) }
    // 批S3 lint：组合期读 StateFlow.value 禁用——collectAsState 订阅
    val bSt by vm.state.collectAsState()

    // 批辛（X2）：跳过 M3 面板的半高态，返回一次就关。原先收键盘后的下一次返回被“降到半高”吃掉——这个面板的
    // 半高锚点与它本来的位置重合，看不出任何变化，改过份数之后要按三次才关得掉；打开的位置不变
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(stringResource(R.string.backup_entry_title), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (loadState) {
                        "loading" -> stringResource(R.string.backup_loading)
                        "error" -> stringResource(R.string.backup_load_error)
                        else -> pluralStringResource(
                            R.plurals.backup_sheet_summary,
                            backups.size, backups.size, bSt.backupKeep.coerceAtLeast(1)
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (loadState == "error") MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (loadState == "error") {
                    // 批X2（M07）：错误态可重试
                    TextButton(onClick = { loadAttempt++ }) { Text(stringResource(R.string.retry)) }
                }
            }
            Spacer(Modifier.height(12.dp))
            // ── 保留份数（自由填写，不再滑杆）──
            // 批己 J3（外部审查 PR08）：标签在上、输入与保存状态在下（原四样挤在一行）；点“保存”后读回一致
            // 才显示“已保存”，失败保留输入、可以重试；保存中不能重复提交
            var keepSave by remember { mutableStateOf(KeepSave.IDLE) }
            Column {
                Text(stringResource(R.string.backup_keep_title), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = keepText,
                        onValueChange = { v ->
                            keepText = v.filter { it.isDigit() }.take(5)
                            keepSave = KeepSave.IDLE
                        },
                        singleLine = true,
                        enabled = keepSave != KeepSave.SAVING,
                        modifier = Modifier.width(110.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = {
                            val n = keepText.toIntOrNull()?.coerceIn(1, 99999) ?: 10
                            keepSave = KeepSave.SAVING
                            // 批J2（S06）：回写实际生效值——原输入 0 时提示已保存但实际存 1
                            keepText = n.toString()
                            vm.setBackupKeep(n) { ok -> keepSave = if (ok) KeepSave.SAVED else KeepSave.FAILED }
                        },
                        enabled = keepText.toIntOrNull() != null && keepSave != KeepSave.SAVING
                    ) { Text(stringResource(R.string.save)) }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        when (keepSave) {
                            KeepSave.SAVING -> stringResource(R.string.backup_keep_saving)
                            KeepSave.SAVED -> stringResource(R.string.backup_keep_saved)
                            KeepSave.FAILED -> stringResource(R.string.backup_keep_failed)
                            KeepSave.IDLE -> ""
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (keepSave == KeepSave.FAILED) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            // ── 恢复点：LazyColumn 受限高度（批U3/C06——eager forEach 成本随份数线性增长）──
            Text(stringResource(R.string.backup_points_title), style = MaterialTheme.typography.titleSmall)
            if (loadState == "ready" && backups.isEmpty()) {
                Text(
                    // 批己 J3（外部审查 PR08）：空态随开关变——开关关着时不再说“应用规则时会自动创建”
                    stringResource(if (bSt.backupEnabled) R.string.recovery_empty else R.string.recovery_empty_off),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (loadState == "ready") {
                Spacer(Modifier.height(4.dp))
                androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    items(backups.size) { idx ->
                        val path = backups[idx]
                    val fname = path.substringAfterLast("/")
                    val human = backupTimeLabel(path)
                    // 批J2（S07）：单选语义 RadioButton 化+整行可点
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable { selected = path }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selected == path,
                            onClick = { selected = path }
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                human ?: fname,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                fname,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                }
                // 批U3（C06）：恢复动作固定于列表之后一次可达（不穿越全部条目）
                Button(
                    onClick = { confirmRestore = true },
                    enabled = selected != null,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                ) { Text(stringResource(R.string.restore_selected)) }
            }
            Spacer(Modifier.height(8.dp))
            // ── 存储详情折叠（howto/路径/说明）──
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable { storeOpen = !storeOpen }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.backup_store_details),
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
            androidx.compose.animation.AnimatedVisibility(
                visible = storeOpen,
                enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()
            ) {
                Column {
                    Text(
                        stringResource(R.string.backup_howto),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.backup_path_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "/data/data/io.github.deserthouse.prunoid/files/backups/",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(
                        stringResource(R.string.backup_path_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        stringResource(R.string.backup_keep_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text(stringResource(R.string.restore_selected)) },
            text = {
                Column {
                    // 批己 J3（外部审查 PR08）：首行写选中的时间与文件名——确认前能最后核准是哪一个恢复点
                    selected?.let { p ->
                        Text(backupTimeLabel(p), style = MaterialTheme.typography.titleSmall)
                        Text(
                            p.substringAfterLast("/"),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(stringResource(R.string.backup_restore_confirm))
                }
            },
            confirmButton = {
                // 批J2：单次确认（用户明令拆除倒计时）
                TextButton(
                    onClick = {
                        confirmRestore = false
                        vm.restoreBackup(selected!!) { onMessage(it) }
                        selected = null
                        onDismiss()
                    }
                ) { Text(stringResource(R.string.restore), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRestore = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}


/** 批己 J2（外部审查 PR07）：添加规则源的对话框。输入、提交中与错误都在 [form]（VM 持有）里——
 *  旋转不丢、关掉即清；地址按规范化后的结果校验（此前按钮按原文判断、提交时才去空白）。
 *  明文 HTTP 的提醒与失败信息作为输入框的说明行紧贴在输入框下面（批G4：dialog 的 dim 层压住
 *  页面的 Snackbar，错误只能显示在对话框里）。 */
@Composable
fun AddSourceDialog(
    form: AppViewModel.SourceForm,
    onEdit: (name: String, url: String) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val urlOk = remember(form.url) { io.github.deserthouse.prunoid.core.rules.SourceUrl.normalize(form.url) != null }
    val plainHttp = remember(form.url) { io.github.deserthouse.prunoid.core.rules.SourceUrl.isPlainHttp(form.url) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_source_title)) },
        text = {
            // 批J3（S09）：滚动退路——键盘弹出/长错误时内容可滚，按钮不再被截断
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.add_source_desc))
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = form.name,
                    onValueChange = { onEdit(it, form.url) },
                    singleLine = true,
                    enabled = !form.submitting,
                    label = { Text(stringResource(R.string.name_optional)) }
                )
                OutlinedTextField(
                    value = form.url,
                    onValueChange = { onEdit(form.name, it) },
                    singleLine = true,
                    enabled = !form.submitting,
                    isError = form.error != null,
                    label = { Text("https://…") },
                    supportingText = {
                        Column {
                            if (plainHttp) {
                                // 批Z3（第五轮审查 R5-13）：明文 HTTP 风险可见——带图标的警示色，贴着输入框
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Outlined.WarningAmber,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        stringResource(R.string.addsource_http_warning),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            form.error?.let {
                                Spacer(Modifier.height(4.dp))
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                )
                Spacer(Modifier.height(6.dp))
                // 批T3：自建源置信度与信任披露
                Text(
                    stringResource(R.string.addsource_disclosure),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onSubmit,
                enabled = urlOk && !form.submitting
            ) { Text(if (form.submitting) stringResource(R.string.adding) else stringResource(R.string.add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

/** 批V7（ME-05）：执行与自动化二级页——EnginesCard/AutomationBackupCard 自根页下沉；
 *  机制全文、引擎段选与备份明细在此层，根页保留导航行+当前值摘要。 */
@Composable
private fun SettingsExecScreen(vm: AppViewModel, onBack: () -> Unit) {
    SettingsSubPage(stringResource(R.string.sec_exec), onBack = onBack) { onMessage ->
        val st by vm.state.collectAsState()
        var showBackup by rememberSaveable { mutableStateOf(false) }
        if (st.workMode.id.name == "ROOT") {
            EnginesCard(st, vm)
            AutomationBackupCard(st, vm, onShowBackup = { showBackup = true })
        } else {
            // 审计模式下这两张卡不渲染（批N 的既有条件）——留一句说明，页面不至于只有一个标题
            SettingsCard {
                Text(
                    stringResource(R.string.exec_audit_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
        if (showBackup) {
            BackupDialog(vm = vm, onMessage = onMessage, onDismiss = { showBackup = false })
        }
    }
}
