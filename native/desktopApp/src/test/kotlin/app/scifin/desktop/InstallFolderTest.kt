package app.scifin.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** The MSI's uninstall, and so every update, deletes the install folder whole: it must never be the data folder. The build passes its own settings in. */
class InstallFolderTest {
    @Test fun `the MSI does not install into the data folder`() {
        val installFolder = System.getProperty("scifin.installFolder").orEmpty()
        assertFalse(installFolder.isBlank(), "the build did not pass its install folder")
        assertFalse(installFolder.equals(DATA_FOLDER, ignoreCase = true), "the MSI installs into $DATA_FOLDER, the data folder")
    }

    @Test fun `the installer does not let the data folder be picked`() = assertEquals("false", System.getProperty("scifin.dirChooser"))
}
