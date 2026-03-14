package com.example.sheetwidget.ui

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.lifecycleScope
import com.example.sheetwidget.data.DataStoreManager
import com.example.sheetwidget.data.SheetsRepository
import com.example.sheetwidget.data.WidgetConfig
import com.example.sheetwidget.widget.PortfolioWidget
import com.example.sheetwidget.worker.SyncWorker
import com.google.api.client.googleapis.extensions.android.gms.auth.UserRecoverableAuthIOException
import com.google.api.client.googleapis.json.GoogleJsonResponseException
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class WidgetConfigActivity : ComponentActivity() {

    @Inject lateinit var dataStoreManager: DataStoreManager
    @Inject lateinit var sheetsRepository: SheetsRepository

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setResult(RESULT_CANCELED)

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                ConfigFlow(
                    dataStoreManager = dataStoreManager,
                    sheetsRepository = sheetsRepository,
                    onSave = { config -> saveConfig(config) },
                    onCancel = { finish() }
                )
            }
        }
    }

    private fun saveConfig(config: WidgetConfig) {
        lifecycleScope.launch {
            val accountName = dataStoreManager.getAccountName()
            if (accountName == null) {
                Toast.makeText(
                    this@WidgetConfigActivity,
                    "Please sign in first via the Sheet Widget app",
                    Toast.LENGTH_LONG
                ).show()
                return@launch
            }

            dataStoreManager.setWidgetConfig(appWidgetId, config)

            // Inline sync: fetch data now so the widget renders immediately
            try {
                sheetsRepository.syncWidget(appWidgetId)
            } catch (e: Exception) {
                android.util.Log.e("WidgetConfig", "Initial sync failed, will retry", e)
            }

            // Enqueue periodic sync for future updates
            SyncWorker.enqueueSingleSync(this@WidgetConfigActivity)
            PortfolioWidget().updateAll(this@WidgetConfigActivity)

            val resultValue = Intent().putExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                appWidgetId
            )
            setResult(RESULT_OK, resultValue)
            finish()
        }
    }
}

// ── Config flow: Pick Spreadsheet → Pick Tab → Chart Type → Save ──

private enum class ConfigStep { PICK_SHEET, PICK_TAB, PICK_CHART, CHART_TYPE }

private fun mapGoogleChartType(apiType: String): String = when (apiType.uppercase()) {
    "PIE" -> "pie"
    "BAR", "COLUMN" -> "bar"
    "LINE", "AREA", "STEPPED_AREA" -> "line"
    else -> "auto"
}

@Composable
private fun ConfigFlow(
    dataStoreManager: DataStoreManager,
    sheetsRepository: SheetsRepository,
    onSave: (WidgetConfig) -> Unit,
    onCancel: () -> Unit
) {
    var step by remember { mutableStateOf(ConfigStep.PICK_SHEET) }

    // Selections
    var selectedSheet by remember { mutableStateOf<SheetsRepository.SpreadsheetInfo?>(null) }
    var selectedTab by remember { mutableStateOf<SheetsRepository.TabInfo?>(null) }
    var allTabs by remember { mutableStateOf<List<SheetsRepository.TabInfo>>(emptyList()) }
    var selectedChartType by remember { mutableStateOf("auto") }

    val accountName by dataStoreManager.accountNameFlow.collectAsState(initial = null)

    if (accountName == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Please sign in first via the Sheet Widget app",
                color = MaterialTheme.colorScheme.onBackground)
        }
        return
    }

    when (step) {
        ConfigStep.PICK_SHEET -> SpreadsheetPicker(
            sheetsRepository = sheetsRepository,
            accountName = accountName!!,
            onSelect = { sheet ->
                selectedSheet = sheet
                step = ConfigStep.PICK_TAB
            },
            onCancel = onCancel
        )

        ConfigStep.PICK_TAB -> TabPicker(
            sheetsRepository = sheetsRepository,
            accountName = accountName!!,
            spreadsheet = selectedSheet!!,
            onSelect = { tab, tabs ->
                selectedTab = tab
                allTabs = tabs
                step = ConfigStep.PICK_CHART
            },
            onBack = { step = ConfigStep.PICK_SHEET }
        )

        ConfigStep.PICK_CHART -> EmbeddedChartPicker(
            sheetsRepository = sheetsRepository,
            accountName = accountName!!,
            spreadsheet = selectedSheet!!,
            tab = selectedTab!!,
            onSelectChart = { chart, chartIndex ->
                // Use the chart's source data tab if available, otherwise fall back to selected tab
                val dataTab = if (chart.sourceSheetId != null) {
                    allTabs.find { it.sheetId == chart.sourceSheetId } ?: selectedTab!!
                } else {
                    selectedTab!!
                }
                onSave(
                    WidgetConfig(
                        spreadsheetId = selectedSheet!!.id,
                        tabName = dataTab.title,
                        chartType = mapGoogleChartType(chart.chartType),
                        gid = dataTab.sheetId,
                        chartIndex = chartIndex,
                        chartTabName = selectedTab!!.title
                    )
                )
            },
            onUseRawData = { step = ConfigStep.CHART_TYPE },
            onBack = { step = ConfigStep.PICK_TAB }
        )

        ConfigStep.CHART_TYPE -> ChartTypePicker(
            spreadsheetName = selectedSheet!!.name,
            tabName = selectedTab!!.title,
            selectedChartType = selectedChartType,
            onChartTypeChange = { selectedChartType = it },
            onSave = {
                onSave(
                    WidgetConfig(
                        spreadsheetId = selectedSheet!!.id,
                        tabName = selectedTab!!.title,
                        chartType = selectedChartType,
                        gid = selectedTab!!.sheetId
                    )
                )
            },
            onBack = { step = ConfigStep.PICK_CHART }
        )
    }
}

// ── Step 1: Pick a spreadsheet ──

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpreadsheetPicker(
    sheetsRepository: SheetsRepository,
    accountName: String,
    onSelect: (SheetsRepository.SpreadsheetInfo) -> Unit,
    onCancel: () -> Unit
) {
    var sheets by remember { mutableStateOf<List<SheetsRepository.SpreadsheetInfo>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    // Launcher for Google consent screen when new scope needs approval
    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            retryTrigger++
        } else {
            error = "Permission denied. The app needs access to browse your Google Drive files."
        }
    }

    LaunchedEffect(accountName, retryTrigger) {
        isLoading = true
        error = null
        try {
            sheets = sheetsRepository.listSpreadsheets(accountName)
        } catch (e: UserRecoverableAuthIOException) {
            consentLauncher.launch(e.intent)
            return@LaunchedEffect
        } catch (e: GoogleJsonResponseException) {
            android.util.Log.e("WidgetConfig", "API error loading spreadsheets", e)
            error = if (e.statusCode == 403) {
                "Google Drive API is not enabled.\nGo to Google Cloud Console → APIs & Services → Library → search \"Google Drive API\" → Enable it."
            } else {
                "API error ${e.statusCode}: ${e.statusMessage}"
            }
        } catch (e: Exception) {
            android.util.Log.e("WidgetConfig", "Error loading spreadsheets", e)
            error = e.message ?: "Failed to load spreadsheets"
        }
        isLoading = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Select Spreadsheet") },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Cancel")
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.Center
        ) {
            when {
                isLoading -> CircularProgressIndicator()
                error != null -> Text(error!!, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(24.dp))
                sheets.isEmpty() -> Text("No spreadsheets found",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp))
                else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(sheets) { sheet ->
                        ListItem(
                            headlineContent = {
                                Text(sheet.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            leadingContent = {
                                Icon(Icons.Default.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary)
                            },
                            modifier = Modifier.clickable { onSelect(sheet) }
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

// ── Step 2: Pick a tab ──

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TabPicker(
    sheetsRepository: SheetsRepository,
    accountName: String,
    spreadsheet: SheetsRepository.SpreadsheetInfo,
    onSelect: (SheetsRepository.TabInfo, List<SheetsRepository.TabInfo>) -> Unit,
    onBack: () -> Unit
) {
    var tabs by remember { mutableStateOf<List<SheetsRepository.TabInfo>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            retryTrigger++
        } else {
            error = "Permission denied."
        }
    }

    LaunchedEffect(spreadsheet.id, retryTrigger) {
        isLoading = true
        error = null
        try {
            tabs = sheetsRepository.listTabs(spreadsheet.id, accountName)
            if (tabs.size == 1) {
                onSelect(tabs.first(), tabs)
                return@LaunchedEffect
            }
        } catch (e: UserRecoverableAuthIOException) {
            consentLauncher.launch(e.intent)
            return@LaunchedEffect
        } catch (e: Exception) {
            error = e.message ?: "Failed to load tabs"
        }
        isLoading = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(spreadsheet.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.Center
        ) {
            when {
                isLoading -> CircularProgressIndicator()
                error != null -> Text(error!!, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(24.dp))
                tabs.isEmpty() -> Text("No data tabs found",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp))
                else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(tabs) { tab ->
                        ListItem(
                            headlineContent = {
                                Text(tab.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            leadingContent = {
                                Icon(Icons.Default.Tab,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary)
                            },
                            modifier = Modifier.clickable { onSelect(tab, tabs) }
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

// ── Step 3: Pick embedded chart or use raw data ──

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EmbeddedChartPicker(
    sheetsRepository: SheetsRepository,
    accountName: String,
    spreadsheet: SheetsRepository.SpreadsheetInfo,
    tab: SheetsRepository.TabInfo,
    onSelectChart: (SheetsRepository.ChartInfo, Int) -> Unit,
    onUseRawData: () -> Unit,
    onBack: () -> Unit
) {
    var charts by remember { mutableStateOf<List<SheetsRepository.ChartInfo>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(spreadsheet.id, tab.sheetId) {
        isLoading = true
        error = null
        try {
            charts = sheetsRepository.listCharts(spreadsheet.id, tab.sheetId, accountName)
            // If no embedded charts, skip straight to raw data chart type picker
            if (charts.isEmpty()) {
                onUseRawData()
                return@LaunchedEffect
            }
        } catch (e: Exception) {
            android.util.Log.e("WidgetConfig", "Error loading charts", e)
            // If chart listing fails, fall back to raw data mode
            onUseRawData()
            return@LaunchedEffect
        }
        isLoading = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Select Chart") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.Center
        ) {
            if (isLoading) {
                CircularProgressIndicator()
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(charts) { index, chart ->
                        ListItem(
                            headlineContent = {
                                Text(chart.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            },
                            supportingContent = {
                                Text(
                                    chart.chartType.lowercase().replaceFirstChar { it.uppercase() },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            leadingContent = {
                                Icon(Icons.Default.BarChart,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary)
                            },
                            modifier = Modifier.clickable { onSelectChart(chart, index) }
                        )
                        HorizontalDivider()
                    }
                    item {
                        ListItem(
                            headlineContent = {
                                Text("Use raw data instead",
                                    color = MaterialTheme.colorScheme.tertiary)
                            },
                            supportingContent = {
                                Text("Auto-generate chart from spreadsheet data",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            },
                            leadingContent = {
                                Icon(Icons.Default.TableChart,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary)
                            },
                            modifier = Modifier.clickable { onUseRawData() }
                        )
                    }
                }
            }
        }
    }
}

// ── Step 4: Chart type + confirm ──

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChartTypePicker(
    spreadsheetName: String,
    tabName: String,
    selectedChartType: String,
    onChartTypeChange: (String) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Configure Widget") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Summary of selection
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Spreadsheet", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(spreadsheetName, style = MaterialTheme.typography.bodyLarge)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Tab", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(tabName, style = MaterialTheme.typography.bodyLarge)
                }
            }

            // Chart type
            Text("Chart Type", style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)

            val chartOptions = listOf(
                "auto" to "Auto-detect",
                "line" to "Line",
                "bar" to "Bar",
                "pie" to "Pie"
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                chartOptions.forEach { (value, label) ->
                    FilterChip(
                        selected = selectedChartType == value,
                        onClick = { onChartTypeChange(value) },
                        label = { Text(label) }
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Button(
                onClick = onSave,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Save & Apply")
            }
        }
    }
}
