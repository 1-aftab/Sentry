package com.aesterisks.sentry

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards the database update from version 3 to 4: the tables of 3 are all still there with the same
 * columns, and the new ones were added. Nothing is ever dropped, because there is no destructive
 * fallback in the app.
 */
class MigrationTest {
    private fun schema(version: Int): JSONObject {
        val direct = File("schemas/com.aesterisks.sentry.data.activity.ActivityDb/$version.json")
        val fromRoot = File("sentry/schemas/com.aesterisks.sentry.data.activity.ActivityDb/$version.json")
        val file = if (direct.exists()) direct else fromRoot
        assertTrue("schema $version is missing", file.exists())
        return JSONObject(file.readText()).getJSONObject("database")
    }

    private fun tables(db: JSONObject): Map<String, String> {
        val entities = db.getJSONArray("entities")
        return (0 until entities.length()).associate { i ->
            val entity = entities.getJSONObject(i)
            entity.getString("tableName") to entity.getString("createSql")
        }
    }

    /** The column names of a CREATE TABLE, in order. */
    private fun columns(sql: String): List<String> =
        Regex("`(\\w+)`").findAll(sql.substringAfter("(")).map { it.groupValues[1] }.takeWhile { it != "PRIMARY" }.toList()

    @Test fun `every version has its schema`() {
        (1..4).forEach { assertEquals(it, schema(it).getInt("version")) }
    }

    @Test fun `the update keeps every table of version three`() {
        val before = tables(schema(3))
        val after = tables(schema(4))
        assertTrue(before.isNotEmpty())
        before.forEach { (table, sql) ->
            val now = after[table]
            assertTrue("$table was lost", now != null)
            // Same columns, in the same order: no data can be misplaced.
            assertEquals("$table changed", columns(sql), columns(now!!))
        }
    }

    @Test fun `version four adds the tables of 1_9_0`() {
        val after = tables(schema(4))
        listOf("person_profiles", "chat_summaries", "chat_intros", "corrections", "open_questions").forEach {
            assertTrue("$it is missing", after.containsKey(it))
        }
        // The new data is encrypted, apart from names.
        assertTrue(after.getValue("person_profiles").contains("`profile` BLOB"))
        assertTrue(after.getValue("corrections").contains("`mine` BLOB"))
        assertTrue(after.getValue("open_questions").contains("`theirMessage` BLOB"))
        // Nothing new is indexed on a column that does not exist.
        val indices = schema(4).getJSONArray("setupQueries")
        assertTrue((0 until indices.length()).none { indices.getString(it).contains("person_profiles` (`note") })
    }
}
