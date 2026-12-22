package com.brycewg.rememos.di

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.brycewg.rememos.data.local.ReMemosDatabase
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val appModule = module {
    single<ReMemosDatabase> {
        Room.databaseBuilder(
            androidContext(),
            ReMemosDatabase::class.java,
            "rememos.db",
        )
            .setDriver(BundledSQLiteDriver())
            .build()
    }
    single { get<ReMemosDatabase>().memoDao() }
    single { get<ReMemosDatabase>().pendingOpDao() }
}
