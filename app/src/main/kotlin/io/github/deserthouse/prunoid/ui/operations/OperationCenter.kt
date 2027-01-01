package io.github.deserthouse.prunoid.ui.operations

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicInteger

/** 批FF B1①（七审 AA7 / 方案B S1）：操作结果协议——
 *  operationId 身份 + 逐项成败集 + 四态结果；UI（结果卡/管理面）与回执同源消费。 */

enum class OperationKind { APPLY, RESTORE, DISABLE_EVERYWHERE, SET_SDK_FOR_APP, CLEAR_IFW }

enum class OperationOutcome { SUCCESS, PARTIAL, FAILED, UNVERIFIED }

/** 逐项结果：一个组件（或一个应用/一个子任务）的一次写入成败。
 *  [count]（批戊 E4）：按应用计的批量条目里，该应用实际写入并记账的组件数——回执按应用分组时显示“· N 个组件”。 */
data class OperationItem(val target: String, val ok: Boolean, val detail: String = "", val count: Int = 0)

/** 已完结操作记录（B2 起补 RUNNING/READING_LIVE 中间态与进度上报）。 */
data class Operation(
    val id: Int,
    val kind: OperationKind,
    val target: String,
    val outcome: OperationOutcome,
    val items: List<OperationItem>,
    val okCount: Int,
    val failCount: Int,
    val message: String,
    val at: Long,
    /** APPLY 类操作的重试参数（选中的 ruleId 集）——B2 结果卡重试钮消费。 */
    val retryRuleIds: Set<String> = emptySet(),
    /** 批Q1（B01）：产出本结果的冻结计划身份（RuleActionPlan.planId）——结果与确认对账。 */
    val planId: String = "",
    /** 批甲 A3：组件级计数。批量写入的条目按应用计——单应用 46/51 个组件写入成功时，成功条目是 0 个。
     *  compWritten>0 表示设备上有真实写入：结局不再判"失败"，标题报"已写入 N 个组件 · M 个失败"。 */
    val compWritten: Int = 0,
    val compFailed: Int = 0,
)

/** 批甲 A4：结果明细的固定原因码。引擎层与 ViewModel 写结果时没有界面文案（协议层只放稳定代码串），
 *  展示层统一翻译（[io.github.deserthouse.prunoid.ui.operationDetailText]）。 */
object OpReason {
    const val PM_RESTORE_FAILED = "pm restore failed"
    const val PM_DISABLE_FAILED = "pm disable failed"
    const val IFW_WRITE_FAILED = "ifw write failed"
    const val IFW_REMOVE_FAILED = "ifw remove failed"
    const val PROTECTED = "protected"
}

/**
 * 操作结果中心（AppViewModel 成员，生命周期=VM）。写路径完成后 record 一条；
 * 结果归属操作本身而非页面——离开页面不抹除，重复操作各占一条（AV06 协议层语义）。
 * 批I1（F1）：保留最近 [MAX_KEPT] 条，防重度会话内存累积与线性扫描退化。
 */
class OperationCenter {
    private val seq = AtomicInteger(0)
    private val _operations = MutableStateFlow<List<Operation>>(emptyList())
    val operations: StateFlow<List<Operation>> = _operations.asStateFlow()

    fun record(
        kind: OperationKind,
        target: String,
        items: List<OperationItem>,
        message: String,
        retryRuleIds: Set<String> = emptySet(),
        planId: String = "",
        compWritten: Int = 0,
        compFailed: Int = 0,
    ): Operation {
        val ok = items.count { it.ok }
        val fail = items.size - ok
        val outcome = when {
            items.isEmpty() -> OperationOutcome.UNVERIFIED
            fail == 0 -> OperationOutcome.SUCCESS
            // 批甲 A3：有组件真实写入就不判"失败"——批量条目按应用计，单应用 46/51 写入成功时成功条目为 0，
            // 原判定给 FAILED（标题"失败 · 0 项成功 · 1 项失败"），与同一结果的总述"部分写入 46 个组件"矛盾
            ok == 0 && compWritten == 0 -> OperationOutcome.FAILED
            else -> OperationOutcome.PARTIAL
        }
        val op = Operation(
            id = seq.incrementAndGet(),
            kind = kind,
            target = target,
            outcome = outcome,
            items = items,
            okCount = ok,
            failCount = fail,
            message = message,
            at = System.currentTimeMillis(),
            retryRuleIds = retryRuleIds,
            planId = planId,
            compWritten = compWritten,
            compFailed = compFailed,
        )
        _operations.update { current ->
            (current + op).takeLast(MAX_KEPT)
        }
        return op
    }

    companion object {
        /** 批I1（F1）：结果列表上限——超限裁掉最旧（结果卡/管理页只消费最近数条）。 */
        const val MAX_KEPT = 50

        /** 分块批量执行 → 逐项结果（快路径块级成功一次判定；失败块内逐条定位）。
         *  纯函数抽取供单测：exec(block) 由调用方注入（真机=Shell.cmd，单测=假实现）。 */
        fun <T> chunkedPerItem(
            components: List<T>,
            chunkSize: Int = 20,
            exec: (List<T>) -> Boolean,
        ): List<Pair<T, Boolean>> {
            val out = mutableListOf<Pair<T, Boolean>>()
            components.chunked(chunkSize.coerceAtLeast(1)).forEach { block ->
                if (exec(block)) {
                    block.forEach { out += it to true }
                } else {
                    block.forEach { c -> out += c to exec(listOf(c)) }
                }
            }
            return out
        }
    }
}
