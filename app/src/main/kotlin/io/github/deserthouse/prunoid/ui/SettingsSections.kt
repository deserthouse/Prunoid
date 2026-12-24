package io.github.deserthouse.prunoid.ui
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.material.icons.outlined.Launch
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.Image
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.ui.res.stringResource
import io.github.deserthouse.prunoid.R
import io.github.deserthouse.prunoid.BuildConfig
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.net.toUri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.deserthouse.prunoid.core.engine.Engine

// 设置页分区函数（批G2a 自 SettingsScreen.kt 拆出）：
// Language/NotifPerm/WorkMode/Engines/AutomationBackup/Subscriptions/
// Recovery/About/Credits/Compliance 十一分区 + 共享辅件（SectionTitle/SettingsCard/
// SettingRow/CreditEntry/fmtFetched）。键值事实源仍在 SettingsRepository（DataStore）。

// ISO 时间戳 → 本地可读格式；解析失败原样返回
internal fun fmtFetched(iso: String): String = runCatching {
    val t = java.time.Instant.parse(iso)
    java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm")
        .withZone(java.time.ZoneId.systemDefault())
        .format(t)
}.getOrDefault(iso)

/** OptIcon 同款致谢条目：项目名 + 描述 + 可点链接 */
@Composable
internal fun CreditEntry(project: String, description: String, url: String) {
    val ctx = LocalContext.current
    // 批I3（OptIcon 样板）：名=bodyMedium Medium；URL 行=整行触达（48dp 底）+ 图标推至行尾
    Column(Modifier.padding(vertical = 6.dp)) {
        Text(
            project,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        Text(
            description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(MaterialTheme.shapes.medium)
                .clickable {
                    runCatching {
                        ctx.startActivity(
                            android.content.Intent(android.content.Intent.ACTION_VIEW, url.toUri())
                        )
                    }
                }
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                url.removePrefix("https://"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            Icon(Icons.Outlined.Launch, contentDescription = null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** OptIcon 同款分组标题（卡片外的小节标题） */
@Composable
internal fun SectionTitle(title: String) {
    // 批I3（OptIcon 样板）：primary 色 Medium；批J1（S01）：top 间距交由父列表组间距
    //（spacedBy 24dp），标题只保留标题-内容 8dp——原 top16 与全局间隔叠加致分区头部空隙过大
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

/** 批J1（S01）：分区自管间距包装——标题+内容成组，父列表把整组当一个间距槽（原两者散排在
 *  spacedBy 列表里，组间距被均摊进标题与卡片之间）。分区内容与控件不动。 */
@Composable
internal fun SettingsSection(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column {
        SectionTitle(title)
        // 批R2（V06）：组内明确 12dp 间隔——五个组的子项均为独立任务卡（报告 V06 方案B：
        // 独立任务卡保独立轮廓+组内间隔；普通设置行才合组单 Surface）。原零缝相贴=
        // 组与卡两套边界语法叠加的根因表象；全局统一加距会制造其它多余空隙，只在组内层负责。
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}

/** OptIcon 同款分组卡片 */
@Composable
internal fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) { Column(content = content) }
}

/** OptIcon 同款设置行：图标 + 标题 + 副标题 + 尾部动作。
 *  批乙 B1：[subtitle] 可空（目录里的入口行不一定有副标题），[subtitleColor] 给异常状态用（账本损坏）。 */
@Composable
internal fun SettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    subtitleMaxLines: Int = 2,
    onClick: (() -> Unit)? = null,
    subtitleColor: Color = Color.Unspecified,
    action: @Composable (() -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 批F4/PD7：非可点击行也给视觉反馈（长按提示）——暂不处理（列表行本身无交互即无反馈需求）
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (subtitleColor == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant
                            else subtitleColor,
                    maxLines = subtitleMaxLines,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        // 批R4（审计 B-3）：动作位前留水平间隙——auto 行长副标题首行曾贴住开关
        if (action != null) {
            Spacer(Modifier.width(8.dp))
            action?.invoke()
        }
    }
}

/** 合组卡片里两行之间的分隔线（批乙 B1）：缩进到文字起点（16 内边距 + 24 图标 + 16 间隙） */
@Composable
internal fun RowDivider() {
    HorizontalDivider(Modifier.padding(start = 56.dp))
}

/** 目录入口行尾部的箭头 */
@Composable
internal fun Chevron() {
    Icon(
        Icons.AutoMirrored.Outlined.KeyboardArrowRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** 单选面板的一个选项 */
internal class ChoiceOption(val value: String, val label: String, val supporting: String? = null, val selected: Boolean)

/** 底部单选面板（批乙 B2/B3）：偏好行点开后弹出，选中即生效并关闭。整行可点、单选语义 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SingleChoiceSheet(
    title: String,
    options: List<ChoiceOption>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 12.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            options.forEach { opt ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .selectable(
                            selected = opt.selected,
                            role = Role.RadioButton,
                            onClick = {
                                onSelect(opt.value)
                                onDismiss()
                            }
                        )
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = opt.selected, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(opt.label, style = MaterialTheme.typography.bodyLarge)
                        if (opt.supporting != null) {
                            Text(
                                opt.supporting,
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

/** 通知权限行：只在被拒绝时出现（批乙 B1）。点击跳系统「应用通知」页——自动弹窗在用户点过
 *  Don't allow 后永不再现（MainActivity 记忆），这里是唯一的反悔通道。 */
@Composable
internal fun NotifPermRow() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val sdk33 = android.os.Build.VERSION.SDK_INT >= 33
    fun grantedNow() = !sdk33 || androidx.core.content.ContextCompat.checkSelfPermission(
        ctx, android.Manifest.permission.POST_NOTIFICATIONS
    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(grantedNow()) }
    // 从系统设置返回时刷新状态（页面在组合内切换、不触发 recreate，需生命周期钩子）
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) granted = grantedNow()
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    if (!granted) {
        SettingRow(
            icon = Icons.Outlined.Notifications,
            title = stringResource(R.string.notif_perm_title),
            subtitle = stringResource(R.string.notif_perm_denied),
            onClick = {
                ctx.startActivity(
                    android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                    }
                )
            }
        ) {
            Icon(
                Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        }
    }
}

/** 当前语种对应的选项值：中文系 → "zh-CN"，英文系 → "en"，其余或未设置 → ""（跟随系统）。
 *  大小写不敏感——系统的应用语言页可能写成 zh-Hans-CN、en-US 这类带地区的标签。 */
internal fun currentLanguageOption(tags: String): String = when {
    tags.startsWith("zh", ignoreCase = true) -> "zh-CN"
    tags.startsWith("en", ignoreCase = true) -> "en"
    else -> ""
}

/** 批己 J1（外部审查 PR06）：设置首页那一行里自动重应用的状态——关闭 / 打开时核对 / 实时重应用。
 *  原先只写“开/关”，看不出是哪一档，要与二级页的说明对照着读才知道会不会常驻。 */
@Composable
internal fun autoStateLabel(st: AppUiState): String = when {
    !st.autoReapply -> stringResource(R.string.auto_state_off)
    st.reapplyMode == "realtime" -> stringResource(R.string.auto_state_realtime)
    else -> stringResource(R.string.auto_state_open)
}

/** 语言行（批乙 B2）：「应用语言 · 当前值」，点开单选面板。此前是常驻的三段分段按钮，和详情页
 *  切换正文的分段控件是同一类组件，却改的是整个应用的偏好；现在每次进设置都能扫到当前值。
 *  语言仍走官方 per-app locales（批T7：AppCompatDelegate，与系统「应用语言」入口同源），
 *  切换会重建 Activity——设置页停在语言行附近。 */
@Composable
internal fun LanguageRow() {
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    // 以配置对象为键：语言、字号、深浅色变化（都会重建或更新配置）后重读当前语种
    val fromConfig = remember(config) { androidx.appcompat.app.AppCompatDelegate.getApplicationLocales().toLanguageTags() }
    // 只靠配置变化重读会漏一种情形：从“简体中文”切回“跟随系统”而系统语种恰是中文——界面文字不变、
    // Activity 不重建，配置对象也不换（候选包上机实测：系统读回 []，行里仍写“简体中文”）。
    // 所以选中后直接用选中的值；真发生配置变化时 Activity 重建，这里清空、改读系统。
    var picked by remember { mutableStateOf<String?>(null) }
    val curTag = currentLanguageOption(picked ?: fromConfig)
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val valueLabel = stringResource(
        when (curTag) {
            "zh-CN" -> R.string.lang_zh
            "en" -> R.string.lang_en
            else -> R.string.lang_system
        }
    )
    SettingRow(
        icon = Icons.Outlined.Translate,
        title = stringResource(R.string.row_title_value, stringResource(R.string.lang_title), valueLabel),
        onClick = { open = true }
    ) { Chevron() }
    if (open) {
        SingleChoiceSheet(
            title = stringResource(R.string.lang_panel_title),
            options = listOf(
                ChoiceOption("", stringResource(R.string.lang_system), selected = curTag == ""),
                ChoiceOption("zh-CN", stringResource(R.string.lang_zh), selected = curTag == "zh-CN"),
                ChoiceOption("en", stringResource(R.string.lang_en), selected = curTag == "en")
            ),
            onSelect = { tag ->
                if (tag != curTag) {
                    picked = tag
                    androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(
                        androidx.core.os.LocaleListCompat.forLanguageTags(tag)
                    )
                }
            },
            onDismiss = { open = false }
        )
    }
}

/** 工作模式行（批乙 B3，与语言行同构）：标题带当前值，说明文字做副标题，点开单选面板 */
@Composable
internal fun WorkModeRow(st: AppUiState, vm: AppViewModel) {
    val rootSelected = st.workMode.id.name == "ROOT"
    // 批R1（审计 B-6）：说明如实反映当前能力——配置选了 Root 但未授权时不说成全能力
    val rootMissing = rootSelected && !st.rootGranted
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    SettingRow(
        icon = Icons.Outlined.AdminPanelSettings,
        title = stringResource(
            R.string.row_title_value,
            stringResource(R.string.wm_title),
            stringResource(if (rootSelected) R.string.wm_root else R.string.wm_audit)
        ),
        // 行里放短副标题，完整说明在单选面板里；未授权时的红字要读得全（含恢复路径），不截断
        subtitle = stringResource(
            when {
                rootMissing -> R.string.wm_root_noroot
                rootSelected -> R.string.wm_root_sub
                else -> R.string.wm_audit_sub
            }
        ),
        subtitleMaxLines = if (rootMissing) 4 else 2,
        subtitleColor = if (rootMissing) MaterialTheme.colorScheme.error else Color.Unspecified,
        onClick = { open = true }
    ) { Chevron() }
    if (open) {
        SingleChoiceSheet(
            title = stringResource(R.string.wm_panel_title),
            options = listOf(
                ChoiceOption("root", stringResource(R.string.wm_root), stringResource(R.string.wm_root_desc), selected = rootSelected),
                ChoiceOption("audit", stringResource(R.string.wm_audit), stringResource(R.string.wm_audit_desc), selected = !rootSelected)
            ),
            onSelect = { vm.setWorkMode(it) },
            onDismiss = { open = false }
        )
    }
}
@Composable
internal fun EnginesCard(st: AppUiState, vm: AppViewModel) {
    // ── 禁用引擎（批N：仅 root 模式显示，二级级联） ──
    if (st.workMode.id.name == "ROOT") {
    SettingsCard {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.engine_default_title), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Engine.entries.forEachIndexed { i, e ->
                    SegmentedButton(
                        // 批X4（审查 PN-16）：设置页显示持久默认引擎（与详情页临时选择分离）
                        selected = st.defaultEngine == e,
                        onClick = { vm.setDefaultEngine(e.name) },
                        shape = SegmentedButtonDefaults.itemShape(index = i, count = Engine.entries.size)
                    ) {
                        // 批J1（S02）：单行标签——长中文标签换行会令各按钮高度不齐（M3 段选组
                        // 各按钮独立测量无同高约束），单行后组内天然同高
                        Text(engineLabel(e), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.engine_default_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))
            // 批FF-B4（方案B S2c/D03）：机制长说明默认收起、点击展开——日常设置不与原理解释争夺首屏
            var enginesOpen by remember { mutableStateOf(false) }
            Row(
                // 批J3（S08）：折叠行 48dp 触达（原无 min 高度=纯文本行高，触达与其它行不一致）
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.small).clickable { enginesOpen = !enginesOpen },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.engines_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Icon(
                    Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = if (enginesOpen) 180f else 0f }
                )
            }
            AnimatedVisibility(enginesOpen) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.engine_ifw_title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        // aapt2 会剥资源字符串尾部空格，拼接空格只能在这里补
                        stringResource(R.string.engine_ifw_body1) + " " +
                            stringResource(R.string.engine_ifw_body2),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.engine_pm_title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.engine_pm_body1) + " " +
                            stringResource(R.string.engine_pm_body2),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.engines_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    }

}
@Composable
internal fun AutomationBackupCard(st: AppUiState, vm: AppViewModel, onShowBackup: () -> Unit) {
    // ── 自动化与备份（批N：仅 root 模式） ──
    if (st.workMode.id.name == "ROOT") {
    SettingsCard {
        Column(Modifier.padding(vertical = 4.dp)) {
            SettingRow(
                icon = Icons.Outlined.Autorenew,
                title = stringResource(R.string.auto_title),
                // 批己 J1（外部审查 PR06）：说明随总开关变。原句固定写着“后台常驻服务 + 常驻通知”，
                // 与下方“打开时”档的“无常驻服务”同屏矛盾
                subtitle = stringResource(if (st.autoReapply) R.string.auto_summary else R.string.auto_summary_off),
                subtitleMaxLines = 4,
                // 批R2（V07）：布尔行合同——正文与开关同一切换动作（原仅开关响应，外观近导航行）
                onClick = { vm.setAutoReapply(!st.autoReapply) }
            ) {
                Switch(checked = st.autoReapply, onCheckedChange = { vm.setAutoReapply(it) })
            }
            if (st.autoReapply) {
                // 批N：重应用档位（realtime=常驻服务/open=启动对账，默认 open）
                // 批J1（S03）：与其它选择组同构——fillMaxWidth+对称 end padding、标签字号
                // 取组默认（原独用 labelSmall+无 end/宽度约束，窄屏按钮挤压）
                Row(
                    Modifier.fillMaxWidth().padding(start = 56.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf("open" to stringResource(R.string.reapply_open), "realtime" to stringResource(R.string.reapply_realtime)).forEachIndexed { i, (tag, label) ->
                            SegmentedButton(
                                selected = st.reapplyMode == tag,
                                onClick = { vm.setReapplyMode(tag) },
                                shape = SegmentedButtonDefaults.itemShape(index = i, count = 2)
                            ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
                Text(
                    if (st.reapplyMode == "realtime") stringResource(R.string.reapply_realtime_desc)
                    else stringResource(R.string.reapply_open_desc),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 56.dp, end = 16.dp)
                )
            }
            if (!st.autoReapply) {
                Text(
                    stringResource(R.string.auto_off_note1) +
                        stringResource(R.string.auto_off_note2),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            // 批N：备份默认关闭——开关行 + 入口行（开关开后 apply 前才 tar）
            // 批R2（V07）：拆两个可理解的动作——布尔行整行点击=切换（与开关一致），
            // "管理备份"独立导航行（尾箭头）；原单行双合同（点正文=管理、点开关=切换）不可预测
            SettingRow(
                icon = Icons.Outlined.Shield,
                title = stringResource(R.string.backup_entry_title),
                subtitle = if (st.backupEnabled) stringResource(R.string.backup_entry_sub, st.backupKeep)
                           else stringResource(R.string.backup_off_sub),
                onClick = { vm.setBackupEnabled(!st.backupEnabled) }
            ) {
                Switch(checked = st.backupEnabled, onCheckedChange = { vm.setBackupEnabled(it) })
            }
            SettingRow(
                icon = Icons.Outlined.Restore,
                title = stringResource(R.string.manage_backup_title),
                subtitle = stringResource(R.string.manage_backup_sub, st.backupKeep),
                onClick = onShowBackup
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    }

}
@Composable
internal fun SubscriptionsCard(st: AppUiState, vm: AppViewModel, onShowAddSource: () -> Unit, onMsg: (String) -> Unit) {
    // ── 规则订阅 ──
    var confirmRemoveSrc by remember { mutableStateOf<io.github.deserthouse.prunoid.core.rules.SettingsRepository.SubSource?>(null) }
    SettingsCard {
        Column(Modifier.padding(16.dp)) {
            Text(
                stringResource(R.string.sub_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            if (st.snapshotMeta.isNotBlank()) {
                Text(
                    stringResource(R.string.snapshot_meta, st.snapshotMeta),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
            }
            // F2：OptIcon 式源行——busy 原位换 spinner；批R2（审计 P-9）：触控恢复 48dp 默认
            st.sources.forEach { src ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val srcCtx = LocalContext.current
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // 批T9：内置源显示名资源化（英文 locale 不再漏中文）
                            Text(
                                if (src.builtin) stringResource(R.string.source_official) else src.name,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            if (src.builtin) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    stringResource(R.string.builtin),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        // 批R2（审计 P-1）：clickable 接到可见 URL 行（CreditEntry 整行触达写法）；
                        // 旧实现热区挂在渲染单空格的 Text(" ") 上——可见链接反而点不动
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(MaterialTheme.shapes.medium)
                                .clickable {
                                    runCatching {
                                        srcCtx.startActivity(
                                            android.content.Intent(android.content.Intent.ACTION_VIEW, src.url.toUri())
                                        )
                                    }
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                src.url,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                Icons.Outlined.Launch,
                                contentDescription = null,
                                // 批J1（S04）：外链图标统一 16dp（原 12/14/16 三种并存）
                                Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            if (src.lastFetched.isBlank()) stringResource(R.string.not_fetched)
                            else stringResource(R.string.fetched_at) + " " + fmtFetched(src.lastFetched),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (st.busy) {
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    } else {
                        IconButton(onClick = { vm.refreshSource(src) { _, m -> onMsg(m) } }) {
                            Icon(Icons.Outlined.Sync, contentDescription = stringResource(R.string.update), Modifier.size(20.dp))
                        }
                    }
                    if (!src.builtin) {
                        // 批R2（审计 P-4）：删除源补确认（与 OptIcon 同款缺口，本轮两仓同步补齐）
                        IconButton(onClick = { confirmRemoveSrc = src }) {
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = stringResource(R.string.remove),
                                Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            OutlinedButton(
                onClick = { onShowAddSource() },
                enabled = !st.busy
            ) { Text(stringResource(R.string.add_source_title)) }
        }
    }
    confirmRemoveSrc?.let { srcDel ->
        AlertDialog(
            onDismissRequest = { confirmRemoveSrc = null },
            title = { Text(stringResource(R.string.remove)) },
            text = { Text(stringResource(R.string.remove_source_confirm, srcDel.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemoveSrc = null
                        vm.removeSource(srcDel) { _, m -> onMsg(m) }
                    }
                ) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmRemoveSrc = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }

}
@Composable
internal fun RecoveryCards(st: AppUiState, vm: AppViewModel, onMsg: (String) -> Unit) {
    // ── 应急通道（F3：恢复点管理迁入 + 复制按钮 + 清除全部迁入） ──
    // 批R2（审计 P-2）：系统级毁灭操作补单次确认——批J2 拆倒计时时此键的确认被一并拆掉（git 考古 5120738）
    var confirmClearIfw by remember { mutableStateOf(false) }
    // 批BB RV-09：账本损坏提示 + 显式重置（证据文件保留；恢复依据由用户确认丢弃）
    if (st.ledgerCorrupted) {
        SettingsCard {
            Column(Modifier.padding(16.dp)) {
                Text(
                    stringResource(R.string.ledger_corrupted),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { vm.resetLedger() }) {
                    Text(stringResource(R.string.ledger_reset), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    // 批Q3（B03）：损坏警告卡条件在此收口——下方常规应急恢复卡（adb 命令/清全部 IFW/卸载提示）
    // 恒渲染；原括号把常规卡与确认框一并裹进 ledgerCorrupted，健康账本下整个救援区不可见
    //（批N 1768fdd 拆卡引入的回归，0.26.0/0.26.1 已发版带病）。
    SettingsCard {
        Column(Modifier.padding(vertical = 4.dp)) {
            val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
            // 0.35.1（批丁 D6b）：Magisk 的 su 不接受 `su 0 <命令> -a …`——命令名后面的选项会被 su 当成
            // 自己的选项（su: invalid option -- a）；`su 0 <命令>` 也只是开一个 root shell、不执行命令。
            // 可用的写法是把整条命令作为一个字符串交给 su -c；这一行的引号在 cmd、PowerShell、Git Bash 下通用
            val cmd = "adb shell \"su -c 'am broadcast -a io.github.deserthouse.prunoid.action.CLEAR_IFW --ez confirm true'\""
            // 分两步的写法不依赖宿主 shell 的引号规则：先进设备 shell、输入 su 切到 root，再粘贴这一行
            val cmdInShell = "am broadcast -a io.github.deserthouse.prunoid.action.CLEAR_IFW --ez confirm true"
            SettingRow(
                icon = Icons.Outlined.ContentCopy,
                title = stringResource(R.string.recovery_cmd_title),
                subtitle = stringResource(R.string.recovery_cmd_sub),
                onClick = {
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(cmd))
                    onMsg(cmd)
                }
            )
            Text(
                cmd,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            Text(
                stringResource(R.string.recovery_cmd_twostep),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            Text(
                cmdInShell,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clickable {
                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(cmdInShell))
                        onMsg(cmdInShell)
                    }
            )
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(stringResource(R.string.recovery_clear_title), style = MaterialTheme.typography.titleSmall)
                if (st.ifwTotal > 0) {
                    Text(
                        stringResource(R.string.recovery_ifw_count, st.ifwTotal),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.recovery_clear_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                // 批Y3（第五轮审查 R5-06）：审计模式只读——入口保持可见（批Q B03 救援例外）但不可进入
                // 破坏性确认框；原实现可点、可确认，确认后才回一句拒绝
                // 0.33.1：未获得 root 授权时同样置灰并给出授权路径——原只按审计模式置灰，未授权时按钮
                // 可点、可确认，确认后才回一句拒绝，与详情页/管理页的入口表现不一致
                val auditMode = st.workMode.id == io.github.deserthouse.prunoid.core.engine.WorkModeId.AUDIT
                val rootMissing = !auditMode && !st.rootGranted
                val blocked = auditMode || rootMissing
                TextButton(
                    onClick = { confirmClearIfw = true },
                    enabled = !st.busy && !blocked
                ) {
                    Text(
                        stringResource(R.string.clear_ifw),
                        color = if (blocked) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                        else MaterialTheme.colorScheme.error
                    )
                }
                if (blocked) {
                    Text(
                        stringResource(
                            if (auditMode) R.string.recovery_clear_audit_hint else R.string.recovery_clear_root_hint
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                }
                Spacer(Modifier.height(6.dp))
                // 批P2#23：卸载前清规则提示（root 工具经典翻车点）
                Text(
                    stringResource(R.string.uninstall_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    if (confirmClearIfw) {
        AlertDialog(
            onDismissRequest = { confirmClearIfw = false },
            title = { Text(stringResource(R.string.recovery_clear_title)) },
            text = {
                Column {
                    if (st.ifwTotal > 0) {
                        Text(
                            stringResource(R.string.recovery_ifw_count, st.ifwTotal),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(stringResource(R.string.recovery_clear_desc))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearIfw = false
                        vm.clearAllIfw { onMsg(it) }
                    }
                ) { Text(stringResource(R.string.clear_ifw), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmClearIfw = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }

}
/** 关于卡片（批乙 B1 自 AboutSection 拆出：分区标题由二级页的顶栏承担，不再与页名重复） */
@Composable
internal fun AboutCard(st: AppUiState, vm: AppViewModel, onMessage: (String) -> Unit) {
    val ctx = LocalContext.current
    // ── 关于（对齐 OptIcon：整卡=彩蛋按钮；GitHub 行子消费点击） ──
    Card(
        onClick = { vm.onAboutCardTapped(onMessage) },
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    // 与设置目录里的入口行同一个图标、同一种着色（批乙 B1：从目录点进来时对得上）
                    Icons.Outlined.Info,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 12.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(Modifier.weight(1f)) {
                    // 批I3（OptIcon 样板）：名/版本/描述 三行结构
                    Text(
                        "Prunoid",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "v" + BuildConfig.VERSION_NAME,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        stringResource(R.string.about_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (st.easter.unlocked) {
                    Icon(
                        if (st.easter.expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.padding(start = 8.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            // 项目主页行：子 clickable 自消费，不喂彩蛋计数
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable {
                        runCatching {
                            ctx.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    "https://github.com/deserthouse/Prunoid".toUri()
                                )
                            )
                        }
                    }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.about_github),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "github.com/deserthouse/Prunoid",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Icon(
                    Icons.Outlined.Launch,
                    contentDescription = null,
                    // 批J1（S04）：外链图标统一 16dp
                    Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            // 解锁后的作者块（批W：二级碎碎念彩蛋与 vibe 句已移除——只留头像/名字/GitHub 链接）
            androidx.compose.animation.AnimatedVisibility(
                visible = st.easter.expanded,
                enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()
            ) {
                Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(R.drawable.avatar_deserthouse),
                            contentDescription = null,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                        )
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    stringResource(R.string.easter_author_name),
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    stringResource(R.string.easter_author_handle),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                stringResource(R.string.easter_author_en),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    // 批W：vibe 句与碎碎念块已按用户指令移除——作者区只留头像/名字/GitHub 链接
                    Row(
                        Modifier
                            .clip(MaterialTheme.shapes.extraSmall)
                            .clickable {
                                runCatching {
                                    ctx.startActivity(
                                        android.content.Intent(
                                            android.content.Intent.ACTION_VIEW,
                                            "https://github.com/deserthouse".toUri()
                                        )
                                    )
                                }
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "github.com/deserthouse",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Outlined.Launch,
                            contentDescription = null,
                            // 批J1（S04）：外链图标统一 16dp
                            Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}
@Composable
internal fun CreditsSection() {
    // ── 致谢（对齐 OptIcon CreditEntry：项目+描述+可点链接） ──
    SettingsSection(stringResource(R.string.about_ack_title)) {
    SettingsCard {
        Column(Modifier.padding(vertical = 4.dp)) {
            CreditEntry(
                stringResource(R.string.credit_lcr_name),
                stringResource(R.string.credit_lcr_desc),
                "https://github.com/libchecker/LibChecker-Rules"
            )
            CreditEntry(
                stringResource(R.string.credit_bgr_name),
                stringResource(R.string.credit_bgr_desc),
                "https://github.com/lihenggui/blocker-general-rules"
            )
            CreditEntry(
                stringResource(R.string.credit_libsu_name),
                stringResource(R.string.credit_libsu_desc),
                "https://github.com/topjohnwu/libsu"
            )
        }
    }
    }

}
