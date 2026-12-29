package fr.peher.zikpr.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import fr.peher.zikpr.AppContainer
import fr.peher.zikpr.MainActivity
import fr.peher.zikpr.R
import fr.peher.zikpr.ZikprApp
import fr.peher.zikpr.data.OfflineCacheManager
import fr.peher.zikpr.data.SavedPlaybackState
import fr.peher.zikpr.data.TrackDto
import fr.peher.zikpr.widget.ZikprPlayerWidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

@OptIn(UnstableApi::class)
class ZikprMediaLibraryService : MediaLibraryService() {

    companion object {
        const val ACTION_TOGGLE_STAR = "fr.peher.zikpr.ACTION_TOGGLE_STAR"
        const val ACTION_TOGGLE_AUTO_DJ = "fr.peher.zikpr.ACTION_TOGGLE_AUTO_DJ"
        const val ACTION_PLAY_SIMILAR = "fr.peher.zikpr.ACTION_PLAY_SIMILAR"
        const val ACTION_PLAY_RANDOM_MIX = "fr.peher.zikpr.ACTION_PLAY_RANDOM_MIX"
        const val ACTION_REFRESH_CUSTOM_LAYOUT = "fr.peher.zikpr.ACTION_REFRESH_CUSTOM_LAYOUT"
        const val ACTION_REFRESH_PRELOAD = "fr.peher.zikpr.ACTION_REFRESH_PRELOAD"
        const val ACTION_WIDGET_RESUME_OR_MIX = "fr.peher.zikpr.ACTION_WIDGET_RESUME_OR_MIX"

        private val QUICK_MIX_ENTRIES = listOf(
            "random" to ("Lecture aléatoire" to "Mix infini de votre bibliothèque"),
            "favorites" to ("Mix Favoris ♥" to "Vos titres préférés"),
            "recent_added" to ("Nouveautés" to "Derniers ajouts à zikPR"),
            "calme" to ("Ambiance Calme" to "Morceaux doux et posés"),
            "energique" to ("Énergique" to "Rythme élevé et dynamique"),
            "soiree" to ("Soirée" to "Titres festifs et groove"),
            "nocturne" to ("Nocturne" to "Ambiance nuit & route"),
            "focus" to ("Focus" to "Concentration et instrumental"),
            "acoustique" to ("Acoustique" to "Guitare, voix & acoustique"),
            "forgotten" to ("Titres oubliés" to "Pépites peu jouées récemment")
        )
    }

    private lateinit var container: AppContainer
    private lateinit var player: ExoPlayer
    private var mediaSession: MediaLibrarySession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val folderTracksCache = ConcurrentHashMap<String, List<TrackDto>>()
    private val searchTracksCache = ConcurrentHashMap<String, List<MediaItem>>()
    private var lastAutoDjSeedPath: String? = null
    private var isFetchingAutoDj = false

    private val cmdToggleStar = SessionCommand(ACTION_TOGGLE_STAR, Bundle.EMPTY)
    private val cmdToggleAutoDj = SessionCommand(ACTION_TOGGLE_AUTO_DJ, Bundle.EMPTY)
    private val cmdPlaySimilar = SessionCommand(ACTION_PLAY_SIMILAR, Bundle.EMPTY)
    private val cmdPlayRandomMix = SessionCommand(ACTION_PLAY_RANDOM_MIX, Bundle.EMPTY)
    private val cmdRefreshLayout = SessionCommand(ACTION_REFRESH_CUSTOM_LAYOUT, Bundle.EMPTY)
    private val cmdRefreshPreload = SessionCommand(ACTION_REFRESH_PRELOAD, Bundle.EMPTY)
    private val cmdWidgetResume = SessionCommand(ACTION_WIDGET_RESUME_OR_MIX, Bundle.EMPTY)
    private var widgetCoverJob: Job? = null
    private var widgetProgressJob: Job? = null
    private var persistJob: Job? = null
    @Volatile
    private var hasCompletedRestore = false
    @Volatile
    private var currentQueueLabel: String = ""
    private var lastReportedPlayPath: String? = null

    override fun onCreate() {
        super.onCreate()
        container = (application as ZikprApp).container

        val dataSourceFactory = OfflineAwareDataSourceFactory(
            offlineCache = container.offlineCache,
            httpFactory = OkHttpDataSource.Factory(container.api.okHttpClient)
        )

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.addListener(playerListener)

        val sessionIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val bitmapLoader = ZikprBitmapLoader(this, container, serviceScope)

        mediaSession = MediaLibrarySession.Builder(this, player, libraryCallback)
            .setSessionActivity(sessionIntent)
            .setBitmapLoader(bitmapLoader)
            .setCustomLayout(buildCustomButtons())
            .build()

        // Restaure automatiquement la dernière file (mix aléatoire, album, playlist) sans relancer l'audio
        restoreSavedPlaybackStateOnStartup()

        // Précharge la liste des favoris en arrière-plan si déjà connecté
        if (container.sessionStore.current.isLoggedIn) {
            serviceScope.launch(Dispatchers.IO) {
                runCatching {
                    val starred = container.api.getStarred()
                    container.starredPaths.addAll(starred.trackPaths)
                    container.registerTracks(starred.tracks)
                    withContext(Dispatchers.Main) {
                        updateCustomLayout()
                        refreshWidgetFlags()
                    }
                }
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        persistPlaybackStateSync()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        widgetCoverJob?.cancel()
        widgetProgressJob?.cancel()
        persistJob?.cancel()
        persistPlaybackStateSync()
        val pos = runCatching { player.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L)
        val dur = runCatching { resolveCurrentDurationMs() }.getOrDefault(0L)
        ZikprPlayerWidgetProvider.updatePlayStateOnly(this, false, pos, dur)
        mediaSession?.run {
            player.removeListener(playerListener)
            player.release()
            release()
            mediaSession = null
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun isAndroidAutoConnected(): Boolean {
        val session = mediaSession ?: return false
        return session.connectedControllers.any { info ->
            val pkg = info.packageName
            pkg == "com.google.android.projection.gearhead" ||
                pkg.contains("car", ignoreCase = true) ||
                pkg.contains("auto", ignoreCase = true)
        }
    }

    private fun currentTrackPath(): String? =
        player.currentMediaItem?.let(MediaIds::extractTrackPath)

    private fun buildCustomButtons(): ImmutableList<CommandButton> {
        val path = currentTrackPath()
        val isStarred = path != null && container.starredPaths.contains(path)
        val autoDj = container.sessionStore.current.autoDjEnabled

        val starButton = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setSessionCommand(cmdToggleStar)
            .setCustomIconResId(if (isStarred) R.drawable.ic_heart_filled else R.drawable.ic_heart_outline)
            .setDisplayName(if (isStarred) "Retirer des favoris" else "Ajouter aux favoris")
            .setEnabled(path != null)
            .build()

        val similarButton = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setSessionCommand(cmdPlaySimilar)
            .setCustomIconResId(R.drawable.ic_similar_auto)
            .setDisplayName("Titre similaire")
            .setEnabled(path != null)
            .build()

        val autoDjButton = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setSessionCommand(cmdToggleAutoDj)
            .setCustomIconResId(if (autoDj) R.drawable.ic_infinity_on else R.drawable.ic_infinity_off)
            .setDisplayName(if (autoDj) "Radio infinie : Activée" else "Radio infinie : Coupée")
            .setEnabled(true)
            .build()

        return ImmutableList.of(starButton, similarButton, autoDjButton)
    }

    private fun updateCustomLayout() {
        mediaSession?.setCustomLayout(buildCustomButtons())
    }

    private fun resolveCurrentDurationMs(): Long {
        val pDur = player.duration
        if (pDur > 0L) return pDur
        val path = currentTrackPath()
        val trackDur = path?.let { container.trackRegistry[it]?.duration } ?: 0.0
        if (trackDur > 0.0) return (trackDur * 1000.0).toLong()
        return (player.currentMediaItem?.mediaMetadata?.durationMs ?: 0L).coerceAtLeast(0L)
    }

    private fun refreshWidgetFlags() {
        val path = currentTrackPath()
        val isStarred = path != null && container.starredPaths.contains(path)
        ZikprPlayerWidgetProvider.updateFlagsOnly(
            context = this,
            isStarred = isStarred,
            autoDjEnabled = container.sessionStore.current.autoDjEnabled,
            queueLabel = currentQueueLabel
        )
    }

    private fun updateWidgetProgressTicker(isPlaying: Boolean) {
        if (isPlaying && ZikprPlayerWidgetProvider.hasWidgets(this)) {
            if (widgetProgressJob?.isActive == true) return
            widgetProgressJob = serviceScope.launch {
                while (isActive && player.isPlaying) {
                    delay(5000L)
                    if (!player.isPlaying || !ZikprPlayerWidgetProvider.hasWidgets(this@ZikprMediaLibraryService)) break
                    ZikprPlayerWidgetProvider.updateProgressOnly(
                        context = this@ZikprMediaLibraryService,
                        positionMs = player.currentPosition.coerceAtLeast(0L),
                        durationMs = resolveCurrentDurationMs(),
                        isPlaying = true
                    )
                }
            }
        } else {
            widgetProgressJob?.cancel()
            widgetProgressJob = null
        }
    }

    private fun updatePersistTicker(isPlaying: Boolean) {
        if (isPlaying) {
            if (persistJob?.isActive == true) return
            persistJob = serviceScope.launch {
                while (isActive && player.isPlaying) {
                    delay(10_000L)
                    if (!player.isPlaying) break
                    persistPlaybackStateAsync()
                }
            }
        } else {
            persistJob?.cancel()
            persistJob = null
        }
    }

    private fun capturePlaybackState(): SavedPlaybackState? {
        val count = player.mediaItemCount
        if (count == 0) return null
        val tracks = buildList(count) {
            for (i in 0 until count) {
                MediaItemMapper.mediaItemToTrackFallback(player.getMediaItemAt(i), container)?.let(::add)
            }
        }
        if (tracks.isEmpty()) return null
        val idx = player.currentMediaItemIndex.coerceIn(0, tracks.lastIndex)
        return SavedPlaybackState(
            tracks = tracks,
            currentIndex = idx,
            positionMs = player.currentPosition.coerceAtLeast(0L),
            shuffleEnabled = player.shuffleModeEnabled,
            repeatMode = player.repeatMode,
            queueLabel = currentQueueLabel,
            savedAtMs = System.currentTimeMillis()
        )
    }

    private fun persistPlaybackStateAsync() {
        val count = player.mediaItemCount
        if (count == 0) {
            if (hasCompletedRestore) {
                serviceScope.launch(Dispatchers.IO) { container.playbackQueueStore.clear() }
            }
            return
        }
        val snapshot = capturePlaybackState() ?: return
        hasCompletedRestore = true
        serviceScope.launch(Dispatchers.IO) {
            container.playbackQueueStore.save(snapshot)
        }
    }

    private fun persistPlaybackStateSync() {
        val count = player.mediaItemCount
        if (count == 0) {
            if (hasCompletedRestore) container.playbackQueueStore.clear()
            return
        }
        val snapshot = capturePlaybackState() ?: return
        hasCompletedRestore = true
        container.playbackQueueStore.save(snapshot)
    }

    private fun restoreSavedPlaybackStateOnStartup() {
        serviceScope.launch {
            val saved = withContext(Dispatchers.IO) { container.playbackQueueStore.load() }
            if (player.mediaItemCount > 0) {
                hasCompletedRestore = true
                return@launch
            }
            if (saved != null && saved.tracks.isNotEmpty()) {
                currentQueueLabel = saved.queueLabel
                container.registerTracks(saved.tracks)
                val mapped = saved.tracks.map { MediaItemMapper.trackToPlayableMediaItem(it, container) }
                val safeIdx = saved.currentIndex.coerceIn(0, mapped.lastIndex)
                val safePos = saved.positionMs.coerceAtLeast(0L)
                lastReportedPlayPath = null
                player.shuffleModeEnabled = saved.shuffleEnabled
                player.repeatMode = saved.repeatMode
                player.playWhenReady = false
                player.setMediaItems(mapped, safeIdx, safePos)
                player.prepare()
                hasCompletedRestore = true
                updateCustomLayout()
                refreshWidgetForMediaItem(player.currentMediaItem)
            } else {
                hasCompletedRestore = true
            }
        }
    }

    private fun reportCurrentPlayIfNeeded() {
        if (!player.playWhenReady && !player.isPlaying) return
        val path = currentTrackPath() ?: return
        if (path == lastReportedPlayPath) return
        lastReportedPlayPath = path
        container.offlineCache.markAccessed(path)
        val client = if (isAndroidAutoConnected()) "Android Auto" else "Android"
        serviceScope.launch(Dispatchers.IO) {
            container.api.reportPlay(path, client)
        }
    }

    private fun refreshWidgetForMediaItem(mediaItem: MediaItem?) {
        widgetCoverJob?.cancel()
        if (mediaItem == null || player.mediaItemCount == 0) {
            ZikprPlayerWidgetProvider.updateWidgetState(
                context = this,
                trackPath = null,
                title = null,
                artist = null,
                album = "",
                queueLabel = "",
                isPlaying = false,
                isStarred = false,
                autoDjEnabled = container.sessionStore.current.autoDjEnabled,
                positionMs = 0L,
                durationMs = 0L,
                coverBitmap = null
            )
            return
        }
        val path = MediaIds.extractTrackPath(mediaItem)
        val title = mediaItem.mediaMetadata.title?.toString()
        val artist = mediaItem.mediaMetadata.artist?.toString()
        val album = mediaItem.mediaMetadata.albumTitle?.toString().orEmpty()
        val playing = player.isPlaying
        val isStarred = path != null && container.starredPaths.contains(path)
        val autoDj = container.sessionStore.current.autoDjEnabled
        val posMs = player.currentPosition.coerceAtLeast(0L)
        val durMs = resolveCurrentDurationMs()

        ZikprPlayerWidgetProvider.updateWidgetState(
            context = this,
            trackPath = path,
            title = title,
            artist = artist,
            album = album,
            queueLabel = currentQueueLabel,
            isPlaying = playing,
            isStarred = isStarred,
            autoDjEnabled = autoDj,
            positionMs = posMs,
            durationMs = durMs,
            keepExistingCover = true
        )

        if (!path.isNullOrBlank()) {
            widgetCoverJob = serviceScope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    val localCover = container.offlineCache.localCoverFileOrNull(path)
                    if (localCover != null) {
                        BitmapFactory.decodeFile(localCover.absolutePath)
                    } else {
                        container.api.coverUrl(path, size = 384)?.let { container.api.fetchBitmap(it) }
                    }
                }
                if (bmp != null && currentTrackPath() == path) {
                    ZikprPlayerWidgetProvider.updateWidgetState(
                        context = this@ZikprMediaLibraryService,
                        trackPath = path,
                        title = title,
                        artist = artist,
                        album = album,
                        queueLabel = currentQueueLabel,
                        isPlaying = player.isPlaying,
                        isStarred = container.starredPaths.contains(path),
                        autoDjEnabled = container.sessionStore.current.autoDjEnabled,
                        positionMs = player.currentPosition.coerceAtLeast(0L),
                        durationMs = resolveCurrentDurationMs(),
                        coverBitmap = bmp
                    )
                }
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            updateCustomLayout()
            refreshWidgetForMediaItem(mediaItem)
            triggerAutoPreload(mediaItem)
            if (!player.playWhenReady && !player.isPlaying) {
                lastReportedPlayPath = null
            } else {
                reportCurrentPlayIfNeeded()
            }
            if (mediaItem != null) {
                persistPlaybackStateAsync()
            }
            maybeFetchAutoDjNext()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            ZikprPlayerWidgetProvider.updatePlayStateOnly(
                context = this@ZikprMediaLibraryService,
                isPlaying = isPlaying,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = resolveCurrentDurationMs()
            )
            updateWidgetProgressTicker(isPlaying)
            updatePersistTicker(isPlaying)
            if (isPlaying) {
                reportCurrentPlayIfNeeded()
            }
            persistPlaybackStateAsync()
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (player.mediaItemCount == 0) {
                if (hasCompletedRestore) {
                    currentQueueLabel = ""
                    lastReportedPlayPath = null
                    persistPlaybackStateAsync()
                }
                refreshWidgetForMediaItem(null)
            } else {
                triggerAutoPreload(player.currentMediaItem)
                if (hasCompletedRestore) persistPlaybackStateAsync()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) {
                if (player.mediaItemCount > 0) {
                    ZikprPlayerWidgetProvider.updateProgressOnly(
                        context = this@ZikprMediaLibraryService,
                        positionMs = player.currentPosition.coerceAtLeast(0L),
                        durationMs = resolveCurrentDurationMs(),
                        isPlaying = player.isPlaying
                    )
                }
                maybeFetchAutoDjNext()
                if (hasCompletedRestore) persistPlaybackStateAsync()
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK && player.mediaItemCount > 0) {
                ZikprPlayerWidgetProvider.updateProgressOnly(
                    context = this@ZikprMediaLibraryService,
                    positionMs = newPosition.positionMs.coerceAtLeast(0L),
                    durationMs = resolveCurrentDurationMs(),
                    isPlaying = player.isPlaying
                )
                if (hasCompletedRestore) persistPlaybackStateAsync()
            }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            if (hasCompletedRestore) persistPlaybackStateAsync()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            if (hasCompletedRestore) persistPlaybackStateAsync()
        }
    }

    private fun triggerAutoPreload(activeMediaItem: MediaItem? = player.currentMediaItem) {
        if (!container.sessionStore.current.isLoggedIn) return
        val count = player.mediaItemCount
        if (count == 0) return
        val currentIndex = player.currentMediaItemIndex.coerceAtLeast(0)
        val preloadCount = container.sessionStore.current.autoCachePreloadCount
        val maxAutoMb = container.sessionStore.current.autoCacheMaxMb
        val activePath = activeMediaItem?.let(MediaIds::extractTrackPath)
        val timeline = player.currentTimeline
        val upcoming = buildList {
            if (!timeline.isEmpty && currentIndex in 0 until timeline.windowCount && preloadCount > 0) {
                var nextIdx = timeline.getNextWindowIndex(
                    currentIndex,
                    Player.REPEAT_MODE_OFF,
                    player.shuffleModeEnabled
                )
                val visited = HashSet<Int>()
                while (nextIdx != C.INDEX_UNSET && size < preloadCount && visited.add(nextIdx)) {
                    val item = player.getMediaItemAt(nextIdx)
                    val path = MediaIds.extractTrackPath(item)
                    if (path != null) {
                        val track = container.trackRegistry[path] ?: TrackDto(
                            path = path,
                            title = item.mediaMetadata.title?.toString().orEmpty(),
                            artist = item.mediaMetadata.artist?.toString().orEmpty(),
                            album = item.mediaMetadata.albumTitle?.toString().orEmpty()
                        )
                        add(track)
                    }
                    nextIdx = timeline.getNextWindowIndex(
                        nextIdx,
                        Player.REPEAT_MODE_OFF,
                        player.shuffleModeEnabled
                    )
                }
            }
        }
        container.offlineCache.schedulePreload(
            upcomingTracks = upcoming,
            preloadCount = preloadCount,
            maxAutoMb = maxAutoMb,
            activePath = activePath
        )
    }

    private fun maybeFetchAutoDjNext() {
        if (!container.sessionStore.current.autoDjEnabled || !container.sessionStore.current.isLoggedIn) return
        if (isFetchingAutoDj) return
        val count = player.mediaItemCount
        if (count == 0) return
        val idx = player.currentMediaItemIndex
        // Quand on approche de la fin de file (dernier ou avant-dernier titre), on ajoute des morceaux similaires
        if (idx < count - 2) return
        val lastItem = player.getMediaItemAt(count - 1)
        val seedPath = MediaIds.extractTrackPath(lastItem) ?: return
        if (seedPath == lastAutoDjSeedPath && idx < count - 1) return

        val existingPaths = buildList {
            for (i in 0 until count) {
                MediaIds.extractTrackPath(player.getMediaItemAt(i))?.let(::add)
            }
        }.takeLast(35)

        isFetchingAutoDj = true
        lastAutoDjSeedPath = seedPath
        serviceScope.launch {
            try {
                val nextTracks = withContext(Dispatchers.IO) {
                    container.api.radioNext(seedPath, existingPaths, limit = 3)
                }
                if (nextTracks.isNotEmpty()) {
                    container.registerTracks(nextTracks)
                    val newItems = nextTracks.map { MediaItemMapper.trackToPlayableMediaItem(it, container) }
                    player.addMediaItems(newItems)
                }
            } catch (_: Throwable) {
                // Hors-ligne ou serveur indisponible : on laisse la lecture continuer normalement
            } finally {
                isFetchingAutoDj = false
            }
        }
    }

    private fun rootCategoryItems(): ImmutableList<MediaItem> = ImmutableList.of(
        MediaItemMapper.folderItem(
            mediaId = MediaIds.CAT_MIXES,
            title = "Mix 1 clic",
            subtitle = "Lecture aléatoire, ambiances & nouveautés",
            artworkUri = ZikprArtworkProvider.iconUri("ic_shuffle_mix"),
            browsableStyleGrid = false,
            playableStyleGrid = false
        ),
        MediaItemMapper.folderItem(
            mediaId = MediaIds.CAT_NEW_ALBUMS,
            title = "Nouveaux albums",
            subtitle = "Derniers ajouts à zikPR",
            artworkUri = ZikprArtworkProvider.iconUri("ic_album_disc"),
            browsableStyleGrid = true
        ),
        MediaItemMapper.folderItem(
            mediaId = MediaIds.CAT_ALBUMS,
            title = "Albums",
            subtitle = "Parcourir tous les albums",
            artworkUri = ZikprArtworkProvider.iconUri("ic_album_disc"),
            browsableStyleGrid = true
        ),
        MediaItemMapper.folderItem(
            mediaId = MediaIds.CAT_ARTISTS,
            title = "Artistes",
            subtitle = "Tous les artistes",
            artworkUri = ZikprArtworkProvider.iconUri("ic_artist_person")
        ),
        MediaItemMapper.folderItem(
            mediaId = MediaIds.CAT_PLAYLISTS,
            title = "Playlists",
            subtitle = "Playlists personnelles & smart",
            artworkUri = ZikprArtworkProvider.iconUri("ic_playlist_queue")
        ),
        MediaItemMapper.folderItem(
            mediaId = MediaIds.CAT_LIBRARY,
            title = "Favoris & Hors-ligne",
            subtitle = "Favoris ♥, récents & téléchargements",
            artworkUri = ZikprArtworkProvider.iconUri("ic_library_folder")
        )
    )

    private fun notAuthenticatedError(): LibraryResult<ImmutableList<MediaItem>> {
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            101,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val extras = Bundle().apply {
            putString(MediaConstants.EXTRAS_KEY_ERROR_RESOLUTION_ACTION_LABEL_COMPAT, "Ouvrir zikPR")
            putParcelable(MediaConstants.EXTRAS_KEY_ERROR_RESOLUTION_ACTION_INTENT_COMPAT, pendingIntent)
        }
        val err = SessionError(
            SessionError.ERROR_SESSION_AUTHENTICATION_EXPIRED,
            "Connectez-vous dans zikPR sur votre téléphone",
            extras
        )
        return LibraryResult.ofError(err)
    }

    private fun wrapTracksForParent(parentId: String, tracks: List<TrackDto>): ImmutableList<MediaItem> {
        container.registerTracks(tracks)
        folderTracksCache[parentId] = tracks
        return ImmutableList.copyOf(
            tracks.map { track ->
                MediaItemMapper.trackToPlayableMediaItem(
                    track = track,
                    container = container,
                    mediaIdOverride = MediaIds.trackCtxId(parentId, track.path)
                )
            }
        )
    }

    private fun paginateItems(items: List<MediaItem>, page: Int, pageSize: Int): ImmutableList<MediaItem> {
        val safePage = page.coerceAtLeast(0)
        val effectiveSize = if (pageSize <= 0) items.size.coerceAtLeast(1) else pageSize
        val from = (safePage * effectiveSize).coerceIn(0, items.size)
        val to = (from + effectiveSize).coerceIn(from, items.size)
        return ImmutableList.copyOf(items.subList(from, to))
    }

    private suspend fun loadChildrenForParent(
        parentId: String,
        page: Int,
        pageSize: Int
    ): LibraryResult<ImmutableList<MediaItem>> = withContext(Dispatchers.IO) {
        val safePage = (page + 1).coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(10, 500)

        // Les items hors-ligne doivent toujours fonctionner même sans connexion ni authentification réseau active
        if (parentId == MediaIds.LIB_OFFLINE) {
            val offlineTracks = container.offlineCache.state.value.orderedTracks.map { it.track }
            return@withContext LibraryResult.ofItemList(wrapTracksForParent(parentId, offlineTracks), null)
        }

        if (!container.sessionStore.current.isLoggedIn) {
            // Si hors-ligne a des titres quand même, on autorise root -> Hors-ligne
            return@withContext when (parentId) {
                MediaIds.ROOT -> LibraryResult.ofItemList(
                    ImmutableList.of(
                        MediaItemMapper.folderItem(
                            mediaId = MediaIds.LIB_OFFLINE,
                            title = "Titres hors-ligne (${container.offlineCache.state.value.tracks.size})",
                            subtitle = "Connectez-vous sur mobile pour tout le catalogue",
                            artworkUri = ZikprArtworkProvider.iconUri("ic_library_folder")
                        )
                    ),
                    null
                )
                else -> notAuthenticatedError()
            }
        }

        try {
            when {
                parentId == MediaIds.ROOT -> {
                    LibraryResult.ofItemList(rootCategoryItems(), null)
                }

                parentId == MediaIds.ROOT_RECENT -> {
                    val recent = container.api.getRecent(limit = 20)
                    LibraryResult.ofItemList(wrapTracksForParent(parentId, recent), null)
                }

                parentId == MediaIds.CAT_MIXES -> {
                    val items = QUICK_MIX_ENTRIES.map { (kind, pair) ->
                        MediaItemMapper.folderItem(
                            mediaId = "${MediaIds.PREFIX_PLAY_MIX}$kind",
                            title = pair.first,
                            subtitle = pair.second,
                            artworkUri = ZikprArtworkProvider.iconUri("ic_shuffle_mix"),
                            isPlayable = true,
                            isBrowsable = false,
                            mediaType = MediaMetadata.MEDIA_TYPE_MUSIC
                        )
                    }
                    LibraryResult.ofItemList(ImmutableList.copyOf(items), null)
                }

                parentId == MediaIds.CAT_NEW_ALBUMS -> {
                    val res = container.api.getAlbums(sort = "recent", page = safePage, perPage = safeSize)
                    val items = res.albums.map { MediaItemMapper.albumToFolder(it, container) }
                    LibraryResult.ofItemList(ImmutableList.copyOf(items), null)
                }

                parentId == MediaIds.CAT_ALBUMS -> {
                    val idx = container.api.getAlbumsIndex()
                    if (idx.total <= 120) {
                        val res = container.api.getAlbums(sort = "album", page = safePage, perPage = safeSize)
                        val items = res.albums.map { MediaItemMapper.albumToFolder(it, container) }
                        LibraryResult.ofItemList(ImmutableList.copyOf(items), null)
                    } else {
                        val letterItems = idx.groups
                            .filter { it.count > 0 }
                            .map { group ->
                                MediaItemMapper.folderItem(
                                    mediaId = MediaIds.albumLetterId(group.letter),
                                    title = group.letter,
                                    subtitle = "${group.count} album${if (group.count > 1) "s" else ""}",
                                    artworkUri = ZikprArtworkProvider.iconUri("ic_album_disc"),
                                    browsableStyleGrid = true
                                )
                            }
                        LibraryResult.ofItemList(paginateItems(letterItems, page, safeSize), null)
                    }
                }

                parentId.startsWith(MediaIds.PREFIX_ALBUM_LETTER) -> {
                    val letter = MediaIds.parseAlbumLetterId(parentId)
                        ?: return@withContext LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
                    val res = container.api.getAlbums(sort = "album", letter = letter, page = safePage, perPage = safeSize)
                    val items = res.albums.map { MediaItemMapper.albumToFolder(it, container) }
                    LibraryResult.ofItemList(ImmutableList.copyOf(items), null)
                }

                parentId == MediaIds.CAT_ARTISTS -> {
                    val idx = container.api.getArtistsIndex()
                    if (idx.total <= 120) {
                        val allItems = idx.groups
                            .flatMap { it.artists }
                            .map { art ->
                                val artUri = if (art.coverPath.isNotBlank()) {
                                    ZikprArtworkProvider.coverUri(art.coverPath)
                                } else {
                                    ZikprArtworkProvider.iconUri("ic_artist_person")
                                }
                                MediaItemMapper.folderItem(
                                    mediaId = MediaIds.artistId(art.artist),
                                    title = art.artist,
                                    subtitle = "${art.albumCount} album${if (art.albumCount > 1) "s" else ""} • ${art.trackCount} titre${if (art.trackCount > 1) "s" else ""}",
                                    artworkUri = artUri,
                                    browsableStyleGrid = false
                                )
                            }
                        LibraryResult.ofItemList(paginateItems(allItems, page, safeSize), null)
                    } else {
                        val letterItems = idx.groups
                            .filter { it.artists.isNotEmpty() }
                            .map { group ->
                                val count = group.artists.size
                                val firstCover = group.artists.firstOrNull { it.coverPath.isNotBlank() }?.coverPath.orEmpty()
                                val artUri = if (firstCover.isNotBlank()) {
                                    ZikprArtworkProvider.coverUri(firstCover)
                                } else {
                                    ZikprArtworkProvider.iconUri("ic_artist_person")
                                }
                                MediaItemMapper.folderItem(
                                    mediaId = MediaIds.artistLetterId(group.letter),
                                    title = group.letter,
                                    subtitle = "$count artiste${if (count > 1) "s" else ""}",
                                    artworkUri = artUri,
                                    browsableStyleGrid = false
                                )
                            }
                        LibraryResult.ofItemList(paginateItems(letterItems, page, safeSize), null)
                    }
                }

                parentId.startsWith(MediaIds.PREFIX_ARTIST_LETTER) -> {
                    val letter = MediaIds.parseArtistLetterId(parentId)
                        ?: return@withContext LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
                    val res = container.api.getArtists(letter = letter, page = safePage, perPage = safeSize)
                    val items = res.artists.map { MediaItemMapper.artistToFolder(it, container) }
                    LibraryResult.ofItemList(ImmutableList.copyOf(items), null)
                }

                parentId == MediaIds.CAT_PLAYLISTS -> {
                    val pls = container.api.getPlaylists()
                    val icon = ZikprArtworkProvider.iconUri("ic_playlist_queue")
                    val items = pls.map { MediaItemMapper.playlistToFolder(it, icon) }
                    LibraryResult.ofItemList(ImmutableList.copyOf(items), null)
                }

                parentId == MediaIds.CAT_LIBRARY -> {
                    val offlineCount = container.offlineCache.state.value.tracks.size
                    val items = ImmutableList.of(
                        MediaItemMapper.folderItem(
                            mediaId = "${MediaIds.PREFIX_PLAY_MIX}favorites",
                            title = "▶ Lire les favoris (aléatoire)",
                            subtitle = "Lancement direct",
                            artworkUri = ZikprArtworkProvider.iconUri("ic_heart_filled"),
                            isPlayable = true,
                            isBrowsable = false,
                            mediaType = MediaMetadata.MEDIA_TYPE_MUSIC
                        ),
                        MediaItemMapper.folderItem(
                            mediaId = MediaIds.PLAY_OFFLINE_ALL,
                            title = "▶ Lire tout le hors-ligne ($offlineCount)",
                            subtitle = "Sans consommation data",
                            artworkUri = ZikprArtworkProvider.iconUri("ic_zikpr_music"),
                            isPlayable = true,
                            isBrowsable = false,
                            mediaType = MediaMetadata.MEDIA_TYPE_MUSIC
                        ),
                        MediaItemMapper.folderItem(
                            mediaId = MediaIds.LIB_FAV_TRACKS,
                            title = "Titres favoris ♥",
                            artworkUri = ZikprArtworkProvider.iconUri("ic_heart_filled")
                        ),
                        MediaItemMapper.folderItem(
                            mediaId = MediaIds.LIB_FAV_ALBUMS,
                            title = "Albums favoris ♥",
                            artworkUri = ZikprArtworkProvider.iconUri("ic_album_disc"),
                            browsableStyleGrid = true
                        ),
                        MediaItemMapper.folderItem(
                            mediaId = MediaIds.LIB_RECENT,
                            title = "Écoutés récemment",
                            artworkUri = ZikprArtworkProvider.iconUri("ic_library_folder")
                        ),
                        MediaItemMapper.folderItem(
                            mediaId = MediaIds.LIB_OFFLINE,
                            title = "Titres hors-ligne ($offlineCount)",
                            artworkUri = ZikprArtworkProvider.iconUri("ic_library_folder")
                        )
                    )
                    LibraryResult.ofItemList(items, null)
                }

                parentId == MediaIds.LIB_FAV_TRACKS -> {
                    val starred = container.api.getStarred()
                    container.starredPaths.addAll(starred.trackPaths)
                    LibraryResult.ofItemList(wrapTracksForParent(parentId, starred.tracks), null)
                }

                parentId == MediaIds.LIB_FAV_ALBUMS -> {
                    val starred = container.api.getStarred()
                    val items = starred.albums.map { MediaItemMapper.albumToFolder(it, container) }
                    LibraryResult.ofItemList(ImmutableList.copyOf(items), null)
                }

                parentId == MediaIds.LIB_RECENT -> {
                    val recent = container.api.getRecent(limit = 50)
                    LibraryResult.ofItemList(wrapTracksForParent(parentId, recent), null)
                }

                parentId.startsWith(MediaIds.PREFIX_ALBUM) -> {
                    val (artist, album) = MediaIds.parseAlbumId(parentId)
                        ?: return@withContext LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
                    val detail = container.api.getAlbumDetail(artist, album)
                    LibraryResult.ofItemList(wrapTracksForParent(parentId, detail.tracks), null)
                }

                parentId.startsWith(MediaIds.PREFIX_ARTIST) -> {
                    val artist = MediaIds.parseArtistId(parentId)
                        ?: return@withContext LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
                    val detail = container.api.getArtistDetail(artist)
                    val items = detail.albums.map { MediaItemMapper.albumToFolder(it, container) }
                    LibraryResult.ofItemList(ImmutableList.copyOf(items), null)
                }

                parentId.startsWith(MediaIds.PREFIX_PLAYLIST) -> {
                    val plId = MediaIds.parsePlaylistId(parentId)
                        ?: return@withContext LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
                    val detail = container.api.getPlaylistDetail(plId)
                    LibraryResult.ofItemList(wrapTracksForParent(parentId, detail.tracks), null)
                }

                else -> LibraryResult.ofItemList(ImmutableList.of(), null)
            }
        } catch (_: Throwable) {
            // Repli hors-ligne si requête album échoue sans réseau
            if (parentId.startsWith(MediaIds.PREFIX_ALBUM)) {
                val (artist, album) = MediaIds.parseAlbumId(parentId) ?: ("" to "")
                val offlineAlbumTracks = container.offlineCache.state.value.orderedTracks
                    .map { it.track }
                    .filter { it.artist == artist && it.album == album }
                if (offlineAlbumTracks.isNotEmpty()) {
                    return@withContext LibraryResult.ofItemList(
                        wrapTracksForParent(parentId, offlineAlbumTracks),
                        null
                    )
                }
            }
            LibraryResult.ofError(SessionError.ERROR_IO)
        }
    }

    private suspend fun resolveMediaItemsWithContext(
        items: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long
    ): MediaSession.MediaItemsWithStartPosition {
        if (items.size == 1) {
            val single = items.first()
            val id = single.mediaId

            // 1. Mix en 1 clic sur Android Auto
            if (id.startsWith(MediaIds.PREFIX_PLAY_MIX)) {
                val kind = id.removePrefix(MediaIds.PREFIX_PLAY_MIX)
                val mixTracks = withContext(Dispatchers.IO) {
                    container.api.getQuickMix(kind, count = 40).tracks
                }
                if (mixTracks.isNotEmpty()) {
                    currentQueueLabel = QUICK_MIX_ENTRIES.firstOrNull { it.first == kind }?.second?.first ?: "Mix aléatoire"
                    hasCompletedRestore = true
                    container.registerTracks(mixTracks)
                    val mapped = mixTracks.map { MediaItemMapper.trackToPlayableMediaItem(it, container) }
                    return MediaSession.MediaItemsWithStartPosition(mapped, 0, 0L)
                }
            }

            // 2. Lecture complète hors-ligne en 1 clic
            if (id == MediaIds.PLAY_OFFLINE_ALL) {
                val offlineTracks = container.offlineCache.state.value.orderedTracks.map { it.track }.shuffled()
                if (offlineTracks.isNotEmpty()) {
                    currentQueueLabel = "Hors-ligne"
                    hasCompletedRestore = true
                    container.registerTracks(offlineTracks)
                    val mapped = offlineTracks.map { MediaItemMapper.trackToPlayableMediaItem(it, container) }
                    return MediaSession.MediaItemsWithStartPosition(mapped, 0, 0L)
                }
            }

            // 3. Clic sur une piste dans un dossier Android Auto (on charge tout le contexte album/playlist)
            if (id.startsWith(MediaIds.PREFIX_TRACK_CTX)) {
                val parsed = MediaIds.parseTrackCtxId(id)
                if (parsed != null) {
                    val (parentId, targetPath) = parsed
                    val siblings = folderTracksCache[parentId]
                    if (!siblings.isNullOrEmpty()) {
                        currentQueueLabel = ""
                        hasCompletedRestore = true
                        val idx = siblings.indexOfFirst { it.path == targetPath }.coerceAtLeast(0)
                        val mapped = siblings.map { MediaItemMapper.trackToPlayableMediaItem(it, container) }
                        return MediaSession.MediaItemsWithStartPosition(mapped, idx, 0L)
                    }
                }
            }

            // 4. Recherche vocale Google Assistant ("Joue ... sur zikPR")
            val voiceQuery = single.requestMetadata.searchQuery?.trim().orEmpty()
            if (voiceQuery.isNotBlank()) {
                val searchRes = withContext(Dispatchers.IO) {
                    container.api.search(voiceQuery, limit = 15)
                }
                val resolvedTracks = when {
                    searchRes.tracks.isNotEmpty() -> searchRes.tracks
                    searchRes.albums.isNotEmpty() -> withContext(Dispatchers.IO) {
                        val firstAlbum = searchRes.albums.first()
                        container.api.getAlbumDetail(firstAlbum.artist, firstAlbum.album).tracks
                    }
                    searchRes.artists.isNotEmpty() -> withContext(Dispatchers.IO) {
                        val art = container.api.getArtistDetail(searchRes.artists.first().artist)
                        art.albums.firstOrNull()?.let { alb ->
                            container.api.getAlbumDetail(alb.artist, alb.album).tracks
                        }.orEmpty()
                    }
                    else -> emptyList()
                }
                if (resolvedTracks.isNotEmpty()) {
                    currentQueueLabel = ""
                    hasCompletedRestore = true
                    container.registerTracks(resolvedTracks)
                    val mapped = resolvedTracks.map { MediaItemMapper.trackToPlayableMediaItem(it, container) }
                    return MediaSession.MediaItemsWithStartPosition(mapped, 0, 0L)
                }
            }
        }

        // Résolution standard d'une ou plusieurs pistes
        val resolved = items.mapNotNull { item ->
            if (item.localConfiguration?.uri != null && item.localConfiguration?.uri != Uri.EMPTY) {
                item
            } else {
                val path = MediaIds.extractTrackPath(item) ?: return@mapNotNull null
                val track = container.trackRegistry[path] ?: TrackDto(
                    path = path,
                    title = item.mediaMetadata.title?.toString().orEmpty(),
                    artist = item.mediaMetadata.artist?.toString().orEmpty(),
                    album = item.mediaMetadata.albumTitle?.toString().orEmpty()
                )
                MediaItemMapper.trackToPlayableMediaItem(track, container, item.mediaId.ifBlank { null })
            }
        }

        if (resolved.isNotEmpty()) {
            currentQueueLabel = ""
            hasCompletedRestore = true
        }
        val clampedIdx = if (resolved.isEmpty()) 0 else startIndex.coerceIn(0, resolved.size - 1)
        return MediaSession.MediaItemsWithStartPosition(resolved, clampedIdx, startPositionMs.coerceAtLeast(0L))
    }

    private val libraryCallback = object : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                .buildUpon()
                .add(cmdToggleStar)
                .add(cmdToggleAutoDj)
                .add(cmdPlaySimilar)
                .add(cmdPlayRandomMix)
                .add(cmdRefreshLayout)
                .add(cmdRefreshPreload)
                .add(cmdWidgetResume)
                .build()

            return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(sessionCommands)
                .setCustomLayout(buildCustomButtons())
                .build()
        }

        override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) {
            updateCustomLayout()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> = serviceScope.future {
            when (customCommand.customAction) {
                ACTION_TOGGLE_STAR -> {
                    val path = currentTrackPath()
                        ?: return@future SessionResult(SessionError.ERROR_INVALID_STATE)
                    val newState = !container.starredPaths.contains(path)
                    container.updateStarredPath(path, newState)
                    updateCustomLayout()
                    refreshWidgetFlags()
                    launch(Dispatchers.IO) {
                        runCatching { container.api.setStarred("track", path, newState) }
                    }
                    SessionResult(SessionResult.RESULT_SUCCESS)
                }

                ACTION_TOGGLE_AUTO_DJ -> {
                    val next = !container.sessionStore.current.autoDjEnabled
                    container.sessionStore.setAutoDjEnabled(next)
                    updateCustomLayout()
                    refreshWidgetFlags()
                    if (next) maybeFetchAutoDjNext()
                    SessionResult(SessionResult.RESULT_SUCCESS)
                }

                ACTION_PLAY_SIMILAR -> {
                    val path = currentTrackPath()
                        ?: return@future SessionResult(SessionError.ERROR_INVALID_STATE)
                    val similarTracks = withContext(Dispatchers.IO) {
                        val direct = runCatching { container.api.getSimilar(path).similar }
                            .getOrDefault(emptyList())
                            .filter { it.path != path }
                        if (direct.isNotEmpty()) {
                            direct
                        } else {
                            runCatching {
                                container.api.radioNext(path, excludePaths = listOf(path), limit = 25)
                            }.getOrDefault(emptyList())
                                .filter { it.path != path }
                        }
                    }
                    if (similarTracks.isEmpty()) {
                        SessionResult(SessionError.ERROR_IO)
                    } else {
                        currentQueueLabel = "Titres similaires"
                        hasCompletedRestore = true
                        container.registerTracks(similarTracks)
                        val mapped = similarTracks.map { MediaItemMapper.trackToPlayableMediaItem(it, container) }
                        player.setMediaItems(mapped, 0, 0L)
                        player.prepare()
                        player.play()
                        persistPlaybackStateAsync()
                        SessionResult(SessionResult.RESULT_SUCCESS)
                    }
                }

                ACTION_PLAY_RANDOM_MIX -> {
                    val tracks = withContext(Dispatchers.IO) {
                        val net = if (container.sessionStore.current.isLoggedIn) {
                            runCatching { container.api.getQuickMix("random", count = 40).tracks }.getOrDefault(emptyList())
                        } else emptyList()
                        net.ifEmpty {
                            container.offlineCache.state.value.orderedTracks.map { it.track }.shuffled()
                        }
                    }
                    if (tracks.isEmpty()) {
                        SessionResult(SessionError.ERROR_INVALID_STATE)
                    } else {
                        currentQueueLabel = "Mix aléatoire"
                        hasCompletedRestore = true
                        container.registerTracks(tracks)
                        val mapped = tracks.map { MediaItemMapper.trackToPlayableMediaItem(it, container) }
                        player.setMediaItems(mapped, 0, 0L)
                        player.prepare()
                        player.play()
                        persistPlaybackStateAsync()
                        SessionResult(SessionResult.RESULT_SUCCESS)
                    }
                }

                ACTION_REFRESH_CUSTOM_LAYOUT -> {
                    updateCustomLayout()
                    refreshWidgetFlags()
                    SessionResult(SessionResult.RESULT_SUCCESS)
                }

                ACTION_REFRESH_PRELOAD -> {
                    triggerAutoPreload()
                    SessionResult(SessionResult.RESULT_SUCCESS)
                }

                ACTION_WIDGET_RESUME_OR_MIX -> {
                    if (player.mediaItemCount > 0) {
                        player.play()
                        return@future SessionResult(SessionResult.RESULT_SUCCESS)
                    }
                    val saved = withContext(Dispatchers.IO) { container.playbackQueueStore.load() }
                    if (saved != null && saved.tracks.isNotEmpty()) {
                        currentQueueLabel = saved.queueLabel
                        hasCompletedRestore = true
                        container.registerTracks(saved.tracks)
                        val mapped = saved.tracks.map { MediaItemMapper.trackToPlayableMediaItem(it, container) }
                        val safeIdx = saved.currentIndex.coerceIn(0, mapped.lastIndex)
                        val safePos = saved.positionMs.coerceAtLeast(0L)
                        player.shuffleModeEnabled = saved.shuffleEnabled
                        player.repeatMode = saved.repeatMode
                        player.setMediaItems(mapped, safeIdx, safePos)
                        player.prepare()
                        player.play()
                        return@future SessionResult(SessionResult.RESULT_SUCCESS)
                    }
                    val tracks = withContext(Dispatchers.IO) {
                        val net = if (container.sessionStore.current.isLoggedIn) {
                            runCatching { container.api.getQuickMix("random", count = 40).tracks }.getOrDefault(emptyList())
                        } else emptyList()
                        net.ifEmpty {
                            container.offlineCache.state.value.orderedTracks.map { it.track }.shuffled()
                        }
                    }
                    if (tracks.isEmpty()) {
                        SessionResult(SessionError.ERROR_INVALID_STATE)
                    } else {
                        currentQueueLabel = "Mix aléatoire"
                        hasCompletedRestore = true
                        container.registerTracks(tracks)
                        val mapped = tracks.map { MediaItemMapper.trackToPlayableMediaItem(it, container) }
                        player.setMediaItems(mapped, 0, 0L)
                        player.prepare()
                        player.play()
                        persistPlaybackStateAsync()
                        SessionResult(SessionResult.RESULT_SUCCESS)
                    }
                }

                else -> SessionResult(SessionError.ERROR_NOT_SUPPORTED)
            }
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> = serviceScope.future {
            val isRecent = params?.isRecent == true
            val rootId = if (isRecent) MediaIds.ROOT_RECENT else MediaIds.ROOT
            val rootItem = MediaItemMapper.folderItem(
                mediaId = rootId,
                title = "zikPR",
                artworkUri = ZikprArtworkProvider.iconUri("ic_zikpr_music"),
                browsableStyleGrid = false,
                playableStyleGrid = false
            )
            val rootExtras = Bundle().apply {
                putBoolean("android.media.browse.SEARCH_SUPPORTED", true)
                putInt(
                    MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                    MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                )
                putInt(
                    MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                    MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                )
            }
            val outParams = MediaLibraryService.LibraryParams.Builder()
                .setExtras(rootExtras)
                .build()
            LibraryResult.ofItem(rootItem, outParams)
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = serviceScope.future {
            loadChildrenForParent(parentId, page, pageSize)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> = serviceScope.future {
            val path = when {
                mediaId.startsWith(MediaIds.PREFIX_TRACK_CTX) -> MediaIds.parseTrackCtxId(mediaId)?.second
                mediaId.startsWith(MediaIds.PREFIX_TRACK) ->
                    runCatching { MediaIds.decodeB64(mediaId.removePrefix(MediaIds.PREFIX_TRACK)) }.getOrNull()
                else -> null
            }
            val track = path?.let { container.trackRegistry[it] }
            if (track != null) {
                LibraryResult.ofItem(
                    MediaItemMapper.trackToPlayableMediaItem(track, container, mediaId),
                    null
                )
            } else {
                LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
            }
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> = serviceScope.future {
            val clean = query.trim()
            if (clean.isEmpty()) {
                searchTracksCache[""] = emptyList()
                session.notifySearchResultChanged(browser, query, 0, params)
                return@future LibraryResult.ofVoid()
            }
            try {
                val res = withContext(Dispatchers.IO) {
                    container.api.search(clean, limit = 20)
                }
                container.registerTracks(res.tracks)
                val items = buildList {
                    res.tracks.forEach { add(MediaItemMapper.trackToPlayableMediaItem(it, container)) }
                    res.albums.forEach { add(MediaItemMapper.albumToFolder(it, container)) }
                    res.artists.forEach { add(MediaItemMapper.artistToFolder(it, container)) }
                }
                searchTracksCache[clean] = items
                session.notifySearchResultChanged(browser, query, items.size, params)
                LibraryResult.ofVoid()
            } catch (_: Throwable) {
                // Repli recherche dans le cache hors-ligne
                val qLow = clean.lowercase()
                val offlineMatches = container.offlineCache.state.value.orderedTracks
                    .map { it.track }
                    .filter {
                        it.displayTitle.lowercase().contains(qLow) ||
                            it.displayArtist.lowercase().contains(qLow) ||
                            it.displayAlbum.lowercase().contains(qLow)
                    }
                    .map { MediaItemMapper.trackToPlayableMediaItem(it, container) }
                searchTracksCache[clean] = offlineMatches
                session.notifySearchResultChanged(browser, query, offlineMatches.size, params)
                LibraryResult.ofVoid()
            }
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = serviceScope.future {
            val all = searchTracksCache[query.trim()].orEmpty()
            val from = (page * pageSize).coerceAtLeast(0).coerceAtMost(all.size)
            val to = (from + pageSize).coerceAtMost(all.size)
            LibraryResult.ofItemList(ImmutableList.copyOf(all.subList(from, to)), null)
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> = serviceScope.future {
            resolveMediaItemsWithContext(mediaItems, 0, 0L).mediaItems.toMutableList()
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = serviceScope.future {
            resolveMediaItemsWithContext(mediaItems, startIndex, startPositionMs)
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = serviceScope.future {
            if (player.mediaItemCount > 0) {
                val items = buildList {
                    for (i in 0 until player.mediaItemCount) add(player.getMediaItemAt(i))
                }
                val idx = player.currentMediaItemIndex.coerceIn(0, items.lastIndex)
                return@future MediaSession.MediaItemsWithStartPosition(
                    items,
                    idx,
                    player.currentPosition.coerceAtLeast(0L)
                )
            }

            val saved = withContext(Dispatchers.IO) { container.playbackQueueStore.load() }
            if (saved != null && saved.tracks.isNotEmpty()) {
                currentQueueLabel = saved.queueLabel
                hasCompletedRestore = true
                container.registerTracks(saved.tracks)
                val mapped = saved.tracks.map { MediaItemMapper.trackToPlayableMediaItem(it, container) }
                val safeIdx = saved.currentIndex.coerceIn(0, mapped.lastIndex)
                val safePos = saved.positionMs.coerceAtLeast(0L)
                player.shuffleModeEnabled = saved.shuffleEnabled
                player.repeatMode = saved.repeatMode
                return@future MediaSession.MediaItemsWithStartPosition(mapped, safeIdx, safePos)
            }

            if (!isForPlayback) {
                return@future MediaSession.MediaItemsWithStartPosition(emptyList(), 0, 0L)
            }

            val fallbackTracks = withContext(Dispatchers.IO) {
                val net = if (container.sessionStore.current.isLoggedIn) {
                    runCatching { container.api.getQuickMix("random", count = 40).tracks }.getOrDefault(emptyList())
                } else emptyList()
                net.ifEmpty {
                    container.offlineCache.state.value.orderedTracks.map { it.track }.shuffled()
                }
            }
            if (fallbackTracks.isNotEmpty()) {
                currentQueueLabel = "Mix aléatoire"
                hasCompletedRestore = true
                container.registerTracks(fallbackTracks)
                val mapped = fallbackTracks.map { MediaItemMapper.trackToPlayableMediaItem(it, container) }
                return@future MediaSession.MediaItemsWithStartPosition(mapped, 0, 0L)
            }
            MediaSession.MediaItemsWithStartPosition(emptyList(), 0, 0L)
        }
    }
}

/**
 * Redirige transparentement vers le fichier local hors-ligne si présent,
 * sinon streame en HTTP/HTTPS authentifié avec OkHttp (Bearer token + Range).
 */
@OptIn(UnstableApi::class)
private class OfflineAwareDataSourceFactory(
    private val offlineCache: OfflineCacheManager,
    private val httpFactory: OkHttpDataSource.Factory
) : DataSource.Factory {
    override fun createDataSource(): DataSource =
        OfflineAwareDataSource(offlineCache, FileDataSource(), httpFactory.createDataSource())
}

@OptIn(UnstableApi::class)
private class OfflineAwareDataSource(
    private val offlineCache: OfflineCacheManager,
    private val fileDataSource: FileDataSource,
    private val httpDataSource: DataSource
) : DataSource {

    private var activeDelegate: DataSource? = null
    private val listeners = mutableListOf<TransferListener>()

    override fun addTransferListener(transferListener: TransferListener) {
        listeners.add(transferListener)
        fileDataSource.addTransferListener(transferListener)
        httpDataSource.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        val trackPath = uri.getQueryParameter("path")
        val localFile = trackPath?.let { offlineCache.localAudioFileOrNull(it) }

        return if (uri.scheme == "file") {
            activeDelegate = fileDataSource
            fileDataSource.open(dataSpec)
        } else if (localFile != null) {
            activeDelegate = fileDataSource
            fileDataSource.open(dataSpec.withUri(Uri.fromFile(localFile)))
        } else {
            activeDelegate = httpDataSource
            httpDataSource.open(dataSpec)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        activeDelegate?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

    override fun getUri(): Uri? = activeDelegate?.uri

    override fun getResponseHeaders(): MutableMap<String, MutableList<String>> =
        activeDelegate?.responseHeaders ?: mutableMapOf()

    override fun close() {
        try {
            activeDelegate?.close()
        } finally {
            activeDelegate = null
        }
    }
}

/**
 * Charge les pochettes via ZikprArtworkProvider (ContentProvider + cache disque),
 * OkHttp authentifié ou tags ID3, en limitant la taille mémoire pour Android Auto.
 */
@OptIn(UnstableApi::class)
private class ZikprBitmapLoader(
    private val context: Context,
    private val container: AppContainer,
    private val scope: CoroutineScope
) : BitmapLoader {

    override fun supportsMimeType(mimeType: String): Boolean =
        mimeType.startsWith("image/", ignoreCase = true)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = scope.future(Dispatchers.IO) {
        ZikprArtworkProvider.decodeSampledBitmap(data, maxDim = 600)
            ?: throw IOException("Impossible de décoder l'image")
    }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> = scope.future(Dispatchers.IO) {
        loadBitmapSync(uri)
            ?: ZikprArtworkProvider.renderIconBitmap(context, R.drawable.ic_zikpr_music)
    }

    override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap> =
        scope.future(Dispatchers.IO) {
            val fromData = metadata.artworkData?.let { bytes ->
                ZikprArtworkProvider.decodeSampledBitmap(bytes, maxDim = 600)
            }
            if (fromData != null) return@future fromData

            val fromUri = metadata.artworkUri?.let { loadBitmapSync(it) }
            fromUri ?: ZikprArtworkProvider.renderIconBitmap(context, R.drawable.ic_zikpr_music)
        }

    private suspend fun loadBitmapSync(uri: Uri): Bitmap? {
        return when (uri.scheme) {
            "content" -> {
                val resolved = ZikprArtworkProvider.resolveArtworkFile(context, uri)
                if (resolved != null) ZikprArtworkProvider.decodeSampledFile(resolved, maxDim = 600) else null
            }

            "file" -> {
                val p = uri.path ?: return null
                ZikprArtworkProvider.decodeSampledFile(File(p), maxDim = 600)
            }

            "android.resource" -> {
                val resId = uri.lastPathSegment?.toIntOrNull() ?: R.drawable.ic_zikpr_music
                ZikprArtworkProvider.renderIconBitmap(context, resId)
            }

            "http", "https" -> {
                val trackPath = uri.getQueryParameter("path")
                val localCover = trackPath?.let { container.offlineCache.localCoverFileOrNull(it) }
                if (localCover != null) {
                    ZikprArtworkProvider.decodeSampledFile(localCover, maxDim = 600)?.let { return it }
                }
                container.api.fetchBitmap(uri.toString())?.let { ZikprArtworkProvider.scaleDown(it, maxDim = 600) }
            }

            else -> null
        }
    }
}
