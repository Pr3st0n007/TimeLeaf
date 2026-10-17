package com.timeleaf.data.repository

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.data.db.Converters
import com.timeleaf.data.db.MIGRATION_7_8
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class EventParticipationMigrationTest {
    @Test
    fun `participation columns preserve existing drafts and use empty safe defaults`() {
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(ApplicationProvider.getApplicationContext<Context>())
            .callback(object : SupportSQLiteOpenHelper.Callback(7) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE events (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL)")
                    db.execSQL("INSERT INTO events (id, title) VALUES ('draft', 'Unsynced draft')")
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
        try {
            val database = helper.writableDatabase
            MIGRATION_7_8.migrate(database)
            database.query("SELECT title, participantIds, participantsVisible FROM events WHERE id = 'draft'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Unsynced draft", cursor.getString(0))
                assertEquals("[]", cursor.getString(1))
                assertEquals(0, cursor.getInt(2))
            }
            val converters = Converters()
            assertEquals(listOf("first", "second"), converters.toStringList(converters.fromStringList(listOf("first", "second"))))
        } finally {
            helper.close()
        }
    }
}