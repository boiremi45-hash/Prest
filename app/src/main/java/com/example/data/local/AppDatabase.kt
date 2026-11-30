package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [PresetEntity::class, ExportRecordEntity::class, ProjectEntity::class],
    version = 6,
    exportSchema = false,
)
@TypeConverters(RoomConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun presetDao(): PresetDao
    abstract fun exportDao(): ExportDao
    abstract fun projectDao(): ProjectDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `projects` (
                        `id` TEXT NOT NULL PRIMARY KEY,
                        `title` TEXT NOT NULL,
                        `aspectPresetName` TEXT NOT NULL,
                        `resolutionLabel` TEXT NOT NULL,
                        `fps` INTEGER NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `activePresetName` TEXT NOT NULL,
                        `layerCount` INTEGER NOT NULL,
                        `videoDisplayName` TEXT,
                        `thumbnailPath` TEXT,
                        `playheadMs` INTEGER NOT NULL,
                        `canvasFitModeName` TEXT NOT NULL,
                        `timelineZoom` REAL NOT NULL,
                        `snapshotJson` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `presets` ADD COLUMN `keyframesJson` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `presets` ADD COLUMN `folderName` TEXT NOT NULL DEFAULT 'General'")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `presets_new` (
                        `id` TEXT NOT NULL PRIMARY KEY,
                        `name` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        `presetFormat` TEXT NOT NULL,
                        `ccVersion` TEXT NOT NULL,
                        `effectModules` TEXT NOT NULL,
                        `tags` TEXT NOT NULL,
                        `isFavorite` INTEGER NOT NULL,
                        `brightness` REAL NOT NULL DEFAULT 0.0,
                        `exposure` REAL NOT NULL,
                        `contrast` REAL NOT NULL,
                        `saturation` REAL NOT NULL,
                        `hueShift` REAL NOT NULL,
                        `temperature` REAL NOT NULL,
                        `tint` REAL NOT NULL,
                        `highlights` REAL NOT NULL DEFAULT 0.0,
                        `shadows` REAL NOT NULL DEFAULT 0.0,
                        `vignetteIntensity` REAL NOT NULL,
                        `glowIntensity` REAL NOT NULL,
                        `grainAmount` REAL NOT NULL,
                        `blurRadius` REAL NOT NULL,
                        `zoomPulse` REAL NOT NULL,
                        `shakeIntensity` REAL NOT NULL,
                        `rotationDegrees` REAL NOT NULL,
                        `speedMultiplier` REAL NOT NULL,
                        `letterboxRatio` REAL NOT NULL,
                        `lutSize` INTEGER NOT NULL,
                        `lutData` TEXT NOT NULL,
                        `colorTintHex` TEXT NOT NULL DEFAULT '#000000',
                        `curvesJson` TEXT NOT NULL DEFAULT '',
                        `hslJson` TEXT NOT NULL DEFAULT '',
                        `rawHeaderSnippet` TEXT NOT NULL,
                        `keyframesJson` TEXT NOT NULL DEFAULT '',
                        `folderName` TEXT NOT NULL DEFAULT 'My CCs',
                        `usageCount` INTEGER NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `presets_new` (
                        `id`, `name`, `fileName`, `category`, `description`, `sourceType`,
                        `presetFormat`, `ccVersion`, `effectModules`, `tags`, `isFavorite`,
                        `brightness`, `exposure`, `contrast`, `saturation`, `hueShift`, `temperature`, `tint`,
                        `highlights`, `shadows`, `vignetteIntensity`, `glowIntensity`, `grainAmount`, `blurRadius`,
                        `zoomPulse`, `shakeIntensity`, `rotationDegrees`, `speedMultiplier`, `letterboxRatio`,
                        `lutSize`, `lutData`, `colorTintHex`, `curvesJson`, `hslJson`, `rawHeaderSnippet`,
                        `keyframesJson`, `folderName`, `usageCount`, `createdAtMillis`, `updatedAtMillis`
                    )
                    SELECT
                        `id`, `name`, `fileName`, `category`, `description`, `sourceType`,
                        CASE WHEN `presetFormat` = 'CUBE_LUT' THEN 'CUBE_LUT' ELSE 'XML_CC' END,
                        `ffxVersion`,
                        `effectModules`, `tags`, `isFavorite`,
                        0.0, `exposure`, `contrast`, `saturation`, `hueShift`, `temperature`, `tint`,
                        0.0, 0.0, `vignetteIntensity`, `glowIntensity`, `grainAmount`, `blurRadius`,
                        `zoomPulse`, `shakeIntensity`, `rotationDegrees`, `speedMultiplier`, `letterboxRatio`,
                        `lutSize`, `lutData`, '#000000', '', '', `rawHeaderSnippet`,
                        `keyframesJson`,
                        CASE WHEN `folderName` = 'General' OR `folderName` = '' THEN 'My CCs' ELSE `folderName` END,
                        `usageCount`, `createdAtMillis`, `updatedAtMillis`
                    FROM `presets`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `presets`")
                db.execSQL("ALTER TABLE `presets_new` RENAME TO `presets`")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `presets` ADD COLUMN `layersJson` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `presets` ADD COLUMN `unsupportedEffects` TEXT NOT NULL DEFAULT '[]'")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "luna_studio.db",
                )
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
