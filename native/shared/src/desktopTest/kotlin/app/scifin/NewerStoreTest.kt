@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.scifin

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.use
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import app.scifin.app.AppSession
import app.scifin.data.NewerStoreException
import app.scifin.data.SciFinDatabase
import app.scifin.data.buildSciFinDatabase
import app.scifin.data.finishBuilding
import app.scifin.i18n.I18n
import app.scifin.i18n.Language
import app.scifin.model.SCHEMA_VERSION
import app.scifin.model.Theme
import app.scifin.ui.screens.NewerStoreScreen
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** §12 rule 6: a store written by a newer version is refused whole, never emptied. */
class NewerStoreTest {
    private val driver = BundledSQLiteDriver()
    private val newer = SCHEMA_VERSION + 1

    @AfterTest fun english() { I18n.preview = null; I18n.current = Language.EN }

    private suspend fun store(): File {
        val file = File(Files.createTempDirectory("scifin-newer").toFile(), "scifin.db")
        val db = buildSciFinDatabase(file)
        AppSession(db, RecordingScheduler(), FakeClock(LocalDate(2027, 1, 1)), Ids("n")::next).createProfile("Ana", Theme.SWISS_BLUE, first = true)
        db.close()
        return file
    }

    /** A store with one Profile in it, marked as a later version's. */
    private suspend fun newerStore(): File = store().also { file ->
        val c = driver.open(file.absolutePath)
        c.execSQL("PRAGMA user_version = $newer")
        c.close()
    }

    private fun profileNames(file: File): List<String> {
        val c = driver.open(file.absolutePath)
        try {
            val s = c.prepare("SELECT name FROM profiles")
            try { return buildList { while (s.step()) add(s.getText(0)) } } finally { s.close() }
        } finally { c.close() }
    }

    @Test fun `opening a newer store is refused and changes nothing on disk`() = runTest {
        val file = newerStore()
        val before = file.readBytes()
        val beside = file.parentFile.list()!!.toSet()
        assertEquals(newer, assertFailsWith<NewerStoreException> { buildSciFinDatabase(file) }.stored)
        assertContentEquals(before, file.readBytes())
        assertEquals(beside, file.parentFile.list()!!.toSet())                    // no snapshot, no damage marker, no log left
        assertEquals(listOf("Ana"), profileNames(file))
    }

    @Test fun `a newer version still sitting in the write-ahead log is seen`() = runTest {
        val file = store()
        val held = driver.open(file.absolutePath)                                 // held open, so the log is not folded in
        try {
            held.execSQL("PRAGMA user_version = $newer")
            assertEquals(SCHEMA_VERSION, file.readBytes()[63].toInt(), "the header should still be behind")
            assertFailsWith<NewerStoreException> { buildSciFinDatabase(file) }
        } finally { held.close() }
        assertEquals(listOf("Ana"), profileNames(file))
    }

    /** What is left when the version could not be read beforehand: Room's own downgrade, rolled back. */
    @Test fun `Room itself refuses the downgrade and keeps the rows`() = runTest {
        val file = newerStore()
        val db = Room.databaseBuilder<SciFinDatabase>(name = file.absolutePath).finishBuilding(driver)
        try { assertEquals(newer, assertFailsWith<NewerStoreException> { db.dao().profiles() }.stored) } finally { db.close() }
        assertEquals(listOf("Ana"), profileNames(file))
    }

    @Test fun `a store at this version still opens`() = runTest {
        val db = buildSciFinDatabase(store())
        try { assertEquals(listOf("Ana"), db.dao().profiles().map { it.name }) } finally { db.close() }
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> = semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = true) }
    private fun SemanticsNode.texts(): List<String> = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    @Test fun `the screen says so in both languages, and Close is its one action`() {
        val out = File("build/screen-renders").apply { mkdirs() }
        val said = mapOf(
            Language.EN to listOf("Sci-Fin can’t open its data", "This data was made by a newer version of the app. Nothing was changed. Install the newest version to open it.", "Close"),
            Language.IT to listOf("Sci-Fin non riesce ad aprire i suoi dati", "Questi dati sono stati creati da una versione più recente dell’app. Non è cambiato nulla. Installa la versione più recente per aprirli.", "Chiudi"),
        )
        for ((language, expected) in said) for ((w, h, dark) in listOf(Triple(360, 780, false), Triple(1084, 721, true))) {
            I18n.preview = language
            var closed = 0
            ImageComposeScene(width = w, height = h).use { scene ->
                scene.setContent { NewerStoreScreen(targetDp = 48, systemDark = dark) { closed++ } }
                scene.render(); scene.render(16_000_000)
                assertEquals(expected, scene.nodes().flatMap { it.texts() }, "$language at $w")
                val actions = scene.nodes().mapNotNull { n -> n.config.getOrNull(SemanticsActions.OnClick)?.action }
                assertEquals(1, actions.size)
                assertTrue(actions.single().invoke())
                File(out, "newer-store-${language.tag}-$w.png").writeBytes(scene.render(32_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
            assertEquals(1, closed)
        }
    }
}
