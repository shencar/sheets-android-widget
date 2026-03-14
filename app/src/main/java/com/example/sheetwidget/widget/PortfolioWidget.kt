package com.example.sheetwidget.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import android.appwidget.AppWidgetManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.components.Scaffold
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.itemsIndexed
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.*
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.sheetwidget.R
import com.example.sheetwidget.data.SheetData
import com.example.sheetwidget.data.SheetDataConverter
import com.example.sheetwidget.data.SheetDatabase
import com.example.sheetwidget.data.DataStoreManager
import com.example.sheetwidget.ui.MainActivity
import com.example.sheetwidget.ui.WidgetConfigActivity
import androidx.room.Room
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class PortfolioWidget : GlanceAppWidget() {

    companion object {
        private val SMALL = DpSize(110.dp, 110.dp)
        private val MEDIUM = DpSize(250.dp, 110.dp)
        private val LARGE = DpSize(250.dp, 250.dp)
    }

    override val sizeMode = SizeMode.Responsive(
        setOf(SMALL, MEDIUM, LARGE)
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val manager = GlanceAppWidgetManager(context)
        val appWidgetId = manager.getAppWidgetId(id)

        // Load data from Room (can't use Hilt in GlanceAppWidget, manual lookup)
        val db = Room.databaseBuilder(context, SheetDatabase::class.java, "sheet_widget.db").build()
        val entity = db.sheetDataDao().getByWidgetId(appWidgetId)
        val data = entity?.let { SheetDataConverter.toDomain(it) }
        db.close()

        // Load chart preference
        val dsManager = DataStoreManager(context)
        val config = dsManager.getWidgetConfig(appWidgetId)
        val chartType = config?.chartType ?: "auto"
        val displayMode = config?.displayMode ?: "chart"

        Log.w("PortfolioWidget", "Widget $appWidgetId: chartType=$chartType, displayMode=$displayMode, hasData=${data != null}, rows=${data?.rows?.size ?: 0}, headers=${data?.headers}")

        provideContent {
            val size = LocalSize.current
            WidgetContent(context, data, size, chartType, appWidgetId, displayMode)
        }
    }
}

@Composable
private fun WidgetContent(context: Context, data: SheetData?, size: DpSize, chartType: String, widgetId: Int, displayMode: String = "chart") {
    val widgetIdKey = ActionParameters.Key<Int>(AppWidgetManager.EXTRA_APPWIDGET_ID)
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(16.dp)
            .clickable(actionStartActivity<WidgetConfigActivity>(
                parameters = actionParametersOf(widgetIdKey to widgetId)
            ))
    ) {
        if (data == null || data.rows.isEmpty()) {
            EmptyState()
        } else if (displayMode == "table") {
            RawTableLayout(data)
        } else if (chartType != "auto") {
            // Explicit chart type: show chart-focused layout
            ChartFocusedLayout(context, data, size, chartType, widgetId)
        } else {
            when {
                size.width >= 250.dp && size.height >= 250.dp -> LargeLayout(context, data, chartType)
                size.width >= 250.dp -> MediumLayout(data)
                else -> SmallLayout(data)
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// CHART-FOCUSED: Full chart display when user selected an embedded chart
// ──────────────────────────────────────────────────────────────

@Composable
private fun ChartFocusedLayout(context: Context, data: SheetData, size: DpSize, chartType: String, widgetId: Int) {
    // Prefer the Apps Script image (exact Google Sheets chart) if available
    val appsScriptBitmap = loadChartImageFile(context, widgetId)
    val chartW = (size.width.value * 2).toInt().coerceAtLeast(200)
    val chartH = (size.height.value * 2).toInt().coerceAtLeast(200)
    val chartBitmap = appsScriptBitmap ?: ChartRenderer.renderAuto(context, data, chartW, chartH, chartType)

    Column(
        modifier = GlanceModifier.fillMaxSize().padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (chartBitmap != null) {
            Image(
                provider = ImageProvider(chartBitmap),
                contentDescription = "Chart",
                modifier = GlanceModifier.fillMaxWidth().defaultWeight()
            )
        } else {
            Box(
                modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Cannot render chart",
                    style = TextStyle(
                        color = ColorProvider(Color(0xFFB0B0B0)),
                        fontSize = 12.sp
                    )
                )
            }
        }
        Box(
            modifier = GlanceModifier
                .background(ColorProvider(Color(0xE6FFFFFF)))
                .cornerRadius(12.dp)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Updated " + formatTime(data.lastUpdated),
                style = TextStyle(
                    color = ColorProvider(Color(0xFF333333)),
                    fontSize = 10.sp
                )
            )
        }
    }
}

// ──────────────────────────────────────────────────────────────
// RAW TABLE: Display raw spreadsheet data in a table
// ──────────────────────────────────────────────────────────────

@Composable
private fun RawTableLayout(data: SheetData) {
    val maxCols = data.headers.size.coerceAtMost(6)

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(Color(0xFF1A1A2E)))
            .cornerRadius(16.dp)
            .padding(8.dp)
    ) {
        // Header row
        Row(modifier = GlanceModifier.fillMaxWidth().padding(bottom = 4.dp)) {
            for (i in 0 until maxCols) {
                Text(
                    text = data.headers[i],
                    style = TextStyle(
                        color = ColorProvider(Color.White),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight()
                )
            }
        }
        // Divider
        Box(
            modifier = GlanceModifier.fillMaxWidth().height(1.dp)
                .background(ColorProvider(Color(0xFF333355)))
        ) {}

        // Scrollable data rows via LazyColumn
        LazyColumn(
            modifier = GlanceModifier.fillMaxWidth().defaultWeight()
        ) {
            itemsIndexed(data.rows) { idx, row ->
                val rowBg = if (idx % 2 == 0) Color(0xFF1A1A2E) else Color(0xFF22223A)
                Row(
                    modifier = GlanceModifier.fillMaxWidth()
                        .background(ColorProvider(rowBg))
                        .padding(vertical = 2.dp)
                ) {
                    for (i in 0 until maxCols) {
                        Text(
                            text = row.getOrElse(i) { "" },
                            style = TextStyle(
                                color = ColorProvider(Color(0xFFD0D0D0)),
                                fontSize = 9.sp
                            ),
                            maxLines = 1,
                            modifier = GlanceModifier.defaultWeight()
                        )
                    }
                }
            }
        }

        // Timestamp
        Spacer(modifier = GlanceModifier.height(2.dp))
        Text(
            text = "Updated " + formatTime(data.lastUpdated),
            style = TextStyle(color = ColorProvider(Color(0xFF666666)), fontSize = 8.sp)
        )
    }
}

// ──────────────────────────────────────────────────────────────
// EMPTY STATE
// ──────────────────────────────────────────────────────────────

@Composable
private fun EmptyState() {
    Box(
        modifier = GlanceModifier.fillMaxSize().padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "Tap to configure",
            style = TextStyle(
                color = ColorProvider(Color(0xFFB0B0B0)),
                fontSize = 14.sp
            )
        )
    }
}

// ──────────────────────────────────────────────────────────────
// SMALL (2×2): Summary — Total Value, Daily P&L, Last Updated
// ──────────────────────────────────────────────────────────────

@Composable
private fun SmallLayout(data: SheetData) {
    val totalValue = computeTotal(data, "Market Value", "Value", "Amount", "Total", "Quantity")
    val dailyPL = computeTotal(data, "Daily P&L", "Daily Gain", "Day P&L", "Change")
    val unrealizedPL = computeTotal(data, "Unrealized P&L", "Unrealized", "Total P&L", "Profit")

    Column(
        modifier = GlanceModifier.fillMaxSize().padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Sheet Data",
            style = TextStyle(
                color = ColorProvider(Color(0xFFB0B0B0)),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        )
        Spacer(modifier = GlanceModifier.height(4.dp))

        if (totalValue != null) {
            Text(
                text = formatCurrency(totalValue),
                style = TextStyle(
                    color = ColorProvider(Color.White),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            )
        } else if (data.rows.isNotEmpty()) {
            // If we can't find a "total", show the count of items
            Text(
                text = "${data.rows.size} Items",
                style = TextStyle(
                    color = ColorProvider(Color.White),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            )
        }

        Spacer(modifier = GlanceModifier.height(4.dp))

        if (dailyPL != null) {
            Text(
                text = "Change: ${formatPL(dailyPL)}",
                style = TextStyle(
                    color = ColorProvider(plColor(dailyPL)),
                    fontSize = 12.sp
                )
            )
        }

        Spacer(modifier = GlanceModifier.height(4.dp))
        Text(
            text = formatTime(data.lastUpdated),
            style = TextStyle(
                color = ColorProvider(Color(0xFF666666)),
                fontSize = 9.sp
            )
        )
    }
}

// ──────────────────────────────────────────────────────────────
// MEDIUM (4×2): Summary + Top Holdings List
// ──────────────────────────────────────────────────────────────

@Composable
private fun MediumLayout(data: SheetData) {
    val tickerCol = data.findColumn("Ticker", "Symbol", "Name", "Item", "Category", "Label")
    val priceCol = data.findColumn("Current Price", "Price", "Last", "Rate")
    val changeCol = data.findColumn("Change %", "Change", "% Change", "Return", "Diff")
    val totalValue = computeTotal(data, "Market Value", "Value", "Amount", "Total")
    val dailyPL = computeTotal(data, "Daily P&L", "Daily Gain", "Change")

    Row(modifier = GlanceModifier.fillMaxSize().padding(12.dp)) {
        // Left: summary
        Column(
            modifier = GlanceModifier.width(100.dp).fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Summary",
                style = TextStyle(color = ColorProvider(Color(0xFFB0B0B0)), fontSize = 10.sp)
            )
            if (totalValue != null) {
                Text(
                    text = formatCurrency(totalValue),
                    style = TextStyle(
                        color = ColorProvider(Color.White),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
            } else {
                Text(
                    text = "${data.rows.size} Rows",
                    style = TextStyle(color = ColorProvider(Color.White), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                )
            }
            if (dailyPL != null) {
                Text(
                    text = formatPL(dailyPL),
                    style = TextStyle(color = ColorProvider(plColor(dailyPL)), fontSize = 11.sp)
                )
            }
            Spacer(modifier = GlanceModifier.height(4.dp))
            Text(
                text = formatTime(data.lastUpdated),
                style = TextStyle(color = ColorProvider(Color(0xFF666666)), fontSize = 8.sp)
            )
        }

        Spacer(modifier = GlanceModifier.width(8.dp))

        // Right: holdings list
        Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) {
            val maxRows = 5
            data.rows.take(maxRows).forEach { row ->
                val ticker = tickerCol?.let { row.getOrElse(it) { "" } } ?: row.firstOrNull() ?: ""
                val price = priceCol?.let { row.getOrElse(it) { "" } } ?: ""
                val change = changeCol?.let { row.getOrElse(it) { "" } } ?: ""
                val changeVal = SheetData.parseNumeric(change) ?: 0.0

                Row(
                    modifier = GlanceModifier.fillMaxWidth().padding(vertical = 1.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = ticker,
                        style = TextStyle(
                            color = ColorProvider(Color.White),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        modifier = GlanceModifier.defaultWeight()
                    )
                    if (price.isNotEmpty()) {
                        Text(
                            text = price,
                            style = TextStyle(color = ColorProvider(Color(0xFFD0D0D0)), fontSize = 11.sp)
                        )
                    }
                    if (change.isNotEmpty()) {
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        Text(
                            text = change,
                            style = TextStyle(
                                color = ColorProvider(plColor(changeVal)),
                                fontSize = 11.sp
                            )
                        )
                    }
                }
            }
            if (data.rows.size > maxRows) {
                Text(
                    text = "+${data.rows.size - maxRows} more",
                    style = TextStyle(color = ColorProvider(Color(0xFF666666)), fontSize = 9.sp)
                )
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// LARGE (4×4): Full Table + Chart
// ──────────────────────────────────────────────────────────────

@Composable
private fun LargeLayout(context: Context, data: SheetData, chartType: String) {
    val tickerCol = data.findColumn("Ticker", "Symbol", "Name", "Item", "Category", "Label")
    val priceCol = data.findColumn("Current Price", "Price", "Last", "Rate")
    val changeCol = data.findColumn("Change %", "Change", "% Change", "Diff")
    val plCol = data.findColumn("Daily P&L", "Daily Gain", "P&L")
    val valueCol = data.findColumn("Market Value", "Value", "Amount", "Total")
    val totalValue = computeTotal(data, "Market Value", "Value", "Amount", "Total")
    val dailyPL = computeTotal(data, "Daily P&L", "Daily Gain", "Change")

    Column(modifier = GlanceModifier.fillMaxSize().padding(12.dp)) {
        // Header row
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = "Spreadsheet Data",
                    style = TextStyle(color = ColorProvider(Color(0xFFB0B0B0)), fontSize = 10.sp)
                )
                if (totalValue != null) {
                    Text(
                        text = formatCurrency(totalValue),
                        style = TextStyle(
                            color = ColorProvider(Color.White),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }
            if (dailyPL != null) {
                Text(
                    text = "Change ${formatPL(dailyPL)}",
                    style = TextStyle(color = ColorProvider(plColor(dailyPL)), fontSize = 12.sp)
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(6.dp))

        // Table header
        Row(modifier = GlanceModifier.fillMaxWidth().padding(vertical = 2.dp)) {
            val headerStyle = TextStyle(
                color = ColorProvider(Color(0xFF888888)),
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium
            )
            Text("Label", style = headerStyle, modifier = GlanceModifier.defaultWeight())
            if (priceCol != null) Text("Price", style = headerStyle, modifier = GlanceModifier.width(55.dp))
            if (changeCol != null) Text("Chg%", style = headerStyle, modifier = GlanceModifier.width(48.dp))
            if (plCol != null) Text("P&L", style = headerStyle, modifier = GlanceModifier.width(48.dp))
            if (valueCol != null) {
                Text("Value", style = headerStyle, modifier = GlanceModifier.width(55.dp))
            }
        }

        // Table rows
        val maxRows = 6
        data.rows.take(maxRows).forEach { row ->
            val ticker = tickerCol?.let { row.getOrElse(it) { "" } } ?: row.firstOrNull() ?: ""
            val price = priceCol?.let { row.getOrElse(it) { "" } } ?: ""
            val change = changeCol?.let { row.getOrElse(it) { "" } } ?: ""
            val pl = plCol?.let { row.getOrElse(it) { "" } } ?: ""
            val value = valueCol?.let { row.getOrElse(it) { "" } } ?: ""
            val changeVal = SheetData.parseNumeric(change) ?: 0.0
            val plVal = SheetData.parseNumeric(pl) ?: 0.0

            Row(modifier = GlanceModifier.fillMaxWidth().padding(vertical = 1.dp)) {
                Text(
                    text = ticker,
                    style = TextStyle(
                        color = ColorProvider(Color.White),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    modifier = GlanceModifier.defaultWeight()
                )
                if (priceCol != null) {
                    Text(
                        text = price,
                        style = TextStyle(color = ColorProvider(Color(0xFFD0D0D0)), fontSize = 11.sp),
                        modifier = GlanceModifier.width(55.dp)
                    )
                }
                if (changeCol != null) {
                    Text(
                        text = change,
                        style = TextStyle(color = ColorProvider(plColor(changeVal)), fontSize = 11.sp),
                        modifier = GlanceModifier.width(48.dp)
                    )
                }
                if (plCol != null) {
                    Text(
                        text = pl,
                        style = TextStyle(color = ColorProvider(plColor(plVal)), fontSize = 11.sp),
                        modifier = GlanceModifier.width(48.dp)
                    )
                }
                if (valueCol != null) {
                    Text(
                        text = value,
                        style = TextStyle(color = ColorProvider(Color(0xFFD0D0D0)), fontSize = 11.sp),
                        modifier = GlanceModifier.width(55.dp)
                    )
                }
            }
        }

        if (data.rows.size > maxRows) {
            Text(
                text = "+${data.rows.size - maxRows} more",
                style = TextStyle(color = ColorProvider(Color(0xFF666666)), fontSize = 9.sp)
            )
        }

        // Chart
        Spacer(modifier = GlanceModifier.height(6.dp))
        val chartBitmap = ChartRenderer.renderAuto(context, data, 400, 160, chartType)
        if (chartBitmap != null) {
            Image(
                provider = ImageProvider(chartBitmap),
                contentDescription = "Chart",
                modifier = GlanceModifier.fillMaxWidth().height(80.dp)
            )
        }

        // Timestamp
        Spacer(modifier = GlanceModifier.height(2.dp))
        Text(
            text = formatTime(data.lastUpdated),
            style = TextStyle(color = ColorProvider(Color(0xFF666666)), fontSize = 8.sp)
        )
    }
}

// ──────────────────────────────────────────────────────────────
// HELPERS
// ──────────────────────────────────────────────────────────────

private fun computeTotal(data: SheetData, vararg keywords: String): Double? {
    val col = data.findColumn(*keywords) ?: return null
    val values = data.column(col).mapNotNull { SheetData.parseNumeric(it) }
    return if (values.isNotEmpty()) values.sum() else null
}

private fun plColor(value: Double): Color {
    return when {
        value > 0 -> Color(0xFF4CAF50)
        value < 0 -> Color(0xFFF44336)
        else -> Color(0xFFB0B0B0)
    }
}

private fun formatCurrency(value: Double): String {
    return when {
        value >= 1_000_000 -> "$${String.format("%.1fM", value / 1_000_000)}"
        value >= 1_000 -> "$${String.format("%,.0f", value)}"
        else -> "$${String.format("%.2f", value)}"
    }
}

private fun formatPL(value: Double): String {
    val sign = if (value >= 0) "+" else ""
    return when {
        kotlin.math.abs(value) >= 1_000 -> "$sign$${String.format("%,.0f", value)}"
        else -> "$sign$${String.format("%.2f", value)}"
    }
}

private fun formatTime(instant: Instant): String {
    val formatter = DateTimeFormatter.ofPattern("h:mm a")
        .withZone(ZoneId.systemDefault())
    return formatter.format(instant)
}

private fun formatRelativeTime(instant: Instant): String {
    val now = Instant.now()
    val seconds = java.time.Duration.between(instant, now).seconds
    return when {
        seconds < 60 -> "Updated just now"
        seconds < 3600 -> "Updated ${seconds / 60}m ago"
        seconds < 86400 -> "Updated ${seconds / 3600}h ago"
        else -> "Updated ${seconds / 86400}d ago"
    }
}

private fun loadChartImageFile(context: Context, widgetId: Int): Bitmap? {
    val file = File(context.filesDir, "chart_images/widget_${widgetId}.png")
    if (!file.exists()) return null
    return BitmapFactory.decodeFile(file.absolutePath)
}
