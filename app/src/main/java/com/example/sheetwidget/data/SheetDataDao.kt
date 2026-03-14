package com.example.sheetwidget.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert

@Dao
interface SheetDataDao {
    @Query("SELECT * FROM sheet_data WHERE widgetId = :widgetId")
    suspend fun getByWidgetId(widgetId: Int): SheetDataEntity?

    @Upsert
    suspend fun upsert(entity: SheetDataEntity)

    @Query("DELETE FROM sheet_data WHERE widgetId = :widgetId")
    suspend fun deleteByWidgetId(widgetId: Int)

    @Query("SELECT * FROM sheet_data")
    suspend fun getAll(): List<SheetDataEntity>
}
