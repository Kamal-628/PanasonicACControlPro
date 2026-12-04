package com.panasonicac.controlpro.di

import android.content.Context
import androidx.room.Room
import com.panasonicac.controlpro.data.db.AppDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun db(@ApplicationContext c: Context): AppDatabase =
        Room.databaseBuilder(c, AppDatabase::class.java, "acpro.db").addMigrations(com.panasonicac.controlpro.data.db.MIGRATION_1_2).build()
    @Provides fun schedules(d: AppDatabase) = d.schedules()
    @Provides fun presets(d: AppDatabase) = d.presets()
    @Provides fun runtime(d: AppDatabase) = d.runtime()
    @Provides fun events(d: AppDatabase) = d.events()
    @Provides fun rules(d: AppDatabase) = d.rules()
}
