package com.trainig.measure.di

import android.content.Context
import androidx.room.Room
import com.trainig.measure.data.db.AppDatabase
import com.trainig.measure.data.db.MeasurementDao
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
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "measure.db").build()

    @Provides
    fun measurementDao(db: AppDatabase): MeasurementDao = db.measurements()
}
