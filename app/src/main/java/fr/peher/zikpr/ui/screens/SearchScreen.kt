package fr.peher.zikpr.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.peher.zikpr.AppContainer
import fr.peher.zikpr.data.TrackDto
import fr.peher.zikpr.ui.SearchUiState
import fr.peher.zikpr.ui.components.TrackRow
import fr.peher.zikpr.ui.components.ZikprArtwork
import fr.peher.zikpr.ui.theme.ZikprPrimary
import fr.peher.zikpr.ui.theme.ZikprTextMuted

@Composable
fun SearchScreen(
    state: SearchUiState,
    container: AppContainer,
    currentPlayingPath: String?,
    starredPaths: Set<String>,
    downloadedPaths: Set<String>,
    autoCachedPaths: Set<String> = emptySet(),
    downloadingPaths: Set<String>,
    onQueryChanged: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String, String) -> Unit,
    onPlayTracksAt: (List<TrackDto>, Int) -> Unit,
    onToggleStarTrack: (TrackDto) -> Unit,
    onPlayNext: (TrackDto) -> Unit,
    onAddToQueue: (TrackDto) -> Unit,
    onStartRadio: (TrackDto) -> Unit,
    onFindSimilar: (TrackDto) -> Unit,
    onDownloadTrack: (TrackDto) -> Unit,
    onRemoveOffline: (TrackDto) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChanged,
            placeholder = { Text("Artiste, album ou morceau...") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChanged("") }) {
                        Icon(Icons.Rounded.Clear, contentDescription = "Effacer")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        )

        when {
            state.query.isBlank() -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = ZikprTextMuted,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            "Recherchez instantanément parmi vos artistes, albums et morceaux zikPR.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            state.isSearching -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ZikprPrimary)
                }
            }

            state.error != null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(state.error, color = MaterialTheme.colorScheme.error)
                }
            }

            else -> {
                val res = state.results
                if (res.artists.isEmpty() && res.albums.isEmpty() && res.tracks.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Aucun résultat pour « ${state.query} »", color = ZikprTextMuted)
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 24.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (res.artists.isNotEmpty()) {
                            item {
                                Text(
                                    text = "Artistes",
                                    style = MaterialTheme.typography.titleLarge,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                )
                            }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(res.artists, key = { "sa_${it.artist}" }) { art ->
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier
                                                .width(92.dp)
                                                .clickable { onOpenArtist(art.artist) }
                                        ) {
                                            ZikprArtwork(
                                                coverOrTrackPath = art.coverPath,
                                                container = container,
                                                contentDescription = art.displayName,
                                                cornerRadius = 46.dp,
                                                sizePx = 220,
                                                isArtist = true,
                                                modifier = Modifier
                                                    .size(84.dp)
                                            )
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Text(
                                                text = art.displayName,
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (res.albums.isNotEmpty()) {
                            item {
                                Text(
                                    text = "Albums",
                                    style = MaterialTheme.typography.titleLarge,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                )
                            }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(res.albums, key = { "salb_${it.resolvedAlbumKey()}" }) { alb ->
                                        Column(
                                            modifier = Modifier
                                                .width(128.dp)
                                                .clickable { onOpenAlbum(alb.artist, alb.album) }
                                        ) {
                                            ZikprArtwork(
                                                coverOrTrackPath = alb.coverPath,
                                                container = container,
                                                contentDescription = alb.displayAlbum,
                                                cornerRadius = 10.dp,
                                                sizePx = 300,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(1f)
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = alb.displayAlbum,
                                                style = MaterialTheme.typography.titleMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = alb.displayArtist,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (res.tracks.isNotEmpty()) {
                            item {
                                Text(
                                    text = "Morceaux",
                                    style = MaterialTheme.typography.titleLarge,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                )
                            }
                            itemsIndexed(res.tracks, key = { idx, t -> "st_${idx}_${t.path}" }) { idx, track ->
                                TrackRow(
                                    track = track,
                                    container = container,
                                    isPlayingNow = currentPlayingPath == track.path,
                                    isStarred = starredPaths.contains(track.path),
                                    isDownloaded = downloadedPaths.contains(track.path),
                                    isAutoCached = autoCachedPaths.contains(track.path),
                                    isDownloading = downloadingPaths.contains(track.path),
                                    onClick = { onPlayTracksAt(res.tracks, idx) },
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
    }
}
