package com.financecontroller.feature.sankey

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.SectionTitle
import com.financecontroller.core.designsystem.VSpace
import com.financecontroller.core.domain.usecase.FlowReport
import com.financecontroller.core.domain.usecase.FlowRow
import com.financecontroller.core.domain.usecase.FlowSlice
import com.financecontroller.core.domain.usecase.SliceUnit
import com.financecontroller.core.domain.util.Money
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import com.financecontroller.core.designsystem.R as Res

/** Everything of the report as plain rows: totals, categories, income sources, accounts and time slices. */
@Composable
internal fun FlowTable(report: FlowReport, currency: String, modifier: Modifier = Modifier) {
    val activeSlices = report.slices.filter { it.incomeMinor > 0 || it.expenseMinor > 0 }.asReversed()
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        item { SectionTitle(stringResource(Res.string.table_totals)) }
        item { ValueRow(stringResource(Res.string.type_income), "+" + Money.format(report.incomeMinor, currency), color = OneUi.Positive) }
        item { ValueRow(stringResource(Res.string.type_expense), "−" + Money.format(report.expenseMinor, currency)) }
        item {
            ValueRow(
                stringResource(Res.string.table_net),
                signed(report.netMinor, currency),
                color = if (report.netMinor >= 0) OneUi.Positive else OneUi.Negative,
                bold = true,
            )
        }
        if (report.expenseRows.isNotEmpty()) {
            item { TableHeader(stringResource(Res.string.table_expenses_by_category)) }
            items(report.expenseRows, key = { "e" + it.key }) { row -> ShareRow(row, currency) }
        }
        if (report.incomeRows.isNotEmpty()) {
            item { TableHeader(stringResource(Res.string.table_income_by_source)) }
            items(report.incomeRows, key = { "i" + it.key }) { row -> ShareRow(row, currency) }
        }
        if (report.accountRows.isNotEmpty()) {
            item { TableHeader(stringResource(Res.string.table_by_account)) }
            items(report.accountRows, key = { "a" + it.accountId }) { row ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(row.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            signed(row.netMinor, currency),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (row.netMinor >= 0) OneUi.Positive else OneUi.OnSurface,
                        )
                    }
                    Text(
                        "+" + Money.formatCompact(row.incomeMinor, currency) + "   −" + Money.formatCompact(row.expenseMinor, currency),
                        style = MaterialTheme.typography.bodySmall,
                        color = OneUi.OnSurfaceDim,
                    )
                }
            }
        }
        if (activeSlices.isNotEmpty()) {
            item { TableHeader(stringResource(sliceTitle(report.sliceUnit))) }
            items(activeSlices, key = { "s" + it.start }) { slice ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(sliceLabel(slice, report.sliceUnit), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(
                        if (slice.incomeMinor > 0) "+" + Money.formatCompact(slice.incomeMinor, currency) else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = OneUi.Positive,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(96.dp),
                    )
                    Text(
                        if (slice.expenseMinor > 0) "−" + Money.formatCompact(slice.expenseMinor, currency) else "",
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(96.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TableHeader(text: String) {
    Column(Modifier.padding(top = 14.dp)) {
        SectionTitle(text)
        HorizontalDivider(color = OneUi.Outline)
    }
}

@Composable
private fun ValueRow(label: String, value: String, color: Color = OneUi.OnSurface, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, style = if (bold) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium, color = color)
    }
}

@Composable
private fun ShareRow(row: FlowRow, currency: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(Color(row.colorArgb)))
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(row.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(Res.string.records_count, row.count), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
        }
        Text(
            percent(row.share),
            style = MaterialTheme.typography.bodyMedium,
            color = OneUi.OnSurfaceDim,
            textAlign = TextAlign.End,
            modifier = Modifier.width(52.dp),
        )
        Text(
            Money.formatCompact(row.amountMinor, currency),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.End,
            modifier = Modifier.width(104.dp),
        )
    }
}

/** Income and spending over time, then the share of every category and income source as bars. */
@Composable
internal fun FlowCharts(report: FlowReport, currency: String, modifier: Modifier = Modifier) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        SectionTitle(stringResource(sliceTitle(report.sliceUnit)))
        Row {
            LegendDot(OneUi.Positive, stringResource(Res.string.type_income))
            Box(Modifier.width(16.dp))
            LegendDot(OneUi.Negative, stringResource(Res.string.type_expense))
        }
        VSpace(8.dp)
        TimelineChart(report.slices, currency, Modifier.fillMaxWidth().height(160.dp))
        if (report.slices.isNotEmpty()) {
            Row(Modifier.fillMaxWidth()) {
                Text(sliceLabel(report.slices.first(), report.sliceUnit), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim, modifier = Modifier.weight(1f))
                Text(sliceLabel(report.slices.last(), report.sliceUnit), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
            }
        }
        if (report.expenseRows.isNotEmpty()) {
            VSpace(16.dp)
            SectionTitle(stringResource(Res.string.table_expenses_by_category))
            ShareBars(report.expenseRows, currency)
        }
        if (report.incomeRows.isNotEmpty()) {
            VSpace(16.dp)
            SectionTitle(stringResource(Res.string.table_income_by_source))
            ShareBars(report.incomeRows, currency)
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun TimelineChart(slices: List<FlowSlice>, currency: String, modifier: Modifier = Modifier) {
    val peak = slices.maxOfOrNull { maxOf(it.incomeMinor, it.expenseMinor) } ?: 0L
    Box(modifier) {
        Canvas(Modifier.matchParentSize()) {
            val baseline = size.height - 1.dp.toPx()
            drawLine(OneUi.Outline, Offset(0f, baseline), Offset(size.width, baseline), 1.dp.toPx())
            if (slices.isEmpty() || peak <= 0L) return@Canvas
            val slot = size.width / slices.size
            val gap = (slot * 0.2f).coerceAtMost(4.dp.toPx())
            val barWidth = ((slot - gap) / 2f).coerceAtLeast(1f)
            val radius = CornerRadius(minOf(barWidth / 2f, 3.dp.toPx()))
            slices.forEachIndexed { index, slice ->
                val x = index * slot + gap / 2f
                fun bar(value: Long, left: Float, color: Color) {
                    if (value <= 0) return
                    val height = (value.toFloat() / peak) * (baseline - 14.dp.toPx())
                    drawRoundRect(color, Offset(left, baseline - height), Size(barWidth, height), radius)
                }
                bar(slice.incomeMinor, x, OneUi.Positive)
                bar(slice.expenseMinor, x + barWidth, OneUi.Negative)
            }
        }
        Text(
            Money.formatCompact(peak, currency),
            style = MaterialTheme.typography.labelSmall,
            color = OneUi.OnSurfaceDim,
            modifier = Modifier.align(Alignment.TopEnd),
        )
    }
}

@Composable
private fun ShareBars(rows: List<FlowRow>, currency: String) {
    val max = rows.maxOfOrNull { it.amountMinor }?.takeIf { it > 0 } ?: return
    rows.forEach { row ->
        Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(row.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    Money.formatCompact(row.amountMinor, currency) + " · " + percent(row.share),
                    style = MaterialTheme.typography.bodyMedium,
                    color = OneUi.OnSurfaceDim,
                )
            }
            Box(
                Modifier
                    .padding(top = 4.dp)
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(OneUi.SurfaceHigh),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth((row.amountMinor.toFloat() / max).coerceIn(0.02f, 1f))
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(row.colorArgb)),
                )
            }
        }
    }
}

private fun sliceTitle(unit: SliceUnit): Int = when (unit) {
    SliceUnit.DAY -> Res.string.by_day
    SliceUnit.WEEK -> Res.string.by_week
    SliceUnit.MONTH -> Res.string.by_month
}

private fun sliceLabel(slice: FlowSlice, unit: SliceUnit): String {
    val locale = Locale.getDefault()
    return when (unit) {
        SliceUnit.DAY -> slice.start.format(DateTimeFormatter.ofPattern("EE, d MMM", locale))
        SliceUnit.WEEK -> rangeTitle(slice.start, slice.endInclusive)
        SliceUnit.MONTH -> slice.start.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale)).replaceFirstChar { it.titlecase(locale) }
    }
}

private fun percent(share: Double): String {
    val value = share * 100
    return if (value in 0.0..0.5 && value > 0) "<1%" else "${value.roundToInt()}%"
}

private fun signed(minor: Long, currency: String): String =
    (if (minor >= 0) "+" else "") + Money.format(minor, currency)
