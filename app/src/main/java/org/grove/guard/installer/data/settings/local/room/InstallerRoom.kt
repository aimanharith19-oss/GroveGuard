// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s, InstallerX Revived contributors
package org.grove.guard.installer.data.settings.local.room

import androidx.room3.AutoMigration
import androidx.room3.ColumnTypeConverters
import androidx.room3.Database
import androidx.room3.DeleteColumn
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.migration.AutoMigrationSpec
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import org.grove.guard.installer.data.settings.local.room.dao.AppDao
import org.grove.guard.installer.data.settings.local.room.dao.ConfigDao
import org.grove.guard.installer.data.settings.local.room.dao.OperationHistoryDao
import org.grove.guard.installer.data.settings.local.room.entity.AppEntity
import org.grove.guard.installer.data.settings.local.room.entity.ConfigEntity
import org.grove.guard.installer.data.settings.local.room.entity.OperationHistoryEntity
import org.grove.guard.installer.data.settings.local.room.entity.converter.AuthorizerConverter
import org.grove.guard.installer.data.settings.local.room.entity.converter.DexoptModeConverter
import org.grove.guard.installer.data.settings.local.room.entity.converter.InstallModeConverter
import org.grove.guard.installer.data.settings.local.room.entity.converter.InstallReasonConverter
import org.grove.guard.installer.data.settings.local.room.entity.converter.InstallRequesterModeConverter
import org.grove.guard.installer.data.settings.local.room.entity.converter.InstallerModeConverter
import org.grove.guard.installer.data.settings.local.room.entity.converter.PackageSourceConverter
import org.grove.guard.installer.data.settings.local.room.entity.converter.StringListConverter
import org.grove.guard.installer.data.settings.local.room.entity.converter.ToastModeConverter
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

const val INSTALLER_ROOM_SCHEMA_VERSION = 18

@Database(
    entities = [AppEntity::class, ConfigEntity::class, OperationHistoryEntity::class],
    version = INSTALLER_ROOM_SCHEMA_VERSION,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8, spec = InstallerRoom.Migration7To8::class),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11),
        AutoMigration(from = 11, to = 12),
        AutoMigration(from = 13, to = 14),
        AutoMigration(from = 14, to = 15),
        AutoMigration(from = 15, to = 16),
        AutoMigration(from = 16, to = 17),
        AutoMigration(from = 17, to = 18),
    ],
)
@ColumnTypeConverters(
    AuthorizerConverter::class,
    InstallModeConverter::class,
    InstallRequesterModeConverter::class,
    InstallerModeConverter::class,
    DexoptModeConverter::class,
    PackageSourceConverter::class,
    InstallReasonConverter::class,
    StringListConverter::class,
    ToastModeConverter::class,
)
abstract class InstallerRoom : RoomDatabase() {
    companion object : KoinComponent {
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override suspend fun migrate(connection: SQLiteConnection) {
                // Add new column with default value 0 (Self)
                // Use executeSQL instead of execSQL in Room 3.0
                connection.execSQL("ALTER TABLE config ADD COLUMN installer_mode INTEGER NOT NULL DEFAULT 0")
                // Update mode to 2 (Custom) for rows that already have a custom installer set
                connection.execSQL("UPDATE config SET installer_mode = 2 WHERE installer IS NOT NULL")
            }
        }

        fun createInstance(): InstallerRoom = Room.databaseBuilder(
            get(),
            InstallerRoom::class.java,
            "installer.db",
        )
            .addMigrations(MIGRATION_12_13)
            .build()
    }

    abstract val appDao: AppDao

    abstract val configDao: ConfigDao

    abstract val operationHistoryDao: OperationHistoryDao

    @DeleteColumn(tableName = "config", columnName = "allow_restricted_permissions")
    class Migration7To8 : AutoMigrationSpec
}
