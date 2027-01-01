package io.github.deserthouse.prunoid.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import io.github.deserthouse.prunoid.R
import io.github.deserthouse.prunoid.core.engine.BulkPlanExecutor
import io.github.deserthouse.prunoid.core.engine.EngineErrorKind
import io.github.deserthouse.prunoid.ui.operations.Operation
import io.github.deserthouse.prunoid.ui.operations.OpReason
import io.github.deserthouse.prunoid.ui.operations.OperationOutcome

/** 批甲 A3/A4：操作结果的展示文案——标题行与失败原因的本地化都收在这里，结果卡（详情/管理页）
 *  与明细底表共用。协议层（[io.github.deserthouse.prunoid.ui.operations.OperationItem].detail、
 *  [BulkPlanExecutor]）只放稳定的代码串：日志、发版门禁与单测都按代码串断言，不随界面语言变。 */

/** 结局标签：成功／部分完成／失败／未核实 */
@Composable
fun operationLabel(op: Operation): String = stringResource(
    when (op.outcome) {
        OperationOutcome.SUCCESS -> R.string.result_success
        OperationOutcome.PARTIAL -> R.string.result_partial
        OperationOutcome.FAILED -> R.string.result_failed
        OperationOutcome.UNVERIFIED -> R.string.result_unverified
    }
)

/** 标题行"结局标签 · 计数"。带组件级计数时（批量写入，条目按应用计）报"已写入 N 个组件 · M 个失败"，
 *  与第二行总述同一口径；其余操作条目本身就是组件，照旧报条目数。 */
@Composable
fun operationTitle(op: Operation): String {
    val counts = if (op.compWritten > 0)
        pluralStringResource(R.plurals.result_comp_counts, op.compWritten, op.compWritten, op.compFailed)
    else
        stringResource(R.string.result_counts, op.okCount, op.failCount)
    return operationLabel(op) + " · " + counts
}

private val PARTIAL_DETAIL = Regex("""partial (\d+)/(\d+)""")

/** 失败原因的本地化：只翻译首行里本工具自己的原因码；批量条目在首行之后逐行列出失败组件名，原样保留。
 *  认不出的原因（系统/引擎返回的原始串）也原样返回，供排障。 */
@Composable
fun operationDetailText(detail: String): String {
    val nl = detail.indexOf('\n')
    val head = if (nl < 0) detail else detail.substring(0, nl)
    val partial = PARTIAL_DETAIL.matchEntire(head)
    val text = when {
        head == BulkPlanExecutor.ROLLED_BACK -> stringResource(R.string.reason_rolled_back)
        head == BulkPlanExecutor.ROLLBACK_INCOMPLETE -> stringResource(R.string.reason_rollback_incomplete)
        head == OpReason.PM_RESTORE_FAILED || head == OpReason.PM_DISABLE_FAILED ->
            stringResource(EngineErrorKind.PM_COMMAND.res)
        head == OpReason.IFW_WRITE_FAILED -> stringResource(EngineErrorKind.IFW_WRITE.res)
        head == OpReason.IFW_REMOVE_FAILED -> stringResource(EngineErrorKind.IFW_REMOVE.res)
        head == OpReason.PROTECTED -> stringResource(EngineErrorKind.SYSTEM_BLOCKED.res)
        partial != null ->
            // 批己 J5：单复数看总数（“1 of 1 component”“1 of 3 components”）
            pluralStringResource(
                R.plurals.reason_partial,
                partial.groupValues[2].toIntOrNull() ?: 0,
                partial.groupValues[1].toIntOrNull() ?: 0,
                partial.groupValues[2].toIntOrNull() ?: 0,
            )
        else -> return detail
    }
    return text + if (nl < 0) "" else detail.substring(nl)
}

/** 批戊（E4 / 外部审查 PR05）：“复制完整清单”用的纯文本——每个应用一行结局，下面缩进列出没写成的组件。
 *  页面里的回执最多列 [Receipt.INLINE_MAX] 行失败组件，明细底表里逐行列全；复制出来的始终是全量。 */
@Composable
fun receiptPlainText(model: Receipt.Model, labelOf: (String) -> String): String {
    val sb = StringBuilder()
    for (l in model.recorded + model.undone + model.incomplete + model.failed) {
        sb.append(labelOf(l.pkg)).append(" (").append(l.pkg).append(") · ")
        if (l.kind == Receipt.Kind.RECORDED && !l.hasFailures) {
            sb.append(pluralStringResource(R.plurals.receipt_comps_only, l.components, l.components))
        } else {
            sb.append(operationDetailText(l.reason))
        }
        sb.append('\n')
        for (c in l.failed) sb.append("    ").append(c).append('\n')
        if (l.remainder > 0) sb.append("    … +").append(l.remainder).append('\n')
    }
    return sb.toString()
}
