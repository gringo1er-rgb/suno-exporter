package fr.delaguila.sunoexporter.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import fr.delaguila.sunoexporter.Player
import fr.delaguila.sunoexporter.Prefs
import fr.delaguila.sunoexporter.R
import fr.delaguila.sunoexporter.StoredFile
import fr.delaguila.sunoexporter.ThemeMode
import fr.delaguila.sunoexporter.ui.FileFilter
import fr.delaguila.sunoexporter.ui.FilesUiState
import fr.delaguila.sunoexporter.ui.SidecarPreview
import fr.delaguila.sunoexporter.ui.components.EmptyStateCard
import fr.delaguila.sunoexporter.ui.components.formatBytes
import fr.delaguila.sunoexporter.ui.theme.LocalSunoColors
import fr.delaguila.sunoexporter.ui.theme.SunoExporterTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesScreen(
    state: FilesUiState,
    playerState: Player.State,
    onRefresh: () -> Unit,
    onImportClick: () -> Unit,
    onChooseFolderClick: () -> Unit,
    onFilterChange: (FileFilter) -> Unit,
    onToggleSelect: (String) -> Unit,
    onToggleSelectAllAudio: () -> Unit,
    onConvertSelected: () -> Unit,
    onDeleteFile: (StoredFile) -> Unit,
    onTogglePlayFile: (StoredFile) -> Unit,
    onLoadSidecar: suspend (StoredFile) -> SidecarPreview?,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fileToDelete by remember { mutableStateOf<StoredFile?>(null) }
    var sidecarPreview by remember { mutableStateOf<SidecarPreview?>(null) }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 6.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.tab_files),
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "${state.files.size} fichier(s) · ${formatBytes(state.totalBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onImportClick) {
                    Icon(
                        imageVector = Icons.Rounded.FileUpload,
                        contentDescription = stringResource(R.string.import_files)
                    )
                }
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.reload)
                    )
                }
            }

            // Folder pill
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clickable(onClick = onChooseFolderClick)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = state.folderLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Changer",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Filter chips
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 2.dp)
            ) {
                item {
                    FilterChip(
                        selected = state.filter == FileFilter.ALL,
                        onClick = { onFilterChange(FileFilter.ALL) },
                        label = { Text("Tous (${state.files.size})") },
                        shape = RoundedCornerShape(12.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
                item {
                    FilterChip(
                        selected = state.filter == FileFilter.SOURCES,
                        onClick = { onFilterChange(FileFilter.SOURCES) },
                        label = { Text("À convertir (${state.sourceCount})") },
                        shape = RoundedCornerShape(12.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
                item {
                    FilterChip(
                        selected = state.filter == FileFilter.MP3,
                        onClick = { onFilterChange(FileFilter.MP3) },
                        label = { Text("MP3 (${state.mp3Count})") },
                        shape = RoundedCornerShape(12.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
                item {
                    FilterChip(
                        selected = state.filter == FileFilter.LYRICS,
                        onClick = { onFilterChange(FileFilter.LYRICS) },
                        label = { Text("Paroles (${state.lyricsCount})") },
                        shape = RoundedCornerShape(12.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
            }

            // Selection bar for convertible sources
            if (state.sourceCount > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                ) {
                    TextButton(
                        onClick = onToggleSelectAllAudio,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DoneAll,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (state.selectedUris.size == state.sourceCount && state.sourceCount > 0)
                                "Tout désélectionner"
                            else "Tout sélectionner (M4A/WAV)"
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (state.selectedUris.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "${state.selectedUris.size} prêt(s)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            val visible = state.filteredFiles
            PullToRefreshBox(
                isRefreshing = state.isLoading,
                onRefresh = onRefresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (visible.isEmpty() && !state.isLoading) {
                    EmptyStateCard(
                        icon = Icons.Rounded.FolderOpen,
                        title = if (state.files.isEmpty()) "Aucun fichier exporté" else "Aucun fichier dans ce filtre",
                        subtitle = if (state.files.isEmpty()) {
                            "Exportez des pistes depuis la Bibliothèque ou importez des paires M4A + TXT depuis votre appareil."
                        } else {
                            "Essayez un autre filtre pour afficher vos fichiers."
                        },
                        actionLabel = if (state.files.isEmpty()) stringResource(R.string.import_files) else "Voir tous les fichiers",
                        onAction = {
                            if (state.files.isEmpty()) onImportClick() else onFilterChange(FileFilter.ALL)
                        }
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 6.dp,
                            bottom = if (state.selectedUris.isNotEmpty()) 96.dp else 20.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(visible, key = { it.uri.toString() }) { file ->
                            val key = file.uri.toString()
                            val isSelected = key in state.selectedUris
                            val isPlaying = playerState is Player.State.Playing && playerState.clipId == key
                            val isLoadingAudio = playerState is Player.State.Loading && playerState.clipId == key
                            FileCard(
                                file = file,
                                selected = isSelected,
                                isPlaying = isPlaying,
                                isLoadingAudio = isLoadingAudio,
                                onClick = {
                                    when (file.ext) {
                                        "m4a", "wav" -> onToggleSelect(key)
                                        "mp3" -> openInExplorer(context, file, onShowMessage)
                                        "txt", "lrc" -> scope.launch {
                                            sidecarPreview = onLoadSidecar(file)
                                        }
                                    }
                                },
                                onToggleSelect = { onToggleSelect(key) },
                                onTogglePlay = { onTogglePlayFile(file) },
                                onOpenFolder = { openInExplorer(context, file, onShowMessage) },
                                onRequestDelete = { fileToDelete = file }
                            )
                        }
                    }
                }
            }
        }

        // Convert FAB
        AnimatedVisibility(
            visible = state.selectedUris.isNotEmpty(),
            enter = fadeIn() + scaleIn(),
            exit = fadeOut() + scaleOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
        ) {
            ExtendedFloatingActionButton(
                onClick = onConvertSelected,
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.Transform,
                        contentDescription = null
                    )
                },
                text = {
                    Text(stringResource(R.string.convert_n, state.selectedUris.size))
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(18.dp)
            )
        }
    }

    // Delete confirmation
    fileToDelete?.let { file ->
        AlertDialog(
            onDismissRequest = { fileToDelete = null },
            title = { Text("Supprimer le fichier ?") },
            text = { Text("« ${file.name} » sera supprimé définitivement du dossier d'export.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteFile(file)
                        fileToDelete = null
                    }
                ) {
                    Text("Supprimer", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { fileToDelete = null }) {
                    Text("Annuler")
                }
            }
        )
    }

    // Sidecar / Lyrics viewer bottom sheet
    sidecarPreview?.let { preview ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { sidecarPreview = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp)
            ) {
                Text(
                    text = preview.meta?.title?.ifBlank { preview.fileName } ?: preview.fileName,
                    style = MaterialTheme.typography.titleLarge
                )
                preview.meta?.let { meta ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = buildString {
                            append(meta.artist)
                            if (meta.model.isNotBlank()) append(" · ${meta.model}")
                            if (meta.syncSource.isNotBlank()) append(" · ${meta.syncSource}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (meta.tags.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = meta.tags,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(Modifier.height(14.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val content = preview.meta?.lyrics?.ifBlank { preview.rawText } ?: preview.rawText
                    Text(
                        text = content,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun FileCard(
    file: StoredFile,
    selected: Boolean,
    isPlaying: Boolean,
    isLoadingAudio: Boolean,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit,
    onTogglePlay: () -> Unit,
    onOpenFolder: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val extColors = LocalSunoColors.current
    val isConvertible = file.ext in setOf("m4a", "wav")
    val isPlayable = file.ext in setOf("m4a", "wav", "mp3")
    val badgeColor = when (file.ext) {
        "mp3" -> extColors.badgeMp3
        "txt", "lrc" -> extColors.badgeTxt
        else -> extColors.badgeM4a
    }
    val icon = when (file.ext) {
        "mp3" -> Icons.Rounded.MusicNote
        "txt", "lrc" -> Icons.Rounded.Description
        else -> Icons.Rounded.AudioFile
    }
    val typeLabel = when (file.ext) {
        "mp3" -> "MP3 taggé"
        "m4a" -> "Source M4A"
        "wav" -> "Source WAV"
        "lrc" -> "Paroles synchronisées"
        "txt" -> "Métadonnées & paroles"
        else -> file.ext.uppercase()
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = if (selected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        },
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = badgeColor.copy(alpha = 0.16f),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = badgeColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = typeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "· ${formatBytes(file.size)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (isPlayable) {
                IconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier.size(36.dp)
                ) {
                    when {
                        isLoadingAudio -> CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        isPlaying -> Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = "Arrêter",
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        else -> Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Écouter",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (file.ext == "mp3") {
                IconButton(
                    onClick = onOpenFolder,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = "Ouvrir le dossier",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (isConvertible) {
                IconButton(
                    onClick = onToggleSelect,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        contentDescription = if (selected) "Désélectionner" else "Sélectionner",
                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    )
                }
            }

            IconButton(
                onClick = onRequestDelete,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.delete_file),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

private fun openInExplorer(ctx: Context, file: StoredFile, onShowMessage: (String) -> Unit) {
    val folder: Uri? = runCatching {
        val treeUriStr = Prefs.exportTreeUri(ctx)
        if (treeUriStr != null) {
            val treeUri = Uri.parse(treeUriStr)
            val docId = DocumentsContract.getDocumentId(file.uri)
            val parent = docId.substringBeforeLast('/', "")
            if (parent.isEmpty()) treeUri
            else DocumentsContract.buildDocumentUri(treeUri.authority, parent)
        } else {
            Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2FSunoExport")
        }
    }.getOrNull()
    val openFolder = folder?.let {
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(it, "vnd.android.document/directory")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        ctx.startActivity(openFolder!!)
    } catch (_: Exception) {
        runCatching {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(file.uri, "audio/mpeg")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        }.onFailure {
            onShowMessage("Explorateur de fichiers indisponible")
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun FilesScreenPreview() {
    val sample = listOf(
        StoredFile(Uri.parse("content://test/1"), "Midnight Drift - El Gringo.m4a", 4_200_000, "audio/mp4", 3L),
        StoredFile(Uri.parse("content://test/2"), "Midnight Drift - El Gringo.txt", 1_450, "text/plain", 2L),
        StoredFile(Uri.parse("content://test/3"), "Café Pluie - El Gringo.mp3", 5_100_000, "audio/mpeg", 1L)
    )
    SunoExporterTheme(ThemeMode.DARK) {
        Surface {
            FilesScreen(
                state = FilesUiState(files = sample, selectedUris = setOf("content://test/1")),
                playerState = Player.State.Idle,
                onRefresh = {},
                onImportClick = {},
                onChooseFolderClick = {},
                onFilterChange = {},
                onToggleSelect = {},
                onToggleSelectAllAudio = {},
                onConvertSelected = {},
                onDeleteFile = {},
                onTogglePlayFile = {},
                onLoadSidecar = { null },
                onShowMessage = {}
            )
        }
    }
}
