package com.example.sheetwidget.widget

import android.content.Context
import android.graphics.*
import android.util.Log
import com.example.sheetwidget.data.SheetData
import kotlin.math.max
import kotlin.math.min

/**
 * Renders charts as Bitmaps for embedding in Glance widgets.
 * Uses Canvas API directly — no external charting library needed.
 */
object ChartRenderer {

    private val greenColor = Color.parseColor("#4CAF50")
    private val redColor = Color.parseColor("#F44336")
    private val accentColor = Color.parseColor("#2196F3")
    private val textColor = Color.parseColor("#E0E0E0")
    private val gridColor = Color.parseColor("#333333")
    private val bgColor = Color.parseColor("#1E1E1E")

    private const val TAG = "ChartRenderer"

    enum class ChartType { LINE, BAR, PIE }

    /**
     * Auto-detect the best chart type and render it.
     */
    fun renderAuto(
        context: Context,
        data: SheetData,
        width: Int = 400,
        height: Int = 200,
        preferredType: String = "auto"
    ): Bitmap? {
        if (data.rows.isEmpty()) {
            Log.w(TAG, "renderAuto: no rows")
            return null
        }
        Log.w(TAG, "renderAuto: ${data.rows.size} rows, ${data.headers.size} cols, type=$preferredType, headers=${data.headers}")

        val result = when (preferredType) {
            "line" -> renderLineChart(data, width, height)
            "bar" -> renderBarChart(data, width, height)
            "pie" -> renderPieChart(data, width, height)
            else -> {
                renderLineChart(data, width, height)
                    ?: renderBarChart(data, width, height)
                    ?: renderPieChart(data, width, height)
            }
        }
        if (result == null) {
            Log.w(TAG, "renderAuto: primary render returned null for type=$preferredType")
        }
        return result
    }

    /**
     * Line chart: plots numeric columns as series.
     * Uses flexible column detection — works with any sheet data.
     */
    fun renderLineChart(data: SheetData, width: Int, height: Int): Bitmap? {
        // Find all numeric columns
        val numericCols = (0 until data.headers.size).filter { col ->
            SheetData.isNumericColumn(data.column(col))
        }
        if (numericCols.isEmpty()) return null

        // Find a label column (first non-numeric)
        val labelCol = (0 until data.headers.size).firstOrNull { col ->
            !SheetData.isNumericColumn(data.column(col))
        }

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(bgColor)

        val rightPadding = 50f
        val padding = 40f
        val chartWidth = width - padding - rightPadding
        val chartHeight = height - padding * 2

        // Collect all values for global min/max
        val allValues = mutableListOf<Double>()
        data.rows.forEach { row ->
            numericCols.forEach { col ->
                SheetData.parseNumeric(row.getOrElse(col) { "" })?.let { allValues.add(it) }
            }
        }
        if (allValues.isEmpty()) return null

        val minVal = allValues.min()
        val maxVal = allValues.max()
        val range = if (maxVal - minVal > 0.001) maxVal - minVal else 1.0

        // Draw grid lines
        val gridPaint = Paint().apply {
            color = gridColor
            strokeWidth = 1f
            style = Paint.Style.STROKE
        }
        val gridLabelPaint = Paint().apply {
            color = Color.parseColor("#888888")
            textSize = 11f
            isAntiAlias = true
        }
        for (i in 0..4) {
            val y = padding + chartHeight * i / 4
            canvas.drawLine(padding, y, width - rightPadding, y, gridPaint)
            val gridVal = maxVal - (maxVal - minVal) * i / 4
            val label = formatAxisValue(gridVal)
            canvas.drawText(label, 4f, y + 4f, gridLabelPaint)
        }

        val colors = listOf(
            Color.parseColor("#2196F3"), Color.parseColor("#4CAF50"),
            Color.parseColor("#FF9800"), Color.parseColor("#E91E63"),
            Color.parseColor("#9C27B0"), Color.parseColor("#00BCD4"),
            Color.parseColor("#FFEB3B"), Color.parseColor("#FF5722")
        )

        val linePaint = Paint().apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            isAntiAlias = true
        }

        val labelPaint = Paint().apply {
            color = textColor
            textSize = 12f
            isAntiAlias = true
        }

        if (numericCols.size == 1) {
            // Single numeric column: plot each row as a data point
            val col = numericCols[0]
            val points = data.rows.mapNotNull { row ->
                SheetData.parseNumeric(row.getOrElse(col) { "" })
            }
            if (points.size < 2) return null

            linePaint.color = colors[0]
            val path = Path()
            points.forEachIndexed { i, value ->
                val x = padding + chartWidth * i / (points.size - 1)
                val y = padding + chartHeight * (1.0 - (value - minVal) / range).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, linePaint)

            // X-axis labels from label column
            if (labelCol != null) {
                val step = max(1, data.rows.size / 5)
                data.rows.forEachIndexed { i, row ->
                    if (i % step == 0 || i == data.rows.size - 1) {
                        val label = row.getOrElse(labelCol) { "" }.take(6)
                        val x = padding + chartWidth * i / (data.rows.size - 1)
                        canvas.drawText(label, x - labelPaint.measureText(label) / 2, height - 6f, labelPaint)
                    }
                }
            }
        } else {
            // Multiple numeric columns: one line per column, rows are x-axis
            numericCols.forEachIndexed { seriesIdx, col ->
                val points = data.rows.mapNotNull { row ->
                    SheetData.parseNumeric(row.getOrElse(col) { "" })
                }
                if (points.size < 2) return@forEachIndexed

                linePaint.color = colors[seriesIdx % colors.size]
                val path = Path()
                points.forEachIndexed { i, value ->
                    val x = padding + chartWidth * i / (points.size - 1)
                    val y = padding + chartHeight * (1.0 - (value - minVal) / range).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                canvas.drawPath(path, linePaint)

                // Series label at end
                val lastVal = points.lastOrNull() ?: return@forEachIndexed
                val lastY = padding + chartHeight * (1.0 - (lastVal - minVal) / range).toFloat()
                labelPaint.color = colors[seriesIdx % colors.size]
                labelPaint.textSize = 10f
                canvas.drawText(data.headers[col].take(8), width - rightPadding + 4, lastY + 4, labelPaint)
            }

            // X-axis labels from label column
            if (labelCol != null) {
                labelPaint.color = textColor
                labelPaint.textSize = 12f
                val step = max(1, data.rows.size / 5)
                data.rows.forEachIndexed { i, row ->
                    if (i % step == 0 || i == data.rows.size - 1) {
                        val label = row.getOrElse(labelCol) { "" }.take(6)
                        val x = padding + chartWidth * i / (data.rows.size - 1)
                        canvas.drawText(label, x - labelPaint.measureText(label) / 2, height - 6f, labelPaint)
                    }
                }
            }
        }

        return bitmap
    }

    /**
     * Bar chart: displays a numeric column as bars with labels.
     * Uses flexible column detection — works with any sheet data.
     */
    fun renderBarChart(data: SheetData, width: Int, height: Int): Bitmap? {
        // Find first numeric and first label column
        val numericCol = (0 until data.headers.size).firstOrNull { col ->
            SheetData.isNumericColumn(data.column(col))
        } ?: return null
        val labelCol = (0 until data.headers.size).firstOrNull { col ->
            col != numericCol && !SheetData.isNumericColumn(data.column(col))
        }

        val entries = data.rows.mapNotNull { row ->
            val label = labelCol?.let { row.getOrElse(it) { "" } } ?: ""
            val value = SheetData.parseNumeric(row.getOrElse(numericCol) { "" }) ?: return@mapNotNull null
            label to value
        }
        if (entries.isEmpty()) return null

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(bgColor)

        val padding = 40f
        val chartWidth = width - padding * 2
        val chartHeight = height - padding * 2

        val hasNegative = entries.any { it.second < 0 }
        val maxVal = entries.maxOf { it.second }
        val minVal = entries.minOf { it.second }

        val barSlot = chartWidth / entries.size
        val barWidth = barSlot * 0.7f

        val barPaint = Paint().apply {
            style = Paint.Style.FILL
            isAntiAlias = true
        }

        val textPaint = Paint().apply {
            color = textColor
            textSize = 11f
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }

        val gridPaint = Paint().apply { color = gridColor; strokeWidth = 1f }

        if (hasNegative) {
            // Bars go up and down from zero line
            val maxAbs = max(kotlin.math.abs(maxVal), kotlin.math.abs(minVal)).let { if (it > 0) it else 1.0 }
            val zeroY = padding + chartHeight / 2

            canvas.drawLine(padding, zeroY, width - padding, zeroY, gridPaint)

            entries.forEachIndexed { i, (label, value) ->
                val barLeft = padding + i * barSlot + (barSlot - barWidth) / 2
                val barH = (chartHeight / 2 * (value / maxAbs)).toFloat()

                barPaint.color = if (value >= 0) greenColor else redColor

                if (value >= 0) {
                    canvas.drawRect(barLeft, zeroY - barH, barLeft + barWidth, zeroY, barPaint)
                } else {
                    canvas.drawRect(barLeft, zeroY, barLeft + barWidth, zeroY - barH, barPaint)
                }

                if (label.isNotEmpty()) {
                    canvas.drawText(label.take(5), barLeft + barWidth / 2, height - 6f, textPaint)
                }
            }
        } else {
            // All positive: bars from bottom
            val range = if (maxVal > 0) maxVal else 1.0

            // Grid lines
            for (i in 0..4) {
                val y = padding + chartHeight * i / 4
                canvas.drawLine(padding, y, width - padding, y, gridPaint)
            }

            val baseY = padding + chartHeight

            entries.forEachIndexed { i, (label, value) ->
                val barLeft = padding + i * barSlot + (barSlot - barWidth) / 2
                val barH = (chartHeight * (value / range)).toFloat()

                barPaint.color = accentColor

                canvas.drawRect(barLeft, baseY - barH, barLeft + barWidth, baseY, barPaint)

                if (label.isNotEmpty()) {
                    canvas.drawText(label.take(5), barLeft + barWidth / 2, height - 6f, textPaint)
                }
            }
        }

        return bitmap
    }

    /**
     * Pie chart: allocation breakdown using "% of Net Liq" or "Market Value" columns.
     */
    fun renderPieChart(data: SheetData, width: Int, height: Int): Bitmap? {
        val allocCol = data.findColumn("% of Net", "Allocation", "Weight", "% of Portfolio", "Amount", "Value", "Quantity")
            ?: data.findColumn("Market Value", "Total")
        val tickerCol = data.findColumn("Ticker", "Symbol", "Name", "Item", "Category", "Label")

        if (allocCol != null && tickerCol != null) {
            Log.w(TAG, "renderPieChart: named match labelCol=$tickerCol valCol=$allocCol")
            return renderPieChartExplicit(data, tickerCol, allocCol, width, height)
        }

        // Flexible: find the first numeric column and the first non-numeric column
        val numericCol = (0 until data.headers.size).firstOrNull { col ->
            SheetData.isNumericColumn(data.column(col))
        }
        val labelCol = (0 until data.headers.size).firstOrNull { col ->
            col != numericCol && !SheetData.isNumericColumn(data.column(col))
        }
        if (numericCol != null && labelCol != null) {
            Log.w(TAG, "renderPieChart: flexible match labelCol=$labelCol(${data.headers[labelCol]}) valCol=$numericCol(${data.headers[numericCol]})")
            return renderPieChartExplicit(data, labelCol, numericCol, width, height)
        }

        // Last fallback: exactly 2 columns
        if (data.headers.size == 2) {
            Log.w(TAG, "renderPieChart: 2-column fallback")
            return renderPieChartExplicit(data, 0, 1, width, height)
        }

        Log.w(TAG, "renderPieChart: no suitable columns found in headers=${data.headers}")
        return null
    }

    private fun renderPieChartExplicit(data: SheetData, labelCol: Int, valCol: Int, width: Int, height: Int): Bitmap? {
        val entries = data.rows.mapNotNull { row ->
            val ticker = row.getOrElse(labelCol) { "" }
            val value = SheetData.parseNumeric(row.getOrElse(valCol) { "" }) ?: return@mapNotNull null
            if (value <= 0) return@mapNotNull null
            ticker to value
        }
        if (entries.isEmpty()) return null

        val total = entries.sumOf { it.second }
        if (total <= 0) return null

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(bgColor)

        val colors = listOf(
            Color.parseColor("#2196F3"),
            Color.parseColor("#4CAF50"),
            Color.parseColor("#FF9800"),
            Color.parseColor("#E91E63"),
            Color.parseColor("#9C27B0"),
            Color.parseColor("#00BCD4"),
            Color.parseColor("#FFEB3B"),
            Color.parseColor("#FF5722"),
            Color.parseColor("#795548"),
            Color.parseColor("#607D8B")
        )

        val centerX = width / 2f
        val centerY = height / 2f
        val radius = min(width, height) / 2f - 30f
        val oval = RectF(centerX - radius, centerY - radius, centerX + radius, centerY + radius)

        val arcPaint = Paint().apply {
            style = Paint.Style.FILL
            isAntiAlias = true
        }

        val textPaint = Paint().apply {
            color = textColor
            textSize = 14f
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }

        var startAngle = -90f
        entries.forEachIndexed { i, (ticker, value) ->
            val sweep = (value / total * 360).toFloat()
            arcPaint.color = colors[i % colors.size]
            canvas.drawArc(oval, startAngle, sweep, true, arcPaint)

            // Label
            if (sweep > 20) {
                val midAngle = Math.toRadians((startAngle + sweep / 2).toDouble())
                val labelR = radius * 0.65
                val lx = centerX + (labelR * kotlin.math.cos(midAngle)).toFloat()
                val ly = centerY + (labelR * kotlin.math.sin(midAngle)).toFloat()
                canvas.drawText(ticker.take(5), lx, ly + 5, textPaint)
            }

            startAngle += sweep
        }

        return bitmap
    }

    private fun formatAxisValue(value: Double): String {
        val abs = kotlin.math.abs(value)
        return when {
            abs >= 1_000_000 -> String.format("%.1fM", value / 1_000_000)
            abs >= 1_000 -> String.format("%.0fK", value / 1_000)
            abs >= 1 -> String.format("%.0f", value)
            else -> String.format("%.2f", value)
        }
    }
}
