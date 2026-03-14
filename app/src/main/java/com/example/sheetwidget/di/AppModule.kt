package com.example.sheetwidget.di

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import com.example.sheetwidget.data.SheetDataDao
import com.example.sheetwidget.data.SheetDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): SheetDatabase {
        return Room.databaseBuilder(
            context,
            SheetDatabase::class.java,
            "sheet_widget.db"
        ).build()
    }

    @Provides
    fun provideSheetDataDao(db: SheetDatabase): SheetDataDao {
        return db.sheetDataDao()
    }

    @Provides
    @Singleton
    fun provideWorkManager(@ApplicationContext context: Context): WorkManager {
        return WorkManager.getInstance(context)
    }
}
