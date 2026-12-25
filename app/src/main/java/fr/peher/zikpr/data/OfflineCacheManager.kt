package fr.peher.zikpr.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

data class OfflineState(
    val tracks: Map<String, OfflineTrack> = emptyMap(),
    val downloadingPaths: Set<String> = emptySet(),
    val lastError: String? = null
) {
    val orderedTracks: List<OfflineTrack>
        get() = tracks.values.sortedByDescending { it.downloadedAtMs }

    val totalBytes: Long
        get() = tracks.values.sumOf { it.byteSize }
}

class OfflineCacheManager(
    context: Context,
    private val api: ZikprApi
) {
    private val rootDir = File(context.filesDir, "offline")
    private val tracksDir = File(rootDir, "tracks")
    private val coversDir = File(rootDir, "covers")
    private val indexFile = File(rootDir, "index.json")

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<OfflineState> = _state.asStateFlow()

    init {
        tracksDir.mkdirs()
        coversDir.mkdirs()
    }

    private fun loadInitialState(): OfflineState {
        if (!indexFile.exists()) return OfflineState()
        val parsed = runCatching {
            json.decodeFromString<List<OfflineTrack>>(indexFile.readText())
        }.getOrDefault(emptyList())
        val valid = parsed.filter { File(tracksDir, it.audioFileName).exists() }
        return OfflineState(tracks = valid.associateBy { it.track.path })
    }

    private fun persistLocked(map: Map<String, OfflineTrack>) {
        rootDir.mkdirs()
        val list = map.values.sortedByDescending { it.downloadedAtMs }
        val tmp = File(rootDir, "index.json.tmp")
        tmp.writeText(json.encodeToString(list))
        tmp.renameTo(indexFile)
    }

    fun isDownloaded(trackPath: String): Boolean {
        val entry = _state.value.tracks[trackPath] ?: return false
        return File(tracksDir, entry.audioFileName).exists()
    }

    fun localAudioFileOrNull(trackPath: String): File? {
        val entry = _state.value.tracks[trackPath] ?: return null
        val file = File(tracksDir, entry.audioFileName)
        return file.takeIf { it.exists() && it.length() > 0L }
    }

    fun localCoverFileOrNull(trackPath: String): File? {
        val entry = _state.value.tracks[trackPath] ?: return null
        val coverName = entry.coverFileName ?: return null
        val file = File(coversDir, coverName)
        return file.takeIf { it.exists() && it.length() > 0L }
    }

    fun downloadTrack(track: TrackDto) {
        downloadTracks(listOf(track))
    }

    fun downloadTracks(tracks: List<TrackDto>) {
        if (tracks.isEmpty()) return
        scope.launch {
            for (track in tracks) {
                downloadSingleInternal(track)
            }
        }
    }

    private suspend fun downloadSingleInternal(track: TrackDto) {
        if (isDownloaded(track.path)) return
        writeMutex.withLock {
            _state.value = _state.value.copy(
                downloadingPaths = _state.value.downloadingPaths + track.path,
                lastError = null
            )
        }
        try {
            val audioName = "${sha256(track.path)}.mp3"
            val audioFile = File(tracksDir, audioName)
            val bytes = api.downloadToFile(api.audioUrl(track.path), audioFile)

            val coverKey = if (track.album.isNotBlank()) {
                "${track.artist}\u001f${track.album}"
            } else {
                track.path
            }
            val coverName = "${sha256(coverKey)}.jpg"
            val coverFile = File(coversDir, coverName)
            val savedCoverName = if (coverFile.exists() && coverFile.length() > 0L) {
                coverName
            } else {
                val url = api.coverUrl(track.path, size = 500)
                if (url != null && runCatching { api.downloadToFile(url, coverFile) > 0L }.getOrDefault(false)) {
                    coverName
                } else {
                    coverFile.delete()
                    null
                }
            }

            val entry = OfflineTrack(
                track = track,
                audioFileName = audioName,
                coverFileName = savedCoverName,
                downloadedAtMs = System.currentTimeMillis(),
                byteSize = bytes
            )
            writeMutex.withLock {
                val nextTracks = _state.value.tracks + (track.path to entry)
                persistLocked(nextTracks)
                _state.value = _state.value.copy(
                    tracks = nextTracks,
                    downloadingPaths = _state.value.downloadingPaths - track.path
                )
            }
        } catch (t: Throwable) {
            writeMutex.withLock {
                _state.value = _state.value.copy(
                    downloadingPaths = _state.value.downloadingPaths - track.path,
                    lastError = t.message ?: "Erreur lors du téléchargement hors-ligne"
                )
            }
        }
    }

    fun removeTrack(trackPath: String) {
        scope.launch {
            writeMutex.withLock {
                val existing = _state.value.tracks[trackPath]
                if (existing != null) {
                    File(tracksDir, existing.audioFileName).delete()
                }
                val nextTracks = _state.value.tracks - trackPath
                persistLocked(nextTracks)
                _state.value = _state.value.copy(tracks = nextTracks)
            }
        }
    }

    fun clearAll() {
        scope.launch {
            writeMutex.withLock {
                tracksDir.listFiles()?.forEach { it.delete() }
                coversDir.listFiles()?.forEach { it.delete() }
                val empty = emptyMap<String, OfflineTrack>()
                persistLocked(empty)
                _state.value = OfflineState()
            }
        }
    }

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
