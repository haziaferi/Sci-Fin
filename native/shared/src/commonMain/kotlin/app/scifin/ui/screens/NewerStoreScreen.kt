package app.scifin.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import app.scifin.i18n.I18n
import app.scifin.i18n.tr
import app.scifin.model.Settings
import app.scifin.ui.LocalTokens
import app.scifin.ui.LocalWidthClass
import app.scifin.ui.SciFinTheme
import app.scifin.ui.components.Button
import app.scifin.ui.components.SheetScaffold
import app.scifin.ui.screenScale
import app.scifin.ui.tokensFor
import app.scifin.ui.widthClassOf

/**
 * §12 rule 6: shown instead of the app when the store was written by a newer version. No store is open
 * behind it, so the look is the default one and the language the device's.
 */
@Composable
fun NewerStoreScreen(targetDp: Int, systemDark: Boolean = isSystemInDarkTheme(), onClose: () -> Unit) {
    val language = I18n.preview ?: I18n.device()
    if (I18n.current != language) I18n.current = language
    val settings = Settings(profileId = "")
    BoxWithConstraints(Modifier.fillMaxSize().background(tokensFor(settings, systemDark, targetDp).palette.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        SciFinTheme(tokensFor(settings, systemDark, targetDp, screenScale(maxWidth.value), LocalDensity.current.fontScale)) {
            CompositionLocalProvider(LocalWidthClass provides widthClassOf(maxWidth.value)) {
                SheetScaffold(title = tr("Sci-Fin can’t open its data"), onDismiss = null) {
                    val t = LocalTokens.current
                    Column(verticalArrangement = Arrangement.spacedBy(t.spacing.gap * 1.5f)) {
                        Text(
                            tr("This data was made by a newer version of the app. Nothing was changed. Install the newest version to open it."),
                            color = t.palette.txt2, fontSize = t.type.body, lineHeight = t.type.body * 1.5f,
                        )
                        Button(tr("Close"), modifier = Modifier.fillMaxWidth()) { onClose() }
                    }
                }
            }
        }
    }
}
