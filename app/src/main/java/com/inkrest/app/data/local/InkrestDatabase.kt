package com.inkrest.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        DocumentEntity::class,
        RecoveryVersionEntity::class,
        DiagnosisEntity::class,
        OcrResultEntity::class,
        AdvancedResultEntity::class,
    ],
    version = 8,
    exportSchema = true,
)
abstract class InkrestDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao

    companion object {
        @Volatile
        private var instance: InkrestDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `diagnosis_results` (
                        `documentId` TEXT NOT NULL,
                        `conditions` TEXT NOT NULL,
                        `recommendedVariant` TEXT NOT NULL,
                        `reliability` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`documentId`),
                        FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`)
                            ON DELETE CASCADE ON UPDATE NO ACTION
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `recovery_versions` ADD COLUMN `config` TEXT NOT NULL DEFAULT ''",
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `documents` ADD COLUMN `batchId` TEXT")
                db.execSQL(
                    "ALTER TABLE `documents` ADD COLUMN `pageIndex` INTEGER NOT NULL DEFAULT -1",
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ocr_results` (
                        `documentId` TEXT NOT NULL,
                        `candidateKey` TEXT NOT NULL,
                        `engine` TEXT NOT NULL,
                        `machineText` TEXT NOT NULL,
                        `correctedText` TEXT,
                        `linesJson` TEXT NOT NULL,
                        `lineCount` INTEGER NOT NULL,
                        `meanConfidence` REAL,
                        `imageWidth` INTEGER NOT NULL,
                        `imageHeight` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`documentId`, `candidateKey`),
                        FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`)
                            ON DELETE CASCADE ON UPDATE NO ACTION
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `advanced_results` (
                        `id` TEXT NOT NULL,
                        `documentId` TEXT NOT NULL,
                        `baseVariant` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `relativePath` TEXT NOT NULL,
                        `width` INTEGER NOT NULL,
                        `height` INTEGER NOT NULL,
                        `modelId` TEXT,
                        `modelVersion` TEXT,
                        `artifactFinding` TEXT NOT NULL,
                        `strokeRetention` REAL,
                        `fallbackReason` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`documentId`) REFERENCES `documents`(`id`)
                            ON DELETE CASCADE ON UPDATE NO ACTION
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_advanced_results_documentId` " +
                        "ON `advanced_results` (`documentId`)",
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `ocr_results` ADD COLUMN `contextualText` TEXT NOT NULL DEFAULT ''",
                )
                db.execSQL(
                    "ALTER TABLE `ocr_results` ADD COLUMN `correctionsJson` TEXT NOT NULL DEFAULT ''",
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `advanced_results` ADD COLUMN `strokePreservation` REAL")
                db.execSQL("ALTER TABLE `advanced_results` ADD COLUMN `strokePrecision` REAL")
                db.execSQL("ALTER TABLE `advanced_results` ADD COLUMN `inkAreaRatio` REAL")
                db.execSQL("ALTER TABLE `advanced_results` ADD COLUMN `backgroundTextureChange` REAL")
                db.execSQL("ALTER TABLE `advanced_results` ADD COLUMN `paperLumaStdChange` REAL")
            }
        }

        fun getInstance(context: Context): InkrestDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    InkrestDatabase::class.java,
                    "inkrest.db",
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                    )
                    .build()
                    .also { instance = it }
            }
    }
}
