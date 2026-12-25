package fr.peher.zikpr.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.peher.zikpr.AppContainer
import fr.peher.zikpr.data.AlbumDto
import fr.peher.zikpr.ui.CatalogFilter
import fr.peher.zikpr.ui.HomeUiState
import fr.peher.zikpr.ui.components.AlbumGridCard
import fr.peher.zikpr.ui.components.ArtistListRow
import fr.peher.zikpr.ui.components.ZikprArtwork
import fr.peher.zikpr.ui.theme.ZikprPrimary
import fr.peher.zikpr.ui.theme.ZikprSecondary
import fr.peher.zikpr.ui.theme.ZikprSurface
import fr.peher.zikpr.ui.theme.ZikprText
import fr.peher.zikpr.ui.theme.ZikprTextMuted

private data class QuickMixChipDef(
    val kind: String,
    val label: String,
    val icon: ImageVector
)

private val QUICK_MIXES = listOf(
    QuickMixChipDef("random", "Lecture aléatoire", Icons.Rounded.Shuffle),
    QuickMixChipDef("favorites", "Mix Favoris", Icons.Rounded.Favorite),
    QuickMixChipDef("recent_added", "Nouveautés", Icons.Rounded.AutoAwesome),
    QuickMixChipDef("calme", "Calme", Icons.Rounded.SelfImprovement),
    QuickMixChipDef("energique", "Énergique", Icons.Rounded.LocalFireDepartment),
    QuickMixChipDef("nocturne", "Nocturne", Icons.Rounded.NightsStay),
    QuickMixChipDef("soiree", "Soirée", Icons.Rounded.WbTwilight),
    QuickMixChipDef("acoustique", "Acoustique", Icons.Rounded.Spa)
)

@Composable
fun HomeScreen(
    state: HomeUiState,
    container: AppContainer,
    onRefresh: () -> Unit,
    onSelectFilter: (CatalogFilter) -> Unit,
    onLoadMore: () -> Unit,
    onPlayQuickMix: (kind: String, label: String) -> Unit,
    onOpenAlbum: (artist: String, album: String) -> Unit,
    onOpenArtist: (artist: String) -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // En-tête + bouton rafraîchir
        item(span = { GridItemSpan(2) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Mix 1 clic", style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Actualiser",
                        tint = ZikprTextMuted
                    )
                }
            }
        }

        // Rangée de mix rapides
        item(span = { GridItemSpan(2) }) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(QUICK_MIXES) { mix ->
                    AssistChip(
                        onClick = { onPlayQuickMix(mix.kind, mix.label) },
                        label = { Text(mix.label) },
                        leadingIcon = {
                            Icon(
                                imageVector = mix.icon,
                                contentDescription = null,
                                tint = if (mix.kind == "random") ZikprPrimary else ZikprSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = ZikprSurface,
                            labelColor = ZikprText
                        )
                    )
                }
            }
        }

        // Carrousel Nouveaux Albums
        if (state.newAlbums.isNotEmpty()) {
            item(span = { GridItemSpan(2) }) {
                Text(
                    text = "Nouveaux albums",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp)
                )
            }
            item(span = { GridItemSpan(2) }) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(state.newAlbums, key = { "new_${it.resolvedAlbumKey()}" }) { alb ->
                        NewAlbumHeroCard(
                            album = alb,
                            container = container,
                            onClick = { onOpenAlbum(alb.artist, alb.album) }
                        )
                    }
                }
            }
        }

        // Filtres catalogue
        item(span = { GridItemSpan(2) }) {
            Column(modifier = Modifier.padding(top = 8.dp)) {
                Text(
                    text = "Bibliothèque",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(CatalogFilter.entries) { filter ->
                        FilterChip(
                            selected = state.filter == filter,
                            onClick = { onSelectFilter(filter) },
                            label = { Text(filter.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ZikprPrimary.copy(alpha = 0.22f),
                                selectedLabelColor = ZikprPrimary
                            )
                        )
                    }
                }
            }
        }

        if (state.isLoading && state.catalogAlbums.isEmpty() && state.artists.isEmpty()) {
            item(span = { GridItemSpan(2) }) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = ZikprPrimary)
                }
            }
        } else if (state.error != null && state.catalogAlbums.isEmpty() && state.artists.isEmpty()) {
            item(span = { GridItemSpan(2) }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(state.error, color = MaterialTheme.colorScheme.error)
                    Button(onClick = onRefresh) { Text("Réessayer") }
                }
            }
        } else if (state.filter == CatalogFilter.ARTISTS) {
            items(state.artists, key = { "art_${it.artist}" }, span = { GridItemSpan(2) }) { artist ->
                ArtistListRow(
                    artist = artist,
                    container = container,
                    onClick = { onOpenArtist(artist.artist) }
                )
            }
            if (state.artistsHasMore) {
                item(span = { GridItemSpan(2) }) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        OutlinedButton(onClick = onLoadMore) {
                            Text("Charger plus d'artistes")
                        }
                    }
                }
            }
        } else {
            items(
                items = state.catalogAlbums,
                key = { "cat_${state.filter.name}_${it.resolvedAlbumKey()}_${it.coverPath}" }
            ) { alb ->
                Box(modifier = Modifier.padding(horizontal = 6.dp)) {
                    AlbumGridCard(
                        album = alb,
                        container = container,
                        onClick = { onOpenAlbum(alb.artist, alb.album) }
                    )
                }
            }
            if (state.catalogHasMore) {
                item(span = { GridItemSpan(2) }) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        OutlinedButton(onClick = onLoadMore) {
                            Text("Charger plus d'albums")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NewAlbumHeroCard(
    album: AlbumDto,
    container: AppContainer,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(148.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.verticalGradient(
                    listOf(ZikprSurface, ZikprSurface.copy(alpha = 0.7f))
                )
            )
            .clickable(onClick = onClick)
            .padding(8.dp)
    ) {
        ZikprArtwork(
            coverOrTrackPath = album.coverPath,
            container = container,
            contentDescription = album.displayAlbum,
            cornerRadius = 10.dp,
            sizePx = 360,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = album.displayAlbum,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = album.displayArtist,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
