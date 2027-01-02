package app.scifin

import android.app.Application
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import app.scifin.ui.tokensFor
import androidx.activity.result.contract.ActivityResultContracts
import app.scifin.app.AppStore
import app.scifin.app.Files
import app.scifin.app.PickedFile
import android.view.WindowManager
import android.content.Intent
import android.provider.DocumentsContract
import app.scifin.app.CopyFolder
import app.scifin.data.NewerStoreException
import app.scifin.data.sciFinDamageNotice
import app.scifin.i18n.tr
import app.scifin.data.sciFinLocalCopies
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import app.scifin.ui.SciFinApp
import app.scifin.ui.screens.NewerStoreScreen
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** §2.5: the touch target minimum on Android. */
private const val TARGET_DP = 48

/**
 * Holds the store for as long as the person is in the app, across rotation, a dark-mode flip, a
 * font-scale or locale change -- the route stack, an open sheet, an import under review and an
 * editor's draft all survive, and §3.9's catch-up runs once per process, not once per
 * recreation. Its [files] forwards to whichever Activity is current.
 */
class StoreViewModel(app: Application) : AndroidViewModel(app) {
    private val sciFin = app as SciFinApplication
    val files = ForwardingFiles()

    /** The open dialogs' answers, held here: after a rotation the result reaches the next Activity's launcher. */
    var pendingPermission: CompletableDeferred<Boolean>? = null
    var pendingOpen: CompletableDeferred<Uri?>? = null
    var pendingSave: CompletableDeferred<Uri?>? = null
    var pendingTree: CompletableDeferred<Uri?>? = null

    /**
     * Built off the main thread: opening the store runs §12's quick_check and snapshot, both whole-file passes.
     * Null when a newer version wrote the store (§12 rule 6).
     */
    val store: Deferred<AppStore?> = viewModelScope.async {
        val db = try { withContext(Dispatchers.IO) { sciFin.db } } catch (_: NewerStoreException) { return@async null }
        AppStore(sciFin.session, db, viewModelScope, files, sciFinDamageNotice(app), sciFinLocalCopies(app)).also { s -> viewModelScope.launch { s.start() } }
    }
}

/** A [Files] with no dialog of its own: the current Activity lends it one, and takes it back when it goes. */
class ForwardingFiles : Files {
    @Volatile var host: Files? = null
    override suspend fun open(extensions: List<String>): PickedFile? = host?.open(extensions)
    override suspend fun save(suggestedName: String, text: String): Boolean = host?.save(suggestedName, text) ?: false
    override suspend fun pickFolder(): CopyFolder? = host?.pickFolder()
}

/**
 * The Android host. Owns the ActivityResult launchers the scheduler's permission request and the
 * Storage Access Framework need (§11.5, §4.7, §4.3), and shows the app; the store, the database
 * and the session outlive it (above, and [SciFinApplication]).
 * §2.5: the touch target minimum is 48dp here. The frame draws edge to edge -- the palette's
 * `bg` runs under both system bars and the bar glyphs follow the app's own light/dark
 * resolution, not the OS theme.
 */
class MainActivity : ComponentActivity() {

    private val vm: StoreViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.pendingPermission?.complete(granted); vm.pendingPermission = null
    }

    // §4.7's backup and §4.3's import go through the Storage Access Framework: the person picks the place, the app never sees a path
    private val openLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> vm.pendingOpen?.complete(uri); vm.pendingOpen = null }
    private val saveLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> vm.pendingSave?.complete(uri); vm.pendingSave = null }
    private val treeLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> vm.pendingTree?.complete(uri); vm.pendingTree = null }
    private val files = object : Files {
        override suspend fun open(extensions: List<String>): PickedFile? {
            val d = CompletableDeferred<Uri?>(); vm.pendingOpen = d
            openLauncher.launch(arrayOf("*/*"))
            val uri = d.await() ?: return null
            // the application's resolver: after a rotation this Activity may be gone; IO, as a cloud provider can be slow
            val resolver = application.contentResolver
            return withContext(Dispatchers.IO) {
                val name = resolver.query(uri, null, null, null, null)?.use { c -> val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (c.moveToFirst() && i >= 0) c.getString(i) else null } ?: "file"
                val text = resolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return@withContext null
                PickedFile(name, text)
            }
        }
        override suspend fun save(suggestedName: String, text: String): Boolean {
            val d = CompletableDeferred<Uri?>(); vm.pendingSave = d
            saveLauncher.launch(suggestedName)
            val uri = d.await() ?: return false
            val resolver = application.contentResolver
            return withContext(Dispatchers.IO) {
                resolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
            }
        }

        /** §4.7's automatic copy: a folder, with access kept across restarts so the daily task can write to it. */
        override suspend fun pickFolder(): CopyFolder? {
            val d = CompletableDeferred<Uri?>(); vm.pendingTree = d
            treeLauncher.launch(null)
            val uri = d.await() ?: return null
            val resolver = application.contentResolver
            return withContext(Dispatchers.IO) {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                val doc = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
                val name = runCatching {
                    resolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull() ?: uri.lastPathSegment.orEmpty().substringAfterLast(':').ifEmpty { tr("Chosen folder") }
                CopyFolder(uri.toString(), name)
            }
        }
    }

    private val requester: suspend (String) -> Unit = { permission ->
        val d = CompletableDeferred<Boolean>(); vm.pendingPermission = d
        permissionLauncher.launch(permission); d.await()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        (application as SciFinApplication).scheduler.permissionRequester = requester
        vm.files.host = files

        lifecycleScope.launch {
            val store: AppStore = vm.store.await() ?: run {
                setContent { NewerStoreScreen(targetDp = TARGET_DP, onClose = ::finish) }
                return@launch
            }
            // Back closes a sheet, then pops a push while there is one; at a tab root the callback is simply off and the
            // system decides. Enabled from state, never switched off inside the handler: Android 12+ backgrounds the
            // root activity rather than finishing it.
            val back = onBackPressedDispatcher.addCallback(this@MainActivity) { store.back() }
            launch { repeatOnLifecycle(Lifecycle.State.STARTED) { store.state.collect { back.isEnabled = store.handlesBack(it) } } }
            // §4.7: while a PIN is set, the recent-apps preview shows nothing and screenshots are refused
            launch {
                store.state.map { it.lock != null }.distinctUntilChanged().collect { on ->
                    if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            setContent {
                val state by store.state.collectAsState()
                val dark = tokensFor(state.settings, isSystemInDarkTheme(), TARGET_DP).dark
                val view = LocalView.current
                SideEffect {
                    WindowCompat.getInsetsController(window, view).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
                }
                SciFinApp(store, targetDp = TARGET_DP)
            }
        }
    }

    /** §4.7: the permission is re-read whenever the app comes back -- it may have been changed in system settings meanwhile. */
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { vm.store.await()?.refreshPermission() }
    }

    /**
     * §4.7's "lock after leaving": leaving is the Activity going out of sight -- another app, Home, the screen
     * off -- not a notification shade or a dialog over it, and not a rotation. The store ignores its own file pickers.
     */
    override fun onStart() {
        super.onStart()
        lifecycleScope.launch { vm.store.await()?.appReturned() }
    }

    override fun onStop() {
        if (!isChangingConfigurations) lifecycleScope.launch { vm.store.await()?.appLeft() }
        super.onStop()
    }

    override fun onDestroy() {
        // an outstanding dialog belongs to this instance unless it is only being recreated (its result then reaches the
        // next one): answer "cancelled" rather than leave its caller waiting forever
        if (!isChangingConfigurations) {
            vm.pendingOpen?.complete(null); vm.pendingSave?.complete(null); vm.pendingTree?.complete(null); vm.pendingPermission?.complete(false)
            vm.pendingOpen = null; vm.pendingSave = null; vm.pendingTree = null; vm.pendingPermission = null
        }
        if (vm.files.host === files) vm.files.host = null
        (application as SciFinApplication).scheduler.let { if (it.permissionRequester === requester) it.permissionRequester = null }
        super.onDestroy()
    }
}
