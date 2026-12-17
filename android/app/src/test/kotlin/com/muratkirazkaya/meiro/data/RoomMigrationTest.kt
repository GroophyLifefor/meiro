package com.muratkirazkaya.meiro.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.muratkirazkaya.meiro.data.db.MeiroDatabase
import com.muratkirazkaya.meiro.data.db.RoomPersistence
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.time.Instant

/**
 * Version 2 of the database keeps who made a list the server made (the Daily Mixes). A phone with version 1 (every
 * install before) keeps its lists through the upgrade, each as the listener's own, and the new columns then hold a
 * server mix's maker and line across a restart.
 */
@RunWith(RobolectricTestRunner::class)
class RoomMigrationTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val name = "meiro-migration-test.db"
    private var db: MeiroDatabase? = null
    @After fun tearDown() { db?.close(); ctx.deleteDatabase(name) }

    /** A version 1 database exactly as Room made it (its exported schema), with one list and one track in it. */
    private fun createVersion1() {
        val schema = JSONObject(File("schemas/com.muratkirazkaya.meiro.data.db.MeiroDatabase/1.json").readText()).getJSONObject("database")
        val file = ctx.getDatabasePath(name).also { it.parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { sql ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val e = entities.getJSONObject(i)
                sql.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", e.getString("tableName")))
                e.optJSONArray("indices")?.let { ix -> for (j in 0 until ix.length()) sql.execSQL(ix.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", e.getString("tableName"))) }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) sql.execSQL(setup.getString(i))
            sql.execSQL("INSERT INTO libraries (id, position, name, createdAt, serverId, updatedAt, cover) VALUES ('l1', 0, 'Gece Sürüşü', '2026-11-21T10:00:00Z', 'srv-1', '2026-11-21T10:00:00.123456789Z', '')")
            sql.version = 1
        }
    }

    private fun open() = Room.databaseBuilder(ctx, MeiroDatabase::class.java, name).addMigrations(MeiroDatabase.MIGRATION_1_2).allowMainThreadQueries().build().also { db = it }

    @Test fun aVersion1DatabaseKeepsItsListsAndTakesServerMixesAfterTheUpgrade() {
        createVersion1()
        val store = LibraryStore(RoomPersistence(open()))
        val kept = store.list().single()
        assertEquals("Gece Sürüşü", kept.name)
        assertEquals(ListOrigin.NONE, kept.origin)
        assertFalse(kept.serverMade)
        store.addRemote("srv-dm1", "Daily Mix 1", "", Instant.parse("2026-12-17T06:00:00Z"), ListOrigin("meiro", "daily-mix-1", "A, B ve C"))
        db!!.close()

        val again = LibraryStore(RoomPersistence(open())).list()
        assertEquals(listOf("Gece Sürüşü", "Daily Mix 1"), again.map { it.name })
        assertEquals(ListOrigin("meiro", "daily-mix-1", "A, B ve C"), again[1].origin)
        assertTrue(again[1].serverMade)
    }
}
