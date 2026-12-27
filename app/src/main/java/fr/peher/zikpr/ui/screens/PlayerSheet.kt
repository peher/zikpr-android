package fr.peher.zikpr.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import fr.peher.zikpr.AppContainer
import fr.peher.zikpr.data.LyricsResponse
import fr.peher.zikpr.data.TrackDto
import fr.peher.zikpr.playback.PlaybackUiState
import fr.peher.zikpr.ui.components.ZikprArtwork
import fr.peher.zikpr.ui.components.formatDurationMs
import fr.peher.zikpr.ui.components.formatDurationSeconds
import fr.peher.zikpr.ui.theme.ZikprBg
import fr.peher.zikpr.ui.theme.ZikprGreen
import fr.peher.zikpr.ui.theme.ZikprPrimary
import fr.peher.zikpr.ui.theme.ZikprRed
import fr.peher.zikpr.ui.theme.ZikprSecondary
import fr.peher.zikpr.ui.theme.ZikprSurface
import fr.peher.zikpr.ui.theme.ZikprSurfaceAlt
import fr.peher.zikpr.ui.theme.ZikprText
import fr.peher.zikpr.ui.theme.ZikprTextMuted
import kotlin.math.roundToInt

private enum class PlayerInnerTab(val label: String) {
    PLAYER("Lecteur"),
    QUEUE("File"),
    LYRICS("Paroles")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerSheet(
    state: PlaybackUiState,
    container: AppContainer,
    starredPaths: Set<String>,
    downloadedPaths: Set<String>,
    autoCachedPaths: Set<String> = emptySet(),
    downloadingPaths: Set<String>,
    lyrics: LyricsResponse?,
    lyricsLoading: Boolean,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleAutoDj: () -> Unit,
    onToggleStarTrack: (TrackDto) -> Unit,
    onDownloadTrack: (TrackDto) -> Unit,
    onFindSimilar: (TrackDto) -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onRemoveQueueIndex: (Int) -> Unit,
    onClearQueue: () -> Unit,
    onLoadLyrics: (String) -> Unit,
    onOpenAlbum: (String, String) -> Unit,
    onOpenArtist: (String) -> Unit
) {
    val track = state.currentTrack ?: return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeTab by remember { mutableStateOf(PlayerInnerTab.PLAYER) }

    LaunchedEffect(activeTab, track.path) {
        if (activeTab == PlayerInnerTab.LYRICS) {
            onLoadLyrics(track.path)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ZikprBg,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.97f)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            // Barre du haut
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Réduire", tint = ZikprText)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayerInnerTab.entries.forEach { tab ->
                        val title = if (tab == PlayerInnerTab.QUEUE) "${tab.label} (${state.queue.size})" else tab.label
                        FilterChip(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            label = { Text(title) }
                        )
                    }
                }

                IconButton(onClick = { onFindSimilar(track) }) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = "Titres similaires", tint = ZikprSecondary)
                }
            }

            Spacer(Modifier.height(8.dp))

            when (activeTab) {
                PlayerInnerTab.PLAYER -> {
                    val isStarred = starredPaths.contains(track.path)
                    val isDownloaded = downloadedPaths.contains(track.path)
                    val isAutoCached = autoCachedPaths.contains(track.path)
                    val isDownloading = downloadingPaths.contains(track.path)

                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val coverSize = minOf(maxWidth, maxHeight)
                        ZikprArtwork(
                            coverOrTrackPath = track.path,
                            offlineFile = container.offlineCache.localCoverFileOrNull(track.path),
                            container = container,
                            contentDescription = track.displayTitle,
                            cornerRadius = 22.dp,
                            sizePx = 1000,
                            modifier = Modifier.size(coverSize)
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    // Infos morceau
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.displayTitle,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.displayArtist,
                                style = MaterialTheme.typography.titleMedium,
                                color = ZikprPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clickable {
                                    onDismiss()
                                    onOpenArtist(track.artist)
                                }
                            )
                            if (track.album.isNotBlank()) {
                                Text(
                                    text = track.displayAlbum,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable {
                                        onDismiss()
                                        onOpenAlbum(track.artist, track.album)
                                    }
                                )
                            }
                        }

                        IconButton(onClick = { onToggleStarTrack(track) }) {
                            Icon(
                                imageVector = if (isStarred) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = "Favori",
                                tint = if (isStarred) ZikprRed else ZikprTextMuted,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Barre de progression
                    val durationMs = state.durationMs.coerceAtLeast(1L)
                    var isDragging by remember { mutableStateOf(false) }
                    var dragPos by remember { mutableFloatStateOf(0f) }
                    val sliderVal = if (isDragging) dragPos else state.positionMs.toFloat().coerceIn(0f, durationMs.toFloat())

                    Slider(
                        value = sliderVal,
                        onValueChange = {
                            isDragging = true
                            dragPos = it
                        },
                        onValueChangeFinished = {
                            onSeekTo(dragPos.toLong())
                            isDragging = false
                        },
                        valueRange = 0f..durationMs.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = ZikprPrimary,
                            activeTrackColor = ZikprPrimary,
                            inactiveTrackColor = ZikprSurfaceAlt
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(formatDurationMs(sliderVal.toLong()), style = MaterialTheme.typography.labelMedium, color = ZikprTextMuted)
                        if (track.bpm > 1.0) {
                            Text(
                                "${track.bpm.roundToInt()} BPM${if (track.camelot.isNotBlank()) " • ${track.camelot}" else ""}",
                                style = MaterialTheme.typography.labelMedium,
                                color = ZikprSecondary
                            )
                        }
                        Text(formatDurationMs(durationMs), style = MaterialTheme.typography.labelMedium, color = ZikprTextMuted)
                    }

                    Spacer(Modifier.height(10.dp))

                    // Contrôles principaux
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onToggleShuffle) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = "Aléatoire",
                                tint = if (state.shuffleEnabled) ZikprPrimary else ZikprTextMuted
                            )
                        }
                        IconButton(onClick = onSkipPrevious, modifier = Modifier.size(52.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = "Précédent",
                                tint = ZikprText,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(ZikprPrimary)
                                .clickable(onClick = onTogglePlayPause),
                            contentAlignment = Alignment.Center
                        ) {
                            if (state.isBuffering) {
                                CircularProgressIndicator(
                                    color = ZikprBg,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(28.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (state.isPlaying) "Pause" else "Lecture",
                                    tint = ZikprBg,
                                    modifier = Modifier.size(38.dp)
                                )
                            }
                        }
                        IconButton(onClick = onSkipNext, modifier = Modifier.size(52.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = "Suivant",
                                tint = ZikprText,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        IconButton(onClick = onCycleRepeat) {
                            val icon = if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat
                            val tint = if (state.repeatMode == Player.REPEAT_MODE_OFF) ZikprTextMuted else ZikprPrimary
                            Icon(icon, contentDescription = "Répéter", tint = tint)
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Options secondaires : Auto-DJ ∞ & Hors-ligne
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = state.autoDjEnabled,
                            onClick = onToggleAutoDj,
                            leadingIcon = {
                                Icon(Icons.Rounded.AllInclusive, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            label = { Text(if (state.autoDjEnabled) "Radio ∞ active" else "Radio ∞ coupée") }
                        )

                        FilterChip(
                            selected = isDownloaded || isAutoCached,
                            onClick = { if (!isDownloaded && !isDownloading) onDownloadTrack(track) },
                            leadingIcon = {
                                when {
                                    isDownloading -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                                    isDownloaded -> Icon(Icons.Rounded.CloudDone, null, tint = ZikprGreen, modifier = Modifier.size(18.dp))
                                    isAutoCached -> Icon(Icons.Rounded.Cached, null, tint = ZikprPrimary, modifier = Modifier.size(18.dp))
                                    else -> Icon(Icons.Rounded.CloudDownload, null, modifier = Modifier.size(18.dp))
                                }
                            },
                            label = {
                                Text(
                                    when {
                                        isDownloading -> "Téléchargement..."
                                        isDownloaded -> "Hors-ligne ✓"
                                        isAutoCached -> "Cache auto • Épingler"
                                        else -> "Télécharger"
                                    }
                                )
                            }
                        )
                    }
                }

                PlayerInnerTab.QUEUE -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("File d'attente (${state.queue.size})", style = MaterialTheme.typography.titleLarge)
                        if (state.queue.isNotEmpty()) {
                            TextButton(onClick = {
                                onClearQueue()
                                onDismiss()
                            }) {
                                Text("Vider", color = ZikprRed)
                            }
                        }
                    }

                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 24.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        itemsIndexed(state.queue, key = { i, t -> "q_${i}_${t.path}" }) { idx, qTrack ->
                            val isCurrent = idx == state.currentIndex
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isCurrent) ZikprPrimary.copy(alpha = 0.14f) else Color.Transparent)
                                    .clickable { onPlayQueueIndex(idx) }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    "${idx + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isCurrent) ZikprPrimary else ZikprTextMuted
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        qTrack.displayTitle,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isCurrent) ZikprPrimary else ZikprText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${qTrack.displayArtist} • ${formatDurationSeconds(qTrack.duration)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (!isCurrent) {
                                    IconButton(onClick = { onRemoveQueueIndex(idx) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Retirer", tint = ZikprTextMuted, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                PlayerInnerTab.LYRICS -> {
                    when {
                        lyricsLoading -> Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = ZikprPrimary)
                        }

                        lyrics == null || !lyrics.found -> Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Paroles indisponibles pour ce titre.", color = ZikprTextMuted)
                        }

                        else -> {
                            val text = lyrics.plain.ifBlank {
                                lyrics.synced.replace(Regex("""\[\d{2}:\d{2}(?:\.\d{1,3})?]\s*"""), "")
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .verticalScroll(rememberScrollState())
                                    .padding(vertical = 8.dp)
                            ) {
                                if (lyrics.source.isNotBlank()) {
                                    Text(
                                        "Source : ${lyrics.source}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ZikprTextMuted
                                    )
                                    Spacer(Modifier.height(10.dp))
                                }
                                Text(
                                    text = text,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = ZikprText
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
