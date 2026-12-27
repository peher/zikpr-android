package fr.peher.zikpr.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.peher.zikpr.AppContainer
import fr.peher.zikpr.data.AlbumDetailResponse
import fr.peher.zikpr.data.ArtistDetailResponse
import fr.peher.zikpr.data.OfflineState
import fr.peher.zikpr.data.PlaylistDetailResponse
import fr.peher.zikpr.data.TrackDto
import fr.peher.zikpr.ui.SimilarSheetState
import fr.peher.zikpr.ui.components.AlbumGridCard
import fr.peher.zikpr.ui.components.TrackRow
import fr.peher.zikpr.ui.components.ZikprArtwork
import fr.peher.zikpr.ui.components.formatBytes
import fr.peher.zikpr.ui.components.formatDurationSeconds
import fr.peher.zikpr.ui.theme.ZikprBg
import fr.peher.zikpr.ui.theme.ZikprGreen
import fr.peher.zikpr.ui.theme.ZikprPrimary
import fr.peher.zikpr.ui.theme.ZikprRed
import fr.peher.zikpr.ui.theme.ZikprSurface
import fr.peher.zikpr.ui.theme.ZikprTextMuted
import kotlin.math.roundToInt

@Composable
private fun CollectionActionRow(
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onAddToQueue: () -> Unit,
    onDownloadOffline: () -> Unit,
    allDownloaded: Boolean = false,
    offlineState: OfflineState = OfflineState(),
    onCancelDownloads: (() -> Unit)? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = onPlay,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.PlayArrow, null)
                Spacer(Modifier.size(4.dp))
                Text("Lire")
            }
            FilledTonalButton(
                onClick = onShuffle,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Shuffle, null)
                Spacer(Modifier.size(4.dp))
                Text("Aléatoire")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = onAddToQueue,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text("À la file")
            }
            OutlinedButton(
                onClick = onDownloadOffline,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (allDownloaded) Icons.Rounded.CloudDone else Icons.Rounded.CloudDownload,
                    contentDescription = null,
                    tint = if (allDownloaded) ZikprGreen else ZikprPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.size(4.dp))
                Text(if (allDownloaded) "Hors-ligne ✓" else "Hors-ligne")
            }
        }
        if (offlineState.batchTotal > 0 && offlineState.downloadingPaths.isNotEmpty()) {
            val ratio = (offlineState.batchCompleted.toFloat() / offlineState.batchTotal.coerceAtLeast(1).toFloat())
                .coerceIn(0f, 1f)
            Card(
                colors = CardDefaults.cardColors(containerColor = ZikprSurface),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Téléchargement : ${offlineState.batchCompleted} / ${offlineState.batchTotal} titres",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        if (onCancelDownloads != null) {
                            TextButton(onClick = onCancelDownloads) {
                                Text("Annuler", color = ZikprRed)
                            }
                        }
                    }
                    LinearProgressIndicator(
                        progress = { ratio },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = ZikprPrimary
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumDetailScreen(
    detail: AlbumDetailResponse?,
    isLoading: Boolean,
    error: String?,
    container: AppContainer,
    currentPlayingPath: String?,
    starredPaths: Set<String>,
    downloadedPaths: Set<String>,
    autoCachedPaths: Set<String> = emptySet(),
    downloadingPaths: Set<String>,
    offlineState: OfflineState = OfflineState(),
    onCancelDownloads: () -> Unit = {},
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onToggleStarAlbum: () -> Unit,
    onPlayTracksAt: (List<TrackDto>, Int, Boolean) -> Unit,
    onAddToQueueAll: (List<TrackDto>) -> Unit,
    onDownloadAll: (List<TrackDto>, String) -> Unit,
    onToggleStarTrack: (TrackDto) -> Unit,
    onPlayNext: (TrackDto) -> Unit,
    onAddToQueue: (TrackDto) -> Unit,
    onStartRadio: (TrackDto) -> Unit,
    onFindSimilar: (TrackDto) -> Unit,
    onDownloadTrack: (TrackDto) -> Unit,
    onRemoveOffline: (TrackDto) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    detail?.album?.ifBlank { "Album" } ?: "Album",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Retour")
                }
            },
            actions = {
                if (detail != null) {
                    IconButton(onClick = onToggleStarAlbum) {
                        Icon(
                            imageVector = if (detail.starred) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = "Favori",
                            tint = if (detail.starred) ZikprRed else ZikprTextMuted
                        )
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = ZikprBg)
        )

        when {
            isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ZikprPrimary)
            }

            error != null -> Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(error, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(10.dp))
                Button(onClick = onRetry) { Text("Réessayer") }
            }

            detail != null -> {
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            ZikprArtwork(
                                coverOrTrackPath = detail.coverPath.ifBlank { detail.tracks.firstOrNull()?.path.orEmpty() },
                                offlineFile = detail.tracks.firstOrNull()?.let { container.offlineCache.localCoverFileOrNull(it.path) },
                                container = container,
                                contentDescription = detail.album,
                                cornerRadius = 18.dp,
                                sizePx = 800,
                                modifier = Modifier.size(240.dp)
                            )
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = detail.album.ifBlank { "Album inconnu" },
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = detail.artist.ifBlank { "Artiste inconnu" },
                                style = MaterialTheme.typography.titleMedium,
                                color = ZikprPrimary,
                                modifier = Modifier.clickable { onOpenArtist(detail.artist) }
                            )
                            Spacer(Modifier.height(4.dp))
                            val meta = buildString {
                                if (detail.year != null && detail.year > 0) append("${detail.year} • ")
                                append("${detail.songCount} titre${if (detail.songCount > 1) "s" else ""}")
                                if (detail.totalDuration > 0.0) append(" • ${formatDurationSeconds(detail.totalDuration)}")
                                if (detail.totalSize > 0L) append(" • ${formatBytes(detail.totalSize)}")
                                if (detail.avgBpm > 1.0) append(" • ${detail.avgBpm.roundToInt()} BPM")
                            }
                            Text(meta, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(16.dp))
                            CollectionActionRow(
                                onPlay = { onPlayTracksAt(detail.tracks, 0, false) },
                                onShuffle = { onPlayTracksAt(detail.tracks, 0, true) },
                                onAddToQueue = { onAddToQueueAll(detail.tracks) },
                                onDownloadOffline = { onDownloadAll(detail.tracks, detail.album) },
                                allDownloaded = detail.tracks.isNotEmpty() && detail.tracks.all { downloadedPaths.contains(it.path) },
                                offlineState = offlineState,
                                onCancelDownloads = onCancelDownloads
                            )
                        }
                    }

                    itemsIndexed(detail.tracks, key = { idx, t -> "albt_${idx}_${t.path}" }) { idx, track ->
                        TrackRow(
                            track = track,
                            container = container,
                            isPlayingNow = currentPlayingPath == track.path,
                            isStarred = starredPaths.contains(track.path),
                            isDownloaded = downloadedPaths.contains(track.path),
                            isAutoCached = autoCachedPaths.contains(track.path),
                            isDownloading = downloadingPaths.contains(track.path),
                            showTrackNumber = true,
                            onClick = { onPlayTracksAt(detail.tracks, idx, false) },
                            onToggleStar = { onToggleStarTrack(track) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onStartRadio = { onStartRadio(track) },
                            onFindSimilar = { onFindSimilar(track) },
                            onDownloadOffline = { onDownloadTrack(track) },
                            onRemoveOffline = { onRemoveOffline(track) },
                            onOpenArtist = { onOpenArtist(track.artist) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistDetailScreen(
    detail: ArtistDetailResponse?,
    isLoading: Boolean,
    error: String?,
    container: AppContainer,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onToggleStarArtist: () -> Unit,
    onOpenAlbum: (String, String) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(detail?.artist?.ifBlank { "Artiste" } ?: "Artiste", maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Retour")
                }
            },
            actions = {
                if (detail != null) {
                    IconButton(onClick = onToggleStarArtist) {
                        Icon(
                            imageVector = if (detail.starred) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = "Favori",
                            tint = if (detail.starred) ZikprRed else ZikprTextMuted
                        )
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = ZikprBg)
        )

        when {
            isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ZikprPrimary)
            }

            error != null -> Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(error, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(10.dp))
                Button(onClick = onRetry) { Text("Réessayer") }
            }

            detail != null -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(span = { GridItemSpan(2) }) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                        ) {
                            ZikprArtwork(
                                coverOrTrackPath = detail.coverPath,
                                container = container,
                                contentDescription = detail.artist,
                                cornerRadius = 70.dp,
                                sizePx = 420,
                                isArtist = true,
                                modifier = Modifier.size(132.dp)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(detail.artist, style = MaterialTheme.typography.headlineMedium)
                            Text(
                                "${detail.albumCount} album${if (detail.albumCount > 1) "s" else ""} • ${detail.trackCount} titres",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    items(detail.albums, key = { "artalb_${it.resolvedAlbumKey()}" }) { alb ->
                        AlbumGridCard(
                            album = alb,
                            container = container,
                            onClick = { onOpenAlbum(alb.artist, alb.album) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreen(
    detail: PlaylistDetailResponse?,
    isLoading: Boolean,
    error: String?,
    container: AppContainer,
    currentPlayingPath: String?,
    starredPaths: Set<String>,
    downloadedPaths: Set<String>,
    autoCachedPaths: Set<String> = emptySet(),
    downloadingPaths: Set<String>,
    offlineState: OfflineState = OfflineState(),
    onCancelDownloads: () -> Unit = {},
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlayTracksAt: (List<TrackDto>, Int, Boolean) -> Unit,
    onAddToQueueAll: (List<TrackDto>) -> Unit,
    onDownloadAll: (List<TrackDto>, String) -> Unit,
    onToggleStarTrack: (TrackDto) -> Unit,
    onPlayNext: (TrackDto) -> Unit,
    onAddToQueue: (TrackDto) -> Unit,
    onStartRadio: (TrackDto) -> Unit,
    onFindSimilar: (TrackDto) -> Unit,
    onDownloadTrack: (TrackDto) -> Unit,
    onRemoveOffline: (TrackDto) -> Unit,
    onOpenAlbum: (String, String) -> Unit,
    onOpenArtist: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(detail?.playlist?.name ?: "Playlist", maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Retour")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = ZikprBg)
        )

        when {
            isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ZikprPrimary)
            }

            error != null -> Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(error, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(10.dp))
                Button(onClick = onRetry) { Text("Réessayer") }
            }

            detail != null -> {
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(detail.playlist.name, style = MaterialTheme.typography.headlineMedium)
                            val meta = buildString {
                                append("${detail.tracks.size} titre${if (detail.tracks.size > 1) "s" else ""}")
                                if (detail.playlist.totalDuration > 0.0) {
                                    append(" • ${formatDurationSeconds(detail.playlist.totalDuration)}")
                                }
                                if (detail.playlist.isSmart) append(" • Playlist Smart")
                            }
                            Text(meta, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(4.dp))
                            CollectionActionRow(
                                onPlay = { onPlayTracksAt(detail.tracks, 0, false) },
                                onShuffle = { onPlayTracksAt(detail.tracks, 0, true) },
                                onAddToQueue = { onAddToQueueAll(detail.tracks) },
                                onDownloadOffline = { onDownloadAll(detail.tracks, detail.playlist.name) },
                                allDownloaded = detail.tracks.isNotEmpty() && detail.tracks.all { downloadedPaths.contains(it.path) },
                                offlineState = offlineState,
                                onCancelDownloads = onCancelDownloads
                            )
                        }
                    }

                    itemsIndexed(detail.tracks, key = { idx, t -> "plt_${idx}_${t.path}" }) { idx, track ->
                        TrackRow(
                            track = track,
                            container = container,
                            isPlayingNow = currentPlayingPath == track.path,
                            isStarred = starredPaths.contains(track.path),
                            isDownloaded = downloadedPaths.contains(track.path),
                            isAutoCached = autoCachedPaths.contains(track.path),
                            isDownloading = downloadingPaths.contains(track.path),
                            onClick = { onPlayTracksAt(detail.tracks, idx, false) },
                            onToggleStar = { onToggleStarTrack(track) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onStartRadio = { onStartRadio(track) },
                            onFindSimilar = { onFindSimilar(track) },
                            onDownloadOffline = { onDownloadTrack(track) },
                            onRemoveOffline = { onRemoveOffline(track) },
                            onOpenAlbum = { onOpenAlbum(track.artist, track.album) },
                            onOpenArtist = { onOpenArtist(track.artist) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimilarTracksModalSheet(
    state: SimilarSheetState,
    container: AppContainer,
    currentPlayingPath: String?,
    starredPaths: Set<String>,
    downloadedPaths: Set<String>,
    autoCachedPaths: Set<String> = emptySet(),
    downloadingPaths: Set<String>,
    onDismiss: () -> Unit,
    onPlayTracksAt: (List<TrackDto>, Int) -> Unit,
    onToggleStarTrack: (TrackDto) -> Unit,
    onPlayNext: (TrackDto) -> Unit,
    onAddToQueue: (TrackDto) -> Unit,
    onStartRadio: (TrackDto) -> Unit,
    onDownloadTrack: (TrackDto) -> Unit,
    onRemoveOffline: (TrackDto) -> Unit
) {
    val seed = state.seed ?: return
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ZikprSurface
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Titres similaires à", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        seed.displayTitle,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (state.tracks.isNotEmpty()) {
                    FilledTonalButton(onClick = { onPlayTracksAt(listOf(seed) + state.tracks, 0) }) {
                        Text("Tout lire")
                    }
                }
            }

            when {
                state.isLoading -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = ZikprPrimary)
                }

                state.error != null -> Text(
                    state.error,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(16.dp)
                )

                state.tracks.isEmpty() -> Text(
                    "Aucun morceau similaire trouvé (l'analyse audio BPM/énergie est peut-être en cours).",
                    color = ZikprTextMuted,
                    modifier = Modifier.padding(16.dp)
                )

                else -> LazyColumn(
                    contentPadding = PaddingValues(bottom = 28.dp),
                    modifier = Modifier.height(420.dp)
                ) {
                    itemsIndexed(state.tracks, key = { i, t -> "sim_${i}_${t.path}" }) { idx, track ->
                        TrackRow(
                            track = track,
                            container = container,
                            isPlayingNow = currentPlayingPath == track.path,
                            isStarred = starredPaths.contains(track.path),
                            isDownloaded = downloadedPaths.contains(track.path),
                            isAutoCached = autoCachedPaths.contains(track.path),
                            isDownloading = downloadingPaths.contains(track.path),
                            onClick = { onPlayTracksAt(state.tracks, idx) },
                            onToggleStar = { onToggleStarTrack(track) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onStartRadio = { onStartRadio(track) },
                            onFindSimilar = {},
                            onDownloadOffline = { onDownloadTrack(track) },
                            onRemoveOffline = { onRemoveOffline(track) }
                        )
                    }
                }
            }
        }
    }
}
