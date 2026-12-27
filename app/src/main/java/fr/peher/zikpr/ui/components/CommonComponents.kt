package fr.peher.zikpr.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import fr.peher.zikpr.AppContainer
import fr.peher.zikpr.data.AlbumDto
import fr.peher.zikpr.data.ArtistDto
import fr.peher.zikpr.data.TrackDto
import fr.peher.zikpr.ui.theme.ZikprBg
import fr.peher.zikpr.ui.theme.ZikprGreen
import fr.peher.zikpr.ui.theme.ZikprPrimary
import fr.peher.zikpr.ui.theme.ZikprRed
import fr.peher.zikpr.ui.theme.ZikprSecondary
import fr.peher.zikpr.ui.theme.ZikprSurface
import fr.peher.zikpr.ui.theme.ZikprSurfaceAlt
import fr.peher.zikpr.ui.theme.ZikprText
import fr.peher.zikpr.ui.theme.ZikprTextMuted
import java.io.File
import kotlin.math.roundToInt

@Composable
fun ZikprArtwork(
    coverOrTrackPath: String,
    container: AppContainer,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    offlineFile: File? = null,
    cornerRadius: Dp = 10.dp,
    sizePx: Int = 400,
    isArtist: Boolean = false
) {
    val context = LocalContext.current
    val remoteUrl = remember(coverOrTrackPath, sizePx) {
        container.api.coverUrl(coverOrTrackPath, size = sizePx)
    }
    val modelData: Any? = remember(offlineFile, remoteUrl) {
        when {
            offlineFile != null && offlineFile.exists() -> offlineFile
            remoteUrl != null -> remoteUrl
            else -> null
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(
                Brush.linearGradient(
                    listOf(ZikprSurfaceAlt, Color(0xFF1A2333))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        if (modelData == null) {
            Icon(
                imageVector = if (isArtist) Icons.Rounded.Person else Icons.Rounded.MusicNote,
                contentDescription = contentDescription,
                tint = ZikprTextMuted,
                modifier = Modifier.size(26.dp)
            )
        } else {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(context)
                    .data(modelData)
                    .crossfade(true)
                    .build(),
                imageLoader = container.imageLoader,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                loading = {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isArtist) Icons.Rounded.Person else Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = ZikprTextMuted.copy(alpha = 0.5f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                },
                error = {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isArtist) Icons.Rounded.Person else Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = ZikprTextMuted,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            )
        }
    }
}

@Composable
fun AlbumGridCard(
    album: AlbumDto,
    container: AppContainer,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ZikprSurface)
            .clickable(onClick = onClick)
            .padding(10.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            ZikprArtwork(
                coverOrTrackPath = album.coverPath,
                container = container,
                contentDescription = album.displayAlbum,
                cornerRadius = 10.dp,
                sizePx = 420,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            )
            if (album.starred) {
                Surface(
                    shape = CircleShape,
                    color = ZikprBg.copy(alpha = 0.82f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = "Favori",
                        tint = ZikprRed,
                        modifier = Modifier
                            .padding(5.dp)
                            .size(14.dp)
                    )
                }
            }
            if (album.year != null && album.year > 0) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = ZikprBg.copy(alpha = 0.82f),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                ) {
                    Text(
                        text = album.year.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        color = ZikprText,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = album.displayAlbum,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = album.displayArtist,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "${album.songCount} titre${if (album.songCount > 1) "s" else ""}",
            style = MaterialTheme.typography.labelMedium,
            color = ZikprTextMuted,
            maxLines = 1
        )
    }
}

@Composable
fun ArtistListRow(
    artist: ArtistDto,
    container: AppContainer,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ZikprArtwork(
            coverOrTrackPath = artist.coverPath,
            container = container,
            contentDescription = artist.displayName,
            cornerRadius = 26.dp,
            sizePx = 220,
            isArtist = true,
            modifier = Modifier.size(52.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artist.displayName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = buildString {
                append("${artist.albumCount} album${if (artist.albumCount > 1) "s" else ""}")
                append(" • ")
                append("${artist.trackCount} titre${if (artist.trackCount > 1) "s" else ""}")
                if (artist.genre.isNotBlank()) append(" • ${artist.genre}")
            }
            Text(
                text = meta,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (artist.starred) {
            Icon(
                imageVector = Icons.Rounded.Favorite,
                contentDescription = "Artiste favori",
                tint = ZikprRed,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
fun TrackRow(
    track: TrackDto,
    container: AppContainer,
    isPlayingNow: Boolean,
    isStarred: Boolean,
    isDownloaded: Boolean,
    isAutoCached: Boolean = false,
    isDownloading: Boolean,
    showTrackNumber: Boolean = false,
    onClick: () -> Unit,
    onToggleStar: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onStartRadio: () -> Unit,
    onFindSimilar: () -> Unit,
    onDownloadOffline: () -> Unit,
    onRemoveOffline: () -> Unit,
    onOpenAlbum: (() -> Unit)? = null,
    onOpenArtist: (() -> Unit)? = null
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isPlayingNow) ZikprPrimary.copy(alpha = 0.08f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (showTrackNumber && track.trackNum != null && track.trackNum > 0) {
            Box(
                modifier = Modifier.width(30.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isPlayingNow) {
                    Icon(
                        imageVector = Icons.Rounded.Equalizer,
                        contentDescription = "En lecture",
                        tint = ZikprPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Text(
                        text = track.trackNum.toString(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ZikprTextMuted
                    )
                }
            }
        } else {
            Box(modifier = Modifier.size(48.dp)) {
                ZikprArtwork(
                    coverOrTrackPath = track.path,
                    offlineFile = container.offlineCache.localCoverFileOrNull(track.path),
                    container = container,
                    contentDescription = track.displayTitle,
                    cornerRadius = 8.dp,
                    sizePx = 180,
                    modifier = Modifier.fillMaxSize()
                )
                if (isPlayingNow) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(8.dp))
                            .background(ZikprBg.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Equalizer,
                            contentDescription = "En lecture",
                            tint = ZikprPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.displayTitle,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isPlayingNow) FontWeight.Bold else FontWeight.Medium,
                color = if (isPlayingNow) ZikprPrimary else ZikprText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isDownloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.6.dp,
                        color = ZikprPrimary
                    )
                } else if (isDownloaded) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Hors-ligne",
                        tint = ZikprGreen,
                        modifier = Modifier.size(13.dp)
                    )
                } else if (isAutoCached) {
                    Icon(
                        imageVector = Icons.Rounded.Cached,
                        contentDescription = "Cache automatique",
                        tint = ZikprPrimary,
                        modifier = Modifier.size(13.dp)
                    )
                }
                val subtitle = buildString {
                    append(track.displayArtist)
                    if (track.album.isNotBlank() && !showTrackNumber) {
                        append(" • ${track.displayAlbum}")
                    }
                    append(" • ${formatDurationSeconds(track.duration)}")
                    if (track.bpm > 1.0) {
                        append(" • ${track.bpm.roundToInt()} BPM")
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        IconButton(onClick = onToggleStar, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = if (isStarred) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = if (isStarred) "Retirer des favoris" else "Ajouter aux favoris",
                tint = if (isStarred) ZikprRed else ZikprTextMuted,
                modifier = Modifier.size(20.dp)
            )
        }

        Box {
            IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Actions",
                    tint = ZikprTextMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Lire ensuite") },
                    leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) },
                    onClick = { menuExpanded = false; onPlayNext() }
                )
                DropdownMenuItem(
                    text = { Text("Ajouter à la file") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                    onClick = { menuExpanded = false; onAddToQueue() }
                )
                DropdownMenuItem(
                    text = { Text("Radio infinie depuis ce titre") },
                    leadingIcon = { Icon(Icons.Rounded.AllInclusive, null) },
                    onClick = { menuExpanded = false; onStartRadio() }
                )
                DropdownMenuItem(
                    text = { Text("Titres similaires") },
                    leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null) },
                    onClick = { menuExpanded = false; onFindSimilar() }
                )
                if (isDownloaded) {
                    DropdownMenuItem(
                        text = { Text("Supprimer du cache manuel") },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                        onClick = { menuExpanded = false; onRemoveOffline() }
                    )
                } else if (isAutoCached) {
                    DropdownMenuItem(
                        text = { Text("Épingler hors-ligne (manuel)") },
                        leadingIcon = { Icon(Icons.Rounded.CloudDownload, null) },
                        onClick = { menuExpanded = false; onDownloadOffline() }
                    )
                    DropdownMenuItem(
                        text = { Text("Retirer du cache auto") },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                        onClick = { menuExpanded = false; onRemoveOffline() }
                    )
                } else {
                    DropdownMenuItem(
                        text = { Text("Télécharger hors-ligne") },
                        leadingIcon = { Icon(Icons.Rounded.CloudDownload, null) },
                        onClick = { menuExpanded = false; onDownloadOffline() }
                    )
                }
                if (onOpenAlbum != null) {
                    DropdownMenuItem(
                        text = { Text("Ouvrir l'album") },
                        leadingIcon = { Icon(Icons.Rounded.Album, null) },
                        onClick = { menuExpanded = false; onOpenAlbum() }
                    )
                }
                if (onOpenArtist != null) {
                    DropdownMenuItem(
                        text = { Text("Ouvrir l'artiste") },
                        leadingIcon = { Icon(Icons.Rounded.Person, null) },
                        onClick = { menuExpanded = false; onOpenArtist() }
                    )
                }
            }
        }
    }
}

@Composable
fun MiniPlayerBar(
    track: TrackDto,
    isPlaying: Boolean,
    isStarred: Boolean,
    progressFraction: Float,
    autoDjEnabled: Boolean,
    container: AppContainer,
    onOpenPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleStar: () -> Unit
) {
    Surface(
        color = ZikprSurfaceAlt,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenPlayer)
    ) {
        Column {
            LinearProgressIndicator(
                progress = { progressFraction.coerceIn(0f, 1f) },
                color = ZikprPrimary,
                trackColor = ZikprSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ZikprArtwork(
                    coverOrTrackPath = track.path,
                    offlineFile = container.offlineCache.localCoverFileOrNull(track.path),
                    container = container,
                    contentDescription = track.displayTitle,
                    cornerRadius = 10.dp,
                    sizePx = 220,
                    modifier = Modifier.size(52.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = track.displayArtist,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (autoDjEnabled) {
                            Icon(
                                imageVector = Icons.Rounded.AllInclusive,
                                contentDescription = "Radio infinie",
                                tint = ZikprSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
                IconButton(onClick = onToggleStar, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = if (isStarred) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Favori",
                        tint = if (isStarred) ZikprRed else ZikprTextMuted
                    )
                }
                IconButton(onClick = onTogglePlayPause, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Lecture",
                        tint = ZikprText,
                        modifier = Modifier.size(28.dp)
                    )
                }
                IconButton(onClick = onSkipNext, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Suivant",
                        tint = ZikprText
                    )
                }
            }
        }
    }
}
