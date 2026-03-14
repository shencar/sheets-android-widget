package com.example.sheetwidget.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "sheet_data")
data class SheetDataEntity(
    @PrimaryKey
    val widgetId: Int,
    val spreadsheetId: String,
    val tabName: String,
    val headersJson: String,   // JSON array of header strings
    val rowsJson: String,      // JSON array of arrays of strings
    val lastUpdated: Long      // epoch millis
)
