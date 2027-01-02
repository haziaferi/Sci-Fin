package app.scifin.desktop

import app.scifin.model.SCHEMA_VERSION
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** §12 rule 6: what both launches, with and without `--sync-notifications`, are given to work with. */
class OpenStoreTest {
    private val file = File(Files.createTempDirectory("scifin-open").toFile(), "scifin.db")
    private val lines = mutableListOf<String>()

    private fun openedOnce() {
        val db = assertNotNull(openStore(file) { lines += it })
        runBlocking { db.dao().profiles() }
        db.close()
    }

    @Test fun `a newer version's store gives no database, one line in the log, and the same file`() {
        openedOnce()
        RandomAccessFile(file, "rw").use { it.seek(60); it.writeInt(SCHEMA_VERSION + 1) }   // SQLite's user_version
        val before = file.readBytes()
        lines.clear()
        assertNull(openStore(file) { lines += it })
        assertEquals(listOf("store left alone: the store is format ${SCHEMA_VERSION + 1} and this app reads up to $SCHEMA_VERSION"), lines)
        assertContentEquals(before, file.readBytes())
    }

    @Test fun `this version's store opens, with nothing logged`() {
        openedOnce(); openedOnce()
        assertTrue(lines.isEmpty(), "$lines")
    }
}
