// :desktopApp -- the Windows host (§1). A Compose Desktop window over :shared, packaged as a
// per-user MSI. The shape of nativeDistributions follows Builds/Tendril's proven build.
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.jetbrains.compose)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.kotlinx.coroutines.swing)
    testImplementation(kotlin("test"))
    testImplementation(libs.junit)
}

// §2.7: tests run in English whatever the machine's language (the app follows the device once Italian ships)
tasks.withType<Test> {
    useJUnit()
    systemProperty("user.language", "en")
    systemProperty("user.country", "US")
}

compose.desktop {
    application {
        mainClass = "app.scifin.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Sci-Fin"
            // The installer's own version, not the project's. Raised for every MSI that is installed anywhere:
            // Windows refuses another build of the same version, and a lower one is not refused, it replaces the newer.
            packageVersion = "1.0.1"
            windows {
                // The folder under %LOCALAPPDATA% the app installs to. Never "Sci-Fin", jpackage's default and the
                // data folder (Main.kt): an uninstall, and so every update, deletes the install folder with all it
                // holds. One plain name: a nested path fails in WiX.
                installationPath = "SciFinApp"
                // on by default: the installer's folder page, where the data folder could be picked again
                dirChooser = false
                // Must never change once any build has been installed anywhere.
                upgradeUuid = "3f0c4a6e-9b7d-4c1e-8a2f-5d6e7f8a9b0c"
                menuGroup = "Sci-Fin"
                // the exe's and shortcut's icon, 16-256px frames from tools/build_icon.py
                iconFile.set(project.file("icon/sci-fin.ico"))
                shortcut = true
                perUserInstall = true
            }
        }
    }
}

// for InstallFolderTest; down here because the settings above must be set before they are read
tasks.withType<Test> {
    val packaging = compose.desktop.application.nativeDistributions
    systemProperty("scifin.installFolder", packaging.windows.installationPath ?: packaging.packageName ?: project.name)
    systemProperty("scifin.dirChooser", packaging.windows.dirChooser)
}
