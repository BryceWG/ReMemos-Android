package com.brycewg.rememos.di

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.brycewg.rememos.BuildConfig
import com.brycewg.rememos.ReMemosApp
import com.brycewg.rememos.data.ai.AiConfigRepository
import com.brycewg.rememos.data.attachments.AttachmentFileStore
import com.brycewg.rememos.data.attachments.DraftAttachmentFiles
import com.brycewg.rememos.data.embedding.EmbeddingManager
import com.brycewg.rememos.data.embedding.EmbeddingStore
import com.brycewg.rememos.data.embedding.RoomEmbeddingStore
import com.brycewg.rememos.data.fonts.FontManager
import com.brycewg.rememos.data.images.ImageAuthStore
import com.brycewg.rememos.data.images.ImageCacheCleaner
import com.brycewg.rememos.data.images.ImageCacheManager
import com.brycewg.rememos.data.local.ReMemosDatabase
import com.brycewg.rememos.data.local.rememosDatabaseMigrations
import com.brycewg.rememos.data.local.RoomMemoLocalStore
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.local.prefs.AppPreferences
import com.brycewg.rememos.data.local.prefs.PatVault
import com.brycewg.rememos.data.local.prefs.SecretCipher
import com.brycewg.rememos.data.local.prefs.SecureVault
import com.brycewg.rememos.data.local.prefs.rememosDataStore
import com.brycewg.rememos.data.repository.AccountRepository
import com.brycewg.rememos.data.repository.AppSessionDataCleaner
import com.brycewg.rememos.data.repository.AttachmentUploadService
import com.brycewg.rememos.data.repository.EditorDraftRepository
import com.brycewg.rememos.data.repository.MemoBatchService
import com.brycewg.rememos.data.repository.MemoMutationService
import com.brycewg.rememos.data.repository.MemoMutationTracker
import com.brycewg.rememos.data.repository.MemoSyncManager
import com.brycewg.rememos.data.repository.MemoTaskToggleService
import com.brycewg.rememos.data.repository.MemoWriteCoordinator
import com.brycewg.rememos.data.repository.SessionDataCleaner
import com.brycewg.rememos.data.share.SHARE_EXPORT_DIR_NAME
import com.brycewg.rememos.data.share.ShareExportCache
import com.brycewg.rememos.data.update.UpdateManager
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module
import java.io.File

val appModule = module {
    single<DataStore<Preferences>> { androidContext().rememosDataStore }
    single { AppPreferences(get()) }
    single { SecureVault(get()) }
    single<PatVault> { get<SecureVault>() }
    single<SecretCipher> { get<SecureVault>() }
    single { FontManager(androidContext()) }
    single { AiConfigRepository(preferences = get(), cipher = get()) }
    single { UpdateManager(preferences = get(), currentVersion = BuildConfig.VERSION_NAME) }
    single<ImageAuthStore> { (androidContext() as ReMemosApp).imageAuthStore }
    single<ImageCacheCleaner> { ImageCacheManager(androidContext()) }
    single {
        ShareExportCache(File(androidContext().cacheDir, SHARE_EXPORT_DIR_NAME))
    }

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
    single { get<ReMemosDatabase>().draftDao() }
    single { get<ReMemosDatabase>().embeddingDao() }
    single<EmbeddingStore> { RoomEmbeddingStore(get()) }
    single<MemoLocalStore> { RoomMemoLocalStore(get()) }
    single { AttachmentFileStore(androidContext()) }
    single<DraftAttachmentFiles> { get<AttachmentFileStore>() }
    single { EditorDraftRepository(get()) }
    single { MemoMutationTracker() }
    single { MemoWriteCoordinator(localStore = get(), mutationTracker = get()) }
    single { MemoSyncManager(localStore = get(), mutationTracker = get()) }
    single { MemoTaskToggleService(coordinator = get()) }
    single { MemoMutationService(coordinator = get(), drafts = get(), fileStore = get()) }
    single { MemoBatchService(coordinator = get()) }
    single { AttachmentUploadService(coordinator = get(), drafts = get(), fileStore = get()) }
    single {
        EmbeddingManager(
            localStore = get(),
            store = get(),
            configProvider = { get<AiConfigRepository>().current() },
            clientProvider = { get<AccountRepository>().currentClient() },
        )
    }
    single<SessionDataCleaner> {
        AppSessionDataCleaner(
            writeCoordinator = get(),
            syncManager = get(),
            imageCacheManager = get(),
            draftFiles = get(),
            embeddingManager = get(),
            shareExportCache = get(),
        )
    }
    single {
        AccountRepository(
            preferences = get(),
            secureVault = get(),
            sessionData = get(),
            imageAuth = get(),
        )
    }
}
