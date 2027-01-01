package io.github.deserthouse.prunoid.ui

import io.github.deserthouse.prunoid.core.engine.AppliedRulesStore
import io.github.deserthouse.prunoid.core.engine.BulkPlanExecutor
import io.github.deserthouse.prunoid.core.engine.DisableEngine
import io.github.deserthouse.prunoid.core.engine.Engine
import io.github.deserthouse.prunoid.core.engine.RestoreAccounting
import io.github.deserthouse.prunoid.core.scanner.ScannedApp
import io.github.deserthouse.prunoid.ui.operations.Operation

/** 批戊（管理页重排，2027-01；外部审查 PR04、PR05 与报告 ①–⑤）：管理页上的几条推导规则抽成纯函数——
 *  检索词与范围的配对、结果条目的原因与失败组件、回执按应用分组、应用行的设备现状与归属。
 *  界面只负责把这些模型画出来；数字怎么来都在这里，JVM 可测。 */

/** 检索状态（E2 / PR04）。查询词与范围成对保存：此前查询词由根路由持有、范围是页面里的 rememberSaveable，
 *  离开管理页再进来时查询词还在、范围回到“全部命中”——名单只剩筛出的那一行，计划却按全部命中算。 */
data class ManageSearch(val text: String = "", val allScope: Boolean = true) : java.io.Serializable {
    val filtering: Boolean get() = text.isNotBlank()

    companion object {
        /** 输入框内容变化后的新状态：清空查询 = 两个集合相同，范围无意义；从空开始的新查询默认作用于“当前筛选”；
         *  已有查询时只改词、不动范围（选了“全部命中”的人改一个字母不该被悄悄切回筛选）。 */
        fun edited(cur: ManageSearch, text: String): ManageSearch = when {
            text.isBlank() -> ManageSearch()
            cur.text.isBlank() -> ManageSearch(text, allScope = false)
            else -> cur.copy(text = text)
        }
    }
}

/** 批量条目的 detail（[BulkPlanExecutor.resultItem]）= 首行原因码 + 逐行失败组件，末行可能是 “… +N” 的剩余标记。 */
object OpDetail {
    private val REST = Regex("""… \+(\d+)""")

    fun reason(detail: String): String = detail.substringBefore('\n')

    /** 列出的失败组件（不含剩余标记）。非批量条目（原因只有一行、没有组件清单）返回空。 */
    fun failedComponents(detail: String): List<String> {
        val i = detail.indexOf('\n')
        if (i < 0) return emptyList()
        return detail.substring(i + 1).split('\n').filter { it.isNotEmpty() && !REST.matches(it.trim()) }
    }

    /** 因上限没列进 detail 的失败组件数 */
    fun remainder(detail: String): Int = REST.find(detail)?.groupValues?.get(1)?.toIntOrNull() ?: 0
}

/** 回执模型（E4 / PR05）：从一次批量操作的逐应用条目推出“几个应用已记账、几个已撤销、几个没写成”，
 *  按应用分组。摘要文字随界面语言在展示时生成，不再用执行当时记下的一句话。 */
object Receipt {
    enum class Kind { RECORDED, UNDONE, INCOMPLETE, FAILED }

    /** 一个应用的结局。[reason] 是原因码（展示层经 operationDetailText 翻译）；部分成功的应用记为 RECORDED，
     *  同时带着没写成的组件。 */
    data class AppLine(
        val pkg: String,
        val kind: Kind,
        val reason: String,
        val components: Int,
        val failed: List<String>,
        val remainder: Int,
    ) {
        val hasFailures: Boolean get() = failed.isNotEmpty() || remainder > 0
    }

    enum class Role { DONE, PARTIAL, NOT_DONE }

    data class Model(
        val recorded: List<AppLine>,
        val undone: List<AppLine>,
        val incomplete: List<AppLine>,
        val failed: List<AppLine>,
    ) {
        val notDone: Int get() = undone.size + incomplete.size + failed.size

        /** 没写成的组件总数（已记账的应用里没写成的 + 整个应用没写成的，含因上限没列进明细的） */
        val failedTotal: Int
            get() = (recorded + failed).sumOf { it.failed.size + it.remainder }

        /** 没记账的应用全部撤销成功（设备未改动）——摘要写“已撤销”，否则写“未完成” */
        val allUndone: Boolean get() = incomplete.isEmpty() && failed.isEmpty()

        /** 只有每个应用都完整写入才算完成；有应用没记账、或有组件没写成，都是部分完成 */
        val role: Role
            get() = when {
                recorded.isEmpty() -> Role.NOT_DONE
                notDone == 0 && failedTotal == 0 -> Role.DONE
                else -> Role.PARTIAL
            }
    }

    /** 页面里展开回执时，失败组件最多列这么多行；再多只列前这些并写明总数，完整清单经“复制”与明细底表读取 */
    const val INLINE_MAX = 60

    fun of(op: Operation): Model {
        val lines = op.items.map { item ->
            val head = OpDetail.reason(item.detail)
            val kind = when {
                head == BulkPlanExecutor.ROLLED_BACK -> Kind.UNDONE
                head == BulkPlanExecutor.ROLLBACK_INCOMPLETE -> Kind.INCOMPLETE
                // 部分成功的包，写成的组件已入账（条目的 ok 是 false，count 是实际写入数）
                item.ok || item.count > 0 -> Kind.RECORDED
                else -> Kind.FAILED
            }
            AppLine(
                item.target, kind, head, item.count,
                OpDetail.failedComponents(item.detail), OpDetail.remainder(item.detail),
            )
        }
        return Model(
            recorded = lines.filter { it.kind == Kind.RECORDED },
            undone = lines.filter { it.kind == Kind.UNDONE },
            incomplete = lines.filter { it.kind == Kind.INCOMPLETE },
            failed = lines.filter { it.kind == Kind.FAILED },
        )
    }

    /** 页面里要列出的失败组件：按 [lines] 的顺序、只列已展开的应用，总数不超过 [budget]。
     *  返回 (包名, 组件) 序列与被截掉的行数。 */
    fun inlineFailed(lines: List<AppLine>, expanded: Set<String>, budget: Int = INLINE_MAX): Pair<List<Pair<String, String>>, Int> {
        val out = mutableListOf<Pair<String, String>>()
        var hidden = 0
        for (line in lines) {
            if (line.pkg !in expanded) continue
            val all = line.failed
            val room = budget - out.size
            if (all.size <= room) {
                out += all.map { line.pkg to it }
            } else {
                out += all.take(room.coerceAtLeast(0)).map { line.pkg to it }
                hidden += all.size - room.coerceAtLeast(0)
            }
            hidden += line.remainder
        }
        return out to hidden
    }
}

/** 应用行的动作（E5）：有可恢复项时是“恢复”，否则是“应用”；受保护的应用只读。
 *  此前是开关——开着的样子让人以为这个工具能撤销，哪怕现场的禁用根本不是它写的。 */
enum class RowAction { APPLY, RESTORE, READ_ONLY }

data class ManageRowModel(
    val app: ScannedApp,
    /** 现场读数是否已加载；false 时下面的数字都不可信 */
    val loaded: Boolean,
    /** 该 SDK 在这个应用里命中的组件数 */
    val total: Int,
    /** 其中现场处于禁用的组件数 */
    val disabled: Int,
    /** 账本可证由本工具新增、点“恢复”会去动的组件数（与关闭路径同源） */
    val restorable: Int,
    /** 账本记着是本工具写的、但仍被同一应用的其他 SDK 规则引用，这个 SDK 的行上不恢复的组件数 */
    val keptByOtherRule: Int,
    /** 现场禁用、账本里却没有本工具记录的组件数——可能是别的工具写在同名规则文件里，或账本重置前留下的 */
    val foreign: Int,
    val protectedTarget: Boolean,
    /** 当前引擎能写这个 SDK 在该应用里的组件吗——与规划器同一口径：pm 支持全部四类，IFW 不写 provider / native */
    val writable: Boolean,
) {
    val action: RowAction
        get() = when {
            protectedTarget -> RowAction.READ_ONLY
            restorable > 0 -> RowAction.RESTORE
            else -> RowAction.APPLY
        }
}

fun manageRowModel(
    app: ScannedApp,
    ruleId: String,
    /** 现场禁用集（包名 → 类名或“包名/类名”）；null = 未加载 */
    live: Set<String>?,
    entry: AppliedRulesStore.AppliedEntry?,
    engine: Engine = Engine.IFW,
): ManageRowModel {
    val hit = app.matchedSdks.firstOrNull { it.ruleId == ruleId }
    val matched = hit?.matchedComponents.orEmpty()
    fun isLive(c: String) = live?.any { it == c || it == "${app.packageName}/$c" } == true
    val targets = RestoreAccounting.sdkOffTargets(
        matched, app.matchedSdks.filter { it.ruleId != ruleId }.flatMap { it.matchedComponents }, entry,
    )
    val recorded = targets.ifwOwned + targets.pmTargets
    return ManageRowModel(
        app = app,
        loaded = live != null,
        total = matched.size,
        disabled = matched.count { isLive(it) },
        restorable = targets.restorable.size,
        keptByOtherRule = matched.count { it in recorded && it !in targets.restorable },
        foreign = matched.count { isLive(it) && it !in recorded },
        protectedTarget = app.isSystem || DisableEngine.isForbidden(app.packageName),
        writable = hit?.componentTypes?.values?.any { engine == Engine.PM || (it != "provider" && it != "native") } == true,
    )
}
