package com.example.sheetwidget.data

import java.time.Instant

/**
 * Generic representation of a Google Sheet's data.
 * No hardcoded column semantics — the widget auto-detects column types.
 */
data class SheetData(
    val headers: List<String>,
    val rows: List<List<String>>,
    val lastUpdated: Instant
) {
    /** Find column index by header name (case-insensitive, partial match). */
    fun findColumn(vararg keywords: String): Int? {
        return headers.indexOfFirst { header ->
            keywords.any { header.contains(it, ignoreCase = true) }
        }.takeIf { it >= 0 }
    }

    /** Get all values in a column by index. */
    fun column(index: Int): List<String> = rows.map { it.getOrElse(index) { "" } }

    /** Try to parse a cell as a Double, stripping currency symbols and percent signs. */
    companion object {
        fun parseNumeric(value: String): Double? {
            return value
                .replace(Regex("[\\$,%]"), "")
                .replace(Regex("[\\s]"), "")
                .toDoubleOrNull()
        }

        /** Detect if a column is mostly numeric. */
        fun isNumericColumn(values: List<String>): Boolean {
            if (values.isEmpty()) return false
            val parsed = values.count { parseNumeric(it) != null }
            return parsed.toDouble() / values.size > 0.7
        }

        /** Detect if a column represents percentages. */
        fun isPercentColumn(header: String, values: List<String>): Boolean {
            if (header.contains("%", ignoreCase = true)) return true
            return values.count { it.contains("%") } > values.size / 2
        }
    }
}
