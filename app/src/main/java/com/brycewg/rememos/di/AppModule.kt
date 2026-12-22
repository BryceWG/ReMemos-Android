package com.brycewg.rememos.di

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.brycewg.rememos.data.local.ReMemosDatabase
import com.brycewg.rememos.data.local.prefs.AppPreferences
import com.brycewg.rememos.data.local.prefs.PatVault
import com.brycewg.rememos.data.local.prefs.SecureVault
import com.brycewg.rememos.data.local.prefs.rememosDataStore
import com.brycewg.rememos.data.repository.AccountRepository
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val appModule = module {
    single<DataStore<Preferences>> { androidContext().rememosDataStore }
    single { AppPreferences(get()) }
    single<PatVault> { SecureVault(get()) }
    single { AccountRepository(preferences = get(), secureVault = get()) }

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
