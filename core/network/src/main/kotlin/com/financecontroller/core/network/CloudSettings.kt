package com.financecontroller.core.network

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Адрес облачного сервера синхронизации. Это не секрет: данные на сервере зашифрованы ключом сопряжения. */
@Singleton
class CloudSettings @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("cloud_sync", Context.MODE_PRIVATE)

    fun url(): String? = prefs.getString(URL, null)

    fun setUrl(url: String?) {
        prefs.edit().apply { if (url == null) remove(URL) else putString(URL, url) }.apply()
    }

    private companion object {
        const val URL = "server_url"
    }
}
