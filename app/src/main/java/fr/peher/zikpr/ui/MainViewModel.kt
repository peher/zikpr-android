package fr.peher.zikpr.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.peher.zikpr.BuildConfig
import fr.peher.zikpr.ZikprApp
import fr.peher.zikpr.data.AlbumDetailResponse
import fr.peher.zikpr.data.AlbumDto
import fr.peher.zikpr.data.AppVersionResponse
import fr.peher.zikpr.data.ArtistDetailResponse
import fr.peher.zikpr.data.ArtistDto
import fr.peher.zikpr.data.LyricsResponse
import fr.peher.zikpr.data.PlaylistDetailResponse
import fr.peher.zikpr.data.PlaylistDto
import fr.peher.zikpr.data.SearchResponse
import fr.peher.zikpr.data.TrackDto
import fr.peher.zikpr.data.ZikprApiException
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class CatalogFilter(val label: String, val sortParam: String) {
    RECENT("Nouveaux", "recent"),
    RANDOM("Aléatoire", "random"),
    ALBUM("A → Z", "album"),
    STARRED("Favoris ♥", "starred"),
    ARTISTS("Artistes", "artists")
}

data class HomeUiState(
    val isLoading: Boolean = false,
    val newAlbums: List<AlbumDto> = emptyList(),
    val filter: CatalogFilter = CatalogFilter.RECENT,
    val catalogAlbums: List<AlbumDto> = emptyList(),
    val catalogPage: Int = 1,
    val catalogHasMore: Boolean = false,
    val artists: List<ArtistDto> = emptyList(),
    val artistsPage: Int = 1,
    val artistsHasMore: Boolean = false,
    val error: String? = null
)

data class SearchUiState(
    val query: String = "",
    val isSearching: Boolean = false,
    val results: SearchResponse = SearchResponse(),
    val error: String? = null
)

data class LibraryUiState(
    val isLoading: Boolean = false,
    val favTracks: List<TrackDto> = emptyList(),
    val favAlbums: List<AlbumDto> = emptyList(),
    val recentTracks: List<TrackDto> = emptyList(),
    val error: String? = null
)

data class SimilarSheetState(
    val seed: TrackDto? = null,
    val tracks: List<TrackDto> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

data class AppUpdateUiState(
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val checkedOnce: Boolean = false,
    val remote: AppVersionResponse? = null,
    val dismissedBanner: Boolean = false
) {
    val hasUpdate: Boolean
        get() = remote != null && remote.available && remote.versionCode > BuildConfig.VERSION_CODE
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    val container = (application as ZikprApp).container
    val sessionStore = container.sessionStore
    val playback = container.playbackController
    val offlineCache = container.offlineCache

    private val _authLoading = MutableStateFlow(false)
    val authLoading: StateFlow<Boolean> = _authLoading.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _homeState = MutableStateFlow(HomeUiState())
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _playlists = MutableStateFlow<List<PlaylistDto>>(emptyList())
    val playlists: StateFlow<List<PlaylistDto>> = _playlists.asStateFlow()

    private val _playlistsLoading = MutableStateFlow(false)
    val playlistsLoading: StateFlow<Boolean> = _playlistsLoading.asStateFlow()

    private val _libraryState = MutableStateFlow(LibraryUiState())
    val libraryState: StateFlow<LibraryUiState> = _libraryState.asStateFlow()

    private val _starredTrackPaths = MutableStateFlow<Set<String>>(emptySet())
    val starredTrackPaths: StateFlow<Set<String>> = _starredTrackPaths.asStateFlow()

    private val _albumDetail = MutableStateFlow<AlbumDetailResponse?>(null)
    val albumDetail: StateFlow<AlbumDetailResponse?> = _albumDetail.asStateFlow()

    private val _artistDetail = MutableStateFlow<ArtistDetailResponse?>(null)
    val artistDetail: StateFlow<ArtistDetailResponse?> = _artistDetail.asStateFlow()

    private val _playlistDetail = MutableStateFlow<PlaylistDetailResponse?>(null)
    val playlistDetail: StateFlow<PlaylistDetailResponse?> = _playlistDetail.asStateFlow()

    private val _detailLoading = MutableStateFlow(false)
    val detailLoading: StateFlow<Boolean> = _detailLoading.asStateFlow()

    private val _detailError = MutableStateFlow<String?>(null)
    val detailError: StateFlow<String?> = _detailError.asStateFlow()

    private val _lyrics = MutableStateFlow<LyricsResponse?>(null)
    val lyrics: StateFlow<LyricsResponse?> = _lyrics.asStateFlow()
    private val _lyricsTrackPath = MutableStateFlow<String?>(null)
    private val _lyricsLoading = MutableStateFlow(false)
    val lyricsLoading: StateFlow<Boolean> = _lyricsLoading.asStateFlow()

    private val _similarState = MutableStateFlow(SimilarSheetState())
    val similarState: StateFlow<SimilarSheetState> = _similarState.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _appUpdateState = MutableStateFlow(AppUpdateUiState())
    val appUpdateState: StateFlow<AppUpdateUiState> = _appUpdateState.asStateFlow()

    private var searchJob: Job? = null

    init {
        if (sessionStore.current.isLoggedIn) {
            verifySessionAndLoadInitial()
        }
    }

    fun consumeToast() {
        _toastMessage.value = null
    }

    fun showToast(msg: String) {
        _toastMessage.value = msg
    }

    private fun handleApiError(t: Throwable, fallback: String): String {
        if (t is CancellationException) throw t
        if (t is ZikprApiException && t.isUnauthorized) {
            sessionStore.clearAuth()
            return "Session expirée, veuillez vous reconnecter."
        }
        return t.message?.takeIf { it.isNotBlank() } ?: fallback
    }

    fun login(serverUrl: String, username: String, password: String) {
        viewModelScope.launch {
            _authLoading.value = true
            _authError.value = null
            try {
                container.api.login(serverUrl, username, password)
                verifySessionAndLoadInitial()
            } catch (t: Throwable) {
                _authError.value = handleApiError(t, "Connexion impossible")
            } finally {
                _authLoading.value = false
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            playback.clearQueue()
            container.api.logout()
            _authError.value = null
            _homeState.value = HomeUiState()
            _playlists.value = emptyList()
            _libraryState.value = LibraryUiState()
        }
    }

    fun verifySessionAndLoadInitial() {
        refreshHome()
        refreshStarred()
        refreshPlaylists()
        refreshLibrary()
        checkAppUpdate(silent = true)
    }

    fun refreshStarred() {
        viewModelScope.launch {
            runCatching {
                val res = container.api.getStarred()
                container.starredPaths.clear()
                container.starredPaths.addAll(res.trackPaths)
                container.registerTracks(res.tracks)
                _starredTrackPaths.value = res.trackPaths.toSet()
                _libraryState.value = _libraryState.value.copy(
                    favTracks = res.tracks,
                    favAlbums = res.albums
                )
            }
        }
    }

    fun refreshHome(forceFilter: CatalogFilter? = null) {
        val filter = forceFilter ?: _homeState.value.filter
        viewModelScope.launch {
            _homeState.value = _homeState.value.copy(isLoading = true, filter = filter, error = null)
            try {
                val newRes = container.api.getAlbums(sort = "recent", page = 1, perPage = 16)
                if (filter == CatalogFilter.ARTISTS) {
                    val artRes = container.api.getArtists(page = 1, perPage = 60)
                    _homeState.value = _homeState.value.copy(
                        isLoading = false,
                        newAlbums = newRes.albums,
                        artists = artRes.artists,
                        artistsPage = 1,
                        artistsHasMore = artRes.page < artRes.pages
                    )
                } else {
                    val catRes = if (filter == CatalogFilter.RECENT) {
                        container.api.getAlbums(sort = "recent", page = 1, perPage = 36)
                    } else {
                        container.api.getAlbums(sort = filter.sortParam, page = 1, perPage = 36)
                    }
                    _homeState.value = _homeState.value.copy(
                        isLoading = false,
                        newAlbums = newRes.albums,
                        catalogAlbums = catRes.albums,
                        catalogPage = 1,
                        catalogHasMore = catRes.page < catRes.pages
                    )
                }
            } catch (t: Throwable) {
                _homeState.value = _homeState.value.copy(
                    isLoading = false,
                    error = handleApiError(t, "Impossible de charger l'accueil")
                )
            }
        }
    }

    fun setHomeFilter(filter: CatalogFilter) {
        if (filter == _homeState.value.filter && (filter != CatalogFilter.RANDOM)) return
        refreshHome(filter)
    }

    fun loadMoreCatalog() {
        val s = _homeState.value
        if (s.isLoading) return
        viewModelScope.launch {
            if (s.filter == CatalogFilter.ARTISTS) {
                if (!s.artistsHasMore) return@launch
                runCatching {
                    val nextPage = s.artistsPage + 1
                    val res = container.api.getArtists(page = nextPage, perPage = 60)
                    _homeState.value = _homeState.value.copy(
                        artists = s.artists + res.artists,
                        artistsPage = nextPage,
                        artistsHasMore = res.page < res.pages
                    )
                }
            } else {
                if (!s.catalogHasMore) return@launch
                runCatching {
                    val nextPage = s.catalogPage + 1
                    val res = container.api.getAlbums(sort = s.filter.sortParam, page = nextPage, perPage = 36)
                    _homeState.value = _homeState.value.copy(
                        catalogAlbums = s.catalogAlbums + res.albums,
                        catalogPage = nextPage,
                        catalogHasMore = res.page < res.pages
                    )
                }
            }
        }
    }

    fun onSearchQueryChanged(q: String) {
        _searchState.value = _searchState.value.copy(query = q, error = null)
        searchJob?.cancel()
        val clean = q.trim()
        if (clean.isEmpty()) {
            _searchState.value = _searchState.value.copy(isSearching = false, results = SearchResponse())
            return
        }
        searchJob = viewModelScope.launch {
            delay(280)
            _searchState.value = _searchState.value.copy(isSearching = true)
            try {
                val res = container.api.search(clean, limit = 15)
                container.registerTracks(res.tracks)
                _searchState.value = _searchState.value.copy(
                    isSearching = false,
                    results = res,
                    error = null
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _searchState.value = _searchState.value.copy(
                    isSearching = false,
                    error = handleApiError(t, "Erreur de recherche")
                )
            }
        }
    }

    fun refreshPlaylists() {
        viewModelScope.launch {
            _playlistsLoading.value = true
            runCatching { container.api.getPlaylists() }
                .onSuccess { _playlists.value = it }
            _playlistsLoading.value = false
        }
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            _libraryState.value = _libraryState.value.copy(isLoading = true, error = null)
            try {
                val starred = container.api.getStarred()
                val recent = container.api.getRecent(limit = 50)
                container.starredPaths.clear()
                container.starredPaths.addAll(starred.trackPaths)
                container.registerTracks(starred.tracks + recent)
                _starredTrackPaths.value = starred.trackPaths.toSet()
                _libraryState.value = LibraryUiState(
                    isLoading = false,
                    favTracks = starred.tracks,
                    favAlbums = starred.albums,
                    recentTracks = recent
                )
            } catch (t: Throwable) {
                _libraryState.value = _libraryState.value.copy(
                    isLoading = false,
                    error = handleApiError(t, "Impossible de charger la bibliothèque")
                )
            }
        }
    }

    fun loadAlbumDetail(artist: String, album: String) {
        viewModelScope.launch {
            _detailLoading.value = true
            _detailError.value = null
            _albumDetail.value = null
            try {
                val detail = container.api.getAlbumDetail(artist, album)
                container.registerTracks(detail.tracks)
                _albumDetail.value = detail
            } catch (t: Throwable) {
                val cached = offlineCache.state.value.orderedTracks
                    .map { it.track }
                    .filter { it.artist == artist && it.album == album }
                if (cached.isNotEmpty()) {
                    _albumDetail.value = AlbumDetailResponse(
                        artist = artist,
                        album = album,
                        songCount = cached.size,
                        totalDuration = cached.sumOf { it.duration },
                        coverPath = cached.first().path,
                        tracks = cached
                    )
                } else {
                    _detailError.value = handleApiError(t, "Album introuvable")
                }
            } finally {
                _detailLoading.value = false
            }
        }
    }

    fun loadArtistDetail(artist: String) {
        viewModelScope.launch {
            _detailLoading.value = true
            _detailError.value = null
            _artistDetail.value = null
            try {
                _artistDetail.value = container.api.getArtistDetail(artist)
            } catch (t: Throwable) {
                _detailError.value = handleApiError(t, "Artiste introuvable")
            } finally {
                _detailLoading.value = false
            }
        }
    }

    fun loadPlaylistDetail(id: Int) {
        viewModelScope.launch {
            _detailLoading.value = true
            _detailError.value = null
            _playlistDetail.value = null
            try {
                val detail = container.api.getPlaylistDetail(id)
                container.registerTracks(detail.tracks)
                _playlistDetail.value = detail
            } catch (t: Throwable) {
                _detailError.value = handleApiError(t, "Playlist introuvable")
            } finally {
                _detailLoading.value = false
            }
        }
    }

    fun playQuickMix(kind: String, label: String) {
        viewModelScope.launch {
            try {
                val mix = container.api.getQuickMix(kind, count = 35)
                if (mix.tracks.isEmpty()) {
                    showToast("Aucun titre disponible pour $label")
                } else {
                    playback.playTracks(mix.tracks, startIndex = 0)
                    showToast("$label (${mix.tracks.size} titres)")
                }
            } catch (t: Throwable) {
                showToast(handleApiError(t, "Impossible de lancer le mix"))
            }
        }
    }

    fun startRadioFrom(track: TrackDto) {
        viewModelScope.launch {
            try {
                val next = container.api.radioNext(track.path, listOf(track.path), limit = 15)
                val all = listOf(track) + next
                container.sessionStore.setAutoDjEnabled(true)
                playback.playTracks(all, startIndex = 0)
                showToast("Radio lancée à partir de ${track.displayTitle}")
            } catch (t: Throwable) {
                playback.playTracks(listOf(track), 0)
                showToast(handleApiError(t, "Lecture du titre sans radio réseau"))
            }
        }
    }

    fun findSimilarTracks(track: TrackDto) {
        viewModelScope.launch {
            _similarState.value = SimilarSheetState(seed = track, isLoading = true)
            try {
                val res = container.api.getSimilar(track.path)
                container.registerTracks(res.similar)
                _similarState.value = SimilarSheetState(seed = track, tracks = res.similar, isLoading = false)
            } catch (t: Throwable) {
                _similarState.value = SimilarSheetState(
                    seed = track,
                    isLoading = false,
                    error = handleApiError(t, "Titres similaires indisponibles")
                )
            }
        }
    }

    fun dismissSimilarSheet() {
        _similarState.value = SimilarSheetState()
    }

    fun loadLyricsFor(trackPath: String) {
        if (_lyricsTrackPath.value == trackPath && _lyrics.value != null) return
        _lyricsTrackPath.value = trackPath
        viewModelScope.launch {
            _lyricsLoading.value = true
            _lyrics.value = null
            runCatching { container.api.getLyrics(trackPath) }
                .onSuccess { _lyrics.value = it }
                .onFailure { _lyrics.value = LyricsResponse(found = false) }
            _lyricsLoading.value = false
        }
    }

    fun toggleStarTrack(track: TrackDto) {
        val next = !_starredTrackPaths.value.contains(track.path)
        if (next) {
            _starredTrackPaths.value = _starredTrackPaths.value + track.path
        } else {
            _starredTrackPaths.value = _starredTrackPaths.value - track.path
        }
        container.updateStarredPath(track.path, next)
        playback.refreshStarLayout()
        viewModelScope.launch {
            runCatching { container.api.setStarred("track", track.path, next) }
                .onSuccess { refreshStarred() }
                .onFailure {
                    container.updateStarredPath(track.path, !next)
                    _starredTrackPaths.value = container.starredPaths.toSet()
                    showToast("Erreur lors de la mise à jour des favoris")
                }
        }
    }

    fun toggleStarAlbum(album: AlbumDto) {
        val next = !album.starred
        _albumDetail.value?.let { current ->
            if (current.artist == album.artist && current.album == album.album) {
                _albumDetail.value = current.copy(starred = next)
            }
        }
        viewModelScope.launch {
            runCatching { container.api.setStarred("album", album.resolvedAlbumKey(), next) }
                .onSuccess {
                    showToast(if (next) "Album ajouté aux favoris" else "Album retiré des favoris")
                    refreshStarred()
                }
                .onFailure { showToast("Erreur lors de la mise à jour des favoris") }
        }
    }

    fun toggleStarArtist(artistName: String, currentlyStarred: Boolean) {
        val next = !currentlyStarred
        _artistDetail.value?.let { current ->
            if (current.artist == artistName) {
                _artistDetail.value = current.copy(starred = next)
            }
        }
        viewModelScope.launch {
            runCatching { container.api.setStarred("artist", artistName, next) }
                .onSuccess {
                    showToast(if (next) "Artiste ajouté aux favoris" else "Artiste retiré des favoris")
                }
                .onFailure { showToast("Erreur lors de la mise à jour des favoris") }
        }
    }

    fun downloadTrackOffline(track: TrackDto) {
        val wasAuto = offlineCache.state.value.autoPaths.contains(track.path)
        val res = offlineCache.downloadTrack(
            track = track,
            maxManualMb = sessionStore.current.manualCacheMaxMb
        )
        showToast(
            when {
                res.cacheFull ->
                    "Cache manuel plein (${formatLimitMb(sessionStore.current.manualCacheMaxMb)}) — augmentez la limite dans Compte & Auto"
                wasAuto && res.queuedCount > 0 ->
                    "Épinglé hors-ligne (manuel) : ${track.displayTitle}"
                res.queuedCount == 0 && res.alreadyCachedCount > 0 ->
                    "Déjà hors-ligne : ${track.displayTitle}"
                else ->
                    "Téléchargement hors-ligne : ${track.displayTitle}"
            }
        )
    }

    fun downloadTracksOffline(tracks: List<TrackDto>, label: String) {
        val maxMb = sessionStore.current.manualCacheMaxMb
        val res = offlineCache.downloadTracks(
            tracks = tracks,
            label = label,
            maxManualMb = maxMb
        )
        val msg = when {
            res.cacheFull ->
                "Cache manuel plein (${formatLimitMb(maxMb)}) — augmentez la limite dans Compte & Auto ou libérez de l'espace."
            res.queuedCount == 0 && res.alreadyCachedCount > 0 ->
                "« $label » est déjà entièrement hors-ligne (${res.alreadyCachedCount} titres)."
            res.truncatedByLimit ->
                "Téléchargement lancé : ${res.queuedCount} titre(s) retenu(s) jusqu'à la limite (${formatLimitMb(maxMb)})"
            res.queuedCount > 0 ->
                "Téléchargement hors-ligne lancé : $label (${res.queuedCount} titre${if (res.queuedCount > 1) "s" else ""})"
            else -> "Aucun morceau à télécharger."
        }
        showToast(msg)
    }

    fun cancelOfflineDownloads() {
        offlineCache.cancelManualDownloads()
        showToast("Téléchargements hors-ligne annulés")
    }

    fun clearManualOffline() {
        offlineCache.clearManualCache()
        showToast("Cache manuel vidé")
    }

    fun clearAutoOffline() {
        offlineCache.clearAutoCache()
        showToast("Cache automatique vidé")
    }

    fun setManualCacheMaxMb(maxMb: Int) {
        sessionStore.setManualCacheMaxMb(maxMb)
    }

    private fun formatLimitMb(maxMb: Int): String = when {
        maxMb <= 0 -> "Illimité"
        maxMb >= 1024 && maxMb % 1024 == 0 -> "${maxMb / 1024} Go"
        maxMb >= 1024 -> "${"%.1f".format(maxMb / 1024f)} Go"
        else -> "$maxMb Mo"
    }

    fun setAutoCachePreloadCount(count: Int) {
        val clamped = count.coerceIn(0, 15)
        sessionStore.setAutoCachePreloadCount(clamped)
        playback.refreshPreload()
    }

    fun setAutoCacheMaxMb(maxMb: Int) {
        val clamped = maxMb.coerceIn(256, 16384)
        sessionStore.setAutoCacheMaxMb(clamped)
        offlineCache.enforceAutoLimit(
            maxAutoMb = clamped,
            activePath = playback.uiState.value.currentTrack?.path
        )
    }

    fun dismissUpdateBanner() {
        _appUpdateState.value = _appUpdateState.value.copy(dismissedBanner = true)
    }

    fun checkAppUpdate(silent: Boolean = false) {
        if (_appUpdateState.value.isChecking) return
        viewModelScope.launch {
            _appUpdateState.value = _appUpdateState.value.copy(isChecking = true)
            try {
                val res = container.api.getAppVersion()
                _appUpdateState.value = _appUpdateState.value.copy(
                    isChecking = false,
                    checkedOnce = true,
                    remote = res,
                    dismissedBanner = if (res.available && res.versionCode > BuildConfig.VERSION_CODE) {
                        false
                    } else {
                        _appUpdateState.value.dismissedBanner
                    }
                )
                if (!silent) {
                    val msg = when {
                        !res.available -> "Aucun APK publié sur le serveur pour le moment."
                        res.versionCode > BuildConfig.VERSION_CODE ->
                            "Nouvelle version disponible : v${res.versionName}"
                        else -> "Vous utilisez déjà la dernière version (v${BuildConfig.VERSION_NAME})."
                    }
                    showToast(msg)
                }
            } catch (t: Throwable) {
                _appUpdateState.value = _appUpdateState.value.copy(isChecking = false)
                if (!silent) {
                    showToast(handleApiError(t, "Impossible de vérifier les mises à jour"))
                }
            }
        }
    }

    fun downloadAndInstallUpdate(context: Context) {
        if (_appUpdateState.value.isDownloading) return
        if (!context.packageManager.canRequestPackageInstalls()) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            showToast("Autorisez l'installation depuis zikPR, puis relancez la mise à jour.")
            return
        }

        viewModelScope.launch {
            _appUpdateState.value = _appUpdateState.value.copy(isDownloading = true)
            try {
                val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
                val apkFile = File(updatesDir, "zikpr-update.apk")
                container.api.downloadToFile(container.api.appApkUrl(), apkFile)
                val uri = FileProvider.getUriForFile(
                    context,
                    "${BuildConfig.APPLICATION_ID}.fileprovider",
                    apkFile
                )
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(installIntent)
            } catch (t: Throwable) {
                showToast(handleApiError(t, "Échec du téléchargement de la mise à jour"))
            } finally {
                _appUpdateState.value = _appUpdateState.value.copy(isDownloading = false)
            }
        }
    }
}
