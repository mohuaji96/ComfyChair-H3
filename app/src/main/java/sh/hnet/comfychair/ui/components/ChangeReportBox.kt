package sh.hnet.comfychair.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sh.hnet.comfychair.R
import sh.hnet.comfychair.storage.ChangeKind
import sh.hnet.comfychair.storage.ChangeReport
import sh.hnet.comfychair.storage.ChangeRow
import sh.hnet.comfychair.storage.OptimizeReport

/**
 * What the optimiser removed or merged, in its own box under the result.
 *
 * Kept separate from the result field on purpose: the result is something the user applies or
 * copies, while this is something they read. Mixing the two made the explanation look like part of
 * the prompt, and it was too quiet to notice.
 *
 * The box always renders, empty or not. A box that disappears when there is nothing to say is
 * indistinguishable from a box that failed to appear — which is the exact confusion this feature
 * exists to remove.
 */
@Composable
fun ChangeReportBox(
    detail: String,
    templateHasReport: Boolean,
    modifier: Modifier = Modifier
) {
    val report = remember(detail) { OptimizeReport.parse(detail) }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.opt_change_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    countLine(report),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
            when {
                !report.isEmpty -> ReportBody(report)
                !templateHasReport -> Hint(stringResource(R.string.opt_change_no_section))
                else -> Hint(stringResource(R.string.opt_change_empty))
            }
        }
    }
}

@Composable
private fun countLine(report: ChangeReport): String = when {
    report.isEmpty -> ""
    report.conflictCount > 0 && report.mergeCount > 0 -> stringResource(
        R.string.opt_change_count_both, report.conflictCount, report.mergeCount
    )
    report.conflictCount > 0 -> stringResource(R.string.opt_change_count_conflict, report.conflictCount)
    report.mergeCount > 0 -> stringResource(R.string.opt_change_count_merge, report.mergeCount)
    else -> ""
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun ReportBody(report: ChangeReport) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Group(
            label = stringResource(R.string.opt_change_conflict),
            color = MaterialTheme.colorScheme.error,
            rows = report.conflicts,
            render = { conflictText(it) }
        )
        Group(
            label = stringResource(R.string.opt_change_merge),
            color = MaterialTheme.colorScheme.primary,
            rows = report.merges,
            render = { mergeText(it) }
        )
        Group(
            label = stringResource(R.string.opt_change_other),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            rows = report.notes,
            render = { it.parts.joinToString(" ").trim() }
        )
    }
}

/** One kind of change: a tag on the left, the rows on the right, then the overflow count. */
@Composable
private fun Group(
    label: String,
    color: Color,
    rows: List<ChangeRow>,
    render: (ChangeRow) -> String
) {
    if (rows.isEmpty()) return
    val (shown, hidden) = OptimizeReport.cap(rows)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        shown.forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = color,
                    maxLines = 1
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    render(row),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (row.isNone) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        if (hidden > 0) {
            Text(
                stringResource(R.string.opt_change_more, hidden),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 46.dp)
            )
        }
    }
}

/** 「删掉的词 | 与它冲突的词 | 原因」; short rows keep their own shape. */
private fun conflictText(row: ChangeRow): String {
    if (row.isNone) return row.parts.joinToString(" ").trim().ifBlank { "—" }
    val reason = row.parts.getOrNull(2)?.trim().orEmpty()
    return if (reason.isEmpty()) row.parts.joinToString("  ✕  ") else {
        row.parts.take(2).joinToString("  ✕  ") + " — " + reason
    }
}

/** 「原词a / 原词b → 合并后」, which the model usually writes whole; keep it if so. */
private fun mergeText(row: ChangeRow): String {
    if (row.parts.size >= 3) {
        return row.parts.dropLast(1).joinToString(" / ") + " → " + row.parts.last()
    }
    if (row.parts.size == 2) return row.parts.joinToString(" → ")
    return row.parts.joinToString(" ").trim()
}
