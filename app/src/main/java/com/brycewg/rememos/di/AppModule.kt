package com.brycewg.rememos.di

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.brycewg.rememos.ReMemosApp
import com.brycewg.rememos.data.images.ImageAuthStore
import com.brycewg.rememos.data.images.ImageCacheCleaner
import com.brycewg.rememos.data.images.ImageCacheManager
import com.brycewg.rememos.data.local.ReMemosDatabase
import com.brycewg.rememos.data.local.rememosDatabaseMigrations
import com.brycewg.rememos.data.local.RoomMemoLocalStore
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.local.prefs.AppPreferences
import com.brycewg.rememos.data.local.prefs.PatVault
import com.brycewg.rememos.data.local.prefs.SecureVault
import com.brycewg.rememos.data.local.prefs.rememosDataStore
import com.brycewg.rememos.data.repository.AccountRepository
import com.brycewg.rememos.data.repository.AppSessionDataCleaner
import com.brycewg.rememos.data.repository.MemoMutationTracker
import com.brycewg.rememos.data.repository.MemoSyncManager
import com.brycewg.rememos.data.repository.MemoTaskToggleService
import com.brycewg.rememos.data.repository.SessionDataCleaner
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val appModule = module {
    single<DataStore<Preferences>> { androidContext().rememosDataStore }
    single { AppPreferences(get()) }
    single<PatVault> { SecureVault(get()) }
    single<ImageAuthStore> { (androidContext() as ReMemosApp).imageAuthStore }
    single<ImageCacheCleaner> { ImageCacheManager(androidContext()) }

    single<ReMemosDatabase> {
        Room.databaseBuilder(
            androidContext(),
            ReMemosDatabase::class.java,
            "rememos.db",
        )
            .setDriver(BundledSQLiteDriver())
            .addMigrations(*rememosDatabaseMigrations())
            .build()
    }
    single { get<ReMemosDatabase>().memoDao() }
    single { get<ReMemosDatabase>().pendingOpDao() }
    single<MemoLocalStore> { RoomMemoLocalStore(get()) }
    single { MemoMutationTracker() }
    single { MemoSyncManager(localStore = get(), mutationTracker = get()) }
    single { MemoTaskToggleService(localStore = get(), mutationTracker = get()) }
    single<SessionDataCleaner> { AppSessionDataCleaner(get(), get(), get()) }
    single {
        AccountRepository(
            preferences = get(),
            secureVault = get(),
            sessionData = get(),
            imageAuth = get(),
        )
    }
}
