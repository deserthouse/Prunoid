package io.github.deserthouse.prunoid.ui
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.Icons
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.deserthouse.prunoid.R
import io.github.deserthouse.prunoid.core.engine.AppliedRulesStore
import io.github.deserthouse.prunoid.core.rules.descriptionLead
import io.github.deserthouse.prunoid.core.rules.hasHan
import io.github.deserthouse.prunoid.core.scanner.ScannedApp
import io.github.deserthouse.prunoid.core.scanner.SdkHit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 正文末尾留白 */
private val ArchiveBodyBottom = 8.dp

/** 正文自然高度未知时的初值：足够高，骨架按“内容很长、停在半高”排 */
private const val NaturalTall = 1 shl 20

/** 档案面板骨架的三个量（像素）：正文高、折叠行顶边到骨架顶边的距离、骨架总高 */
internal data class ArchiveFrame(val bodyPx: Int, val footerTopPx: Int, val heightPx: Int)

/** 档案面板骨架的高度（批乙 B7）。avail = 面板交给骨架的最大高度（窗口高去掉拖柄与系统栏内边距），
 *  full = 窗口高，offset = 面板顶边此刻的纵坐标（首次测量前未初始化，传 null），
 *  naturalBody = 正文不限时的高度，
 *  wholeVisible = 这一面板整张都在屏上（骨架总高刚变过的那一趟，见 [archiveWholeVisible]）：露出高度直接取骨架总高。
 *
 *  骨架总高 = 正文自然高度 + 折叠行，至多 most（八成屏高时露出的高度）。
 *  - 内容矮（面板全高不过半屏）：material3 的半高停泊位与放大停泊位重合，面板贴着内容取高、贴着屏底
 *    （首次打开不空出半屏），折叠行紧随正文。
 *  - 内容长：骨架到 most 就不再长，面板有两个停泊位——半高（顶边在 full / 2）与八成屏高
 *    （顶边在 avail − most）。正文只占面板此刻露出来的那一段（shown = avail − offset），折叠行贴在
 *    这一段的底边，面板升降时折叠行原地不动；半高时 most 以下那一段在屏幕外，是空白。 */
internal fun archiveFrame(
    availPx: Int,
    fullPx: Int,
    offsetPx: Float?,
    footerPx: Int,
    naturalBodyPx: Int,
    wholeVisible: Boolean = false
): ArchiveFrame {
    val rest = availPx - fullPx / 2f
    val most = max(availPx - fullPx / 5f, rest).coerceAtLeast(0f)
    val height = min((naturalBodyPx + footerPx).toFloat(), most)
    val shown = (when {
        wholeVisible -> height
        offsetPx == null -> min(rest, height)
        else -> availPx - offsetPx
    }).coerceIn(min(rest, height), height)
    val body = min(naturalBodyPx, (shown - footerPx).roundToInt()).coerceAtLeast(0)
    // 露出来的不到半屏（面板贴着内容取高）时折叠行紧随正文；否则贴在露出部分的底边
    val footerTop = if (shown < rest) body else (min(shown, height) - footerPx).roundToInt()
    return ArchiveFrame(body, footerTop, height.roundToInt())
}

/** 骨架总高刚变过的那一趟，面板是不是整张都在屏上。停泊位要等骨架量完才更新，这一趟读到的面板位置
 *  还是上一帧的——整张可见时就不必问它，露出高度直接取骨架总高。
 *
 *  material3 1.5 的停泊位规则（enabledValues 模式）：面板全高（骨架 + 拖柄与系统栏内边距，chrome +
 *  height）不过半屏时，半高停泊位与放大停泊位重合在面板自己的高度上，停泊位一分家，目标就从半高升到
 *  放大。所以“重合过”或“仍重合”的面板都贴着屏底、整张可见；只有“面板高、一直停在半高”才只露半屏——
 *  那时半高停泊位在 full / 2，不随高度变，读到的位置本来就是对的。
 *
 *  chrome = full − avail；lastHeight = 上一趟的骨架总高，target = 面板此刻的目标停泊位。 */
@OptIn(ExperimentalMaterial3Api::class)
internal fun archiveWholeVisible(
    fullPx: Int,
    availPx: Int,
    heightPx: Int,
    lastHeightPx: Int,
    target: SheetValue
): Boolean {
    val chrome = fullPx - availPx
    val wasConverged = chrome + lastHeightPx <= fullPx / 2f
    val stillConverged = chrome + heightPx <= fullPx / 2f
    return target != SheetValue.PartiallyExpanded || wasConverged || stillConverged
}

/** 资料区展开后的滚动位置（批乙 B7）。正文 = 资料之前的内容（高 Hu）+ 资料（高 Hd）+ 末尾留白（高 t），
 *  视口高 V，滚动上限 max = Hu + Hd + t − V。
 *  资料比视口高（Hd + t > V）：让资料的开头贴住视口上沿——滚动值 = Hu = max + V − Hd − t；
 *  放得下：滚到底，整块资料连同上方内容一起看。 */
internal fun archiveScrollTarget(maxScroll: Int, viewportPx: Int, dataHeightPx: Int, trailingPx: Int): Int =
    (if (dataHeightPx + trailingPx > viewportPx) maxScroll + viewportPx - dataHeightPx - trailingPx else maxScroll)
        .coerceAtLeast(0)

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
    // 批庚 G2（外部审查 PR11）：库上下文的在机命中应用数——与命中组件种数、规则锚点数并列成一行
    scanHitApps: Int = 0,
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
    // 批乙 B7：折叠行固定在面板底部，展开的内容进上方滚动区。此前整张面板随内容量取高：一展开
    // 整个面板抬高，折叠行跟着上移离开手指，原位再点收不回（2026-12-11 录屏 09-expand）。
// 现在折叠行与动作行贴在面板露出部分的底边，面板升降、资料展开收回都不动；展开后把资料的开头
// 滚进视口，收回后回到正文开头。内容矮时面板贴着内容取高，内容长时停在半高、可以上拖放大
// （见 archiveFrame）。
    var dataOpen by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    var dataHeightPx by remember { mutableStateOf(0) }
    // 正文不限高度时的高度：由正文内容自己报上来（onSizeChanged），骨架下一帧据此定面板高度。
    // 初值按“内容很长”算——首帧先把半高停泊位算出来，打开动画才不会朝错的方向起跑
    var naturalBodyPx by remember { mutableIntStateOf(NaturalTall) }
    val bodyBottomPx = with(androidx.compose.ui.platform.LocalDensity.current) { ArchiveBodyBottom.toPx() }
    // 上一次处理过的展开状态：首次进入不算一次切换
    var settledOpen by remember { mutableStateOf(false) }
    LaunchedEffect(dataOpen) {
        if (dataOpen == settledOpen) return@LaunchedEffect
        settledOpen = dataOpen
        // 收回：回到正文开头，与收起动画同时进行。面板高度不再随内容变之后，正文比半高视口长时
        // 滚动值会停在末尾、抬头被裁掉（2026-12-13 录屏核对）
        if (!dataOpen) {
            scroll.animateScrollTo(0)
            return@LaunchedEffect
        }
        // 等展开动画把高度撑完（滚动上限连续 5 次 60ms 不再变）再定位
        var last = -1
        var stable = 0
        while (stable < 5) {
            delay(60)
            val m = scroll.maxValue
            if (m == last) stable++ else { stable = 0; last = m }
        }
        // 资料比视口高：让资料的开头贴住视口上沿；放得下：滚到底，整块资料连同上方内容一起看
        val target = archiveScrollTarget(
            scroll.maxValue, scroll.viewportSize, dataHeightPx, bodyBottomPx.roundToInt()
        )
        scroll.animateScrollTo(target)
    }
    // 横屏时“半高”只剩两三行正文：不设半高停泊位，直接开到八成屏高
    val landscape = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = if (landscape) setOf(SheetValue.Hidden, SheetValue.Expanded)
        else setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded)
    )
    // 面板高不高（半高与放大两个停泊位分不分得开），骨架在布局阶段回报；返回键据此分流
    val tall = remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // 面板高时用 material3 自带的返回处理（带预测返回手势的缩放动画）：停在放大先降回半高，停在半高直接关。
        // 矮面板的两个停泊位是重合的，自带的处理第一次返回只是原地“降到半高”，要按第二次才关
        //（候选包 #8 上机实测）——这时关掉它，由面板内容里自己的 BackHandler 直接关
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = tall.value)
    ) {
        ArchiveSheetFrame(
            sheetState,
            naturalBodyPx,
            tall,
            footer = {
                // 底部固定两行：折叠行（同一坐标连点两次，先展开、再收回）与动作行
                Column(Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { dataOpen = !dataOpen }
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.sheet_data_title),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            if (dataOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = stringResource(if (dataOpen) R.string.collapse else R.string.expand),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    // 动作行与折叠行一起固定在底部：滚到长组件名后，开关或管理入口和折叠标题都还在手边。
                    // 原先在滚动区里、紧挨着折叠行上方——半高时正卡在折叠行后面，只露出一条边
                    Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp)) {
                        if (!libraryContext) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.sheet_toggle),
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Switch(checked = checked, onCheckedChange = onToggle)
                            }
                        } else {
                            // 批FF-B3（AA3）：管理职责移至独立目的地——档案弹层回归阅读 + 管理入口行
                            val st0 = vm.state.collectAsState().value
                            val userApps = st0.apps.filter { a -> a.matchedSdks.any { it.ruleId == hit.ruleId } }
                            Button(
                                onClick = { onOpenManage?.invoke() },
                                enabled = onOpenManage != null && userApps.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(pluralStringResource(R.plurals.manage_open, userApps.size, userApps.size))
                            }
                        }
                    }
                }
            }
        ) {
            // 正文：视口高度由骨架给定（见 archiveFrame），内容在这里滚。
            // 里面再包一层报自己的全高（外层滚动容器的尺寸是视口，不是内容）
            Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
                Column(
                    Modifier.onSizeChanged { naturalBodyPx = it.height }.padding(horizontal = 20.dp),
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
                        // 批FF3（七审 AV04）：库上下文区分两口径——在机扫描命中 vs 规则显式锚点
                        // 批庚 G2（外部审查 PR11）：三个数并列——应用数 · 命中组件种数 · 规则锚点数
                        //（原“在机命中组件 N 项（规则显式锚点 M 项）”把“多少个应用在用”藏在了行尾）；
                        // 未检出的如实说明只有锚点
                        val hitComps = scanHitCount ?: 0
                        val anchors = hit.matchedComponents.size
                        Text(
                            if (scanHitApps > 0)
                                pluralStringResource(R.plurals.lib_apps_n, scanHitApps, scanHitApps) + " · " +
                                    pluralStringResource(R.plurals.lib_hit_comps, hitComps, hitComps) + " · " +
                                    pluralStringResource(R.plurals.lib_anchor_n, anchors, anchors)
                            else pluralStringResource(R.plurals.sheet_lib_undetected, anchors, anchors),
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
                            // 批庚 G2（外部审查 PR11）：用途只放一遍——导语不等于整段时，整段按需展开
                            //（原先导语之后又把全文原样排一遍，同一段话读两次）
                            val hasMore = fullDesc != null && lead != null && lead != fullDesc.trim()
                            var descOpen by remember(hit.ruleId) { mutableStateOf(false) }
                            if (lead.isNullOrBlank()) {
                                Text(stringResource(R.string.unknown), style = MaterialTheme.typography.bodySmall)
                            } else {
                                // 批庚 G2：非中文界面里遇到中文规则描述，标明这是规则原文（不是界面漏翻译）
                                val zhUi = LocalConfiguration.current.locales[0]?.language == "zh"
                                if (!zhUi && hasHan(fullDesc!!)) {
                                    Text(
                                        stringResource(R.string.sheet_rule_text),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    if (descOpen) fullDesc!! else lead,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = if (descOpen) Int.MAX_VALUE else 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (hasMore) {
                                    TextButton(
                                        onClick = { descOpen = !descOpen },
                                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)
                                    ) {
                                        Icon(
                                            if (descOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(if (descOpen) R.string.collapse else R.string.sheet_full_desc))
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            // 批庚 G2（外部审查 PR11）：“副作用”与“规则标注的禁用风险”分成两项——
                            // 原第二项“可安全禁用：是/否”只是安全等级的换算，读起来像前一项的重复
                            Text(
                                stringResource(R.string.sheet_sideeffect) + ": " +
                                    (info?.sideEffect?.takeIf { it.isNotBlank() && !it.equals("unknown", true) && it != "未知" }
                                        ?: stringResource(R.string.unknown)),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.sheet_risk) + ": " + safetyLabel(hit.safety),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    // ── 资料区（批N3/F11）：来源/维护者/组件清单。批乙 B7 起它在底部折叠行的上方展开 ──
                    // 批庚 G2（外部审查 PR11）：展开后先给组件分组（核对锚点是打开资料的主要目的），
                    // 地址与类名可复制；别名、开发者、贡献者排在其后
                    AnimatedVisibility(
                        visible = dataOpen,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column(Modifier.onSizeChanged { dataHeightPx = it.height }) {
                            Spacer(Modifier.height(12.dp))
                            ArchiveFieldCard(
                                // 批FF3（七审 AV04）：库上下文区分两口径——在机扫描命中 vs 规则显式锚点
                                // 批庚 G2：库里的未检出条目说明“本机未检出，以下为规则锚点”
                                if (libraryContext && scanHitApps == 0) stringResource(R.string.sheet_undetected)
                                else if (scanHitCount != null) stringResource(R.string.sheet_matched_scan, scanHitCount, hit.matchedComponents.size)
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
                                        // 批庚 G2：类名点一下复制（完整类名手敲不出来）
                                        comps.forEach { c -> CopyableName(c, 0.dp to 0.dp) }
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            info?.sourceLink?.takeIf { it.isNotBlank() }?.let { link ->
                                // 批R5（审计 P-11）：sourceLink 改可点（原 tertiary 色形似链接却只读不可点；CreditEntry 同款触达）
                                // 批庚 G2（外部审查 PR11）：行尾加复制——地址长了点开网页不如复制到别处用
                                val ctx = androidx.compose.ui.platform.LocalContext.current
                                val clipboard = LocalClipboardManager.current
                                var linkCopied by remember { mutableStateOf(false) }
                                LaunchedEffect(linkCopied) {
                                    if (linkCopied) {
                                        delay(1500)
                                        linkCopied = false
                                    }
                                }
                                ArchiveFieldCard(stringResource(R.string.sheet_links)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            link,
                                            fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable {
                                                    runCatching {
                                                        ctx.startActivity(
                                                            android.content.Intent(android.content.Intent.ACTION_VIEW, link.toUri())
                                                        )
                                                    }
                                                }
                                                .padding(vertical = 2.dp)
                                        )
                                        if (linkCopied) {
                                            Text(
                                                stringResource(R.string.receipt_copied),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        IconButton(onClick = {
                                            clipboard.setText(AnnotatedString(link))
                                            linkCopied = true
                                        }) {
                                            Icon(
                                                Icons.Outlined.ContentCopy,
                                                contentDescription = stringResource(R.string.cd_copy_link),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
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
                            // 批S1（V05）：别名自首屏头部降入资料区（合并实体的另一名字）
                            vm.aliasesFor(hit.name).takeIf { it.isNotBlank() }?.let { alias ->
                                ArchiveFieldCard(stringResource(R.string.sheet_alias)) {
                                    Text(alias, style = MaterialTheme.typography.bodySmall)
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                            info?.contributors?.takeIf { it.isNotEmpty() }?.let { c ->
                                ArchiveFieldCard(stringResource(R.string.sheet_contributors)) {
                                    Text(c.joinToString("、"), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(ArchiveBodyBottom))
                }
            }
        }
        // 矮面板（两个停泊位重合，没有“先降回半高”这一步）：返回键直接关
        BackHandler(enabled = sheetState.isVisible && !tall.value) {
            scope.launch { sheetState.hide() }
                .invokeOnCompletion { if (!sheetState.isVisible) onDismiss() }
        }
    }
}

/** 档案面板的骨架（批乙 B7）：上面是正文，下面是固定的折叠行与动作行。各部分的高度见 [archiveFrame]；
 *  面板位置在布局阶段读取（每帧只重排这一层，不重组正文）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArchiveSheetFrame(
    sheetState: SheetState,
    naturalBodyPx: Int,
    tall: MutableState<Boolean>,
    footer: @Composable () -> Unit,
    body: @Composable () -> Unit
) {
    val windowHeight = LocalWindowInfo.current.containerSize.height
    // 上一趟量出的骨架总高（不进快照：只是布局阶段的自用缓存，不该触发任何重组或重排）
    val lastHeight = remember { intArrayOf(Int.MIN_VALUE) }
    Layout(
        content = { body(); footer() },
        modifier = Modifier.fillMaxWidth()
    ) { measurables, constraints ->
        // 首次测量时窗口尺寸可能还没报上来：此时骨架的最大高度就是窗口高
        val full = if (windowHeight > 0) windowHeight else constraints.maxHeight
        val avail = if (constraints.hasBoundedHeight) constraints.maxHeight else full
        val width = constraints.maxWidth
        val foot = measurables[1].measure(Constraints(maxWidth = width, maxHeight = avail))
        val offset = runCatching { sheetState.requireOffset() }.getOrNull()
        val measured = archiveFrame(
            avail, full, offset, foot.height, naturalBodyPx
        )
        // 面板总高一变，停泊位要等本节点量完才更新：这一趟读到的位置还是上一帧的。面板整张可见时
        // 露出高度就是骨架总高，不必问位置——否则贴着内容长高的面板一展开资料，折叠行就跟着面板
        // 顶边上跳，高度一停才落回（候选包 #6/#7 录屏，上跳 214px）
        val frame = if (measured.heightPx != lastHeight[0] &&
            archiveWholeVisible(full, avail, measured.heightPx, lastHeight[0], sheetState.targetValue)
        ) archiveFrame(avail, full, offset, foot.height, naturalBodyPx, wholeVisible = true)
        else measured
        lastHeight[0] = measured.heightPx
        tall.value = (full - avail) + measured.heightPx > full / 2
        val main = measurables[0].measure(
            Constraints(
                minWidth = width, maxWidth = width,
                minHeight = frame.bodyPx, maxHeight = frame.bodyPx
            )
        )
        layout(width, frame.heightPx) {
            main.place(0, 0)
            foot.place(0, frame.footerTopPx)
        }
    }
}
