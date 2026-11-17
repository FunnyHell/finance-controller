package com.financecontroller.feature.widgets

import com.financecontroller.feature.transactions.countdownText
import com.financecontroller.feature.transactions.monthTitle
import com.financecontroller.core.designsystem.R as Res
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.cornerRadius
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
import androidx.glance.color.ColorProvider as DayNightColorProvider
import com.financecontroller.core.designsystem.Haptics
import com.financecontroller.core.domain.model.AppSettings
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.model.WidgetTheme
import com.financecontroller.core.domain.usecase.Allocation
import com.financecontroller.core.domain.usecase.FinanceSnapshot
import com.financecontroller.core.domain.usecase.MonthlySummary
import com.financecontroller.core.domain.util.Money
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private val Positive = Color(0xFF36C28B)
private val Negative = Color(0xFFFF5C5C)
private val Warning = Color(0xFFFFB547)
private val Fixed = Color(0xFF8E7CFF)
private val Impulse = Color(0xFFFF4F9A)

private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")

/** Colours that follow the chosen widget theme; accent colours stay the same in every theme. */
private class Palette(settings: AppSettings) {
    private val alpha = (settings.widgetOpacityPercent.coerceIn(20, 100)) / 100f
    private val dark = Triple(Color(0xFF000000), Color(0xFFF2F3F5), Color(0xFF9BA1AB))
    private val light = Triple(Color(0xFFFFFFFF), Color(0xFF14161A), Color(0xFF5E6470))

    val surface: ColorProvider = when (settings.widgetTheme) {
        WidgetTheme.DARK -> ColorProvider(dark.first.copy(alpha = alpha))
        WidgetTheme.LIGHT -> ColorProvider(light.first.copy(alpha = alpha))
        WidgetTheme.SYSTEM -> DayNightColorProvider(day = light.first.copy(alpha = alpha), night = dark.first.copy(alpha = alpha))
    }
    val primary: ColorProvider = pick(settings.widgetTheme, light.second, dark.second)
    val dim: ColorProvider = pick(settings.widgetTheme, light.third, dark.third)

    private fun pick(theme: WidgetTheme, lightColor: Color, darkColor: Color): ColorProvider = when (theme) {
        WidgetTheme.DARK -> ColorProvider(darkColor)
        WidgetTheme.LIGHT -> ColorProvider(lightColor)
        WidgetTheme.SYSTEM -> DayNightColorProvider(day = lightColor, night = darkColor)
    }
}

private val LocalPalette = staticCompositionLocalOf { Palette(AppSettings()) }

@Composable
private fun Themed(settings: AppSettings, appWidgetId: Int, content: @Composable () -> Unit) {
    // Read on every composition: saving the widget settings triggers an update that recomposes.
    val style = WidgetStyleStore.read(LocalContext.current, appWidgetId, settings)
    val palette = remember(style) { Palette(settings.copy(widgetTheme = style.theme, widgetOpacityPercent = style.opacityPercent)) }
    CompositionLocalProvider(LocalPalette provides palette) { content() }
}

private fun style(color: ColorProvider, size: Int, bold: Boolean = false, align: TextAlign? = null) = TextStyle(
    color = color,
    fontSize = size.sp,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    textAlign = align,
)

private fun style(color: Color, size: Int, bold: Boolean = false, align: TextAlign? = null) =
    style(ColorProvider(color), size, bold, align)

@Composable
private fun primary(size: Int, bold: Boolean = false) = style(LocalPalette.current.primary, size, bold)

@Composable
private fun dim(size: Int) = style(LocalPalette.current.dim, size)

@Composable
private fun WidgetSurface(padding: Dp = 12.dp, onClick: Action? = null, content: @Composable () -> Unit) {
    val base = GlanceModifier.fillMaxSize().background(LocalPalette.current.surface).cornerRadius(24.dp).padding(padding)
    Box(modifier = if (onClick != null) base.clickable(onClick) else base) { content() }
}

@Composable
private fun WidgetButton(
    text: String,
    background: Int,
    onClick: Action,
    modifier: GlanceModifier = GlanceModifier,
    height: Dp = 40.dp,
) {
    Box(
        modifier = modifier.height(height).background(ImageProvider(background)).clickable(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = style(Color.White, 13, bold = true), maxLines = 1)
    }
}

@Composable
private fun str(id: Int, vararg args: Any): String = LocalContext.current.getString(id, *args)

private fun openApp(context: Context): Action? = DeepLinks.home(context)?.let { actionStartActivity(it) }

// ---------------------------------------------------------------------------------------------
// 1. Quick action & Safe-to-Spend (2x1 / 2x2)
// ---------------------------------------------------------------------------------------------

class SafeToSpendWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val observe = widgetEntryPoint(context).observeSnapshot()
        val initial = withContext(Dispatchers.IO) { observe.current() }
        provideContent {
            val flow = remember { observe() }
            val snapshot by flow.collectAsState(initial)
            Themed(snapshot.settings, appWidgetId) { SafeToSpendContent(snapshot) }
        }
    }
}

@Composable
private fun SafeToSpendContent(snapshot: FinanceSnapshot) {
    val context = LocalContext.current
    val size = LocalSize.current
    val safe = snapshot.safeToSpend
    val currency = snapshot.settings.currencySymbol
    val amount = Money.formatCompact(safe.remainingTodayMinor, currency)
    val amountColor = if (safe.remainingTodayMinor < 0) ColorProvider(Negative) else LocalPalette.current.primary
    val expense = actionStartActivity(QuickEntryActivity.intent(context, TransactionType.EXPENSE))
    val income = actionStartActivity(QuickEntryActivity.intent(context, TransactionType.INCOME))
    val subtitle = when {
        snapshot.runway.hasGap -> str(Res.string.cash_gap_on, snapshot.runway.firstGapDate?.format(DAY_FORMAT).orEmpty())
        else -> "${safe.daysUntilIncome} d to income · " + Money.formatCompact(snapshot.liquidBalanceMinor, currency)
    }
    val subtitleColor = if (snapshot.runway.hasGap) ColorProvider(Negative) else LocalPalette.current.dim
    val height = size.height

    when {
        height < 84.dp -> WidgetSurface(padding = 8.dp) {
            Row(modifier = GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    if (size.width >= 150.dp) Text(str(Res.string.tile_label), style = dim(10), maxLines = 1)
                    Text(amount, style = style(amountColor, 18, bold = true), maxLines = 1)
                }
                WidgetButton("−", R.drawable.widget_button_accent, expense, GlanceModifier.width(40.dp), height = 36.dp)
                Spacer(GlanceModifier.width(6.dp))
                WidgetButton("+", R.drawable.widget_button_positive, income, GlanceModifier.width(40.dp), height = 36.dp)
            }
        }
        else -> {
            val full = height >= 130.dp
            val wide = size.width >= 160.dp
            val buttonHeight = if (full) 40.dp else 34.dp
            WidgetSurface(padding = if (full) 12.dp else 10.dp) {
                Column(modifier = GlanceModifier.fillMaxSize()) {
                    if (full) Text(str(Res.string.safe_to_spend_today), style = dim(12), maxLines = 1)
                    Text(amount, style = style(amountColor, if (full) 26 else 22, bold = true), maxLines = 1)
                    if (height >= 100.dp) Text(subtitle, style = style(subtitleColor, 11), maxLines = 1)
                    Spacer(GlanceModifier.defaultWeight())
                    Row(modifier = GlanceModifier.fillMaxWidth()) {
                        WidgetButton(if (wide) str(Res.string.add_expense) else "−", R.drawable.widget_button_accent, expense, GlanceModifier.defaultWeight(), buttonHeight)
                        Spacer(GlanceModifier.width(8.dp))
                        WidgetButton(if (wide) str(Res.string.add_income) else "+", R.drawable.widget_button_positive, income, GlanceModifier.defaultWeight(), buttonHeight)
                    }
                }
            }
        }
    }
}

class SafeToSpendWidgetReceiver : StyledWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SafeToSpendWidget()
}

// ---------------------------------------------------------------------------------------------
// 2. Financial agenda (scrollable 4x2 / 4x3)
// ---------------------------------------------------------------------------------------------

class AgendaWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val observe = widgetEntryPoint(context).observeSnapshot()
        val initial = withContext(Dispatchers.IO) { observe.current() }
        provideContent {
            val flow = remember { observe() }
            val snapshot by flow.collectAsState(initial)
            Themed(snapshot.settings, appWidgetId) { AgendaContent(snapshot) }
        }
    }
}

@Composable
private fun AgendaContent(snapshot: FinanceSnapshot) {
    val currency = snapshot.settings.currencySymbol
    val total = snapshot.agenda.sumOf { it.amountMinor }
    val showHeader = LocalSize.current.height >= 80.dp
    WidgetSurface(padding = 10.dp) {
        Column(modifier = GlanceModifier.fillMaxSize()) {
            if (showHeader) {
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(str(Res.string.next_30_days), style = primary(14, bold = true), modifier = GlanceModifier.defaultWeight(), maxLines = 1)
                    Text(Money.formatCompact(total, currency), style = dim(12), maxLines = 1)
                }
                Spacer(GlanceModifier.height(4.dp))
            }
            if (snapshot.agenda.isEmpty()) {
                Text(str(Res.string.no_bills_scheduled), style = dim(12))
            } else {
                LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                    items(snapshot.agenda, itemId = { it.obligationId.hashCode().toLong() }) { item ->
                        val countdown = countdownText(LocalContext.current, item.daysLeft, item.overdue)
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
                                Text(item.name, style = primary(13), maxLines = 1)
                                Text(
                                    "$countdown · ${item.date.format(DAY_FORMAT)}",
                                    style = if (urgent) style(Warning, 11) else dim(11),
                                    maxLines = 1,
                                )
                            }
                            Text(Money.formatCompact(item.amountMinor, currency), style = primary(13, bold = true))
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

class AgendaWidgetReceiver : StyledWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AgendaWidget()
}

// ---------------------------------------------------------------------------------------------
// 3. Cash flow runway & sparkline (4x2)
// ---------------------------------------------------------------------------------------------

class RunwayWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val observe = widgetEntryPoint(context).observeSnapshot()
        val initial = withContext(Dispatchers.IO) { observe.current() }
        provideContent {
            val flow = remember { observe() }
            val snapshot by flow.collectAsState(initial)
            Themed(snapshot.settings, appWidgetId) { RunwayContent(snapshot) }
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
    val padding = 10.dp
    val showSubtitle = size.height >= 56.dp
    val chartHeightDp = size.height - padding * 2 - 20.dp - (if (showSubtitle) 16.dp else 0.dp) - 4.dp
    val showChart = chartHeightDp >= 28.dp
    val chartWidth = ((size.width - padding * 2).value * density).toInt()
    val chartHeight = (chartHeightDp.value * density).toInt()
    WidgetSurface(padding = padding, onClick = openApp(context)) {
        Column(modifier = GlanceModifier.fillMaxSize()) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(str(Res.string.runway_14_days), style = primary(14, bold = true), modifier = GlanceModifier.defaultWeight(), maxLines = 1)
                Text(
                    str(Res.string.low_amount, Money.formatCompact(lowest, currency)),
                    style = if (gapDay != null) style(Negative, 12) else dim(12),
                    maxLines = 1,
                )
            }
            if (showSubtitle) {
                Text(
                    text = if (gapDay != null) str(Res.string.cash_gap_on, gapDay.date.format(DAY_FORMAT)) else str(Res.string.no_cash_gap),
                    style = style(if (gapDay != null) Negative else Positive, 11),
                    maxLines = 1,
                )
            }
            if (showChart && chartWidth > 0 && chartHeight > 0) {
                Spacer(GlanceModifier.height(4.dp))
                Image(
                    provider = ImageProvider(
                        WidgetBitmaps.sparkline(days, snapshot.settings.safetyBufferMinor, chartWidth, chartHeight, density),
                    ),
                    contentDescription = str(Res.string.projected_balance),
                    contentScale = ContentScale.FillBounds,
                    modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                )
            }
        }
    }
}

private const val RUNWAY_DAYS = 14

class RunwayWidgetReceiver : StyledWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RunwayWidget()
}

// ---------------------------------------------------------------------------------------------
// 4. Monthly budget allocation (4x2)
// ---------------------------------------------------------------------------------------------

private data class AllocationData(
    val allocation: Allocation,
    val incomeMinor: Long,
    val settings: AppSettings,
    val month: YearMonth,
) {
    val currency: String get() = settings.currencySymbol
}

class AllocationWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val entry = widgetEntryPoint(context)
        val month = YearMonth.from(entry.time().today())
        val initial = withContext(Dispatchers.IO) {
            toData(entry.observeMonth()(month).first(), entry.settings().settings.first())
        }
        provideContent {
            val flow = remember { entry.observeMonth()(month) }
            val settingsFlow = remember { entry.settings().settings }
            val summary by flow.collectAsState(null)
            val settings by settingsFlow.collectAsState(initial.settings)
            val data = summary?.let { toData(it, settings) } ?: initial.copy(settings = settings)
            Themed(settings, appWidgetId) { AllocationContent(data) }
        }
    }

    private fun toData(summary: MonthlySummary, settings: AppSettings) =
        AllocationData(summary.allocation, summary.incomeMinor, settings, summary.month)
}

@Composable
private fun AllocationContent(data: AllocationData) {
    val context = LocalContext.current
    val size = LocalSize.current
    val density = context.resources.displayMetrics.density
    val allocation = data.allocation
    val living = allocation.livingMinor + allocation.savingsMinor
    val segments = listOf(
        Triple(str(Res.string.bucket_fixed), allocation.fixedMinor, Fixed) to "FIXED",
        Triple(str(Res.string.bucket_debt), allocation.debtMinor, Negative) to "DEBT",
        Triple(str(Res.string.filter_living), living, Warning) to "LIVING",
        Triple(str(Res.string.filter_impulse), allocation.impulseMinor, Impulse) to "IMPULSE",
    )
    val padding = 10.dp
    val columns = when {
        size.width >= 300.dp -> 4
        size.width >= 150.dp -> 2
        else -> 1
    }
    val legendRows = (segments.size + columns - 1) / columns
    val legendHeight = 15.dp * legendRows
    val inner = size.height - padding * 2 - 20.dp
    val showLegend = inner >= legendHeight
    val showBar = inner >= legendHeight + 24.dp
    val barWidth = ((size.width - padding * 2).value * density).toInt()
    WidgetSurface(padding = padding) {
        Column(modifier = GlanceModifier.fillMaxSize()) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(str(Res.string.spent_in, monthTitle(data.month)), style = primary(14, bold = true), modifier = GlanceModifier.defaultWeight(), maxLines = 1)
                Text(
                    Money.formatCompact(allocation.totalMinor, data.currency) +
                        if (data.incomeMinor > 0) " / " + Money.formatCompact(data.incomeMinor, data.currency) else "",
                    style = dim(12),
                    maxLines = 1,
                )
            }
            if (showBar && barWidth > 0) {
                Spacer(GlanceModifier.height(6.dp))
                Image(
                    provider = ImageProvider(
                        WidgetBitmaps.stackedBar(
                            segments.map { (segment, _) -> segment.second to colorInt(segment.third) },
                            barWidth,
                            (14 * density).toInt(),
                            density,
                        ),
                    ),
                    contentDescription = str(Res.string.budget_allocation),
                    contentScale = ContentScale.FillBounds,
                    modifier = GlanceModifier.fillMaxWidth().height(14.dp).clickable(actionStartActivity(DeepLinks.ledger(context, "ALL"))),
                )
            }
            if (showLegend) {
                Spacer(GlanceModifier.defaultWeight())
                segments.chunked(columns).forEach { rowItems ->
                    Row(modifier = GlanceModifier.fillMaxWidth()) {
                        rowItems.forEach { (segment, filter) ->
                            Row(
                                modifier = GlanceModifier.defaultWeight().clickable(actionStartActivity(DeepLinks.ledger(context, filter))),
                            ) {
                                Text("● " + segment.first + " ", style = style(segment.third, 11, bold = true), maxLines = 1)
                                Text(Money.formatCompact(segment.second, data.currency), style = primary(11), maxLines = 1)
                            }
                        }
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

class AllocationWidgetReceiver : StyledWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AllocationWidget()
}

/** Forgets the per-widget style when a widget is removed from the home screen. */
abstract class StyledWidgetReceiver : GlanceAppWidgetReceiver() {
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetStyleStore.remove(context, appWidgetIds)
    }
}
