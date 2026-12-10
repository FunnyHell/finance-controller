package com.financecontroller

import androidx.compose.ui.res.stringResource
import com.financecontroller.core.designsystem.R as Res
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.OneUiCard
import com.financecontroller.core.designsystem.SelectableChip
import com.financecontroller.core.designsystem.rememberHaptics
import com.financecontroller.core.domain.model.TransactionSource
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.feature.planning.AuditPane
import com.financecontroller.feature.planning.CalendarPane
import com.financecontroller.feature.planning.CommitmentsPane
import com.financecontroller.feature.planning.DebtPlannerPane
import com.financecontroller.feature.planning.LoansPane
import com.financecontroller.feature.planning.HomeScreen
import com.financecontroller.feature.planning.MoreScreen
import com.financecontroller.feature.planning.PlanScreen
import com.financecontroller.feature.sankey.SankeyScreen
import com.financecontroller.feature.transactions.LedgerFilter
import com.financecontroller.feature.transactions.LedgerScreen
import com.financecontroller.feature.transactions.QuickEntryContent
import com.financecontroller.feature.transactions.QuickEntryRequest

private enum class Destination(val label: Int, val icon: ImageVector) {
    HOME(Res.string.nav_home, Icons.Filled.Home),
    CALENDAR(Res.string.nav_calendar, Icons.Filled.DateRange),
    FLOW(Res.string.nav_flow, Icons.Filled.Share),
    PLAN(Res.string.nav_plan, Icons.AutoMirrored.Filled.List),
    MORE(Res.string.nav_more, Icons.Filled.Settings),
}

/** On expanded windows these share one screen: the calendar master pane with the detail tabs. */
private val MASTER_DETAIL = setOf(Destination.HOME, Destination.CALENDAR, Destination.FLOW)

private enum class DetailTab(val label: Int) {
    FLOW(Res.string.money_flow), LOANS(Res.string.loans_title), DEBT(Res.string.debt_planner), COMMITMENTS(Res.string.bills_and_income), AUDIT(Res.string.tab_audit)
}

/**
 * Adaptive root. Compact windows (Galaxy A52) get a bottom bar and single-pane screens;
 * wider windows switch to a navigation rail, and expanded ones (Tab S6 Lite in landscape)
 * show the calendar master pane next to the analytics detail pane.
 */
@Composable
fun AppShell(widthClass: WindowWidthSizeClass, ledgerFilter: LedgerFilter?, onCloseLedger: () -> Unit) {
    var destinationName by rememberSaveable { mutableStateOf(Destination.HOME.name) }
    var quickEntry by remember { mutableStateOf<QuickEntryRequest?>(null) }
    val destination = Destination.valueOf(destinationName)
    val expanded = widthClass == WindowWidthSizeClass.Expanded
    val compact = widthClass == WindowWidthSizeClass.Compact
    val openQuickEntry: (TransactionType) -> Unit = { quickEntry = QuickEntryRequest(it) }
    val openRequest: (QuickEntryRequest) -> Unit = { quickEntry = it }

    Surface(modifier = Modifier.fillMaxSize(), color = OneUi.Black, contentColor = OneUi.OnSurface) {
        Box(Modifier.fillMaxSize()) {
            if (ledgerFilter != null) {
                BackHandler(onBack = onCloseLedger)
                LedgerScreen(modifier = Modifier.systemBarsPadding(), initialFilter = ledgerFilter, onClose = onCloseLedger)
            } else if (compact) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        SinglePane(destination, openQuickEntry, openRequest)
                    }
                    BottomBar(destination) { destinationName = it.name }
                }
            } else {
                Row(Modifier.fillMaxSize().systemBarsPadding()) {
                    Rail(
                        destinations = if (expanded) listOf(Destination.HOME, Destination.PLAN, Destination.MORE) else Destination.entries,
                        selected = if (expanded && destination in MASTER_DETAIL) Destination.HOME else destination,
                        onSelect = { destinationName = it.name },
                    )
                    Box(Modifier.fillMaxHeight().weight(1f)) {
                        if (expanded && destination in MASTER_DETAIL) {
                            MasterDetail(openQuickEntry)
                        } else {
                            SinglePane(destination, openQuickEntry, openRequest)
                        }
                    }
                }
            }
            QuickEntrySheet(request = quickEntry, onDismiss = { quickEntry = null })
        }
    }
}

/**
 * Quick entry sheet drawn inside the activity window. It slides up from the bottom edge and
 * respects the system bar and taskbar insets of the host window on phones and tablets alike.
 */
@Composable
private fun BoxScope.QuickEntrySheet(request: QuickEntryRequest?, onDismiss: () -> Unit) {
    val visible = request != null
    // Keeps the content while the sheet slides out.
    var last by remember { mutableStateOf(QuickEntryRequest(TransactionType.EXPENSE)) }
    if (request != null) SideEffect { last = request }
    val shown = request ?: last

    BackHandler(enabled = visible, onBack = onDismiss)
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.6f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it }),
        exit = slideOutVertically(targetOffsetY = { it }),
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(Modifier.fillMaxSize().systemBarsPadding(), contentAlignment = Alignment.BottomCenter) {
            OneUiCard(
                modifier = Modifier
                    .padding(8.dp)
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                color = OneUi.Background,
                contentPadding = PaddingValues(vertical = 10.dp),
            ) {
                QuickEntryContent(
                    initialType = shown.type,
                    source = TransactionSource.MANUAL,
                    onSaved = onDismiss,
                    presetAmountMinor = shown.amountMinor,
                    presetTransferToAccountId = shown.transferToAccountId,
                )
            }
        }
    }
}

@Composable
private fun SinglePane(destination: Destination, onQuickEntry: (TransactionType) -> Unit, onRequest: (QuickEntryRequest) -> Unit) {
    when (destination) {
        Destination.HOME -> HomeScreen(onQuickEntry = onQuickEntry, onRequest = onRequest)
        Destination.CALENDAR -> CalendarPane(onQuickEntry = onQuickEntry, modifier = Modifier.statusBarsPadding())
        Destination.FLOW -> SankeyScreen(Modifier.statusBarsPadding())
        Destination.PLAN -> PlanScreen()
        Destination.MORE -> MoreScreen()
    }
}

@Composable
private fun MasterDetail(onQuickEntry: (TransactionType) -> Unit) {
    var tabName by rememberSaveable { mutableStateOf(DetailTab.FLOW.name) }
    val tab = DetailTab.valueOf(tabName)
    Row(Modifier.fillMaxSize()) {
        CalendarPane(onQuickEntry = onQuickEntry, modifier = Modifier.fillMaxHeight().weight(0.42f))
        Column(Modifier.fillMaxHeight().weight(0.58f)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 16.dp),
            ) {
                DetailTab.entries.forEach { entry ->
                    SelectableChip(stringResource(entry.label), entry == tab, { tabName = entry.name })
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when (tab) {
                    DetailTab.FLOW -> SankeyScreen()
                    DetailTab.LOANS -> BoxWithConstraints(Modifier.fillMaxSize()) {
                        // Две колонки, когда панели хватает ширины; в узком split-screen — одна.
                        LoansPane(Modifier.fillMaxSize(), wide = maxWidth >= 560.dp)
                    }
                    DetailTab.DEBT -> DebtPlannerPane(Modifier.fillMaxSize())
                    DetailTab.COMMITMENTS -> CommitmentsPane(Modifier.fillMaxSize())
                    DetailTab.AUDIT -> AuditPane(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp))
                }
            }
        }
    }
}

@Composable
private fun BottomBar(selected: Destination, onSelect: (Destination) -> Unit) {
    val haptics = rememberHaptics()
    NavigationBar(containerColor = OneUi.Background, contentColor = OneUi.OnSurface, tonalElevation = 0.dp) {
        Destination.entries.forEach { destination ->
            NavigationBarItem(
                selected = destination == selected,
                onClick = {
                    haptics.click()
                    onSelect(destination)
                },
                icon = { Icon(destination.icon, contentDescription = stringResource(destination.label)) },
                label = { Text(stringResource(destination.label)) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                    unselectedIconColor = OneUi.OnSurfaceDim,
                    unselectedTextColor = OneUi.OnSurfaceDim,
                ),
            )
        }
    }
}

@Composable
private fun Rail(destinations: List<Destination>, selected: Destination, onSelect: (Destination) -> Unit) {
    val haptics = rememberHaptics()
    NavigationRail(containerColor = OneUi.Black, contentColor = OneUi.OnSurface, modifier = Modifier.width(88.dp)) {
        Box(Modifier.padding(top = 12.dp))
        destinations.forEach { destination ->
            NavigationRailItem(
                selected = destination == selected,
                onClick = {
                    haptics.click()
                    onSelect(destination)
                },
                icon = { Icon(destination.icon, contentDescription = stringResource(destination.label)) },
                label = { Text(stringResource(if (destination == Destination.HOME && destinations.size == 3) Res.string.nav_dashboard else destination.label)) },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                    unselectedIconColor = OneUi.OnSurfaceDim,
                    unselectedTextColor = OneUi.OnSurfaceDim,
                ),
            )
        }
    }
}
