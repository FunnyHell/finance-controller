package com.financecontroller

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.SelectableChip
import com.financecontroller.core.designsystem.rememberHaptics
import com.financecontroller.core.domain.model.TransactionSource
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.feature.planning.AuditPane
import com.financecontroller.feature.planning.CalendarPane
import com.financecontroller.feature.planning.CommitmentsPane
import com.financecontroller.feature.planning.DebtPlannerPane
import com.financecontroller.feature.planning.HomeScreen
import com.financecontroller.feature.planning.MoreScreen
import com.financecontroller.feature.planning.PlanScreen
import com.financecontroller.feature.sankey.SankeyScreen
import com.financecontroller.feature.transactions.LedgerFilter
import com.financecontroller.feature.transactions.LedgerScreen
import com.financecontroller.feature.transactions.QuickEntryContent

private enum class Destination(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Filled.Home),
    FLOW("Flow", Icons.Filled.Share),
    PLAN("Plan", Icons.Filled.DateRange),
    MORE("More", Icons.Filled.Settings),
}

private enum class DetailTab(val label: String) {
    FLOW("Money flow"), DEBT("Debt planner"), COMMITMENTS("Bills & income"), AUDIT("Audit")
}

/**
 * Adaptive root. Compact windows (Galaxy A52) get a bottom bar and single-pane screens;
 * wider windows switch to a navigation rail, and expanded ones (Tab S6 Lite in landscape)
 * show the calendar master pane next to the analytics detail pane.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppShell(widthClass: WindowWidthSizeClass, ledgerFilter: LedgerFilter?, onCloseLedger: () -> Unit) {
    var destinationName by rememberSaveable { mutableStateOf(Destination.HOME.name) }
    var quickEntryType by rememberSaveable { mutableStateOf<String?>(null) }
    val destination = Destination.valueOf(destinationName)
    val expanded = widthClass == WindowWidthSizeClass.Expanded
    val compact = widthClass == WindowWidthSizeClass.Compact
    val openQuickEntry: (TransactionType) -> Unit = { quickEntryType = it.name }

    Box(Modifier.fillMaxSize().background(OneUi.Black)) {
        if (ledgerFilter != null) {
            BackHandler(onBack = onCloseLedger)
            LedgerScreen(modifier = Modifier.systemBarsPadding(), initialFilter = ledgerFilter, onClose = onCloseLedger)
        } else if (compact) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    SinglePane(destination, openQuickEntry)
                }
                BottomBar(destination) { destinationName = it.name }
            }
        } else {
            Row(Modifier.fillMaxSize().systemBarsPadding()) {
                Rail(
                    destinations = if (expanded) listOf(Destination.HOME, Destination.PLAN, Destination.MORE) else Destination.entries,
                    selected = if (expanded && destination == Destination.FLOW) Destination.HOME else destination,
                    onSelect = { destinationName = it.name },
                )
                Box(Modifier.fillMaxHeight().weight(1f)) {
                    if (expanded && (destination == Destination.HOME || destination == Destination.FLOW)) {
                        MasterDetail(openQuickEntry)
                    } else {
                        SinglePane(destination, openQuickEntry)
                    }
                }
            }
        }
    }

    quickEntryType?.let { typeName ->
        ModalBottomSheet(
            onDismissRequest = { quickEntryType = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = OneUi.Background,
            contentColor = OneUi.OnSurface,
        ) {
            QuickEntryContent(
                initialType = TransactionType.valueOf(typeName),
                source = TransactionSource.MANUAL,
                onSaved = { quickEntryType = null },
                modifier = Modifier.navigationBarsPadding().padding(bottom = 8.dp),
            )
        }
    }
}

@Composable
private fun SinglePane(destination: Destination, onQuickEntry: (TransactionType) -> Unit) {
    when (destination) {
        Destination.HOME -> HomeScreen(onQuickEntry = onQuickEntry)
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
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp),
            ) {
                DetailTab.entries.forEach { entry ->
                    SelectableChip(entry.label, entry == tab, { tabName = entry.name })
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when (tab) {
                    DetailTab.FLOW -> SankeyScreen()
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
                icon = { Icon(destination.icon, contentDescription = destination.label) },
                label = { Text(destination.label) },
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
                icon = { Icon(destination.icon, contentDescription = destination.label) },
                label = { Text(if (destination == Destination.HOME && destinations.size == 3) "Dashboard" else destination.label) },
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
