package fr.peher.zikpr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import fr.peher.zikpr.playback.MediaIds
import fr.peher.zikpr.ui.components.MiniPlayerBar
import fr.peher.zikpr.ui.screens.AlbumDetailScreen
import fr.peher.zikpr.ui.screens.ArtistDetailScreen
import fr.peher.zikpr.ui.screens.HomeScreen
import fr.peher.zikpr.ui.screens.LibraryScreen
import fr.peher.zikpr.ui.screens.LoginScreen
import fr.peher.zikpr.ui.screens.PlayerSheet
import fr.peher.zikpr.ui.screens.PlaylistDetailScreen
import fr.peher.zikpr.ui.screens.PlaylistsScreen
import fr.peher.zikpr.ui.screens.SearchScreen
import fr.peher.zikpr.ui.screens.SimilarTracksModalSheet
import fr.peher.zikpr.ui.theme.ZikprBg
import fr.peher.zikpr.ui.theme.ZikprPrimary
import fr.peher.zikpr.ui.theme.ZikprSurface
import fr.peher.zikpr.ui.theme.ZikprTextMuted

private enum class TopTab(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    HOME("tab_home", "Accueil", Icons.Rounded.Home),
    SEARCH("tab_search", "Recherche", Icons.Rounded.Search),
    PLAYLISTS("tab_playlists", "Playlists", Icons.AutoMirrored.Rounded.QueueMusic),
    LIBRARY("tab_library", "Bibliothèque", Icons.Rounded.LibraryMusic)
}

@Composable
fun ZikprRootApp(vm: MainViewModel = viewModel()) {
    val sessionState by vm.sessionStore.state.collectAsStateWithLifecycle()
    val authLoading by vm.authLoading.collectAsStateWithLifecycle()
    val authError by vm.authError.collectAsStateWithLifecycle()

    if (!sessionState.isLoggedIn) {
        LoginScreen(
            initialServerUrl = sessionState.serverUrl,
            initialUsername = sessionState.username,
            isLoading = authLoading,
            errorMessage = authError,
            onLogin = vm::login
        )
        return
    }

    val homeState by vm.homeState.collectAsStateWithLifecycle()
    val searchState by vm.searchState.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val playlistsLoading by vm.playlistsLoading.collectAsStateWithLifecycle()
    val libraryState by vm.libraryState.collectAsStateWithLifecycle()
    val offlineState by vm.offlineCache.state.collectAsStateWithLifecycle()
    val starredPaths by vm.starredTrackPaths.collectAsStateWithLifecycle()
    val playbackState by vm.playback.uiState.collectAsStateWithLifecycle()
    val albumDetail by vm.albumDetail.collectAsStateWithLifecycle()
    val artistDetail by vm.artistDetail.collectAsStateWithLifecycle()
    val playlistDetail by vm.playlistDetail.collectAsStateWithLifecycle()
    val detailLoading by vm.detailLoading.collectAsStateWithLifecycle()
    val detailError by vm.detailError.collectAsStateWithLifecycle()
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
    val lyricsLoading by vm.lyricsLoading.collectAsStateWithLifecycle()
    val similarState by vm.similarState.collectAsStateWithLifecycle()
    val toastMessage by vm.toastMessage.collectAsStateWithLifecycle()
    val appUpdateState by vm.appUpdateState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    var showPlayerSheet by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            vm.consumeToast()
        }
    }

    val openAlbum = remember(navController) {
        { artist: String, album: String ->
            val a1 = MediaIds.encodeB64(artist)
            val a2 = MediaIds.encodeB64(album)
            navController.navigate("album/$a1/$a2")
        }
    }
    val openArtist = remember(navController) {
        { artist: String ->
            val a1 = MediaIds.encodeB64(artist)
            navController.navigate("artist/$a1")
        }
    }
    val openPlaylist = remember(navController) {
        { id: Int -> navController.navigate("playlist/$id") }
    }

    val downloadedPaths = offlineState.manualPaths
    val autoCachedPaths = offlineState.autoPaths
    val downloadingPaths = offlineState.downloadingPaths

    Scaffold(
        containerColor = ZikprBg,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Column {
                val activeTrack = playbackState.currentTrack
                if (activeTrack != null) {
                    val progress = if (playbackState.durationMs > 0L) {
                        playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()
                    } else 0f
                    MiniPlayerBar(
                        track = activeTrack,
                        isPlaying = playbackState.isPlaying,
                        isStarred = starredPaths.contains(activeTrack.path),
                        progressFraction = progress,
                        autoDjEnabled = playbackState.autoDjEnabled,
                        container = vm.container,
                        onOpenPlayer = { showPlayerSheet = true },
                        onTogglePlayPause = vm.playback::togglePlayPause,
                        onSkipNext = vm.playback::skipNext,
                        onToggleStar = { vm.toggleStarTrack(activeTrack) }
                    )
                }

                NavigationBar(containerColor = ZikprSurface) {
                    TopTab.entries.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(TopTab.HOME.route) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = ZikprPrimary,
                                selectedTextColor = ZikprPrimary,
                                unselectedIconColor = ZikprTextMuted,
                                unselectedTextColor = ZikprTextMuted
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val remoteUpdate = appUpdateState.remote
            if (appUpdateState.hasUpdate && !appUpdateState.dismissedBanner && remoteUpdate != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ZikprPrimary.copy(alpha = 0.16f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Mise à jour zikPR v${remoteUpdate.versionName} disponible",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ZikprPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { vm.downloadAndInstallUpdate(context) },
                        enabled = !appUpdateState.isDownloading
                    ) {
                        Text(if (appUpdateState.isDownloading) "..." else "Installer")
                    }
                    IconButton(onClick = vm::dismissUpdateBanner) {
                        Icon(Icons.Rounded.Close, contentDescription = "Masquer", tint = ZikprTextMuted)
                    }
                }
            }
            Box(modifier = Modifier.weight(1f)) {
            NavHost(
                navController = navController,
                startDestination = TopTab.HOME.route
            ) {
                composable(TopTab.HOME.route) {
                    HomeScreen(
                        state = homeState,
                        container = vm.container,
                        onRefresh = { vm.refreshHome() },
                        onSelectFilter = vm::setHomeFilter,
                        onLoadMore = vm::loadMoreCatalog,
                        onPlayQuickMix = vm::playQuickMix,
                        onOpenAlbum = openAlbum,
                        onOpenArtist = openArtist
                    )
                }

                composable(TopTab.SEARCH.route) {
                    SearchScreen(
                        state = searchState,
                        container = vm.container,
                        currentPlayingPath = playbackState.currentTrack?.path,
                        starredPaths = starredPaths,
                        downloadedPaths = downloadedPaths,
                        autoCachedPaths = autoCachedPaths,
                        downloadingPaths = downloadingPaths,
                        onQueryChanged = vm::onSearchQueryChanged,
                        onOpenArtist = openArtist,
                        onOpenAlbum = openAlbum,
                        onPlayTracksAt = { tracks, idx -> vm.playback.playTracks(tracks, idx) },
                        onToggleStarTrack = vm::toggleStarTrack,
                        onPlayNext = vm.playback::playNext,
                        onAddToQueue = { t ->
                            vm.playback.addToQueue(listOf(t))
                            vm.showToast("Ajouté à la file : ${t.displayTitle}")
                        },
                        onStartRadio = vm::startRadioFrom,
                        onFindSimilar = vm::findSimilarTracks,
                        onDownloadTrack = vm::downloadTrackOffline,
                        onRemoveOffline = { t -> vm.offlineCache.removeTrack(t.path) }
                    )
                }

                composable(TopTab.PLAYLISTS.route) {
                    PlaylistsScreen(
                        playlists = playlists,
                        isLoading = playlistsLoading,
                        onRefresh = vm::refreshPlaylists,
                        onOpenPlaylist = openPlaylist
                    )
                }

                composable(TopTab.LIBRARY.route) {
                    LibraryScreen(
                        libraryState = libraryState,
                        offlineState = offlineState,
                        sessionState = sessionState,
                        appUpdateState = appUpdateState,
                        container = vm.container,
                        currentPlayingPath = playbackState.currentTrack?.path,
                        starredPaths = starredPaths,
                        onRefresh = vm::refreshLibrary,
                        onOpenAlbum = openAlbum,
                        onOpenArtist = openArtist,
                        onPlayTracksAt = { tracks, idx, shuffle -> vm.playback.playTracks(tracks, idx, shuffle) },
                        onToggleStarTrack = vm::toggleStarTrack,
                        onPlayNext = vm.playback::playNext,
                        onAddToQueue = { t ->
                            vm.playback.addToQueue(listOf(t))
                            vm.showToast("Ajouté à la file : ${t.displayTitle}")
                        },
                        onStartRadio = vm::startRadioFrom,
                        onFindSimilar = vm::findSimilarTracks,
                        onDownloadTrack = vm::downloadTrackOffline,
                        onRemoveOffline = { t -> vm.offlineCache.removeTrack(t.path) },
                        onClearManualOffline = vm::clearManualOffline,
                        onClearAutoOffline = vm::clearAutoOffline,
                        onCancelOfflineDownloads = vm::cancelOfflineDownloads,
                        onSetManualCacheMaxMb = vm::setManualCacheMaxMb,
                        onSetAutoCachePreloadCount = vm::setAutoCachePreloadCount,
                        onSetAutoCacheMaxMb = vm::setAutoCacheMaxMb,
                        onToggleAutoDj = vm.playback::toggleAutoDj,
                        onCheckAppUpdate = { vm.checkAppUpdate(silent = false) },
                        onInstallAppUpdate = { vm.downloadAndInstallUpdate(context) },
                        onLogout = vm::logout
                    )
                }

                composable(
                    route = "album/{artistB64}/{albumB64}",
                    arguments = listOf(
                        navArgument("artistB64") { type = NavType.StringType },
                        navArgument("albumB64") { type = NavType.StringType }
                    )
                ) { entry ->
                    val artist = MediaIds.decodeB64(entry.arguments?.getString("artistB64").orEmpty())
                    val album = MediaIds.decodeB64(entry.arguments?.getString("albumB64").orEmpty())
                    LaunchedEffect(artist, album) {
                        vm.loadAlbumDetail(artist, album)
                    }
                    AlbumDetailScreen(
                        detail = albumDetail,
                        isLoading = detailLoading,
                        error = detailError,
                        container = vm.container,
                        currentPlayingPath = playbackState.currentTrack?.path,
                        starredPaths = starredPaths,
                        downloadedPaths = downloadedPaths,
                        autoCachedPaths = autoCachedPaths,
                        downloadingPaths = downloadingPaths,
                        offlineState = offlineState,
                        onCancelDownloads = vm::cancelOfflineDownloads,
                        onBack = { navController.popBackStack() },
                        onRetry = { vm.loadAlbumDetail(artist, album) },
                        onOpenArtist = openArtist,
                        onToggleStarAlbum = {
                            albumDetail?.let { vm.toggleStarAlbum(it.toAlbumDto()) }
                        },
                        onPlayTracksAt = { tracks, idx, shuffle -> vm.playback.playTracks(tracks, idx, shuffle) },
                        onAddToQueueAll = { tracks ->
                            vm.playback.addToQueue(tracks)
                            vm.showToast("${tracks.size} titres ajoutés à la file")
                        },
                        onDownloadAll = vm::downloadTracksOffline,
                        onToggleStarTrack = vm::toggleStarTrack,
                        onPlayNext = vm.playback::playNext,
                        onAddToQueue = { t ->
                            vm.playback.addToQueue(listOf(t))
                            vm.showToast("Ajouté à la file : ${t.displayTitle}")
                        },
                        onStartRadio = vm::startRadioFrom,
                        onFindSimilar = vm::findSimilarTracks,
                        onDownloadTrack = vm::downloadTrackOffline,
                        onRemoveOffline = { t -> vm.offlineCache.removeTrack(t.path) }
                    )
                }

                composable(
                    route = "artist/{artistB64}",
                    arguments = listOf(navArgument("artistB64") { type = NavType.StringType })
                ) { entry ->
                    val artist = MediaIds.decodeB64(entry.arguments?.getString("artistB64").orEmpty())
                    LaunchedEffect(artist) {
                        vm.loadArtistDetail(artist)
                    }
                    ArtistDetailScreen(
                        detail = artistDetail,
                        isLoading = detailLoading,
                        error = detailError,
                        container = vm.container,
                        onBack = { navController.popBackStack() },
                        onRetry = { vm.loadArtistDetail(artist) },
                        onToggleStarArtist = {
                            artistDetail?.let { vm.toggleStarArtist(it.artist, it.starred) }
                        },
                        onOpenAlbum = openAlbum
                    )
                }

                composable(
                    route = "playlist/{id}",
                    arguments = listOf(navArgument("id") { type = NavType.IntType })
                ) { entry ->
                    val plId = entry.arguments?.getInt("id") ?: 0
                    LaunchedEffect(plId) {
                        vm.loadPlaylistDetail(plId)
                    }
                    PlaylistDetailScreen(
                        detail = playlistDetail,
                        isLoading = detailLoading,
                        error = detailError,
                        container = vm.container,
                        currentPlayingPath = playbackState.currentTrack?.path,
                        starredPaths = starredPaths,
                        downloadedPaths = downloadedPaths,
                        autoCachedPaths = autoCachedPaths,
                        downloadingPaths = downloadingPaths,
                        offlineState = offlineState,
                        onCancelDownloads = vm::cancelOfflineDownloads,
                        onBack = { navController.popBackStack() },
                        onRetry = { vm.loadPlaylistDetail(plId) },
                        onPlayTracksAt = { tracks, idx, shuffle -> vm.playback.playTracks(tracks, idx, shuffle) },
                        onAddToQueueAll = { tracks ->
                            vm.playback.addToQueue(tracks)
                            vm.showToast("${tracks.size} titres ajoutés à la file")
                        },
                        onDownloadAll = vm::downloadTracksOffline,
                        onToggleStarTrack = vm::toggleStarTrack,
                        onPlayNext = vm.playback::playNext,
                        onAddToQueue = { t ->
                            vm.playback.addToQueue(listOf(t))
                            vm.showToast("Ajouté à la file : ${t.displayTitle}")
                        },
                        onStartRadio = vm::startRadioFrom,
                        onFindSimilar = vm::findSimilarTracks,
                        onDownloadTrack = vm::downloadTrackOffline,
                        onRemoveOffline = { t -> vm.offlineCache.removeTrack(t.path) },
                        onOpenAlbum = openAlbum,
                        onOpenArtist = openArtist
                    )
                }
            }
            }
        }
    }

    if (showPlayerSheet && playbackState.currentTrack != null) {
        PlayerSheet(
            state = playbackState,
            container = vm.container,
            starredPaths = starredPaths,
            downloadedPaths = downloadedPaths,
            autoCachedPaths = autoCachedPaths,
            downloadingPaths = downloadingPaths,
            lyrics = lyrics,
            lyricsLoading = lyricsLoading,
            onDismiss = { showPlayerSheet = false },
            onTogglePlayPause = vm.playback::togglePlayPause,
            onSeekTo = vm.playback::seekTo,
            onSkipNext = vm.playback::skipNext,
            onSkipPrevious = vm.playback::skipPrevious,
            onToggleShuffle = vm.playback::toggleShuffle,
            onCycleRepeat = vm.playback::cycleRepeatMode,
            onToggleAutoDj = vm.playback::toggleAutoDj,
            onToggleStarTrack = vm::toggleStarTrack,
            onDownloadTrack = vm::downloadTrackOffline,
            onFindSimilar = { track ->
                showPlayerSheet = false
                vm.findSimilarTracks(track)
            },
            onPlayQueueIndex = vm.playback::playQueueIndex,
            onRemoveQueueIndex = vm.playback::removeFromQueue,
            onClearQueue = vm.playback::clearQueue,
            onLoadLyrics = vm::loadLyricsFor,
            onOpenAlbum = openAlbum,
            onOpenArtist = openArtist
        )
    }

    if (similarState.seed != null) {
        SimilarTracksModalSheet(
            state = similarState,
            container = vm.container,
            currentPlayingPath = playbackState.currentTrack?.path,
            starredPaths = starredPaths,
            downloadedPaths = downloadedPaths,
            autoCachedPaths = autoCachedPaths,
            downloadingPaths = downloadingPaths,
            onDismiss = vm::dismissSimilarSheet,
            onPlayTracksAt = { tracks, idx -> vm.playback.playTracks(tracks, idx) },
            onToggleStarTrack = vm::toggleStarTrack,
            onPlayNext = vm.playback::playNext,
            onAddToQueue = { t ->
                vm.playback.addToQueue(listOf(t))
                vm.showToast("Ajouté à la file : ${t.displayTitle}")
            },
            onStartRadio = { t ->
                vm.dismissSimilarSheet()
                vm.startRadioFrom(t)
            },
            onDownloadTrack = vm::downloadTrackOffline,
            onRemoveOffline = { t -> vm.offlineCache.removeTrack(t.path) }
        )
    }
}
