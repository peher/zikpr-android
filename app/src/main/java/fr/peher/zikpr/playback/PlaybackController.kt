package fr.peher.zikpr.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import fr.peher.zikpr.AppContainer
import fr.peher.zikpr.data.TrackDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PlaybackUiState(
    val connected: Boolean = false,
    val currentTrack: TrackDto? = null,
    val queue: List<TrackDto> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val autoDjEnabled: Boolean = true,
    val errorMessage: String? = null
)

class PlaybackController(
    private val context: Context,
    private val container: AppContainer
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(
        PlaybackUiState(autoDjEnabled = container.sessionStore.current.autoDjEnabled)
    )
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    private var browser: MediaBrowser? = null
    private var progressJob: Job? = null
    private var connecting = false

    init {
        connect()
    }

    fun connect() {
        if (browser != null || connecting) return
        connecting = true
        val token = SessionToken(context, ComponentName(context, ZikprMediaLibraryService::class.java))
        val future = MediaBrowser.Builder(context, token).buildAsync()
        future.addListener({
            connecting = false
            try {
                val controller = future.get()
                browser = controller
                controller.addListener(playerListener)
                syncFromPlayer()
            } catch (t: Throwable) {
                _uiState.value = _uiState.value.copy(
                    connected = false,
                    errorMessage = t.message
                )
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun withController(action: (MediaBrowser) -> Unit) {
        val current = browser
        if (current != null && current.isConnected) {
            action(current)
        } else {
            connect()
            scope.launch {
                repeat(20) {
                    delay(120)
                    val ready = browser
                    if (ready != null && ready.isConnected) {
                        action(ready)
                        return@launch
                    }
                }
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncFromPlayer()
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            _uiState.value = _uiState.value.copy(
                errorMessage = "Erreur de lecture : ${error.localizedMessage ?: error.errorCodeName}"
            )
        }
    }

    private fun syncFromPlayer() {
        val c = browser ?: return
        val items = buildList {
            for (i in 0 until c.mediaItemCount) {
                MediaItemMapper.mediaItemToTrackFallback(c.getMediaItemAt(i), container)?.let(::add)
            }
        }
        val idx = c.currentMediaItemIndex.takeIf { it in items.indices } ?: -1
        val currentTrack = if (idx in items.indices) items[idx] else null
        val duration = c.duration.takeIf { it > 0L }
            ?: currentTrack?.let { (it.duration * 1000.0).toLong() }
            ?: 0L

        _uiState.value = _uiState.value.copy(
            connected = c.isConnected,
            currentTrack = currentTrack,
            queue = items,
            currentIndex = idx,
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            positionMs = c.currentPosition.coerceAtLeast(0L),
            durationMs = duration.coerceAtLeast(0L),
            shuffleEnabled = c.shuffleModeEnabled,
            repeatMode = c.repeatMode,
            autoDjEnabled = container.sessionStore.current.autoDjEnabled,
            errorMessage = null
        )

        if (c.isPlaying) {
            startProgressTicker()
        } else {
            progressJob?.cancel()
            progressJob = null
        }
    }

    private fun startProgressTicker() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (true) {
                delay(400)
                val c = browser ?: break
                if (!c.isPlaying) break
                val dur = c.duration.takeIf { it > 0L } ?: _uiState.value.durationMs
                _uiState.value = _uiState.value.copy(
                    positionMs = c.currentPosition.coerceAtLeast(0L),
                    durationMs = dur.coerceAtLeast(0L)
                )
            }
        }
    }

    fun playTracks(tracks: List<TrackDto>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        container.registerTracks(tracks)
        val finalTracks = if (shuffle) tracks.shuffled() else tracks
        val safeIdx = if (shuffle) 0 else startIndex.coerceIn(0, finalTracks.lastIndex)
        val items = finalTracks.map { MediaItemMapper.trackToPlayableMediaItem(it, container) }
        withController { c ->
            c.shuffleModeEnabled = false
            c.setMediaItems(items, safeIdx, 0L)
            c.prepare()
            c.play()
        }
    }

    fun playNext(track: TrackDto) {
        container.registerTracks(listOf(track))
        val item = MediaItemMapper.trackToPlayableMediaItem(track, container)
        withController { c ->
            if (c.mediaItemCount == 0) {
                c.setMediaItem(item)
                c.prepare()
                c.play()
            } else {
                val insertIdx = (c.currentMediaItemIndex + 1).coerceIn(0, c.mediaItemCount)
                c.addMediaItem(insertIdx, item)
                syncFromPlayer()
            }
        }
    }

    fun addToQueue(tracks: List<TrackDto>) {
        if (tracks.isEmpty()) return
        container.registerTracks(tracks)
        val items = tracks.map { MediaItemMapper.trackToPlayableMediaItem(it, container) }
        withController { c ->
            val wasEmpty = c.mediaItemCount == 0
            c.addMediaItems(items)
            if (wasEmpty) {
                c.prepare()
                c.play()
            } else {
                syncFromPlayer()
            }
        }
    }

    fun playQueueIndex(index: Int) {
        withController { c ->
            if (index in 0 until c.mediaItemCount) {
                c.seekToDefaultPosition(index)
                c.play()
            }
        }
    }

    fun removeFromQueue(index: Int) {
        withController { c ->
            if (index in 0 until c.mediaItemCount) {
                c.removeMediaItem(index)
                syncFromPlayer()
            }
        }
    }

    fun clearQueue() {
        withController { c ->
            c.stop()
            c.clearMediaItems()
            syncFromPlayer()
        }
    }

    fun togglePlayPause() {
        withController { c ->
            if (c.isPlaying) c.pause() else c.play()
        }
    }

    fun seekTo(positionMs: Long) {
        withController { c ->
            c.seekTo(positionMs.coerceAtLeast(0L))
            _uiState.value = _uiState.value.copy(positionMs = positionMs.coerceAtLeast(0L))
        }
    }

    fun skipNext() {
        withController { c ->
            if (c.hasNextMediaItem()) c.seekToNextMediaItem()
        }
    }

    fun skipPrevious() {
        withController { c ->
            if (c.currentPosition > 3500L || !c.hasPreviousMediaItem()) {
                c.seekTo(0L)
            } else {
                c.seekToPreviousMediaItem()
            }
        }
    }

    fun toggleShuffle() {
        withController { c ->
            c.shuffleModeEnabled = !c.shuffleModeEnabled
            syncFromPlayer()
        }
    }

    fun cycleRepeatMode() {
        withController { c ->
            c.repeatMode = when (c.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            syncFromPlayer()
        }
    }

    fun toggleAutoDj() {
        withController { c ->
            c.sendCustomCommand(
                SessionCommand(ZikprMediaLibraryService.ACTION_TOGGLE_AUTO_DJ, Bundle.EMPTY),
                Bundle.EMPTY
            )
            _uiState.value = _uiState.value.copy(autoDjEnabled = !container.sessionStore.current.autoDjEnabled)
        }
    }

    fun refreshStarLayout() {
        withController { c ->
            c.sendCustomCommand(
                SessionCommand(ZikprMediaLibraryService.ACTION_REFRESH_CUSTOM_LAYOUT, Bundle.EMPTY),
                Bundle.EMPTY
            )
            syncFromPlayer()
        }
    }

    fun refreshPreload() {
        withController { c ->
            c.sendCustomCommand(
                SessionCommand(ZikprMediaLibraryService.ACTION_REFRESH_PRELOAD, Bundle.EMPTY),
                Bundle.EMPTY
            )
        }
    }
}
