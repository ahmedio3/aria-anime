package com.aria.stream.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * The anime-only app's database. This is a separate app with a
 * fresh install, so the schema starts clean at version 1 under
 * its own name; there is no legacy database to copy and no
 * migration chain to carry. Destructive fallback is only a
 * safety net for a schema change during development.
 */
@Database(
    entities = [
        WatchlistEntity::class,
        DownloadEntity::class,
        EpisodeWatchStatusEntity::class,
        SavedImageEntity::class,
        FillerShowEntity::class,
        FillerEpisodeEntity::class,
        SkipSegmentEntity::class,
        RecentSearchEntity::class,
        RecentViewedEntity::class,
        LikedShowEntity::class,
        ContinueWatchingEntity::class,
        PlaybackPositionEntity::class,
        WatchStatsTotalsEntity::class,
        WatchStatsDayEntity::class,
        WatchStatsTitleEntity::class,
        WatchStatsEpisodeEntity::class,
        WatchStatsSessionEntity::class,
        WorkRefEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class MovieDatabase : RoomDatabase() {
    abstract val movieDao: MovieDao
    abstract val localDataDao: LocalDataDao

    companion object {
        @Volatile
        private var INSTANCE: MovieDatabase? = null

        fun getDatabase(context: Context): MovieDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    MovieDatabase::class.java,
                    "aria_anime_database"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
