package io.github.deserthouse.prunoid.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.deserthouse.prunoid.R
import io.github.deserthouse.prunoid.ui.operations.OperationItem

/** 批V2（ME-03）：失败项行共享构件——统一矢量图标+语义描述（原三处两制：
 *  详情 ErrorOutline 图标 vs ResultSheet/管理页 "✗" 文本字符，TalkBack 播报不稳定）。
 *  0.33.1：[detailMaxLines]——批量结果的应用条目在原因后逐行列出失败组件，明细底表需要多行；
 *  默认 1 行（详情页/管理页结果卡保持紧凑）。多行时图标顶对齐。 */
@Composable
fun FailureItemRow(item: OperationItem, modifier: Modifier = Modifier, detailMaxLines: Int = 1) {
    // 批甲 A4：原因码在这里翻译（读屏描述与可见文本同源）
    val shown = operationDetailText(item.detail)
    // 批乙：目标与结论之间的分隔符随语言走（result_item_failed_a11y）——此前写死全角逗号，
    // 英文界面开读屏会读到中文标点
    val targetWithReason = item.target +
        (shown.takeIf { it.isNotBlank() }?.let { d -> " — $d" } ?: "")
    val desc = stringResource(
        R.string.result_item_failed_a11y,
        targetWithReason,
        stringResource(R.string.result_item_failed)
    )
    Row(
        modifier.semantics { contentDescription = desc },
        verticalAlignment = if (detailMaxLines > 1) Alignment.Top else Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.ErrorOutline,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.width(4.dp))
        Column {
            Text(
                item.target,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (shown.isNotBlank()) {
                Text(
                    shown,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = detailMaxLines,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
