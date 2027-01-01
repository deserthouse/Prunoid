package io.github.deserthouse.prunoid

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批戊（0.36.0）管理页重排的守卫：每条对应外部审查（2026-12-14，基线 0.34.0）PR04、PR05 的一项与
 *  批准示意图（2027-01-01）上的一处——改回去时这里必须先红。推导规则的数值行为在 BatchEManageModelTest。 */
class BatchEGuardTest {

    private fun main(): File = GuardRoot.get()

    private fun kotlin(rel: String): String =
        main().resolve("kotlin/io/github/deserthouse/prunoid/$rel").readText()

    private fun res(folder: String): String = main().resolve("res/$folder/strings.xml").readText()

    // ── E5：行上是明确的动作，不是开关 ────────────────────────────────────

    @Test
    fun `管理页的行上没有开关，动作写明做什么`() {
        val screen = kotlin("ui/SdkManageScreen.kt")
        // 开关开着的样子让人以为这个工具能撤销，哪怕现场的禁用根本不是它写的
        assertFalse("行上不得再用开关", "Switch(" in screen)
        assertTrue("有可恢复项给“恢复 N 项”", "pluralStringResource(R.plurals.manage_row_restore, row.restorable, row.restorable)" in screen)
        assertTrue("设备现状写“设备已禁用 x/y”", "stringResource(R.string.manage_row_device, row.disabled, row.total)" in screen)
        assertTrue("受保护的应用只读", "RowAction.READ_ONLY ->" in screen)
        // 三态读取只服务开关，随开关退役
        assertFalse("sdkEnabledFor 随开关退役", "fun sdkEnabledFor(" in kotlin("ui/AppViewModel.kt"))
    }

    // ── E4 / PR05：回执固定摘要、按应用分组 ───────────────────────────────

    @Test
    fun `回执摘要展示时生成，分组来自操作记录的逐应用条目`() {
        val screen = kotlin("ui/SdkManageScreen.kt")
        assertTrue("回执从操作记录逐应用条目推出分组", "Receipt.of(it)" in screen)
        assertTrue("回执固定吸顶的一行摘要", "stickyHeader(key = \"bulk-receipt\")" in screen)
        assertTrue("历史结果的身份对账保留", "bulkOp.planId == plan.planId" in screen)
        assertTrue(
            "没记账或有组件没写成时自动展开",
            "if (receipt != null && receipt.role != Receipt.Role.DONE) receiptOpen = true" in screen,
        )
        assertTrue("页面里的失败组件清单有上限", "Receipt.inlineFailed(lines, expanded, budget)" in screen)
        assertTrue("超上限时写明只列了前多少、共多少", "stringResource(R.string.receipt_truncated, shown, shown + hidden)" in screen)
        assertTrue(
            "给完整读取途径：复制完整清单（文本在组合时生成，按钮回调只管写入剪贴板）",
            "val plain = receiptPlainText(model, labelOf)" in screen && "clipboard.setText(AnnotatedString(plain))" in screen,
        )
    }

    @Test
    fun `明细底表对批量结果逐行列全且可复制，其余操作照旧平铺`() {
        val sheet = kotlin("ui/ResultSheet.kt")
        assertTrue("if (op.kind == OperationKind.DISABLE_EVERYWHERE) {" in sheet)
        assertTrue("if (line.pkg in open && line.failed.isNotEmpty()) {" in sheet)
        assertTrue(
            "组件行紧跟在它的应用行下面",
            """items(line.failed, key = { "sheet-fail-${'$'}tag-${'$'}{line.pkg}-${'$'}it" })""" in sheet,
        )
        assertTrue("val plain = receiptPlainText(model, labelOf)" in sheet && "clipboard.setText(AnnotatedString(plain))" in sheet)
        assertFalse("底表不设行数上限（页面里才有）", "INLINE_MAX" in sheet)
        assertTrue("详情页有失败就给全量明细入口", "if (fails.isNotEmpty()) {" in kotlin("ui/DetailScreen.kt"))
    }

    @Test
    fun `执行器的失败清单上限是 200，条目带写入的组件数`() {
        val exec = kotlin("core/engine/BulkPlanExecutor.kt")
        assertTrue("fun resultItem(res: TargetResult, max: Int = 200): OperationItem" in exec)
        assertTrue("return OperationItem(res.pkg, res.ok, detail, count = res.compWritten)" in exec)
        assertTrue(
            "data class OperationItem(val target: String, val ok: Boolean, val detail: String = \"\", val count: Int = 0)" in
                kotlin("ui/operations/OperationCenter.kt"),
        )
    }

    // ── E3：确认框写明目标 ────────────────────────────────────────────────

    @Test
    fun `确认框与计划卡写明应用数、组件数与引擎，按钮写明目标`() {
        val screen = kotlin("ui/SdkManageScreen.kt")
        assertTrue("R.plurals.manage_confirm_counts, plan.totalComponents," in screen)
        assertTrue("R.plurals.manage_block_n, plan.eligibleCount, plan.eligibleCount)" in screen)
        assertTrue("按钮灰着时说明原因", "audit -> PlanReason(R.string.exec_audit_note)" in screen)
        assertFalse("旧的“全部禁用 (N 个应用)”不得残留", "block_everywhere\"" in screen)
    }

    @Test
    fun `管理页与明细底表引用的文案中英都有定义`() {
        val zh = res("values")
        val en = res("values-en")
        val defined = Regex("""<(?:string|plurals) name="([^"]+)"""")
        fun has(text: String, name: String) = defined.findAll(text).any { it.groupValues[1] == name }
        for (rel in listOf("ui/SdkManageScreen.kt", "ui/ResultSheet.kt", "ui/OperationText.kt")) {
            val refs = Regex("""R\.(?:string|plurals)\.([A-Za-z0-9_]+)""").findAll(kotlin(rel)).map { it.groupValues[1] }.toSet()
            for (r in refs) {
                assertTrue("$rel → $r 在中文资源里没有定义", has(zh, r))
                assertTrue("$rel → $r 在英文资源里没有定义", has(en, r))
            }
        }
    }
}
