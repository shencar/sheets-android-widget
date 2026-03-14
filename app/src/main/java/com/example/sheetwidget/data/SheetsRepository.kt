package com.example.sheetwidget.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.drive.Drive
import com.google.api.services.drive.DriveScopes
import com.google.api.services.sheets.v4.Sheets
import com.google.api.services.sheets.v4.SheetsScopes
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SheetsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: SheetDataDao,
    private val dataStoreManager: DataStoreManager
) {
    private fun buildSheetsService(accountName: String): Sheets {
        val credential = GoogleAccountCredential.usingOAuth2(
            context,
            listOf(SheetsScopes.SPREADSHEETS_READONLY)
        ).apply {
            selectedAccountName = accountName
        }

        return Sheets.Builder(
            NetHttpTransport(),
            GsonFactory.getDefaultInstance(),
            credential
        )
            .setApplicationName("SheetWidget")
            .build()
    }

    private fun buildDriveService(accountName: String): Drive {
        val credential = GoogleAccountCredential.usingOAuth2(
            context,
            listOf(DriveScopes.DRIVE_METADATA_READONLY)
        ).apply {
            selectedAccountName = accountName
        }

        return Drive.Builder(
            NetHttpTransport(),
            GsonFactory.getDefaultInstance(),
            credential
        )
            .setApplicationName("SheetWidget")
            .build()
    }

    data class SpreadsheetInfo(val id: String, val name: String)
    data class TabInfo(val sheetId: Int, val title: String)
    data class ChartInfo(val chartId: Int, val title: String, val chartType: String, val sourceSheetId: Int?)

    /** List the user's Google Sheets from Drive. */
    suspend fun listSpreadsheets(accountName: String): List<SpreadsheetInfo> = withContext(Dispatchers.IO) {
        val service = buildDriveService(accountName)
        val result = mutableListOf<SpreadsheetInfo>()
        var pageToken: String? = null

        do {
            val request = service.files().list()
                .setQ("mimeType='application/vnd.google-apps.spreadsheet' and trashed=false")
                .setFields("nextPageToken, files(id, name)")
                .setOrderBy("viewedByMeTime desc")
                .setPageSize(50)
            if (pageToken != null) request.pageToken = pageToken

            val response = request.execute()
            response.files?.forEach { file ->
                result.add(SpreadsheetInfo(id = file.id, name = file.name))
            }
            pageToken = response.nextPageToken
        } while (pageToken != null && result.size < 100)

        result
    }

    /** List tabs (sheets) within a spreadsheet. */
    suspend fun listTabs(spreadsheetId: String, accountName: String): List<TabInfo> = withContext(Dispatchers.IO) {
        val service = buildSheetsService(accountName)
        val spreadsheet = service.spreadsheets().get(spreadsheetId)
            .setFields("sheets.properties(sheetId,title,sheetType)")
            .execute()

        spreadsheet.sheets
            ?.filter { it.properties.sheetType == "GRID" }
            ?.map { TabInfo(sheetId = it.properties.sheetId, title = it.properties.title) }
            ?: emptyList()
    }

    /**
     * Fetch data from Google Sheets API.
     * When tabName is null, resolves the sheet name from gid or uses the first sheet.
     */
    suspend fun fetchFromApi(
        spreadsheetId: String,
        tabName: String?,
        accountName: String,
        gid: Int? = null,
        dataRange: String? = null
    ): SheetData = withContext(Dispatchers.IO) {
        val service = buildSheetsService(accountName)
        val sheetTitle = tabName ?: resolveSheetName(service, spreadsheetId, gid)
        
        // Quote the sheet name to handle spaces and special characters in A1 notation
        val quotedSheet = "'${sheetTitle.replace("'", "''")}'"
        val range = if (dataRange != null) "$quotedSheet!$dataRange" else quotedSheet

        Log.w("SheetsRepository", "Fetching values for range: $range")
        val response = service.spreadsheets().values()
            .get(spreadsheetId, range)
            .execute()

        val values = response.getValues() ?: emptyList()
        if (values.isEmpty()) {
            return@withContext SheetData(
                headers = emptyList(),
                rows = emptyList(),
                lastUpdated = Instant.now()
            )
        }

        val headers = values.first().map { it.toString() }
        val rows = values.drop(1).map { row ->
            // Pad short rows to match header count
            val cells = row.map { it.toString() }
            if (cells.size < headers.size) {
                cells + List(headers.size - cells.size) { "" }
            } else {
                cells
            }
        }

        SheetData(
            headers = headers,
            rows = rows,
            lastUpdated = Instant.now()
        )
    }

    /** Resolve the sheet tab name from gid or default to the first sheet. */
    private fun resolveSheetName(service: Sheets, spreadsheetId: String, gid: Int?): String {
        val spreadsheet = service.spreadsheets().get(spreadsheetId)
            .setFields("sheets.properties(sheetId,title,sheetType)")
            .execute()
        val sheets = spreadsheet.sheets ?: return "Sheet1"
        
        if (gid != null) {
            val match = sheets.find { it.properties.sheetId == gid }
            if (match != null) {
                // If it's a GRID sheet, we can fetch values. If it's an OBJECT (Chart) sheet, 
                // we should fall back to a grid sheet because Chart sheets have no data grid.
                if (match.properties.sheetType == "GRID") {
                    return match.properties.title
                } else {
                    Log.w("SheetsRepository", "GID $gid is a ${match.properties.sheetType} sheet. Falling back to first GRID sheet.")
                }
            }
        }
        
        // Find the first grid sheet, or fall back to the first sheet if none found
        return sheets.find { it.properties.sheetType == "GRID" }?.properties?.title 
            ?: sheets.firstOrNull()?.properties?.title 
            ?: "Sheet1"
    }

    /** List embedded charts on a specific tab of a spreadsheet. */
    suspend fun listCharts(spreadsheetId: String, sheetGid: Int, accountName: String): List<ChartInfo> = withContext(Dispatchers.IO) {
        val service = buildSheetsService(accountName)
        val spreadsheet = service.spreadsheets().get(spreadsheetId)
            .setFields("sheets(properties(sheetId,title),charts(chartId,position(sheetId),spec(title,basicChart(chartType,domains(domain(sourceRange(sources(sheetId))))),pieChart(domain(sourceRange(sources(sheetId)))))))")
            .execute()

        // Build a map from sheetId -> title
        val sheetIdToTitle = mutableMapOf<Int, String>()
        spreadsheet.sheets?.forEach { sheet ->
            sheetIdToTitle[sheet.properties.sheetId] = sheet.properties.title
        }

        val charts = mutableListOf<ChartInfo>()
        spreadsheet.sheets?.forEach { sheet ->
            sheet.charts?.forEach { chart ->
                // Include charts that are positioned on the selected tab
                val positionSheetId = chart.position?.sheetId ?: sheet.properties.sheetId
                if (positionSheetId == sheetGid) {
                    val title = chart.spec?.title ?: "Chart ${chart.chartId}"
                    val type: String
                    val sourceSheetId: Int?
                    when {
                        chart.spec?.pieChart != null -> {
                            type = "PIE"
                            sourceSheetId = chart.spec.pieChart.domain
                                ?.sourceRange?.sources?.firstOrNull()?.sheetId
                        }
                        chart.spec?.basicChart != null -> {
                            type = chart.spec.basicChart.chartType ?: "UNKNOWN"
                            sourceSheetId = chart.spec.basicChart.domains
                                ?.firstOrNull()?.domain?.sourceRange?.sources?.firstOrNull()?.sheetId
                        }
                        else -> {
                            type = "UNKNOWN"
                            sourceSheetId = null
                        }
                    }
                    Log.w("SheetsRepository", "Chart '${title}': type=$type, sourceSheetId=$sourceSheetId (${sourceSheetId?.let { sheetIdToTitle[it] }})")
                    charts.add(ChartInfo(chartId = chart.chartId, title = title, chartType = type, sourceSheetId = sourceSheetId))
                }
            }
        }
        charts
    }

    /** Fetch from API and cache to Room for the given widget. */
    suspend fun syncWidget(widgetId: Int): Result<SheetData> = runCatching {
        val config = dataStoreManager.getWidgetConfig(widgetId)
            ?: throw IllegalStateException("Widget $widgetId not configured")
        val accountName = dataStoreManager.getAccountName()
            ?: throw IllegalStateException("No Google account signed in")

        var data = fetchFromApi(config.spreadsheetId, config.tabName, accountName, config.gid, config.dataRange)
        
        // If tabName returned 0 rows, it may be a chart-only sheet — fall back to the first GRID sheet
        if (data.rows.isEmpty() && config.tabName != null) {
            Log.w("SheetsRepository", "Tab '${config.tabName}' returned 0 rows, falling back to first GRID sheet")
            data = fetchFromApi(config.spreadsheetId, null, accountName, null, config.dataRange)
        }
        
        val entity = SheetDataConverter.toEntity(widgetId, config.spreadsheetId, config.tabName ?: "", data)
        dao.upsert(entity)
        data
    }

    /** Get cached data for a widget (for offline rendering). */
    suspend fun getCached(widgetId: Int): SheetData? {
        return dao.getByWidgetId(widgetId)?.let { SheetDataConverter.toDomain(it) }
    }

    /** Get all cached widget data. */
    suspend fun getAllCached(): Map<Int, SheetData> {
        return dao.getAll().associate { it.widgetId to SheetDataConverter.toDomain(it) }
    }

    /** Delete cached data when a widget is removed. */
    suspend fun deleteWidget(widgetId: Int) {
        dao.deleteByWidgetId(widgetId)
    }

    /** Fetch chart image from Google Apps Script web app. */
    suspend fun fetchChartImage(
        appsScriptUrl: String,
        spreadsheetId: String,
        tabName: String,
        chartIndex: Int
    ): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val targetUrl = "$appsScriptUrl?spreadsheetId=$spreadsheetId&tabName=$tabName&chartIndex=$chartIndex"
            Log.w("SheetsRepository", "Fetching chart image from Apps Script: $targetUrl")

            // Manually follow redirects — Google Apps Script does 302 chains
            // that HttpURLConnection.instanceFollowRedirects can't handle (cross-domain)
            var currentUrl = targetUrl
            var body: String? = null
            for (i in 0 until 5) {
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 30_000
                    readTimeout = 30_000
                    requestMethod = "GET"
                }
                val code = conn.responseCode
                Log.w("SheetsRepository", "Redirect hop $i: HTTP $code -> ${conn.getHeaderField("Location")?.take(80) ?: "(no location)"}")
                if (code in 301..303 || code == 307 || code == 308) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location == null) {
                        Log.w("SheetsRepository", "Redirect with no Location header")
                        return@withContext null
                    }
                    currentUrl = location
                    continue
                }
                if (code != 200) {
                    Log.w("SheetsRepository", "Apps Script returned HTTP $code")
                    conn.disconnect()
                    return@withContext null
                }
                body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                break
            }

            if (body == null) {
                Log.w("SheetsRepository", "Too many redirects from Apps Script")
                return@withContext null
            }

            val json = try {
                org.json.JSONObject(body)
            } catch (e: org.json.JSONException) {
                Log.w("SheetsRepository", "Response is not JSON, first 300 chars: ${body.take(300)}")
                return@withContext null
            }
            if (!json.optBoolean("success", false)) {
                Log.w("SheetsRepository", "Apps Script error: ${json.optString("error", "unknown")}")
                return@withContext null
            }

            val base64 = json.getString("base64")
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Exception) {
            Log.e("SheetsRepository", "Failed to fetch chart image", e)
            null
        }
    }

    /** Save a chart bitmap to internal storage for widget rendering. */
    fun saveChartImage(widgetId: Int, bitmap: Bitmap) {
        val file = chartImageFile(widgetId)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Load a cached chart image from internal storage. */
    fun loadChartImage(widgetId: Int): Bitmap? {
        val file = chartImageFile(widgetId)
        if (!file.exists()) return null
        return BitmapFactory.decodeFile(file.absolutePath)
    }

    private fun chartImageFile(widgetId: Int): File {
        val dir = File(context.filesDir, "chart_images")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "widget_${widgetId}.png")
    }
}
