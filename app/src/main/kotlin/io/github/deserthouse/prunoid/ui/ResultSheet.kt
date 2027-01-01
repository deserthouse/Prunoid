package io.github.deserthouse.prunoid.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.deserthouse.prunoid.R
import io.github.deserthouse.prunoid.ui.operations.Operation
import io.github.deserthouse.prunoid.ui.operations.OperationKind
import io.github.deserthouse.prunoid.ui.operations.OperationOutcome
import kotlinx.coroutines.delay

/** 批U2（C05）：操作结果全量明细底表——详情/管理共用（原两处各 take(3) 截断无展开路径，
 *  协议保留了 items 而 UI 未完整暴露）。逐项目标+失败原因可滚动查看。
 *
 *  批戊（E4 / 外部审查 PR05）：批量结果（按应用计的条目）在这里按结局分组、按应用列出，没写成的组件逐行列全——
 *  此前每个应用的原因最多显示 16 行，单个应用失败组件一多，后面的哪儿都看不到；失败组件的完整类名点一下复制。
 *  [labelOf]：包名 → 应用名（管理页传入；详情页的条目本身就是组件名，用默认的原样返回）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpResultSheet(op: Operation, labelOf: (String) -> String = { it }, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            val color = when (op.outcome) {
                OperationOutcome.SUCCESS -> MaterialTheme.colorScheme.primary
                OperationOutcome.PARTIAL -> MaterialTheme.colorScheme.secondary
                OperationOutcome.FAILED -> MaterialTheme.colorScheme.error
                OperationOutcome.UNVERIFIED -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            // 批甲 A3：标题行与失败原因的文案统一出自 OperationText.kt（与详情/管理页回执同源）
            Text(
                operationTitle(op),
                style = MaterialTheme.typography.titleMedium,
                color = color
            )
            Text(
                op.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
            )
            if (op.kind == OperationKind.DISABLE_EVERYWHERE) {
                BulkDetailList(op, labelOf)
            } else {
                // 其余操作的条目本身就是组件（原因只有一行），照旧平铺
                LazyColumn(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(op.items, key = { it.target + it.detail + it.ok.toString() }) { item ->
                        // 批V2（ME-03）：失败项走共享 FailureItemRow（矢量图标+语义描述）；
                        // 成功项行用 CheckCircle 同构（原 ✓/✗ 文本字符退役）
                        if (item.ok) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Outlined.CheckCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    item.target,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            FailureItemRow(item)
                        }
                    }
                }
            }
        }
    }
}

/** 批量结果：按结局分组的应用行；带没写成的组件的行点开，组件逐行列全（不设上限），点一下复制类名。 */
@Composable
private fun BulkDetailList(op: Operation, labelOf: (String) -> String) {
    val model = Receipt.of(op)
    var open by remember(op.id) { mutableStateOf(setOf<String>()) }
    val clipboard = LocalClipboardManager.current
    // 复制的文本在组合时生成（按钮回调里不能调 @Composable）
    val plain = receiptPlainText(model, labelOf)
    LazyColumn(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 480.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        item(key = "copy-all") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { clipboard.setText(AnnotatedString(plain)) }) {
                    Text(stringResource(R.string.sheet_copy_all))
                }
            }
        }
        sheetGroup(R.plurals.receipt_done_apps, "recorded", model.recorded, labelOf, open) { open = open + it }
        sheetGroup(R.plurals.receipt_group_undone, "undone", model.undone, labelOf, open) { open = open + it }
        sheetGroup(R.plurals.receipt_group_incomplete, "incomplete", model.incomplete, labelOf, open) { open = open + it }
        sheetGroup(R.plurals.receipt_group_failed, "failed", model.failed, labelOf, open) { open = open + it }
    }
}

private fun LazyListScope.sheetGroup(
    titleRes: Int,
    tag: String,
    lines: List<Receipt.AppLine>,
    labelOf: (String) -> String,
    open: Set<String>,
    onToggle: (String) -> Unit,
) {
    if (lines.isEmpty()) return
    item(key = "sheet-group-$tag") {
        Text(
            pluralStringResource(titleRes, lines.size, lines.size),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
    // 组件行紧跟在它的应用行下面（不用一个 items 包整组——那样组件会集中排在整组应用之后）
    for (line in lines) {
        item(key = "sheet-app-$tag-" + line.pkg) {
            SheetAppLine(line, labelOf, line.pkg in open) { onToggle(line.pkg) }
        }
        if (line.pkg in open && line.failed.isNotEmpty()) {
            items(line.failed, key = { "sheet-fail-$tag-${line.pkg}-$it" }) { CopyableName(it) }
        }
        if (line.pkg in open && line.remainder > 0) {
            item(key = "sheet-rest-$tag-" + line.pkg) {
                Text(
                    stringResource(R.string.sheet_rest_not_listed, line.remainder),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp)
                )
            }
        }
    }
}

@Composable
private fun SheetAppLine(line: Receipt.AppLine, labelOf: (String) -> String, open: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraSmall)
            .then(if (line.hasFailures) Modifier.clickable(onClick = onToggle) else Modifier)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(labelOf(line.pkg), style = MaterialTheme.typography.labelLarge)
            Text(
                line.pkg,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                if (line.kind == Receipt.Kind.RECORDED && !line.hasFailures) {
                    pluralStringResource(R.plurals.receipt_comps_only, line.components, line.components)
                } else {
                    operationDetailText(line.reason)
                },
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (line.hasFailures) {
            val n = line.failed.size + line.remainder
            Text(
                pluralStringResource(R.plurals.receipt_show_failed, n, n),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Icon(
                Icons.Outlined.ExpandMore,
                contentDescription = null,
                modifier = Modifier.size(16.dp).rotate(if (open) 180f else 0f)
            )
        }
    }
}

/** 完整类名，允许折行（不截断）；点一下复制，行尾短暂显示“已复制”。
 *  [inset] = 行的左右内边距（批庚 G2：档案卡的组件清单也用它，卡片里不带 16dp 的列表缩进）。 */
@Composable
fun CopyableName(name: String, inset: Pair<androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp> = 16.dp to 4.dp) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraSmall)
            .clickable {
                clipboard.setText(AnnotatedString(name))
                copied = true
            }
            .padding(start = inset.first, end = inset.second, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f)
        )
        if (copied) {
            Text(stringResource(R.string.receipt_copied), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}
