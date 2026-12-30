package com.scancade.scanner.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File

@Database(
    entities = [DocumentEntity::class, PageEntity::class, ReminderEntity::class],
    version = 7,
    exportSchema = false,
)
abstract class ScancadeDatabase : RoomDatabase() {
    abstract fun dao(): ScancadeDao

    companion object {
        fun create(context: Context, name: String = "scancade.db"): ScancadeDatabase =
            Room.databaseBuilder(context, ScancadeDatabase::class.java, name).addMigrations(ADD_EDGES, ADD_SURE, ADD_CORRECTED, ADD_DATE_EDITS, ADD_SIZES, ADD_MARKS).addCallback(FindMovedPages(context)).build()

        private val ADD_EDGES = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE pages ADD COLUMN edges TEXT")
        }

        private val ADD_SURE = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE pages ADD COLUMN ocrSure TEXT")
                db.execSQL("ALTER TABLE documents ADD COLUMN typeChosen INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val ADD_CORRECTED = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE documents ADD COLUMN corrected INTEGER NOT NULL DEFAULT 0")
        }

        private val ADD_DATE_EDITS = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE documents ADD COLUMN dateEdits TEXT")
        }

        private val ADD_SIZES = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE pages ADD COLUMN ocrSizes TEXT")
        }

        private val ADD_MARKS = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE pages ADD COLUMN marks TEXT")
        }
    }

    /**
     * Pages are saved with their full path. If the scans were moved here from another place, such as a
     * copy of the app with another package name, their paths are pointed at this app's own folder.
     */
    private class FindMovedPages(context: Context) : Callback() {
        private val here = File(context.filesDir, FileStore.DOCS).path + File.separator

        override fun onOpen(db: SupportSQLiteDatabase) {
            val marker = "/files/${FileStore.DOCS}/"
            for (column in listOf("originalPath", "imagePath")) {
                db.execSQL(
                    "UPDATE pages SET $column = ? || substr($column, instr($column, ?) + ?) " +
                        "WHERE instr($column, ?) > 0 AND substr($column, 1, ?) != ?",
                    arrayOf<Any>(here, marker, marker.length, marker, here.length, here),
                )
            }
        }
    }
}
