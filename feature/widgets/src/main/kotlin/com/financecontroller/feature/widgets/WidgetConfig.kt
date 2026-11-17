package com.financecontroller.feature.widgets

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.financecontroller.core.designsystem.FinanceTheme
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.OneUiCard
import com.financecontroller.core.designsystem.PillButton
import com.financecontroller.core.designsystem.SelectableChip
import com.financecontroller.core.designsystem.VSpace
import com.financecontroller.core.domain.model.AppSettings
import com.financecontroller.core.domain.model.WidgetTheme
import com.financecontroller.feature.transactions.title
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import com.financecontroller.core.designsystem.R as Res

/** Background theme and opacity chosen for one widget instance. */
data class WidgetStyle(val theme: WidgetTheme, val opacityPercent: Int)

/**
 * Per-widget appearance. A widget that was never configured follows the app-wide defaults kept
 * in [AppSettings], so widgets placed before this existed keep their look.
 */
object WidgetStyleStore {
    private const val PREFS = "widget_style"

    fun read(context: Context, appWidgetId: Int, fallback: AppSettings): WidgetStyle {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val theme = prefs.getString("theme_$appWidgetId", null)?.let { name -> WidgetTheme.entries.firstOrNull { it.name == name } }
            ?: fallback.widgetTheme
        val opacity = prefs.getInt("opacity_$appWidgetId", fallback.widgetOpacityPercent).coerceIn(MIN_OPACITY, 100)
        return WidgetStyle(theme, opacity)
    }

    fun write(context: Context, appWidgetId: Int, style: WidgetStyle) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("theme_$appWidgetId", style.theme.name)
            .putInt("opacity_$appWidgetId", style.opacityPercent.coerceIn(MIN_OPACITY, 100))
            .apply()
    }

    fun remove(context: Context, appWidgetIds: IntArray) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        appWidgetIds.forEach { id -> editor.remove("theme_$id").remove("opacity_$id") }
        editor.apply()
    }

    const val MIN_OPACITY = 20
}

/**
 * Settings of one widget, opened from the widget itself (long press › Settings on Android 12+,
 * or right after placing it on older versions).
 */
class WidgetConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val appWidgetId = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        // Leaving without saving keeps the widget with its current (or default) style.
        setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))

        // Reading the in-memory settings flow is instant, so the first frame already shows the current style.
        val defaults = runCatching { runBlocking { widgetEntryPoint(this@WidgetConfigActivity).settings().settings.first() } }
            .getOrDefault(AppSettings())
        val initial = WidgetStyleStore.read(this, appWidgetId, defaults)

        setContent {
            FinanceTheme {
                var theme by remember { mutableStateOf(initial.theme) }
                var opacity by remember { mutableFloatStateOf(initial.opacityPercent.toFloat()) }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    OneUiCard(
                        modifier = Modifier
                            .navigationBarsPadding()
                            .padding(8.dp)
                            .widthIn(max = 480.dp)
                            .fillMaxWidth()
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                        color = OneUi.Background,
                        contentPadding = PaddingValues(16.dp),
                    ) {
                        Column {
                            Text(stringResource(Res.string.widget_settings), style = MaterialTheme.typography.titleLarge)
                            VSpace(12.dp)
                            Preview(WidgetStyle(theme, opacity.toInt()))
                            VSpace(12.dp)
                            Text(stringResource(Res.string.widget_background), style = MaterialTheme.typography.labelMedium, color = OneUi.OnSurfaceDim)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                WidgetTheme.entries.forEach { option ->
                                    SelectableChip(option.title(), option == theme, { theme = option })
                                }
                            }
                            VSpace(8.dp)
                            Text(stringResource(Res.string.widget_opacity, opacity.toInt()), style = MaterialTheme.typography.labelMedium, color = OneUi.OnSurfaceDim)
                            Slider(
                                value = opacity,
                                onValueChange = { opacity = ((it / 5f).toInt() * 5f).coerceAtLeast(WidgetStyleStore.MIN_OPACITY.toFloat()) },
                                valueRange = WidgetStyleStore.MIN_OPACITY.toFloat()..100f,
                                colors = SliderDefaults.colors(thumbColor = OneUi.Accent, activeTrackColor = OneUi.Accent),
                            )
                            VSpace(8.dp)
                            PillButton(
                                stringResource(Res.string.action_save),
                                {
                                    WidgetStyleStore.write(this@WidgetConfigActivity, appWidgetId, WidgetStyle(theme, opacity.toInt()))
                                    lifecycleScope.launch {
                                        WidgetUpdater.refreshAll(applicationContext)
                                        finish()
                                    }
                                },
                                Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun Preview(style: WidgetStyle) {
    val alpha = style.opacityPercent / 100f
    val dark = when (style.theme) {
        WidgetTheme.DARK -> true
        WidgetTheme.LIGHT -> false
        WidgetTheme.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
    }
    val background = if (dark) Color.Black else Color.White
    val text = if (dark) Color(0xFFF2F3F5) else Color(0xFF14161A)
    // A checkered backdrop stands in for the wallpaper so the opacity is visible.
    Box(
        Modifier
            .fillMaxWidth()
            .height(96.dp)
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF3A5BA0), Color(0xFFB0507A))), RoundedCornerShape(16.dp))
            .padding(12.dp),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(background.copy(alpha = alpha), RoundedCornerShape(20.dp))
                .border(1.dp, Color(0x332C2F36), RoundedCornerShape(20.dp))
                .padding(12.dp),
        ) {
            Text(stringResource(Res.string.tile_label), color = text.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
            Text("1 886", color = text, style = MaterialTheme.typography.titleLarge)
        }
    }
}
