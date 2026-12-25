package fr.delaguila.sunoexporter

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.delaguila.sunoexporter.ui.SunoViewModel
import fr.delaguila.sunoexporter.ui.components.JobProgressBanner
import fr.delaguila.sunoexporter.ui.components.MiniPlayerBar
import fr.delaguila.sunoexporter.ui.screens.AccountScreen
import fr.delaguila.sunoexporter.ui.screens.FilesScreen
import fr.delaguila.sunoexporter.ui.screens.LibraryScreen
import fr.delaguila.sunoexporter.ui.theme.LocalSunoColors
import fr.delaguila.sunoexporter.ui.theme.SunoExporterTheme

private enum class AppTab(val labelRes: Int, val icon: ImageVector) {
    LIBRARY(R.string.tab_library, Icons.Rounded.LibraryMusic),
    FILES(R.string.tab_files, Icons.Rounded.Folder),
    ACCOUNT(R.string.tab_account, Icons.Rounded.ManageAccounts)
}

class MainActivity : ComponentActivity() {

    private val viewModel: SunoViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        viewModel.reloadFiles()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNeededPermissions()

        setContent {
            val accountState by viewModel.account.collectAsStateWithLifecycle()
            val darkTheme = when (accountState.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }

            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        )
                    },
                    navigationBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        )
                    }
                )
                onDispose {}
            }

            SunoExporterTheme(themeMode = accountState.themeMode) {
                SunoExporterApp(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.reloadFiles()
    }

    override fun onStop() {
        Player.stop()
        super.onStop()
    }

    private fun requestNeededPermissions() {
        val needed = buildList {
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            val audioPerm = if (Build.VERSION.SDK_INT >= 33) {
                Manifest.permission.READ_MEDIA_AUDIO
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
            if (checkSelfPermission(audioPerm) != PackageManager.PERMISSION_GRANTED) {
                add(audioPerm)
            }
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }
}

@Composable
private fun SunoExporterApp(viewModel: SunoViewModel) {
    val context = LocalContext.current
    val libraryState by viewModel.library.collectAsStateWithLifecycle()
    val filesState by viewModel.files.collectAsStateWithLifecycle()
    val accountState by viewModel.account.collectAsStateWithLifecycle()
    val playerState by Player.stateFlow.collectAsStateWithLifecycle()
    val jobState by ExportService.state.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(AppTab.LIBRARY) }
    val snackbarHostState = remember { SnackbarHostState() }

    // Completion dialog state
    var seenFinishAt by remember { mutableLongStateOf(jobState.finishedAt) }
    var completedJob by remember { mutableStateOf<JobState?>(null) }

    LaunchedEffect(jobState.finishedAt, jobState.running) {
        if (!jobState.running && jobState.finishedAt > seenFinishAt && jobState.message.isNotEmpty()) {
            seenFinishAt = jobState.finishedAt
            viewModel.reloadFiles()
            completedJob = jobState
        }
    }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val loginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.onLoginCompleted()
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (!uris.isNullOrEmpty()) viewModel.importDocuments(uris)
    }

    val pickFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) viewModel.setExportTreeUri(uri)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Column {
                MiniPlayerBar(
                    playerState = playerState,
                    onTogglePause = { Player.togglePauseResume() },
                    onSeek = { Player.seekTo(it) },
                    onStop = { Player.stop() }
                )
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    AppTab.entries.forEach { tab ->
                        val selected = currentTab == tab
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                currentTab = tab
                                if (tab == AppTab.FILES) viewModel.reloadFiles()
                            },
                            icon = {
                                if (tab == AppTab.FILES && filesState.sourceCount > 0) {
                                    BadgedBox(
                                        badge = {
                                            Badge {
                                                Text(filesState.sourceCount.toString())
                                            }
                                        }
                                    ) {
                                        Icon(tab.icon, contentDescription = null)
                                    }
                                } else {
                                    Icon(tab.icon, contentDescription = null)
                                }
                            },
                            label = { Text(stringResource(tab.labelRes)) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            JobProgressBanner(
                jobState = jobState,
                onCancel = { ExportService.cancel(context) }
            )

            Crossfade(
                targetState = currentTab,
                label = "tab_crossfade",
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f)
            ) { tab ->
                when (tab) {
                    AppTab.LIBRARY -> LibraryScreen(
                        state = libraryState,
                        playerState = playerState,
                        onRefresh = { viewModel.loadWorkspaces() },
                        onSelectWorkspace = { viewModel.selectWorkspace(it) },
                        onSearchChange = { viewModel.updateSearch(it) },
                        onToggleClip = { viewModel.toggleClipSelection(it) },
                        onToggleSelectAll = { viewModel.toggleSelectAllVisibleClips() },
                        onClearSelection = { viewModel.clearClipSelection() },
                        onExportSelected = { viewModel.exportSelectedClips() },
                        onExportSingle = { viewModel.exportSingleClip(it) },
                        onTogglePlay = { viewModel.togglePlayClip(it) },
                        onLoadMore = { viewModel.loadMoreClips() },
                        onOpenLogin = {
                            loginLauncher.launch(Intent(context, LoginActivity::class.java))
                        }
                    )

                    AppTab.FILES -> FilesScreen(
                        state = filesState,
                        playerState = playerState,
                        onRefresh = { viewModel.reloadFiles() },
                        onImportClick = { importLauncher.launch(arrayOf("*/*")) },
                        onChooseFolderClick = { pickFolderLauncher.launch(null) },
                        onFilterChange = { viewModel.setFileFilter(it) },
                        onToggleSelect = { viewModel.toggleFileSelection(it) },
                        onToggleSelectAllAudio = { viewModel.toggleSelectAllAudioFiles() },
                        onConvertSelected = { viewModel.convertSelectedFiles() },
                        onDeleteFile = { viewModel.deleteFile(it) },
                        onTogglePlayFile = { viewModel.togglePlayFile(it) },
                        onLoadSidecar = { viewModel.loadSidecarPreview(it) },
                        onShowMessage = { viewModel.emitMessage(it) }
                    )

                    AppTab.ACCOUNT -> AccountScreen(
                        state = accountState,
                        onLoginClick = {
                            loginLauncher.launch(Intent(context, LoginActivity::class.java))
                        },
                        onLogoutClick = { viewModel.logout() },
                        onThemeModeChange = { viewModel.setThemeMode(it) },
                        onFilenamePatternChange = { viewModel.setFilenamePattern(it) },
                        onChooseFolderClick = { pickFolderLauncher.launch(null) },
                        onResetFolderClick = { viewModel.resetExportFolder() },
                        onDeleteSourcesChange = { viewModel.setDeleteSourcesAfterConvert(it) },
                        onSaveManualCookie = { viewModel.saveManualCookie(it) }
                    )
                }
            }
        }
    }

    completedJob?.let { job ->
        val extColors = LocalSunoColors.current
        val hasErrors = job.errors.isNotEmpty()
        AlertDialog(
            onDismissRequest = {
                completedJob = null
                ExportService.clearStatus()
            },
            icon = {
                Icon(
                    imageVector = if (hasErrors) Icons.Rounded.WarningAmber else Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = if (hasErrors) MaterialTheme.colorScheme.error else extColors.success
                )
            },
            title = { Text(job.message) },
            text = {
                Text(
                    if (!hasErrors) "Traitement terminé sans aucune erreur."
                    else job.errors.joinToString("\n").take(1000)
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        completedJob = null
                        ExportService.clearStatus()
                    }
                ) {
                    Text("OK")
                }
            }
        )
    }
}
