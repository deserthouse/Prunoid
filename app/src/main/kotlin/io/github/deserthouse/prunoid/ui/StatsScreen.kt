package io.github.deserthouse.prunoid.ui

import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.deserthouse.prunoid.R
import io.github.deserthouse.prunoid.core.rules.SdkRule
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

// 统计页（E2 重组）：SDK 分类统计为主角——总量卡 → 分类环形图（中央总数+图例）→ 在机排行 → 未识别前缀 Top。
// Target API 分布已撤（2026-09-19 用户拍板：非本工具焦点，AppChecker 吸收时的判断偏差）。

private data class StatsRow(val rule: SdkRule, val hitApps: Int, val hitComponents: Int)

// 批甲 A5 附带：总量卡标签在窄列里放不下时，括号限定语整体换到第二行（"命中次数／（跨应用）"），
// 不再出现"命中次数（跨应／用）"这样的孤字。不用零宽连接符控制折行——那会把不可见字符带进
// 无障碍文本树（2026-12-12 实测：英文标签里每个字母之间都多出连接符）；改成量宽后拆成两个 Text。
private val QUALIFIER_START = Regex("\\s*[（(]")

/** 把标签拆成"主体 / 限定语（从左括号起）"；没有括号或括号前没有内容时只有一段。 */
internal fun splitQualifier(label: String): List<String> {
    val m = QUALIFIER_START.find(label) ?: return listOf(label)
    val head = label.substring(0, m.range.first).trim()
    return if (head.isEmpty()) listOf(label) else listOf(head, label.substring(m.range.last))
}

/** 分类占比的显示文字。批庚 G3（外部审查 PR12）：最大余数法只保证合计 100，不保证每个非零类都分到 1——
 *  占比不足 1% 且小数部分排不进前几位的类会被取整成 0，读起来像“没有”；这类显示“<1%”。
 *  文字本身就是读屏内容，显示与朗读一致。计数为 0 的类不会出现在分布里（出现即有命中）。 */
internal fun percentLabel(count: Int, pct: Int): String =
    if (count > 0 && pct <= 0) "<1%" else "$pct%"

@Composable
private fun MetricLabel(label: String) {
    val style = MaterialTheme.typography.labelSmall
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        fun fits(s: String) = measurer.measure(
            androidx.compose.ui.text.AnnotatedString(s), style, softWrap = false
        ).size.width <= constraints.maxWidth
        val lines = remember(label, maxWidth) {
            val parts = splitQualifier(label)
            when {
                fits(label) -> listOf(label)
                // 限定语自己一行放得下就拆出来；主体放不下的（360dp 的英文长标签）自己折成两行，
                // 不像自然折行那样把第三行"(ledger)"挤掉
                parts.size == 2 && fits(parts[1]) -> parts
                else -> listOf(label)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            for ((i, line) in lines.withIndex()) {
                Text(
                    line,
                    style = style,
                    color = color,
                    maxLines = if (lines.size == 1 || i == 0) 2 else 1,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
    }
}

@Composable
fun StatsScreen(vm: AppViewModel, modifier: Modifier = Modifier, onOpenSdk: (String) -> Unit = {}) {
    val st by vm.state.collectAsState()

    val ruleById = remember(st.sources) { vm.allRules().associateBy { it.id } }
    // 聚合：每规则命中应用数/组件数
    val rows = remember(st.apps, st.sources) {
        val m = HashMap<String, IntArray>()
        st.apps.forEach { app ->
            app.matchedSdks.forEach { hit ->
                val a = m.getOrPut(hit.ruleId) { IntArray(2) }
                a[0] += 1
                a[1] += hit.matchedComponents.size
            }
        }
        m.map { (id, arr) ->
            StatsRow(ruleById[id] ?: SdkRule(id = id, name = id), arr[0], arr[1])
        }.sortedByDescending { it.hitApps }
    }
    // 分类分布（环形图主角）
    val catDist = remember(st.apps) {
        val m = LinkedHashMap<String, Int>()
        st.apps.forEach { app -> app.matchedSdks.forEach { hit -> m[hit.category] = (m[hit.category] ?: 0) + 1 } }
        m.entries.sortedByDescending { it.value }
    }
    val catTotal = catDist.sumOf { it.value }
    // 图例占比整数化（最大余数法恒和 100）
    val catPct = remember(catDist) {
        val exact = catDist.map { (c, n) -> c to n * 100.0 / catTotal.coerceAtLeast(1) }
        val floors = exact.map { (c, p) -> Triple(c, kotlin.math.floor(p).toInt(), p - kotlin.math.floor(p)) }
        val remainder = 100 - floors.sumOf { it.second }
        val bump = floors.sortedByDescending { it.third }.take(remainder.coerceAtLeast(0)).map { it.first }.toSet()
        floors.map { (c, f, _) -> c to f + if (c in bump) 1 else 0 }.toMap()
    }
    val totalBlocked = remember(st.applied) { st.applied.values.sumOf { it.components.size } }
    val totalIdentified = remember(st.apps) { st.apps.sumOf { it.matchedSdks.size } }
    // 未识别组件前缀 Top（跨 app 聚合，接规则仓贡献引导）
    val prefixTop = remember(st.apps) {
        val m = HashMap<String, Int>()
        st.apps.forEach { app -> app.unmatched.forEach { u -> m[u.prefix] = (m[u.prefix] ?: 0) + u.count } }
        m.entries.sortedByDescending { it.value }.take(5)
    }

    // 批V4（ME-01/VV-02）：统计页补 TopAppBar——标题常驻（原滚动列内 Text 滚出视口后
    // 页面失去上下文）；副标题只报扫描应用数（批甲 A5：命中次数只在指标卡与分类图分母出现）
    androidx.compose.material3.Scaffold(
        topBar = {
            androidx.compose.material3.TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.stats_title), style = MaterialTheme.typography.titleLarge)
                        Text(
                            pluralStringResource(R.plurals.stats_summary_line, st.apps.size, st.apps.size),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
    Column(
        modifier = Modifier
            .padding(innerPadding)
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 批V5（ME-04）：空数据态——"先扫描"引导替代零值卡堆（工具应用第一印象路径）
        if (st.apps.isEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stringResource(R.string.stats_empty_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.stats_empty_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (st.apps.isNotEmpty()) {
        // 总量卡
        // 批N4（F11）：三量分明——命中次数（跨应用）/独立 SDK/已管组件（按账本）；
        // 扫描应用数降为卡片脚注（原"在机识别 SDK"实为命中次数，与库页独立口径混淆）
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    // 批遗留#2：三列顶部对齐——标签两行的列不再把大数字居中抬高
                    verticalAlignment = Alignment.Top
                ) {
                    val distinctSdks = remember(st.apps) {
                        st.apps.flatMap { a -> a.matchedSdks.map { it.ruleId } }.distinct().size
                    }
                    listOf(
                        stringResource(R.string.stats_identified) to "$totalIdentified",
                        stringResource(R.string.stats_distinct) to "$distinctSdks",
                        stringResource(R.string.stats_blocked) to "$totalBlocked"
                    ).forEach { (label, value) ->
                        Column(
                            Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Top
                        ) {
                            Text(value, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                            MetricLabel(label)
                        }
                    }
                }
                // 批甲 A5：脚注"扫描应用（含系统）"并入顶栏副标题——同一屏 272 只出现一次
            }
        }
        // 分类分布（批S2/V08）：条形行替代环图+图例——148dp 环图+独立图例的纵向成本
        // 减半，每类"计数·占比+比例条"直接可读；不靠颜色单独承载数值。
        // 批甲 A13：条形统一用 primary 一种强调色、去掉与名称重复的彩点——每行已有名称，
        // 十色只在争夺注意力；同一组单向比例不需要区分色相。
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.stats_cat_title), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(2.dp))
                Text(
                    pluralStringResource(R.plurals.stats_cat_total_line, catTotal, catTotal),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                // 批U4（C10）：Top N+其余合计——类目线性增长的高度成本有界（报告 C10）
                // 批庚 G3（外部审查 PR12）：展开之后还能收起（原按钮只能展开，展开后回不到摘要）
                var showAllCats by remember { mutableStateOf(false) }
                val restTotal = catDist.size - 8
                val visibleCats = if (showAllCats || restTotal <= 0) catDist else catDist.take(8)
                val restSum = catDist.drop(8).sumOf { it.value }
                visibleCats.forEach { (cat, n) ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(categoryLabel(cat), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Text(
                                "$n · ${percentLabel(n, catPct[cat] ?: 0)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        // 满宽底轨提供 100% 参照（批V5 为 VV-03 加的）。批甲 A13 改用 outline：原 surfaceVariant
                        // 对卡片默认容器只差两个色调，两套浅色主题里几乎同色（2026-12-11 实拍 1.00:1，等于没有底轨）；
                        // outline 是 M3 为分隔线/描边设计的角色色，发版前用 tests/contrast_gate.py 在三套主题取样核对 ≥3:1。
                        // 非零值的最小条宽 3dp——占比再小也看得见"有值"，数值由右侧文本承载。
                        // 批庚 G3（外部审查 PR12）：底轨收细到 3dp、数据条加粗到 8dp（原两根都是 6dp 一样粗，
                        // 数据条与参照轨只在颜色上不同，长短对比反而弱）；数据条居中压在底轨上
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(8.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .background(MaterialTheme.colorScheme.outline, RoundedCornerShape(50))
                            )
                            Box(
                                Modifier
                                    .fillMaxWidth(n.toFloat() / catTotal.coerceAtLeast(1))
                                    .widthIn(min = 3.dp)
                                    .height(8.dp)
                                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50))
                            )
                        }
                    }
                }
                if (restTotal > 0) {
                    TextButton(onClick = { showAllCats = !showAllCats }) {
                        Text(
                            if (showAllCats) pluralStringResource(R.plurals.stats_cats_fewer_n, restTotal, restTotal)
                            else pluralStringResource(R.plurals.stats_cats_more_n, restTotal, restTotal) +
                                pluralStringResource(R.plurals.stats_cats_more_hits, restSum, restSum),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
        // 在机 SDK 排行（批V5：空数据不渲染空壳卡）
        if (rows.isNotEmpty()) Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.stats_rank_title), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                rows.take(10).forEachIndexed { i, row ->
                    Row(
                        // 批CC4：排行进入动作——点行跳 SDK 库并带入搜索词
                        // 批FF-B4（方案B S2c/D05）：改传 ruleId——同名实体下 name 查询有歧义
                        // 批庚 G3（外部审查 PR12）：行高至少 48dp、行尾加箭头——原先行高随文字（约 24dp），
                        // 点按区窄，也看不出这一行能点
                        Modifier.fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable { onOpenSdk(row.rule.id) }
                            .heightIn(min = 48.dp)
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${i + 1}.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(24.dp)
                        )
                        Text(row.rule.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                pluralStringResource(R.plurals.badge_apps, row.hitApps, row.hitApps),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                        Icon(
                            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        // 未识别前缀 Top（跨 app 聚合；引导提交规则仓）
        if (prefixTop.isNotEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.stats_prefix_title), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.stats_prefix_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    prefixTop.forEach { (prefix, n) ->
                        Row(
                            // 批庚 G3（外部审查 PR12）：前缀与计数并成一个读屏项（原两个 Text 各自成一站）；
                            // 被省略号截掉的前缀在语义里仍是全文（Text 的语义取完整字符串，与显示无关）
                            Modifier.fillMaxWidth()
                                .semantics(mergeDescendants = true) {}
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                prefix,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            // 批庚 G3：计数与前缀之间留 12dp（原先紧贴着，等宽字体的长前缀看着像连在一起）
                            Spacer(Modifier.width(12.dp))
                            Text(
                                pluralStringResource(R.plurals.stats_prefix_count, n, n),
                                style = MaterialTheme.typography.labelSmall,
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
// 批S2（V08）：DonutChart/LegendList 随环图方案退役——分类分布由条形行直接承载
