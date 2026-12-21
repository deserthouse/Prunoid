package io.github.deserthouse.prunoid

import io.github.deserthouse.prunoid.ui.operations.OperationCenter
import io.github.deserthouse.prunoid.ui.operations.OperationItem
import io.github.deserthouse.prunoid.ui.operations.OperationKind
import io.github.deserthouse.prunoid.ui.operations.OperationOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 批FF-B1①：PM 逐项执行分块策略 + OperationCenter 结果判定（七审 AA7 / 方案B S1） */
class OperationCenterTest {

    @Test
    fun `全部成功走块级快路径`() {
        var calls = 0
        val out = OperationCenter.chunkedPerItem(listOf("a", "b", "c"), chunkSize = 2) { calls += 1; true }
        assertEquals(listOf("a" to true, "b" to true, "c" to true), out)
        assertEquals(2, calls) // 3 项按 2 分块=2 次块级调用，无逐条回退
    }

    @Test
    fun `失败块内逐条定位`() {
        // "bad" 所在块整体失败 → 块内逐条：bad 失败、其余成功
        val out = OperationCenter.chunkedPerItem(listOf("a", "bad", "c"), chunkSize = 3) { block ->
            block.all { it != "bad" }
        }
        assertEquals(
            listOf("a" to true, "bad" to false, "c" to true),
            out,
        )
    }

    @Test
    fun `空集返回空`() {
        val out = OperationCenter.chunkedPerItem(emptyList<String>()) { true }
        assertTrue(out.isEmpty())
    }

    @Test
    fun `结果判定四态`() {
        val c = OperationCenter()
        val ok = c.record(OperationKind.APPLY, "p", listOf(OperationItem("a", true)), "m")
        val fail = c.record(OperationKind.APPLY, "p", listOf(OperationItem("a", false), OperationItem("b", false)), "m")
        val partial = c.record(OperationKind.APPLY, "p", listOf(OperationItem("a", true), OperationItem("b", false)), "m")
        val unverified = c.record(OperationKind.APPLY, "p", emptyList(), "m")
        assertEquals(OperationOutcome.SUCCESS, ok.outcome)
        assertEquals(OperationOutcome.FAILED, fail.outcome)
        assertEquals(OperationOutcome.PARTIAL, partial.outcome)
        assertEquals(OperationOutcome.UNVERIFIED, unverified.outcome)
        assertEquals(4, c.operations.value.size)
        assertEquals(1, c.operations.value.first().id)
        assertEquals(4, c.operations.value.last().id) // operationId 单调（AV06 协议层）
    }

    /** 批甲 A3：批量写入的条目按应用计——单应用 46/51 个组件写入成功时成功条目是 0 个。 */
    @Test
    fun `有组件真实写入时判部分完成而不是失败`() {
        val c = OperationCenter()
        val op = c.record(
            OperationKind.DISABLE_EVERYWHERE, "rule", listOf(OperationItem("com.a", false)),
            "m", compWritten = 46, compFailed = 5,
        )
        assertEquals(OperationOutcome.PARTIAL, op.outcome)
        assertEquals(46, op.compWritten)
        assertEquals(5, op.compFailed)
        assertEquals(0, op.okCount)   // 条目计数如实不变——标题的组件级计数取自 compWritten/compFailed
        assertEquals(1, op.failCount)
    }

    @Test
    fun `零写入仍然是失败，条目有成功项时照旧按条目判`() {
        val c = OperationCenter()
        val none = c.record(
            OperationKind.DISABLE_EVERYWHERE, "rule", listOf(OperationItem("com.a", false)), "m", compWritten = 0,
        )
        assertEquals(OperationOutcome.FAILED, none.outcome)
        val byItems = c.record(
            OperationKind.APPLY, "p", listOf(OperationItem("a", true), OperationItem("b", false)), "m",
        )
        assertEquals(OperationOutcome.PARTIAL, byItems.outcome)
        val allOk = c.record(
            OperationKind.APPLY, "p", listOf(OperationItem("a", true)), "m", compWritten = 0, compFailed = 9,
        )
        assertEquals(OperationOutcome.SUCCESS, allOk.outcome)
    }

    /** 0.35.1（批丁 D3 / 外部审查 R3.4）：批量混合回滚——A 包部分成功、B 包撤销，两个条目都记失败，
     *  但有净保留的写入。调用方不传计数时会被判成“失败”，与“已记账的包保留”相矛盾。 */
    @Test
    fun `混合回滚有条目失败但净写入大于零时判部分完成`() {
        val c = OperationCenter()
        val items = listOf(OperationItem("a", false), OperationItem("b", false))
        val mixed = c.record(OperationKind.DISABLE_EVERYWHERE, "rule", items, "m", compWritten = 1, compFailed = 2)
        assertEquals(OperationOutcome.PARTIAL, mixed.outcome)
        assertEquals(1, mixed.compWritten)
        assertEquals(2, mixed.compFailed)
        val none = c.record(OperationKind.DISABLE_EVERYWHERE, "rule", items, "m", compWritten = 0, compFailed = 2)
        assertEquals(OperationOutcome.FAILED, none.outcome)
    }
}
