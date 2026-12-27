package fr.peher.zikpr.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    val preloadingPaths: Set<String> = emptySet(),
    val lastError: String? = null
) {
    val orderedTracks: List<OfflineTrack>
        get() = tracks.values.sortedByDescending { it.downloadedAtMs }

    val manualTracks: List<OfflineTrack>
        get() = tracks.values.filter { !it.isAuto }.sortedByDescending { it.downloadedAtMs }

    val autoTracks: List<OfflineTrack>
        get() = tracks.values.filter { it.isAuto }.sortedByDescending { it.effectiveAccessedMs }

    val manualBytes: Long
        get() = tracks.values.filter { !it.isAuto }.sumOf { it.byteSize }

    val autoBytes: Long
        get() = tracks.values.filter { it.isAuto }.sumOf { it.byteSize }

    val totalBytes: Long
        get() = tracks.values.sumOf { it.byteSize }

    val manualPaths: Set<String>
        get() = tracks.values.asSequence().filter { !it.isAuto }.map { it.track.path }.toSet()

    val autoPaths: Set<String>
        get() = tracks.values.asSequence().filter { it.isAuto }.map { it.track.path }.toSet()
}

class OfflineCacheManager(
    context: Context,
    private val api: ZikprApi
) {
    private val rootDir = File(context.filesDir, "offline")
    private val tracksDir = File(rootDir, "tracks")
    private val autoTracksDir = File(rootDir, "auto_tracks")
    private val coversDir = File(rootDir, "covers")
    private val indexFile = File(rootDir, "index.json")

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val downloadMutex = Mutex()
    private var preloadJob: Job? = null

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<OfflineState> = _state.asStateFlow()

    init {
        tracksDir.mkdirs()
        autoTracksDir.mkdirs()
        coversDir.mkdirs()
    }

    private fun audioFileForEntry(entry: OfflineTrack): File {
        val dir = if (entry.isAuto) autoTracksDir else tracksDir
        val preferred = File(dir, entry.audioFileName)
        if (preferred.exists()) return preferred
        val legacyFallback = File(tracksDir, entry.audioFileName)
        return if (legacyFallback.exists()) legacyFallback else preferred
    }

    private fun loadInitialState(): OfflineState {
        if (!indexFile.exists()) return OfflineState()
        val parsed = runCatching {
            json.decodeFromString<List<OfflineTrack>>(indexFile.readText())
        }.getOrDefault(emptyList())
        val valid = parsed.filter { audioFileForEntry(it).exists() }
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
        return audioFileForEntry(entry).exists()
    }

    fun isManualDownloaded(trackPath: String): Boolean {
        val entry = _state.value.tracks[trackPath] ?: return false
        return !entry.isAuto && audioFileForEntry(entry).exists()
    }

    fun localAudioFileOrNull(trackPath: String): File? {
        val entry = _state.value.tracks[trackPath] ?: return null
        val file = audioFileForEntry(entry)
        return file.takeIf { it.exists() && it.length() > 0L }
    }

    fun localCoverFileOrNull(trackPath: String): File? {
        val entry = _state.value.tracks[trackPath] ?: return null
        val coverName = entry.coverFileName ?: return null
        val file = File(coversDir, coverName)
        return file.takeIf { it.exists() && it.length() > 0L }
    }

    fun markAccessed(trackPath: String) {
        scope.launch {
            writeMutex.withLock {
                val entry = _state.value.tracks[trackPath] ?: return@withLock
                if (!entry.isAuto) return@withLock
                val updated = entry.copy(lastAccessedAtMs = System.currentTimeMillis())
                val nextTracks = _state.value.tracks + (trackPath to updated)
                persistLocked(nextTracks)
                _state.value = _state.value.copy(tracks = nextTracks)
            }
        }
    }

    fun downloadTrack(track: TrackDto) {
        downloadTracks(listOf(track))
    }

    fun downloadTracks(tracks: List<TrackDto>) {
        if (tracks.isEmpty()) return
        scope.launch {
            for (track in tracks) {
                downloadSingleInternal(track, isAuto = false)
            }
        }
    }

    fun schedulePreload(
        upcomingTracks: List<TrackDto>,
        preloadCount: Int,
        maxAutoMb: Int,
        activePath: String? = null
    ) {
        preloadJob?.cancel()
        if (preloadCount <= 0 || upcomingTracks.isEmpty()) {
            scope.launch {
                writeMutex.withLock {
                    trimAutoCacheLocked(maxAutoMb.toLong() * 1024L * 1024L, activePath)
                }
            }
            return
        }
        val targets = upcomingTracks.take(preloadCount)
        preloadJob = scope.launch {
            writeMutex.withLock {
                trimAutoCacheLocked(maxAutoMb.toLong() * 1024L * 1024L, activePath)
            }
            for (track in targets) {
                downloadSingleInternal(
                    track = track,
                    isAuto = true,
                    maxAutoBytes = maxAutoMb.toLong() * 1024L * 1024L,
                    activePath = activePath
                )
            }
        }
    }

    fun enforceAutoLimit(maxAutoMb: Int, activePath: String? = null) {
        scope.launch {
            writeMutex.withLock {
                trimAutoCacheLocked(maxAutoMb.toLong() * 1024L * 1024L, activePath)
            }
        }
    }

    private suspend fun downloadSingleInternal(
        track: TrackDto,
        isAuto: Boolean,
        maxAutoBytes: Long = 2048L * 1024L * 1024L,
        activePath: String? = null
    ) {
        downloadMutex.withLock {
            val existing = _state.value.tracks[track.path]
            if (existing != null && audioFileForEntry(existing).exists()) {
                // Déjà en manuel : ne rien re-télécharger
                if (!existing.isAuto) return
                // Si on veut épingler manuellement un titre déjà pré-caché : promotion instantanée sans réseau !
                if (!isAuto) {
                    writeMutex.withLock {
                        val src = File(autoTracksDir, existing.audioFileName)
                        val dst = File(tracksDir, existing.audioFileName)
                        tracksDir.mkdirs()
                        if (src.exists() && src != dst) {
                            if (!src.renameTo(dst)) {
                                src.copyTo(dst, overwrite = true)
                                src.delete()
                            }
                        }
                        val promoted = existing.copy(
                            isAuto = false,
                            downloadedAtMs = System.currentTimeMillis()
                        )
                        val nextTracks = _state.value.tracks + (track.path to promoted)
                        persistLocked(nextTracks)
                        _state.value = _state.value.copy(tracks = nextTracks)
                    }
                    return
                }
                // Déjà en cache auto : on rafraîchit simplement l'horodatage LRU
                markAccessed(track.path)
                return
            }

            writeMutex.withLock {
                _state.value = _state.value.copy(
                    downloadingPaths = if (!isAuto) _state.value.downloadingPaths + track.path else _state.value.downloadingPaths,
                    preloadingPaths = if (isAuto) _state.value.preloadingPaths + track.path else _state.value.preloadingPaths,
                    lastError = null
                )
            }

            try {
                val targetDir = if (isAuto) autoTracksDir else tracksDir
                targetDir.mkdirs()
                val audioName = "${sha256(track.path)}.mp3"
                val audioFile = File(targetDir, audioName)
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
                    val url = api.coverUrl(track.path, size = 800)
                    if (url != null && runCatching { api.downloadToFile(url, coverFile) > 0L }.getOrDefault(false)) {
                        coverName
                    } else {
                        coverFile.delete()
                        null
                    }
                }

                val now = System.currentTimeMillis()
                val entry = OfflineTrack(
                    track = track,
                    audioFileName = audioName,
                    coverFileName = savedCoverName,
                    downloadedAtMs = now,
                    byteSize = bytes,
                    isAuto = isAuto,
                    lastAccessedAtMs = now
                )
                writeMutex.withLock {
                    val nextTracks = _state.value.tracks + (track.path to entry)
                    _state.value = _state.value.copy(
                        tracks = nextTracks,
                        downloadingPaths = _state.value.downloadingPaths - track.path,
                        preloadingPaths = _state.value.preloadingPaths - track.path
                    )
                    if (isAuto) {
                        trimAutoCacheLocked(maxAutoBytes, activePath = activePath ?: track.path)
                    } else {
                        persistLocked(nextTracks)
                    }
                }
            } catch (ce: CancellationException) {
                writeMutex.withLock {
                    _state.value = _state.value.copy(
                        downloadingPaths = _state.value.downloadingPaths - track.path,
                        preloadingPaths = _state.value.preloadingPaths - track.path
                    )
                }
                throw ce
            } catch (t: Throwable) {
                writeMutex.withLock {
                    _state.value = _state.value.copy(
                        downloadingPaths = _state.value.downloadingPaths - track.path,
                        preloadingPaths = _state.value.preloadingPaths - track.path,
                        lastError = if (isAuto) null else (t.message ?: "Erreur lors du téléchargement hors-ligne")
                    )
                }
            }
        }
    }

    private fun trimAutoCacheLocked(maxAutoBytes: Long, activePath: String?) {
        val currentMap = _state.value.tracks.toMutableMap()
        var autoEntries = currentMap.values
            .filter { it.isAuto }
            .sortedBy { it.effectiveAccessedMs }
            .toMutableList()
        var currentAutoBytes = autoEntries.sumOf { it.byteSize }
        var changed = false

        while (currentAutoBytes > maxAutoBytes && autoEntries.isNotEmpty()) {
            val victimIdx = autoEntries.indexOfFirst { it.track.path != activePath }
            if (victimIdx < 0) break
            val victim = autoEntries.removeAt(victimIdx)
            audioFileForEntry(victim).delete()
            currentMap.remove(victim.track.path)
            currentAutoBytes -= victim.byteSize
            changed = true
        }

        if (changed) {
            cleanupUnusedCoversLocked(currentMap)
        }
        persistLocked(currentMap)
        if (changed) {
            _state.value = _state.value.copy(tracks = currentMap)
        }
    }

    private fun cleanupUnusedCoversLocked(remaining: Map<String, OfflineTrack>) {
        val usedCovers = remaining.values.mapNotNull { it.coverFileName }.toSet()
        coversDir.listFiles()?.forEach { file ->
            if (!usedCovers.contains(file.name)) {
                file.delete()
            }
        }
    }

    fun removeTrack(trackPath: String) {
        scope.launch {
            writeMutex.withLock {
                val existing = _state.value.tracks[trackPath]
                if (existing != null) {
                    audioFileForEntry(existing).delete()
                }
                val nextTracks = _state.value.tracks - trackPath
                cleanupUnusedCoversLocked(nextTracks)
                persistLocked(nextTracks)
                _state.value = _state.value.copy(tracks = nextTracks)
            }
        }
    }

    fun clearManualCache() {
        scope.launch {
            writeMutex.withLock {
                val remaining = _state.value.tracks.filterValues { it.isAuto }
                _state.value.tracks.values.filter { !it.isAuto }.forEach {
                    audioFileForEntry(it).delete()
                }
                cleanupUnusedCoversLocked(remaining)
                persistLocked(remaining)
                _state.value = _state.value.copy(tracks = remaining)
            }
        }
    }

    fun clearAutoCache() {
        scope.launch {
            writeMutex.withLock {
                val remaining = _state.value.tracks.filterValues { !it.isAuto }
                _state.value.tracks.values.filter { it.isAuto }.forEach {
                    audioFileForEntry(it).delete()
                }
                autoTracksDir.listFiles()?.forEach { it.delete() }
                cleanupUnusedCoversLocked(remaining)
                persistLocked(remaining)
                _state.value = _state.value.copy(tracks = remaining)
            }
        }
    }

    fun clearAll() {
        scope.launch {
            writeMutex.withLock {
                tracksDir.listFiles()?.forEach { it.delete() }
                autoTracksDir.listFiles()?.forEach { it.delete() }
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
