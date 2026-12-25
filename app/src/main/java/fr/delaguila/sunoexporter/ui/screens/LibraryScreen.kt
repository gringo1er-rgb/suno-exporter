package fr.delaguila.sunoexporter.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import fr.delaguila.sunoexporter.Clip
import fr.delaguila.sunoexporter.Player
import fr.delaguila.sunoexporter.R
import fr.delaguila.sunoexporter.ThemeMode
import fr.delaguila.sunoexporter.Workspace
import fr.delaguila.sunoexporter.ui.LibraryUiState
import fr.delaguila.sunoexporter.ui.components.CoverArtThumbnail
import fr.delaguila.sunoexporter.ui.components.EmptyStateCard
import fr.delaguila.sunoexporter.ui.components.formatDurationSeconds
import fr.delaguila.sunoexporter.ui.theme.SunoExporterTheme
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    playerState: Player.State,
    onRefresh: () -> Unit,
    onSelectWorkspace: (String?) -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleClip: (String) -> Unit,
    onToggleSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onExportSelected: () -> Unit,
    onExportSingle: (Clip) -> Unit,
    onTogglePlay: (Clip) -> Unit,
    onLoadMore: () -> Unit,
    onOpenLogin: () -> Unit,
    modifier: Modifier = Modifier
) {
    var detailClip by remember { mutableStateOf<Clip?>(null) }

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
                        text = stringResource(R.string.tab_library),
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = when {
                            !state.isLoggedIn -> "Connectez votre compte Suno"
                            state.isRefreshing && state.clips.isEmpty() -> "Chargement des bibliothèques…"
                            state.clips.isEmpty() -> "${state.workspaces.size} espace(s)"
                            else -> "${state.visibleClips.size} piste(s) affichée(s)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (state.isLoggedIn) {
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.reload)
                        )
                    }
                }
            }

            if (!state.isLoggedIn) {
                EmptyStateCard(
                    icon = Icons.Rounded.CloudOff,
                    title = "Non connecté à Suno",
                    subtitle = "Connectez-vous à votre compte Suno pour parcourir vos espaces, écouter des aperçus et exporter vos créations.",
                    actionLabel = stringResource(R.string.login_button),
                    onAction = onOpenLogin
                )
            } else {
                // Search bar
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.search_hint),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    trailingIcon = {
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Effacer"
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )

                // Workspaces chips
                if (state.workspaces.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        item(key = "ws_all") {
                            FilterChip(
                                selected = state.selectedWorkspaceId == null,
                                onClick = { onSelectWorkspace(null) },
                                label = { Text("Toutes") },
                                shape = RoundedCornerShape(12.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }
                        items(state.workspaces, key = { it.id }) { ws ->
                            val label = if (ws.clipCount >= 0) "${ws.name} · ${ws.clipCount}" else ws.name
                            FilterChip(
                                selected = state.selectedWorkspaceId == ws.id,
                                onClick = { onSelectWorkspace(ws.id) },
                                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                shape = RoundedCornerShape(12.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }
                    }
                }

                // Selection toolbar
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                ) {
                    TextButton(
                        onClick = onToggleSelectAll,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DoneAll,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.select_all))
                    }

                    if (state.selectedIds.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "${state.selectedIds.size} sélectionnée(s)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onClearSelection) {
                            Text("Effacer")
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }

                // Error banner (non-blocking)
                if (state.error != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = state.error,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onRefresh) {
                                Text("Réessayer", color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                    }
                }

                val visible = state.visibleClips
                val listState = rememberLazyListState()

                val shouldLoadMore by remember(visible.size, state.hasMore, state.isLoadingMore) {
                    derivedStateOf {
                        val lastIdx = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                        state.hasMore && !state.isLoadingMore && visible.isNotEmpty() && lastIdx >= visible.size - 5
                    }
                }
                LaunchedEffect(shouldLoadMore) {
                    if (shouldLoadMore) onLoadMore()
                }

                PullToRefreshBox(
                    isRefreshing = state.isRefreshing,
                    onRefresh = onRefresh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    when {
                        visible.isEmpty() && !state.isRefreshing && !state.isLoadingMore -> {
                            if (state.searchQuery.isNotBlank()) {
                                EmptyStateCard(
                                    icon = Icons.Rounded.SearchOff,
                                    title = "Aucun résultat",
                                    subtitle = "Aucune piste ne correspond à « ${state.searchQuery} ».",
                                    actionLabel = "Effacer la recherche",
                                    onAction = { onSearchChange("") }
                                )
                            } else {
                                EmptyStateCard(
                                    icon = Icons.Rounded.LibraryMusic,
                                    title = "Aucune piste chargée",
                                    subtitle = "Tirez vers le bas pour actualiser votre bibliothèque Suno.",
                                    actionLabel = stringResource(R.string.reload),
                                    onAction = onRefresh
                                )
                            }
                        }

                        else -> {
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 4.dp,
                                    bottom = if (state.selectedIds.isNotEmpty()) 96.dp else 20.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(visible, key = { it.id }) { clip ->
                                    val isSelected = clip.id in state.selectedIds
                                    val isPlaying = playerState is Player.State.Playing && playerState.clipId == clip.id
                                    val isLoadingAudio = playerState is Player.State.Loading && playerState.clipId == clip.id
                                    ClipCard(
                                        clip = clip,
                                        selected = isSelected,
                                        isPlaying = isPlaying,
                                        isLoadingAudio = isLoadingAudio,
                                        onToggleSelect = { onToggleClip(clip.id) },
                                        onTogglePlay = { onTogglePlay(clip) },
                                        onShowDetails = { detailClip = clip }
                                    )
                                }

                                if (state.isLoadingMore) {
                                    item(key = "loader_footer") {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 18.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(28.dp),
                                                strokeWidth = 2.5.dp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Export FAB
        AnimatedVisibility(
            visible = state.selectedIds.isNotEmpty(),
            enter = fadeIn() + scaleIn(),
            exit = fadeOut() + scaleOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
        ) {
            ExtendedFloatingActionButton(
                onClick = onExportSelected,
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.CloudDownload,
                        contentDescription = null
                    )
                },
                text = {
                    Text(stringResource(R.string.export_n, state.selectedIds.size))
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(18.dp)
            )
        }
    }

    detailClip?.let { clip ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val isPlaying = playerState is Player.State.Playing && playerState.clipId == clip.id
        val isLoadingAudio = playerState is Player.State.Loading && playerState.clipId == clip.id
        ModalBottomSheet(
            onDismissRequest = { detailClip = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            TrackDetailSheetContent(
                clip = clip,
                isPlaying = isPlaying,
                isLoadingAudio = isLoadingAudio,
                onTogglePlay = { onTogglePlay(clip) },
                onExport = {
                    onExportSingle(clip)
                    detailClip = null
                }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ClipCard(
    clip: Clip,
    selected: Boolean,
    isPlaying: Boolean,
    isLoadingAudio: Boolean,
    onToggleSelect: () -> Unit,
    onTogglePlay: () -> Unit,
    onShowDetails: () -> Unit
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val border = if (selected) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = border,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onToggleSelect,
                onLongClick = onShowDetails
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)
        ) {
            CoverArtThumbnail(
                imageUrl = clip.imageUrl,
                size = 56.dp,
                cornerRadius = 12.dp,
                isPlaying = isPlaying,
                isLoading = isLoadingAudio,
                onClick = onTogglePlay
            )

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = clip.title,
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
                        text = clip.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (clip.model.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Text(
                                text = clip.model,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Text(
                        text = formatDurationSeconds(clip.duration),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (clip.tags.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = clip.tags,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onTogglePlay,
                modifier = Modifier.size(38.dp)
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
                        contentDescription = stringResource(R.string.play_desc),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            IconButton(
                onClick = onShowDetails,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = "Détails",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    modifier = Modifier.size(18.dp)
                )
            }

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
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackDetailSheetContent(
    clip: Clip,
    isPlaying: Boolean,
    isLoadingAudio: Boolean,
    onTogglePlay: () -> Unit,
    onExport: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 32.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoverArtThumbnail(
                imageUrl = clip.imageUrl,
                size = 84.dp,
                cornerRadius = 18.dp,
                isPlaying = isPlaying,
                isLoading = isLoadingAudio,
                onClick = onTogglePlay
            )
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = clip.title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = clip.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (clip.model.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = clip.model,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest
                    ) {
                        Text(
                            text = formatDurationSeconds(clip.duration),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    if (clip.createdAt.length >= 10) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Text(
                                text = clip.createdAt.take(10),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = onTogglePlay,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(if (isPlaying) "Arrêter" else "Écouter")
            }
            Button(
                onClick = onExport,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudDownload,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("Exporter")
            }
        }

        val tagList = clip.tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (tagList.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Text(
                text = "Styles & tags",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                tagList.forEach { tag ->
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = tag,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        if (clip.prompt.isNotBlank()) {
            Spacer(Modifier.height(18.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Prompt",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = clip.prompt,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (clip.lyrics.isNotBlank()) {
            Spacer(Modifier.height(18.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Paroles",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = clip.lyrics,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun LibraryScreenPreview() {
    val sampleClips = listOf(
        Clip("1", "Midnight Neon Drift", "El Gringo", "synthwave, retro, dreamy", "v4.5", 204.0, "2026-12-10", "Dreamy synth", "", "", "", "w1", JSONObject()),
        Clip("2", "Café sous la Pluie", "El Gringo", "lo-fi, jazz, acoustic", "v4.5", 168.0, "2026-12-12", "Warm piano", "", "", "", "w1", JSONObject())
    )
    SunoExporterTheme(ThemeMode.DARK) {
        Surface {
            LibraryScreen(
                state = LibraryUiState(
                    isLoggedIn = true,
                    workspaces = listOf(Workspace("w1", "Mes créations", 24), Workspace("w2", "Favoris", 8)),
                    clips = sampleClips,
                    selectedIds = setOf("1")
                ),
                playerState = Player.State.Playing("2", "Café sous la Pluie", "El Gringo"),
                onRefresh = {},
                onSelectWorkspace = {},
                onSearchChange = {},
                onToggleClip = {},
                onToggleSelectAll = {},
                onClearSelection = {},
                onExportSelected = {},
                onExportSingle = {},
                onTogglePlay = {},
                onLoadMore = {},
                onOpenLogin = {}
            )
        }
    }
}
