package id.mototrack.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        RideEntity::class,
        TrackPointEntity::class,
        SnappedPointEntity::class,
        RideStopEntity::class,
        AddressCacheEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class MotoTrackDatabase : RoomDatabase() {
    abstract fun rideDao(): RideDao

    companion object {
        @Volatile
        private var instance: MotoTrackDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE rides ADD COLUMN elevationGainMeters REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE rides ADD COLUMN elevationLossMeters REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE rides ADD COLUMN avgHeartRateBpm INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE rides ADD COLUMN maxHeartRateBpm INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE track_points ADD COLUMN altitudeMeters REAL")
                db.execSQL("ALTER TABLE track_points ADD COLUMN heartRateBpm INTEGER")

                db.execSQL("ALTER TABLE snapped_points ADD COLUMN altitudeMeters REAL")
                db.execSQL("ALTER TABLE snapped_points ADD COLUMN heartRateBpm INTEGER")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS address_cache (
                        gridKey TEXT NOT NULL PRIMARY KEY,
                        road TEXT NOT NULL,
                        village TEXT NOT NULL,
                        district TEXT NOT NULL,
                        city TEXT NOT NULL,
                        state TEXT NOT NULL,
                        updatedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): MotoTrackDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MotoTrackDatabase::class.java,
                    "mototrack.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
        }
    }
}
