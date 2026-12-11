package com.shslabs.shstube.core.database

import androidx.room.Database
import androidx.room.ConstructedBy
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import org.koin.dsl.module

@Database(
    entities = [
        DownloadEntity::class, SiteEntity::class, HistoryEntity::class, BookmarkEntity::class, SearchQueryEntity::class,
        DeletedHistoryEntity::class, PlayHistoryEntity::class, SavedVideoEntity::class,
        BulkJobEntity::class, BulkItemEntity::class, LocalPlaylistEntity::class, LocalPlaylistItemEntity::class,
        SubscriptionEntity::class, MusicTrackEntity::class, MusicPlaylistBindingEntity::class,
        MusicFavoriteEntity::class, MusicRecentPlayEntity::class, MusicDownloadLinkEntity::class,
        MusicRecentSearchEntity::class, MusicCatalogCacheEntity::class, PlaybackQueueSnapshotEntity::class,
    ],
    version = 11,
    exportSchema = true,
)
@ConstructedBy(SHSTubeDatabaseConstructor::class)
abstract class SHSTubeDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao
    abstract fun siteDao(): SiteDao
    abstract fun historyDao(): HistoryDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun deletedHistoryDao(): DeletedHistoryDao
    abstract fun playHistoryDao(): PlayHistoryDao
    abstract fun savedVideoDao(): SavedVideoDao
    abstract fun bulkDao(): BulkDao
    abstract fun localPlaylistDao(): LocalPlaylistDao
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun musicDao(): MusicDao
}

/** Room's generated constructor for each platform. */
@Suppress("NO_ACTUAL_FOR_EXPECT", "KotlinNoActualForExpect")
expect object SHSTubeDatabaseConstructor : RoomDatabaseConstructor<SHSTubeDatabase> {
    override fun initialize(): SHSTubeDatabase
}

/** Opens the app database: Android keeps its file and migrations, desktop stores it in the app's data folder. */
internal expect fun buildDatabase(scope: org.koin.core.scope.Scope): SHSTubeDatabase

val databaseModule = module {
    single { buildDatabase(this) }
    single { get<SHSTubeDatabase>().downloadDao() }
    single { get<SHSTubeDatabase>().bulkDao() }
    single { get<SHSTubeDatabase>().localPlaylistDao() }
    single { get<SHSTubeDatabase>().subscriptionDao() }
    single { get<SHSTubeDatabase>().musicDao() }
    single { get<SHSTubeDatabase>().siteDao() }
    single { get<SHSTubeDatabase>().historyDao() }
    single { get<SHSTubeDatabase>().bookmarkDao() }
    single { get<SHSTubeDatabase>().searchHistoryDao() }
    single { get<SHSTubeDatabase>().deletedHistoryDao() }
    single { get<SHSTubeDatabase>().playHistoryDao() }
    single { get<SHSTubeDatabase>().savedVideoDao() }
}
