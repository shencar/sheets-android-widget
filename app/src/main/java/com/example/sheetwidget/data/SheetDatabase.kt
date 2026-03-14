package com.example.sheetwidget.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [SheetDataEntity::class], version = 1, exportSchema = false)
abstract class SheetDatabase : RoomDatabase() {
    abstract fun sheetDataDao(): SheetDataDao
}
