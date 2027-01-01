package io.github.deserthouse.prunoid

import io.github.deserthouse.prunoid.core.engine.AppliedRulesStore
import io.github.deserthouse.prunoid.core.engine.BulkPlanExecutor
import io.github.deserthouse.prunoid.core.engine.BulkPlanExecutor.TargetResult
import io.github.deserthouse.prunoid.core.engine.Engine
import io.github.deserthouse.prunoid.core.engine.RestoreAccounting
import io.github.deserthouse.prunoid.core.rules.Safety
import io.github.deserthouse.prunoid.core.scanner.ScannedApp
import io.github.deserthouse.prunoid.core.scanner.SdkHit
import io.github.deserthouse.prunoid.ui.ManageSearch
import io.github.deserthouse.prunoid.ui.OpDetail
import io.github.deserthouse.prunoid.ui.Receipt
import io.github.deserthouse.prunoid.ui.RowAction
import io.github.deserthouse.prunoid.ui.manageRowModel
import io.github.deserthouse.prunoid.ui.operations.Operation
import io.github.deserthouse.prunoid.ui.operations.OperationItem
import io.github.deserthouse.prunoid.ui.operations.OperationKind
import io.github.deserthouse.prunoid.ui.operations.OperationOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 批戊（0.36.0）管理页重排的推导规则：ManageModel.kt 的纯函数。
 *  每组对应外部审查（2026-12-14，基线 0.34.0）的一条与批准示意图上的一处。 */
class BatchEManageModelTest {

    private fun hit(ruleId: String, vararg comps: String, types: Map<String, String> = emptyMap()) =
        SdkHit(ruleId, ruleId, "ads", Safety.CAUTION, comps.toList(), types)

    private fun app(pkg: String = "com.a", hits: List<SdkHit>) = ScannedApp(pkg, pkg, false, hits)

    private fun ifwEntry(components: List<String>, preExisting: List<String> = emptyList()) =
        AppliedRulesStore.AppliedEntry(ifw = AppliedRulesStore.EngineChange(components, preExisting = preExisting))

    private fun pmEntry(components: List<String>, preExisting: List<String> = emptyList()) =
        AppliedRulesStore.AppliedEntry(pm = AppliedRulesStore.EngineChange(components, preExisting = preExisting))

    private fun op(vararg items: OperationItem) = Operation(
        id = 1, kind = OperationKind.DISABLE_EVERYWHERE, target = "r1", outcome = OperationOutcome.PARTIAL,
        items = items.toList(), okCount = items.count { it.ok }, failCount = items.count { !it.ok },
        message = "", at = 0,
    )

    /** 部分成功的应用：写了 [written] 个，[failed] 没写成——条目由执行器自己产出 */
    private fun partial(pkg: String, written: Int, ok: List<String>, failed: List<String>): OperationItem =
        BulkPlanExecutor.resultItem(
            TargetResult(pkg, ok.isEmpty(), "partial $written/${written + failed.size}", written, ok, failedComponents = failed)
        )

    // ── E2 / PR04：查询词与范围成对 ────────────────────────────────────────

    @Test
    fun `新查询默认作用于当前筛选，清空后两个范围相同`() {
        assertEquals(ManageSearch("k", allScope = false), ManageSearch.edited(ManageSearch(), "k"))
        assertEquals(ManageSearch(), ManageSearch.edited(ManageSearch("k", allScope = false), ""))
        assertEquals(ManageSearch(), ManageSearch.edited(ManageSearch("k", allScope = false), "   "))
    }

    @Test
    fun `已有查询时只改词，不动范围`() {
        assertEquals(ManageSearch("ko", allScope = true), ManageSearch.edited(ManageSearch("k", allScope = true), "ko"))
        assertEquals(ManageSearch("ko", allScope = false), ManageSearch.edited(ManageSearch("k", allScope = false), "ko"))
    }

    // ── E4 / PR05：回执按应用分组 ──────────────────────────────────────────

    @Test
    fun `单行原因不是组件清单`() {
        assertEquals("ifw write failed", OpDetail.reason("ifw write failed"))
        assertEquals(emptyList<String>(), OpDetail.failedComponents("ifw write failed"))
        assertEquals(0, OpDetail.remainder("ifw write failed"))
    }

    @Test
    fun `批量条目的原因与失败组件分得开，末尾的剩余标记不算组件`() {
        val d = "partial 2/4\na.C3\na.C4\n… +7"
        assertEquals("partial 2/4", OpDetail.reason(d))
        assertEquals(listOf("a.C3", "a.C4"), OpDetail.failedComponents(d))
        assertEquals(7, OpDetail.remainder(d))
    }

    @Test
    fun `每个应用都完整写入才是完成`() {
        val m = Receipt.of(op(OperationItem("com.a", true, count = 5), OperationItem("com.b", true, count = 3)))
        assertEquals(Receipt.Role.DONE, m.role)
        assertEquals(listOf("com.a", "com.b"), m.recorded.map { it.pkg })
        assertEquals(8, m.recorded.sumOf { it.components })
        assertEquals(0, m.notDone)
        assertEquals(0, m.failedTotal)
    }

    @Test
    fun `部分成功的应用记为已记账，带着没写成的组件`() {
        val m = Receipt.of(op(partial("com.a", 2, listOf("a.C1", "a.C2"), listOf("a.C3", "a.C4")), OperationItem("com.b", true, count = 3)))
        assertEquals(Receipt.Role.PARTIAL, m.role)
        assertEquals(0, m.notDone)
        assertEquals(2, m.failedTotal)
        val line = m.recorded.first { it.pkg == "com.a" }
        assertEquals(Receipt.Kind.RECORDED, line.kind)
        assertEquals(2, line.components)
        assertEquals(listOf("a.C3", "a.C4"), line.failed)
        assertTrue(line.hasFailures)
    }

    @Test
    fun `全部撤销成功是未完成，设备未改动`() {
        val m = Receipt.of(
            op(OperationItem("com.a", false, BulkPlanExecutor.ROLLED_BACK), OperationItem("com.b", false, BulkPlanExecutor.ROLLED_BACK))
        )
        assertEquals(Receipt.Role.NOT_DONE, m.role)
        assertTrue(m.allUndone)
        assertEquals(0, m.recorded.size)
        assertEquals(2, m.undone.size)
        assertEquals(0, m.failedTotal)
    }

    @Test
    fun `有应用没撤销干净、或有应用写失败时不能说已撤销`() {
        val mixed = Receipt.of(
            op(OperationItem("com.a", false, BulkPlanExecutor.ROLLED_BACK), OperationItem("com.b", false, BulkPlanExecutor.ROLLBACK_INCOMPLETE))
        )
        assertEquals(Receipt.Role.NOT_DONE, mixed.role)
        assertFalse(mixed.allUndone)
        assertEquals(1, mixed.undone.size)
        assertEquals(1, mixed.incomplete.size)

        val failed = Receipt.of(
            op(OperationItem("com.a", false, "ifw write failed"), OperationItem("com.b", false, BulkPlanExecutor.ROLLED_BACK))
        )
        assertEquals(Receipt.Role.NOT_DONE, failed.role)
        assertFalse(failed.allUndone)
        assertEquals(listOf("com.a"), failed.failed.map { it.pkg })
    }

    @Test
    fun `一部分记账、一部分撤销是部分完成`() {
        val m = Receipt.of(op(OperationItem("com.a", true, count = 4), OperationItem("com.b", false, BulkPlanExecutor.ROLLED_BACK)))
        assertEquals(Receipt.Role.PARTIAL, m.role)
        assertTrue(m.allUndone)
        assertEquals(1, m.notDone)
        assertEquals(0, m.failedTotal)
    }

    @Test
    fun `写失败的整个应用，它的组件计入没写成的总数`() {
        val failed = (1..61).map { "a.C$it" }
        val m = Receipt.of(
            op(OperationItem("com.a", false, "pm disable failed\n" + failed.joinToString("\n")), OperationItem("com.b", true, count = 2))
        )
        assertEquals(61, m.failedTotal)
        assertEquals(Receipt.Role.PARTIAL, m.role)
    }

    @Test
    fun `执行器默认列出 200 个失败组件，其余计入剩余数`() {
        val failed = (1..205).map { "a.C$it" }
        val d = BulkPlanExecutor.resultItem(
            TargetResult("com.a", false, "ifw write failed", 0, emptyList(), failedComponents = failed)
        ).detail
        assertEquals(200, OpDetail.failedComponents(d).size)
        assertEquals(5, OpDetail.remainder(d))
        assertEquals(205, Receipt.of(op(OperationItem("com.a", false, d))).failedTotal)
    }

    @Test
    fun `页面里的失败组件清单有上限，超出的计入未列出`() {
        val a = Receipt.AppLine("a", Receipt.Kind.RECORDED, "partial 1/62", 1, (1..61).map { "a.C$it" }, 0)
        val b = Receipt.AppLine("b", Receipt.Kind.FAILED, "ifw write failed", 0, listOf("b.C1", "b.C2", "b.C3"), 0)
        val (rows, hidden) = Receipt.inlineFailed(listOf(a, b), setOf("a"))
        assertEquals(60, rows.size)
        assertEquals(1, hidden)
        assertTrue(rows.all { it.first == "a" })

        val (rows2, hidden2) = Receipt.inlineFailed(listOf(a, b), setOf("a", "b"), budget = 10)
        assertEquals(10, rows2.size)
        assertEquals(61 + 3 - 10, hidden2)

        assertEquals(emptyList<Pair<String, String>>() to 0, Receipt.inlineFailed(listOf(a, b), emptySet()))

        // 执行器没列进明细的那部分，展开时照样算作未列出
        val rest = Receipt.AppLine("c", Receipt.Kind.FAILED, "ifw write failed", 0, emptyList(), remainder = 7)
        assertEquals(emptyList<Pair<String, String>>() to 7, Receipt.inlineFailed(listOf(rest), setOf("c")))
    }

    // ── E5：应用行的设备现状与归属（与关闭路径同源） ────────────────────────

    private val r1 = hit("r1", "c1", "c2", "c3", "c4",
                      types = mapOf("c1" to "activity", "c2" to "service", "c3" to "receiver", "c4" to "provider"))
    private val r2 = hit("r2", "c4")

    @Test
    fun `行上的可恢复数与关闭路径要移除的组件一致，其他规则还引用的不算`() {
        val entry = ifwEntry(listOf("c1", "c2", "c3", "c4"), preExisting = listOf("c3"))
        val row = manageRowModel(app(hits = listOf(r1, r2)), "r1", setOf("c1", "c3", "c9"), entry)
        assertTrue(row.loaded)
        assertEquals(4, row.total)
        assertEquals(2, row.disabled)           // c1、c3
        assertEquals(2, row.restorable)         // c1、c2
        assertEquals(1, row.keptByOtherRule)    // c4：r2 也引用
        assertEquals(1, row.foreign)            // c3：现场禁用，但写入前就在规则文件里
        assertEquals(RowAction.RESTORE, row.action)
        assertFalse(row.protectedTarget)
        assertTrue(row.writable)
        assertEquals(
            setOf("c1", "c2"),
            RestoreAccounting.sdkOffTargets(listOf("c1", "c2", "c3", "c4"), listOf("c4"), entry).restorable,
        )
    }

    @Test
    fun `pm 桶只算写入前未禁用的组件`() {
        val row = manageRowModel(
            app(hits = listOf(r1)), "r1", setOf("c1", "c2"), pmEntry(listOf("c1", "c2", "c3"), preExisting = listOf("c2"))
        )
        assertEquals(2, row.restorable)   // c1、c3
        assertEquals(1, row.foreign)      // c2
        assertEquals(RowAction.RESTORE, row.action)
    }

    @Test
    fun `没有可恢复的记录时是应用，现场已有的禁用算归属待核`() {
        val fresh = manageRowModel(app(hits = listOf(r1)), "r1", emptySet(), null)
        assertEquals(RowAction.APPLY, fresh.action)
        assertEquals(0, fresh.restorable)
        assertEquals(0, fresh.foreign)
        assertEquals(0, fresh.disabled)

        // 条目在账本里，但写入前就在规则文件里——不是本工具写的
        val notOurs = manageRowModel(app(hits = listOf(r1)), "r1", setOf("c1"), ifwEntry(listOf("c1"), preExisting = listOf("c1")))
        assertEquals(RowAction.APPLY, notOurs.action)
        assertEquals(0, notOurs.restorable)
        assertEquals(1, notOurs.foreign)
    }

    @Test
    fun `受保护的应用只读；现场没读到的行数字不可信；可写与否随引擎（与规划器同一口径）`() {
        val sys = ScannedApp("com.android.x", "X", true, listOf(r1))
        val row = manageRowModel(sys, "r1", setOf("c1"), ifwEntry(listOf("c1")))
        assertEquals(RowAction.READ_ONLY, row.action)
        assertTrue(row.protectedTarget)
        assertEquals(1, row.restorable)

        assertFalse(manageRowModel(app(hits = listOf(r1)), "r1", null, null).loaded)

        val prov = app(hits = listOf(hit("r9", "p1", types = mapOf("p1" to "provider"))))
        assertFalse(manageRowModel(prov, "r9", null, null).writable)                       // IFW 不写 provider
        assertTrue(manageRowModel(prov, "r9", null, null, engine = Engine.PM).writable)     // pm 支持全部四类
    }
}
