package com.example.sheetwidget.data

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.time.Instant

/** Converts between SheetData (domain) and SheetDataEntity (Room). */
object SheetDataConverter {
    private val gson = Gson()

    fun toEntity(widgetId: Int, spreadsheetId: String, tabName: String, data: SheetData): SheetDataEntity {
        return SheetDataEntity(
            widgetId = widgetId,
            spreadsheetId = spreadsheetId,
            tabName = tabName,
            headersJson = gson.toJson(data.headers),
            rowsJson = gson.toJson(data.rows),
            lastUpdated = data.lastUpdated.toEpochMilli()
        )
    }

    fun toDomain(entity: SheetDataEntity): SheetData {
        val headersType = object : TypeToken<List<String>>() {}.type
        val rowsType = object : TypeToken<List<List<String>>>() {}.type
        return SheetData(
            headers = gson.fromJson(entity.headersJson, headersType),
            rows = gson.fromJson(entity.rowsJson, rowsType),
            lastUpdated = Instant.ofEpochMilli(entity.lastUpdated)
        )
    }
}
