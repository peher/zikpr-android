package fr.peher.zikpr.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.peher.zikpr.AppContainer
import fr.peher.zikpr.BuildConfig
import fr.peher.zikpr.data.OfflineState
import fr.peher.zikpr.data.PlaylistDto
import fr.peher.zikpr.data.SessionState
import fr.peher.zikpr.data.TrackDto
import fr.peher.zikpr.ui.AppUpdateUiState
import fr.peher.zikpr.ui.LibraryUiState
import fr.peher.zikpr.ui.components.AlbumGridCard
import fr.peher.zikpr.ui.components.TrackRow
import fr.peher.zikpr.ui.components.formatBytes
import fr.peher.zikpr.ui.components.formatDurationSeconds
import fr.peher.zikpr.ui.theme.ZikprGreen
import fr.peher.zikpr.ui.theme.ZikprPrimary
import fr.peher.zikpr.ui.theme.ZikprSecondary
import fr.peher.zikpr.ui.theme.ZikprSurface
import fr.peher.zikpr.ui.theme.ZikprSurfaceAlt
import fr.peher.zikpr.ui.theme.ZikprTextMuted

@Composable
fun PlaylistsScreen(
    playlists: List<PlaylistDto>,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onOpenPlaylist: (Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Playlists", style = MaterialTheme.typography.headlineMedium)
            IconButton(onClick = onRefresh) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Actualiser", tint = ZikprTextMuted)
            }
        }

        if (isLoading && playlists.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ZikprPrimary)
            }
        } else if (playlists.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Aucune playlist trouvée", color = ZikprTextMuted)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(playlists, key = { it.id }) { pl ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = ZikprSurface),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenPlaylist(pl.id) }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(ZikprSurfaceAlt),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (pl.isSmart) Icons.Rounded.AutoAwesome else Icons.AutoMirrored.Rounded.QueueMusic,
                                    contentDescription = null,
                                    tint = if (pl.isSmart) ZikprSecondary else ZikprPrimary
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = pl.name.ifBlank { "Playlist #${pl.id}" },
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val sub = buildString {
                                    append("${pl.trackCount} titre${if (pl.trackCount > 1) "s" else ""}")
                                    if (pl.totalDuration > 0.0) {
                                        append(" • ${formatDurationSeconds(pl.totalDuration)}")
                                    }
                                    if (pl.isSmart) append(" • Smart")
                                    if (pl.isPublic) append(" • Publique")
                                }
                                Text(text = sub, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }
}

private enum class LibraryTab(val label: String) {
    FAVORITES("Favoris ♥"),
    RECENT("Récents"),
    OFFLINE("Hors-ligne"),
    ACCOUNT("Compte & Auto")
}

@Composable
fun LibraryScreen(
    libraryState: LibraryUiState,
    offlineState: OfflineState,
    sessionState: SessionState,
    appUpdateState: AppUpdateUiState,
    container: AppContainer,
    currentPlayingPath: String?,
    starredPaths: Set<String>,
    onRefresh: () -> Unit,
    onOpenAlbum: (String, String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onPlayTracksAt: (List<TrackDto>, Int, Boolean) -> Unit,
    onToggleStarTrack: (TrackDto) -> Unit,
    onPlayNext: (TrackDto) -> Unit,
    onAddToQueue: (TrackDto) -> Unit,
    onStartRadio: (TrackDto) -> Unit,
    onFindSimilar: (TrackDto) -> Unit,
    onDownloadTrack: (TrackDto) -> Unit,
    onRemoveOffline: (TrackDto) -> Unit,
    onClearOffline: () -> Unit,
    onToggleAutoDj: () -> Unit,
    onCheckAppUpdate: () -> Unit,
    onInstallAppUpdate: () -> Unit,
    onLogout: () -> Unit
) {
    var activeTab by remember { mutableStateOf(LibraryTab.FAVORITES) }
    val downloadedPaths = offlineState.tracks.keys
    val downloadingPaths = offlineState.downloadingPaths

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Ma musique", style = MaterialTheme.typography.headlineMedium)
            IconButton(onClick = onRefresh) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Actualiser", tint = ZikprTextMuted)
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(LibraryTab.entries) { tab ->
                val badge = if (tab == LibraryTab.OFFLINE && offlineState.tracks.isNotEmpty()) {
                    " (${offlineState.tracks.size})"
                } else ""
                FilterChip(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    label = { Text("${tab.label}$badge") }
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        when (activeTab) {
            LibraryTab.FAVORITES -> {
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (libraryState.favAlbums.isNotEmpty()) {
                        item {
                            Text(
                                text = "Albums favoris",
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                        item {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(libraryState.favAlbums, key = { "fa_${it.resolvedAlbumKey()}" }) { alb ->
                                    Box(modifier = Modifier.size(width = 145.dp, height = 210.dp)) {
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

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Titres favoris (${libraryState.favTracks.size})", style = MaterialTheme.typography.titleLarge)
                            if (libraryState.favTracks.isNotEmpty()) {
                                OutlinedButton(onClick = { onPlayTracksAt(libraryState.favTracks, 0, true) }) {
                                    Text("Aléatoire")
                                }
                            }
                        }
                    }

                    if (libraryState.favTracks.isEmpty()) {
                        item {
                            Text(
                                "Aucun titre favori pour le moment.",
                                color = ZikprTextMuted,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                        }
                    } else {
                        itemsIndexed(libraryState.favTracks, key = { i, t -> "ft_${i}_${t.path}" }) { idx, track ->
                            TrackRow(
                                track = track,
                                container = container,
                                isPlayingNow = currentPlayingPath == track.path,
                                isStarred = starredPaths.contains(track.path),
                                isDownloaded = downloadedPaths.contains(track.path),
                                isDownloading = downloadingPaths.contains(track.path),
                                onClick = { onPlayTracksAt(libraryState.favTracks, idx, false) },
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

            LibraryTab.RECENT -> {
                if (libraryState.recentTracks.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Aucune écoute récente enregistrée.", color = ZikprTextMuted)
                    }
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        itemsIndexed(libraryState.recentTracks, key = { i, t -> "rec_${i}_${t.path}" }) { idx, track ->
                            TrackRow(
                                track = track,
                                container = container,
                                isPlayingNow = currentPlayingPath == track.path,
                                isStarred = starredPaths.contains(track.path),
                                isDownloaded = downloadedPaths.contains(track.path),
                                isDownloading = downloadingPaths.contains(track.path),
                                onClick = { onPlayTracksAt(libraryState.recentTracks, idx, false) },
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

            LibraryTab.OFFLINE -> {
                val offlineTracks = offlineState.orderedTracks.map { it.track }
                Column(modifier = Modifier.fillMaxSize()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = ZikprSurface),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = ZikprGreen)
                                Column {
                                    Text(
                                        "${offlineTracks.size} titre${if (offlineTracks.size > 1) "s" else ""} hors-ligne",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        "Stockage utilisé : ${formatBytes(offlineState.totalBytes)}",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                            if (offlineTracks.isNotEmpty()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    IconButton(onClick = { onPlayTracksAt(offlineTracks, 0, true) }) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Tout lire", tint = ZikprPrimary)
                                    }
                                    IconButton(onClick = onClearOffline) {
                                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Vider le cache", tint = ZikprTextMuted)
                                    }
                                }
                            }
                        }
                    }

                    if (offlineTracks.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "Téléchargez un album, une playlist ou un morceau depuis son menu pour l'écouter sans réseau (également sur Android Auto).",
                                color = ZikprTextMuted,
                                modifier = Modifier.padding(32.dp)
                            )
                        }
                    } else {
                        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                            itemsIndexed(offlineTracks, key = { i, t -> "off_${i}_${t.path}" }) { idx, track ->
                                TrackRow(
                                    track = track,
                                    container = container,
                                    isPlayingNow = currentPlayingPath == track.path,
                                    isStarred = starredPaths.contains(track.path),
                                    isDownloaded = true,
                                    isDownloading = false,
                                    onClick = { onPlayTracksAt(offlineTracks, idx, false) },
                                    onToggleStar = { onToggleStarTrack(track) },
                                    onPlayNext = { onPlayNext(track) },
                                    onAddToQueue = { onAddToQueue(track) },
                                    onStartRadio = { onStartRadio(track) },
                                    onFindSimilar = { onFindSimilar(track) },
                                    onDownloadOffline = {},
                                    onRemoveOffline = { onRemoveOffline(track) },
                                    onOpenAlbum = { onOpenAlbum(track.artist, track.album) },
                                    onOpenArtist = { onOpenArtist(track.artist) }
                                )
                            }
                        }
                    }
                }
            }

            LibraryTab.ACCOUNT -> {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = ZikprSurface),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("Compte connecté", style = MaterialTheme.typography.titleMedium)
                                Text(sessionState.shownName, style = MaterialTheme.typography.headlineMedium)
                                Text(sessionState.serverUrl, style = MaterialTheme.typography.bodyMedium, color = ZikprPrimary)
                            }
                        }
                    }

                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = ZikprSurface),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Radio infinie (Auto-DJ)", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "Enchaîne automatiquement des morceaux similaires en fin de file.",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                Switch(
                                    checked = sessionState.autoDjEnabled,
                                    onCheckedChange = { onToggleAutoDj() }
                                )
                            }
                        }
                    }

                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = ZikprSurface),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Application & mises à jour", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "Version installée : v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                val remote = appUpdateState.remote
                                if (appUpdateState.hasUpdate && remote != null) {
                                    Text(
                                        "Nouvelle version disponible : v${remote.versionName} (${formatBytes(remote.size)})",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = ZikprGreen,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (remote.notes.isNotBlank()) {
                                        Text(remote.notes, style = MaterialTheme.typography.bodyMedium)
                                    }
                                    Button(
                                        onClick = onInstallAppUpdate,
                                        enabled = !appUpdateState.isDownloading,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        if (appUpdateState.isDownloading) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onPrimary
                                            )
                                            Spacer(Modifier.size(8.dp))
                                            Text("Téléchargement...")
                                        } else {
                                            Text("Télécharger et installer la v${remote.versionName}")
                                        }
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = onCheckAppUpdate,
                                        enabled = !appUpdateState.isChecking,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(if (appUpdateState.isChecking) "Vérification..." else "Vérifier les mises à jour")
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = ZikprSurface),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.DirectionsCar, contentDescription = null, tint = ZikprPrimary)
                                    Text("Astuce Android Auto", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                }
                                Text(
                                    "Pour afficher zikPR sur l'écran de votre voiture (APK installé hors Play Store) :\n" +
                                        "1. Ouvrez les paramètres Android Auto sur votre téléphone.\n" +
                                        "2. Descendez tout en bas et touchez 10 fois « Version » pour activer le mode développeur.\n" +
                                        "3. Menu ⋮ en haut à droite → « Paramètres développeur » → cochez « Sources inconnues ».",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }

                    item {
                        Button(
                            onClick = onLogout,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null)
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("Se déconnecter")
                        }
                    }
                }
            }
        }
    }
}
