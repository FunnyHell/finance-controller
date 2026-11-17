package com.financecontroller.core.data.repository

import android.content.Context
import com.financecontroller.core.domain.model.AppSettings
import com.financecontroller.core.domain.model.WidgetTheme
import com.financecontroller.core.domain.repository.SettingsRepository
import com.financecontroller.core.domain.util.DataChangeBus
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    @ApplicationContext context: Context,
    private val bus: DataChangeBus,
) : SettingsRepository {

    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val state = MutableStateFlow(
        AppSettings(
            safetyBufferMinor = prefs.getLong(KEY_BUFFER, 0),
            currencySymbol = prefs.getString(KEY_CURRENCY, null) ?: "₽",
            defaultAccountId = prefs.getString(KEY_ACCOUNT, null),
            defaultIncomeAccountId = prefs.getString(KEY_INCOME_ACCOUNT, null),
            widgetTheme = prefs.getString(KEY_WIDGET_THEME, null)?.let { name -> WidgetTheme.entries.firstOrNull { it.name == name } }
                ?: WidgetTheme.DARK,
            widgetOpacityPercent = prefs.getInt(KEY_WIDGET_OPACITY, 100).coerceIn(20, 100),
        ),
    )

    override val settings: Flow<AppSettings> = state

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        state.update(transform)
        val value = state.value
        prefs.edit()
            .putLong(KEY_BUFFER, value.safetyBufferMinor)
            .putString(KEY_CURRENCY, value.currencySymbol)
            .putString(KEY_ACCOUNT, value.defaultAccountId)
            .putString(KEY_INCOME_ACCOUNT, value.defaultIncomeAccountId)
            .putString(KEY_WIDGET_THEME, value.widgetTheme.name)
            .putInt(KEY_WIDGET_OPACITY, value.widgetOpacityPercent.coerceIn(20, 100))
            .apply()
        bus.notifyChanged()
    }

    private companion object {
        const val KEY_BUFFER = "safety_buffer_minor"
        const val KEY_CURRENCY = "currency_symbol"
        const val KEY_ACCOUNT = "default_account_id"
        const val KEY_INCOME_ACCOUNT = "default_income_account_id"
        const val KEY_WIDGET_THEME = "widget_theme"
        const val KEY_WIDGET_OPACITY = "widget_opacity_percent"
    }
}
