package com.example.sheetwidget.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "sheet_widget_prefs")

data class WidgetConfig(
    val spreadsheetId: String,
    val tabName: String?,
    val chartType: String = "auto", // auto, line, pie, bar
    val gid: Int? = null,
    val chartIndex: Int? = null, // index of embedded chart on the tab (for Apps Script image fetch)
    val chartTabName: String? = null, // tab where the chart is positioned (may differ from data tab)
    val displayMode: String = "chart", // "chart" or "table"
    val dataRange: String? = null // A1 notation range, e.g. "A1:D10"; null = entire sheet
)

@Singleton
class DataStoreManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val gson = Gson()

    companion object {
        private val KEY_ACCOUNT_NAME = stringPreferencesKey("account_name")
        private val KEY_APPS_SCRIPT_URL = stringPreferencesKey("apps_script_url")
        private fun widgetConfigKey(widgetId: Int) = stringPreferencesKey("widget_config_$widgetId")
    }

    // --- Account ---

    val accountNameFlow: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[KEY_ACCOUNT_NAME]
    }

    suspend fun getAccountName(): String? {
        return context.dataStore.data.first()[KEY_ACCOUNT_NAME]
    }

    suspend fun setAccountName(name: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_ACCOUNT_NAME] = name
        }
    }

    suspend fun clearAccount() {
        context.dataStore.edit { prefs ->
            prefs.remove(KEY_ACCOUNT_NAME)
        }
    }

    // --- Apps Script URL ---

    val appsScriptUrlFlow: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[KEY_APPS_SCRIPT_URL]
    }

    suspend fun getAppsScriptUrl(): String? {
        return context.dataStore.data.first()[KEY_APPS_SCRIPT_URL]
    }

    suspend fun setAppsScriptUrl(url: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_APPS_SCRIPT_URL] = url
        }
    }

    // --- Widget Config ---

    suspend fun getWidgetConfig(widgetId: Int): WidgetConfig? {
        val json = context.dataStore.data.first()[widgetConfigKey(widgetId)] ?: return null
        return gson.fromJson(json, WidgetConfig::class.java)
    }

    suspend fun setWidgetConfig(widgetId: Int, config: WidgetConfig) {
        context.dataStore.edit { prefs ->
            prefs[widgetConfigKey(widgetId)] = gson.toJson(config)
        }
    }

    suspend fun removeWidgetConfig(widgetId: Int) {
        context.dataStore.edit { prefs ->
            prefs.remove(widgetConfigKey(widgetId))
        }
    }

    /** Extract spreadsheet ID from a full URL or return as-is if already an ID. */
    fun extractSpreadsheetId(input: String): String {
        val trimmed = input.trim()
        // Match: https://docs.google.com/spreadsheets/d/SPREADSHEET_ID/...
        val regex = Regex("spreadsheets/d/([a-zA-Z0-9_-]+)")
        val match = regex.find(trimmed)
        return match?.groupValues?.get(1) ?: trimmed
    }

    /** Extract gid (sheet tab ID) from a Google Sheets URL, if present. */
    fun extractGid(input: String): Int? {
        val regex = Regex("[?&#]gid=(\\d+)")
        val match = regex.find(input.trim())
        return match?.groupValues?.get(1)?.toIntOrNull()
    }
}
