package fr.delaguila.sunoexporter.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.CookieManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.delaguila.sunoexporter.ClerkAuth
import fr.delaguila.sunoexporter.Clip
import fr.delaguila.sunoexporter.ExportService
import fr.delaguila.sunoexporter.Player
import fr.delaguila.sunoexporter.Prefs
import fr.delaguila.sunoexporter.Sidecar
import fr.delaguila.sunoexporter.Store
import fr.delaguila.sunoexporter.StoredFile
import fr.delaguila.sunoexporter.SunoApi
import fr.delaguila.sunoexporter.ThemeMode
import fr.delaguila.sunoexporter.Workspace
import fr.delaguila.sunoexporter.parseSessionCookie
import fr.delaguila.sunoexporter.sessionCookie
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class FileFilter {
    ALL, SOURCES, MP3, LYRICS
}

sealed interface ApiStatus {
    data object Idle : ApiStatus
    data object Checking : ApiStatus
    data class Connected(val workspaceCount: Int) : ApiStatus
    data class Error(val message: String) : ApiStatus
}

data class LibraryUiState(
    val isLoggedIn: Boolean = false,
    val workspaces: List<Workspace> = emptyList(),
    val selectedWorkspaceId: String? = null,
    val clips: List<Clip> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val searchQuery: String = "",
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val error: String? = null
) {
    val visibleClips: List<Clip>
        get() {
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) return clips
            return clips.filter {
                it.title.lowercase().contains(q) ||
                    it.artist.lowercase().contains(q) ||
                    it.tags.lowercase().contains(q) ||
                    it.model.lowercase().contains(q)
            }
        }
}

data class FilesUiState(
    val files: List<StoredFile> = emptyList(),
    val selectedUris: Set<String> = emptySet(),
    val filter: FileFilter = FileFilter.ALL,
    val folderLabel: String = "Téléchargements/SunoExport",
    val isLoading: Boolean = false
) {
    val sourceCount: Int get() = files.count { it.ext in setOf("m4a", "wav") }
    val mp3Count: Int get() = files.count { it.ext == "mp3" }
    val lyricsCount: Int get() = files.count { it.ext in setOf("txt", "lrc") }
    val totalBytes: Long get() = files.sumOf { it.size }

    val filteredFiles: List<StoredFile>
        get() = when (filter) {
            FileFilter.ALL -> files
            FileFilter.SOURCES -> files.filter { it.ext in setOf("m4a", "wav") }
            FileFilter.MP3 -> files.filter { it.ext == "mp3" }
            FileFilter.LYRICS -> files.filter { it.ext in setOf("txt", "lrc") }
        }
}

data class AccountUiState(
    val isLoggedIn: Boolean = false,
    val remainingDays: Long? = null,
    val apiStatus: ApiStatus = ApiStatus.Idle,
    val filenamePattern: String = "title_artist",
    val folderLabel: String = "Téléchargements/SunoExport",
    val hasCustomFolder: Boolean = false,
    val deleteSourcesAfterConvert: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM
)

data class SidecarPreview(
    val fileName: String,
    val rawText: String,
    val meta: Sidecar.Meta?
)

class SunoViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx get() = getApplication<Application>()
    private val api = SunoApi(app)

    private val clipMap = LinkedHashMap<String, Clip>()
    private val cursors = HashMap<String, String?>()
    private val doneWorkspaces = HashSet<String>()

    private val _library = MutableStateFlow(LibraryUiState())
    val library: StateFlow<LibraryUiState> = _library.asStateFlow()

    private val _files = MutableStateFlow(FilesUiState())
    val files: StateFlow<FilesUiState> = _files.asStateFlow()

    private val _account = MutableStateFlow(AccountUiState())
    val account: StateFlow<AccountUiState> = _account.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    init {
        refreshAccountState(checkApi = true)
        reloadFiles()
        if (ctx.sessionCookie() != null) {
            loadWorkspaces()
        }
    }

    fun emitMessage(msg: String) {
        _messages.tryEmit(msg)
    }

    // --- Account & Preferences ---

    fun refreshAccountState(checkApi: Boolean = true) {
        val session = ctx.sessionCookie()
        val loggedIn = session != null
        val remaining = session?.let { token ->
            val exp = ClerkAuth.decodeJwt(token)?.exp ?: 0L
            if (exp > 0L) ((exp - System.currentTimeMillis() / 1000) / 86400).coerceAtLeast(0) else null
        }
        val label = Store.folderLabel(ctx)
        _account.update {
            it.copy(
                isLoggedIn = loggedIn,
                remainingDays = remaining,
                apiStatus = if (!loggedIn) ApiStatus.Idle else if (checkApi) ApiStatus.Checking else it.apiStatus,
                filenamePattern = Prefs.filenamePattern(ctx),
                folderLabel = label,
                hasCustomFolder = Prefs.exportTreeUri(ctx) != null,
                deleteSourcesAfterConvert = Prefs.deleteSourcesAfterConvert(ctx),
                themeMode = Prefs.themeMode(ctx)
            )
        }
        _library.update { it.copy(isLoggedIn = loggedIn) }
        _files.update { it.copy(folderLabel = label) }

        if (loggedIn && checkApi) {
            viewModelScope.launch {
                try {
                    val ws = api.workspaces()
                    _account.update { it.copy(apiStatus = ApiStatus.Connected(ws.size)) }
                    if (_library.value.workspaces.isEmpty()) {
                        applyWorkspaces(ws)
                    }
                } catch (e: Exception) {
                    _account.update { it.copy(apiStatus = ApiStatus.Error(e.message ?: "Erreur réseau")) }
                }
            }
        }
    }

    fun onLoginCompleted() {
        refreshAccountState(checkApi = true)
        if (ctx.sessionCookie() != null) {
            loadWorkspaces()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        Prefs.setThemeMode(ctx, mode)
        _account.update { it.copy(themeMode = mode) }
    }

    fun setFilenamePattern(pattern: String) {
        Prefs.setFilenamePattern(ctx, pattern)
        _account.update { it.copy(filenamePattern = pattern) }
    }

    fun setDeleteSourcesAfterConvert(delete: Boolean) {
        Prefs.setDeleteSourcesAfterConvert(ctx, delete)
        _account.update { it.copy(deleteSourcesAfterConvert = delete) }
    }

    fun setExportTreeUri(uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, flags) }
        Prefs.setExportTreeUri(ctx, uri.toString())
        val label = Store.folderLabel(ctx)
        _account.update { it.copy(folderLabel = label, hasCustomFolder = true) }
        _files.update { it.copy(folderLabel = label) }
        emitMessage("Dossier d'export : $label")
        reloadFiles()
    }

    fun resetExportFolder() {
        Prefs.exportTreeUri(ctx)?.let { s ->
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(s), flags) }
        }
        Prefs.setExportTreeUri(ctx, null)
        val label = Store.folderLabel(ctx)
        _account.update { it.copy(folderLabel = label, hasCustomFolder = false) }
        _files.update { it.copy(folderLabel = label) }
        emitMessage("Dossier d'export : $label")
        reloadFiles()
    }

    fun saveManualCookie(rawInput: String): Boolean {
        var text = rawInput.trim()
        if (text.contains("__session=")) {
            text = parseSessionCookie(text) ?: text
        }
        return if (ClerkAuth.decodeJwt(text) != null) {
            Prefs.setSessionCookie(ctx, text)
            ClerkAuth.invalidate()
            emitMessage("Session enregistrée")
            refreshAccountState(checkApi = true)
            loadWorkspaces()
            true
        } else {
            emitMessage("Ce n'est pas un JWT Clerk valide")
            false
        }
    }

    fun logout() {
        Player.stop()
        Prefs.setSessionCookie(ctx, null)
        ClerkAuth.invalidate()
        runCatching {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
        }
        clipMap.clear()
        cursors.clear()
        doneWorkspaces.clear()
        _library.value = LibraryUiState(isLoggedIn = false)
        refreshAccountState(checkApi = false)
        emitMessage("Déconnecté de Suno")
    }

    // --- Library ---

    fun loadWorkspaces() {
        if (ctx.sessionCookie() == null) {
            _library.update { it.copy(isLoggedIn = false, isRefreshing = false) }
            return
        }
        _library.update { it.copy(isLoggedIn = true, isRefreshing = true, error = null) }
        viewModelScope.launch {
            try {
                val ws = api.workspaces()
                _account.update { it.copy(apiStatus = ApiStatus.Connected(ws.size)) }
                applyWorkspaces(ws)
            } catch (e: Exception) {
                _library.update { it.copy(isRefreshing = false, error = e.message ?: "Erreur réseau") }
            }
        }
    }

    private fun applyWorkspaces(ws: List<Workspace>) {
        val currentWs = _library.value.selectedWorkspaceId
        val validSelection = currentWs?.takeIf { id -> ws.any { it.id == id } }
        _library.update {
            it.copy(
                workspaces = ws,
                selectedWorkspaceId = validSelection,
                isRefreshing = false,
                error = null
            )
        }
        resetClipsAndLoad()
    }

    fun selectWorkspace(workspaceId: String?) {
        if (_library.value.selectedWorkspaceId == workspaceId) return
        _library.update { it.copy(selectedWorkspaceId = workspaceId) }
        resetClipsAndLoad()
    }

    private fun resetClipsAndLoad() {
        clipMap.clear()
        cursors.clear()
        doneWorkspaces.clear()
        _library.update {
            it.copy(
                clips = emptyList(),
                selectedIds = emptySet(),
                hasMore = it.workspaces.isNotEmpty(),
                error = null
            )
        }
        loadMoreClips()
    }

    fun loadMoreClips() {
        val state = _library.value
        if (!state.isLoggedIn || state.isLoadingMore || state.workspaces.isEmpty()) return
        val wsId = state.selectedWorkspaceId
        val remaining = if (wsId != null) {
            !doneWorkspaces.contains(wsId)
        } else {
            state.workspaces.any { !doneWorkspaces.contains(it.id) }
        }
        if (!remaining) {
            _library.update { it.copy(hasMore = false) }
            return
        }

        _library.update { it.copy(isLoadingMore = true, error = null) }
        viewModelScope.launch {
            try {
                if (wsId != null) {
                    val (page, next) = api.feedPage(wsId, cursors[wsId])
                    page.forEach { clipMap.putIfAbsent(it.id, it) }
                    if (next == null) doneWorkspaces.add(wsId) else cursors[wsId] = next
                } else {
                    for (w in state.workspaces) {
                        if (doneWorkspaces.contains(w.id)) continue
                        val (page, next) = api.feedPage(w.id, cursors[w.id])
                        page.forEach { clipMap.putIfAbsent(it.id, it) }
                        if (next == null) doneWorkspaces.add(w.id) else cursors[w.id] = next
                        break
                    }
                }
                val stillMore = if (wsId != null) {
                    !doneWorkspaces.contains(wsId)
                } else {
                    _library.value.workspaces.any { !doneWorkspaces.contains(it.id) }
                }
                _library.update {
                    it.copy(
                        clips = clipMap.values.toList(),
                        isLoadingMore = false,
                        hasMore = stillMore
                    )
                }
            } catch (e: Exception) {
                _library.update {
                    it.copy(
                        isLoadingMore = false,
                        error = e.message ?: "Erreur de chargement"
                    )
                }
            }
        }
    }

    fun updateSearch(query: String) {
        _library.update { it.copy(searchQuery = query) }
    }

    fun toggleClipSelection(clipId: String) {
        _library.update { st ->
            val next = st.selectedIds.toMutableSet()
            if (!next.add(clipId)) next.remove(clipId)
            st.copy(selectedIds = next)
        }
    }

    fun toggleSelectAllVisibleClips() {
        _library.update { st ->
            val visible = st.visibleClips
            val allSelected = visible.isNotEmpty() && visible.all { it.id in st.selectedIds }
            val next = st.selectedIds.toMutableSet()
            if (allSelected) {
                visible.forEach { next.remove(it.id) }
            } else {
                visible.forEach { next.add(it.id) }
            }
            st.copy(selectedIds = next)
        }
    }

    fun clearClipSelection() {
        _library.update { it.copy(selectedIds = emptySet()) }
    }

    fun exportSelectedClips() {
        val toExport = _library.value.selectedIds.mapNotNull { clipMap[it] }
        if (toExport.isEmpty()) return
        ExportService.exportClips(ctx, toExport)
        emitMessage("Export de ${toExport.size} piste(s) lancé")
        clearClipSelection()
    }

    fun exportSingleClip(clip: Clip) {
        ExportService.exportClips(ctx, listOf(clip))
        emitMessage("Export de « ${clip.title} » lancé")
    }

    fun togglePlayClip(clip: Clip) {
        viewModelScope.launch {
            try {
                Player.toggle(ctx, api, clip)
            } catch (e: Exception) {
                emitMessage("Lecture impossible : ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    // --- Files ---

    fun reloadFiles() {
        _files.update { it.copy(isLoading = true, folderLabel = Store.folderLabel(ctx)) }
        viewModelScope.launch(Dispatchers.IO) {
            val list = Store.list(ctx)
            val validUris = list.map { it.uri.toString() }.toSet()
            _files.update { st ->
                st.copy(
                    files = list,
                    selectedUris = st.selectedUris.intersect(validUris),
                    isLoading = false
                )
            }
        }
    }

    fun setFileFilter(filter: FileFilter) {
        _files.update { it.copy(filter = filter) }
    }

    fun toggleFileSelection(uriStr: String) {
        _files.update { st ->
            val next = st.selectedUris.toMutableSet()
            if (!next.add(uriStr)) next.remove(uriStr)
            st.copy(selectedUris = next)
        }
    }

    fun toggleSelectAllAudioFiles() {
        _files.update { st ->
            val audio = st.files.filter { it.ext in setOf("m4a", "wav") }
            val allSelected = audio.isNotEmpty() && audio.all { it.uri.toString() in st.selectedUris }
            val next = if (allSelected) emptySet() else audio.map { it.uri.toString() }.toSet()
            st.copy(selectedUris = next)
        }
    }

    fun convertSelectedFiles() {
        val uris = _files.value.selectedUris.toList()
        if (uris.isEmpty()) return
        ExportService.convertFiles(ctx, uris)
        emitMessage("Conversion de ${uris.size} fichier(s) lancée")
        _files.update { it.copy(selectedUris = emptySet()) }
    }

    fun deleteFile(file: StoredFile) {
        viewModelScope.launch(Dispatchers.IO) {
            if (Player.state.let {
                    (it is Player.State.Playing && it.clipId == file.uri.toString()) ||
                        (it is Player.State.Loading && it.clipId == file.uri.toString())
                }
            ) {
                withContext(Dispatchers.Main) { Player.stop() }
            }
            Store.delete(ctx, file.uri)
            reloadFiles()
            emitMessage("Fichier supprimé : ${file.name}")
        }
    }

    fun importDocuments(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            var imported = 0
            for (uri in uris) {
                val name = queryDisplayName(uri) ?: continue
                val mime = ctx.contentResolver.getType(uri) ?: "application/octet-stream"
                val out = Store.insert(ctx, name, mime) ?: continue
                try {
                    ctx.contentResolver.openInputStream(uri)?.use { ins ->
                        ctx.contentResolver.openOutputStream(out)?.use { ins.copyTo(it) }
                    }
                    Store.finish(ctx, out)
                    imported++
                } catch (_: Exception) {
                    Store.delete(ctx, out)
                }
            }
            reloadFiles()
            if (imported > 0) emitMessage("$imported fichier(s) importé(s)")
        }
    }

    fun togglePlayFile(file: StoredFile) {
        viewModelScope.launch {
            try {
                Player.toggleLocal(ctx, file)
            } catch (e: Exception) {
                emitMessage("Lecture impossible : ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    suspend fun loadSidecarPreview(file: StoredFile): SidecarPreview? = withContext(Dispatchers.IO) {
        val text = Store.readText(ctx, file) ?: return@withContext null
        val meta = if (file.ext == "txt") runCatching { Sidecar.parse(text) }.getOrNull() else null
        SidecarPreview(file.name, text, meta)
    }

    private fun queryDisplayName(uri: Uri): String? {
        val proj = arrayOf(OpenableColumns.DISPLAY_NAME)
        ctx.contentResolver.query(uri, proj, null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }
}
