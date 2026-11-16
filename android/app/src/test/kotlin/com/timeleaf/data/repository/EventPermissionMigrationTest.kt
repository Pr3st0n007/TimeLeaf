package com.timeleaf.data.repository

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.data.db.MIGRATION_17_18
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class EventPermissionMigrationTest {
    @Test
    fun `permission block defaults to false for existing local events`() {
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(
            ApplicationProvider.getApplicationContext(),
        ).callback(object : SupportSQLiteOpenHelper.Callback(17) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE events (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL)",
                )
                db.execSQL("INSERT INTO events (id, title) VALUES ('cached', 'Cached event')")
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }).build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)

        helper.use { databaseHelper ->
            val database = databaseHelper.writableDatabase
            MIGRATION_17_18.migrate(database)
            database.query("SELECT title, permissionBlocked FROM events WHERE id = 'cached'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Cached event", cursor.getString(0))
                assertEquals(0, cursor.getInt(1))
            }
        }
    }
}
