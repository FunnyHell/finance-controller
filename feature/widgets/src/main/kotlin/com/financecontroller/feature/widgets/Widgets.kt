package com.financecontroller.feature.widgets

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.financecontroller.core.designsystem.Haptics
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.usecase.Allocation
import com.financecontroller.core.domain.usecase.FinanceSnapshot
import com.financecontroller.core.domain.usecase.MonthlySummary
import com.financecontroller.core.domain.util.Money
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private val TextPrimary = Color(0xFFF2F3F5)
private val TextDim = Color(0xFF9BA1AB)
private val Accent = Color(0xFF2D7BFF)
private val Positive = Color(0xFF36C28B)
private val Negative = Color(0xFFFF5C5C)
private val Warning = Color(0xFFFFB547)
private val Fixed = Color(0xFF8E7CFF)
private val Impulse = Color(0xFFFF4F9A)

private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")

private fun style(color: Color, size: Int, bold: Boolean = false, align: TextAlign? = null) = TextStyle(
    color = ColorProvider(color),
    fontSize = size.sp,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    textAlign = align,
)

@Composable
private fun WidgetSurface(onClick: Action? = null, content: @Composable () -> Unit) {
    val base = GlanceModifier.fillMaxSize().background(ImageProvider(R.drawable.widget_surface)).padding(14.dp)
    Box(modifier = if (onClick != null) base.clickable(onClick) else base) { content() }
}

@Composable
private fun WidgetButton(text: String, background: Int, onClick: Action, modifier: GlanceModifier = GlanceModifier) {
    Box(
        modifier = modifier.height(40.dp).background(ImageProvider(background)).clickable(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = style(Color.White, 13, bold = true), maxLines = 1)
    }
}

private fun openApp(context: Context): Action? = DeepLinks.home(context)?.let { actionStartActivity(it) }

// ---------------------------------------------------------------------------------------------
// 1. Quick action & Safe-to-Spend (2x1 / 2x2)
// ---------------------------------------------------------------------------------------------

class SafeToSpendWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val observe = widgetEntryPoint(context).observeSnapshot()
        val initial = withContext(Dispatchers.IO) { observe.current() }
        provideContent {
            val flow = remember { observe() }
            val snapshot by flow.collectAsState(initial)
            SafeToSpendContent(snapshot)
        }
    }
}

@Composable
private fun SafeToSpendContent(snapshot: FinanceSnapshot) {
    val context = LocalContext.current
    val size = LocalSize.current
    val tall = size.height >= 100.dp
    val wide = size.width >= 200.dp
    val safe = snapshot.safeToSpend
    val currency = snapshot.settings.currencySymbol
    WidgetSurface {
        Column(modifier = GlanceModifier.fillMaxSize()) {
            if (tall) {
                Text("Safe to spend today", style = style(TextDim, 12), maxLines = 1)
            }
            Text(
                text = Money.formatCompact(safe.remainingTodayMinor, currency),
                style = style(if (safe.remainingTodayMinor < 0) Negative else TextPrimary, if (tall) 26 else 20, bold = true),
                maxLines = 1,
            )
            if (tall) {
                Text(
                    text = when {
                        snapshot.runway.hasGap -> "Cash gap on " + snapshot.runway.firstGapDate?.format(DAY_FORMAT)
                        else -> "${safe.daysUntilIncome} d to income · " + Money.formatCompact(snapshot.liquidBalanceMinor, currency)
                    },
                    style = style(if (snapshot.runway.hasGap) Negative else TextDim, 11),
                    maxLines = 1,
                )
            }
            Spacer(GlanceModifier.defaultWeight())
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                WidgetButton(
                    text = if (wide) "+ Expense" else "−",
                    background = R.drawable.widget_button_accent,
                    onClick = actionStartActivity(QuickEntryActivity.intent(context, TransactionType.EXPENSE)),
                    modifier = GlanceModifier.defaultWeight(),
                )
                Spacer(GlanceModifier.width(8.dp))
                WidgetButton(
                    text = if (wide) "+ Income" else "+",
                    background = R.drawable.widget_button_positive,
                    onClick = actionStartActivity(QuickEntryActivity.intent(context, TransactionType.INCOME)),
                    modifier = GlanceModifier.defaultWeight(),
                )
            }
        }
    }
}

class SafeToSpendWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SafeToSpendWidget()
}

// ---------------------------------------------------------------------------------------------
// 2. Financial agenda (scrollable 4x2 / 4x3)
// ---------------------------------------------------------------------------------------------

class AgendaWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val observe = widgetEntryPoint(context).observeSnapshot()
        val initial = withContext(Dispatchers.IO) { observe.current() }
        provideContent {
            val flow = remember { observe() }
            val snapshot by flow.collectAsState(initial)
            AgendaContent(snapshot)
        }
    }
}

@Composable
private fun AgendaContent(snapshot: FinanceSnapshot) {
    val currency = snapshot.settings.currencySymbol
    val total = snapshot.agenda.sumOf { it.amountMinor }
    WidgetSurface {
        Column(modifier = GlanceModifier.fillMaxSize()) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Next 30 days", style = style(TextPrimary, 14, bold = true), modifier = GlanceModifier.defaultWeight())
                Text(Money.formatCompact(total, currency), style = style(TextDim, 12))
            }
            Spacer(GlanceModifier.height(6.dp))
            if (snapshot.agenda.isEmpty()) {
                Text("No bills scheduled.", style = style(TextDim, 12))
            } else {
                LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                    items(snapshot.agenda, itemId = { it.obligationId.hashCode().toLong() }) { item ->
                        val countdown = when {
                            item.overdue -> "overdue ${-item.daysLeft} d"
                            item.daysLeft == 0 -> "today"
                            item.daysLeft == 1 -> "tomorrow"
                            else -> "in ${item.daysLeft} d"
                        }
                        val urgent = item.overdue || item.daysLeft <= 1
                        Row(
                            modifier = GlanceModifier.fillMaxWidth().padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CheckBox(
                                checked = false,
                                onCheckedChange = actionRunCallback<MarkPaidAction>(
                                    actionParametersOf(MarkPaidAction.OBLIGATION_ID to item.obligationId),
                                ),
                            )
                            Column(modifier = GlanceModifier.defaultWeight().padding(horizontal = 4.dp)) {
                                Text(item.name, style = style(TextPrimary, 13), maxLines = 1)
                                Text(
                                    "$countdown · ${item.date.format(DAY_FORMAT)}",
                                    style = style(if (urgent) Warning else TextDim, 11),
                                    maxLines = 1,
                                )
                            }
                            Text(Money.formatCompact(item.amountMinor, currency), style = style(TextPrimary, 13, bold = true))
                        }
                    }
                }
            }
        }
    }
}

/** Marks a bill as paid straight from the home screen. */
class MarkPaidAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[OBLIGATION_ID] ?: return
        Haptics(context).click()
        withContext(Dispatchers.IO) { widgetEntryPoint(context).markPaid()(id) }
        WidgetUpdater.refreshAll(context)
    }

    companion object {
        val OBLIGATION_ID = ActionParameters.Key<String>("obligation_id")
    }
}

class AgendaWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AgendaWidget()
}

// ---------------------------------------------------------------------------------------------
// 3. Cash flow runway & sparkline (4x2)
// ---------------------------------------------------------------------------------------------

class RunwayWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val observe = widgetEntryPoint(context).observeSnapshot()
        val initial = withContext(Dispatchers.IO) { observe.current() }
        provideContent {
            val flow = remember { observe() }
            val snapshot by flow.collectAsState(initial)
            RunwayContent(snapshot)
        }
    }
}

@Composable
private fun RunwayContent(snapshot: FinanceSnapshot) {
    val context = LocalContext.current
    val size = LocalSize.current
    val density = context.resources.displayMetrics.density
    val currency = snapshot.settings.currencySymbol
    val days = snapshot.runway.days.take(RUNWAY_DAYS)
    val gapDay = days.firstOrNull { it.isGap }
    val lowest = days.minOfOrNull { it.balanceMinor } ?: snapshot.liquidBalanceMinor
    val chartWidth = ((size.width - 28.dp).value * density).toInt()
    val chartHeight = ((size.height - 28.dp - 44.dp).value * density).toInt()
    WidgetSurface(onClick = openApp(context)) {
        Column(modifier = GlanceModifier.fillMaxSize()) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Runway · 14 days", style = style(TextPrimary, 14, bold = true), modifier = GlanceModifier.defaultWeight())
                Text("low " + Money.formatCompact(lowest, currency), style = style(if (gapDay != null) Negative else TextDim, 12))
            }
            Text(
                text = if (gapDay != null) "Cash gap on ${gapDay.date.format(DAY_FORMAT)}" else "No cash gap projected",
                style = style(if (gapDay != null) Negative else Positive, 11),
                maxLines = 1,
            )
            Spacer(GlanceModifier.height(4.dp))
            if (chartWidth > 0 && chartHeight > 0) {
                Image(
                    provider = ImageProvider(
                        WidgetBitmaps.sparkline(days, snapshot.settings.safetyBufferMinor, chartWidth, chartHeight, density),
                    ),
                    contentDescription = "Projected balance",
                    contentScale = ContentScale.FillBounds,
                    modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                )
            }
        }
    }
}

private const val RUNWAY_DAYS = 14

class RunwayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RunwayWidget()
}

// ---------------------------------------------------------------------------------------------
// 4. Monthly budget allocation (4x2)
// ---------------------------------------------------------------------------------------------

private data class AllocationData(val allocation: Allocation, val incomeMinor: Long, val currency: String, val month: YearMonth)

class AllocationWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val entry = widgetEntryPoint(context)
        val month = YearMonth.from(entry.time().today())
        val initial = withContext(Dispatchers.IO) {
            toData(entry.observeMonth()(month).first(), entry.settings().settings.first().currencySymbol)
        }
        provideContent {
            val flow = remember { entry.observeMonth()(month) }
            val summary by flow.collectAsState(null)
            AllocationContent(summary?.let { toData(it, initial.currency) } ?: initial)
        }
    }

    private fun toData(summary: MonthlySummary, currency: String) =
        AllocationData(summary.allocation, summary.incomeMinor, currency, summary.month)
}

@Composable
private fun AllocationContent(data: AllocationData) {
    val context = LocalContext.current
    val size = LocalSize.current
    val density = context.resources.displayMetrics.density
    val allocation = data.allocation
    val living = allocation.livingMinor + allocation.savingsMinor
    val segments = listOf(
        Triple("Fixed", allocation.fixedMinor, Fixed) to "FIXED",
        Triple("Debt", allocation.debtMinor, Negative) to "DEBT",
        Triple("Living", living, Warning) to "LIVING",
        Triple("Impulse", allocation.impulseMinor, Impulse) to "IMPULSE",
    )
    val barWidth = ((size.width - 28.dp).value * density).toInt()
    WidgetSurface {
        Column(modifier = GlanceModifier.fillMaxSize()) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Spent in ${data.month}", style = style(TextPrimary, 14, bold = true), modifier = GlanceModifier.defaultWeight())
                Text(
                    Money.formatCompact(allocation.totalMinor, data.currency) +
                        if (data.incomeMinor > 0) " / " + Money.formatCompact(data.incomeMinor, data.currency) else "",
                    style = style(TextDim, 12),
                )
            }
            Spacer(GlanceModifier.height(8.dp))
            if (barWidth > 0) {
                Image(
                    provider = ImageProvider(
                        WidgetBitmaps.stackedBar(
                            segments.map { (segment, _) -> segment.second to colorInt(segment.third) },
                            barWidth,
                            (14 * density).toInt(),
                            density,
                        ),
                    ),
                    contentDescription = "Budget allocation",
                    contentScale = ContentScale.FillBounds,
                    modifier = GlanceModifier.fillMaxWidth().height(14.dp).clickable(actionStartActivity(DeepLinks.ledger(context, "ALL"))),
                )
            }
            Spacer(GlanceModifier.defaultWeight())
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                segments.forEach { (segment, filter) ->
                    Column(
                        modifier = GlanceModifier.defaultWeight().clickable(actionStartActivity(DeepLinks.ledger(context, filter))),
                    ) {
                        Text("● " + segment.first, style = style(segment.third, 11, bold = true), maxLines = 1)
                        Text(Money.formatCompact(segment.second, data.currency), style = style(TextPrimary, 12), maxLines = 1)
                    }
                }
            }
        }
    }
}

private fun colorInt(color: Color): Int {
    val a = (color.alpha * 255).toInt()
    val r = (color.red * 255).toInt()
    val g = (color.green * 255).toInt()
    val b = (color.blue * 255).toInt()
    return (a shl 24) or (r shl 16) or (g shl 8) or b
}

class AllocationWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AllocationWidget()
}
