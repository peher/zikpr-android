package fr.peher.zikpr.data

import android.content.Context
import fr.peher.zikpr.playback.OfflineDownloadService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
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
    val lastError: String? = null,
    val batchLabel: String? = null,
    val batchTotal: Int = 0,
    val batchCompleted: Int = 0,
    val limitReachedNote: String? = null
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

data class ManualBatchPlan(
    val toDownload: List<TrackDto>,
    val alreadyManualCount: Int,
    val truncatedByLimit: Boolean
)

data class BatchEnqueueResult(
    val queuedCount: Int,
    val alreadyCachedCount: Int,
    val truncatedByLimit: Boolean,
    val cacheFull: Boolean
)

private data class QueuedManualItem(
    val track: TrackDto,
    val maxManualMb: Int
)

class OfflineCacheManager(
    context: Context,
    private val api: ZikprApi
) {
    private val appContext = context.applicationContext
    private val rootDir = File(appContext.filesDir, "offline")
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
    private val coverMutex = Mutex()
    private val activePathsMutex = Mutex()
    private val activeDownloadPaths = HashSet<String>()
    private var preloadJob: Job? = null

    private val queueLock = Any()
    private val manualQueue = ArrayDeque<QueuedManualItem>()
    private val activeQueuedPaths = HashSet<String>()
    private var manualWorkerJob: Job? = null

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

    fun downloadTrack(track: TrackDto, maxManualMb: Int = 0): BatchEnqueueResult =
        downloadTracks(listOf(track), label = track.displayTitle, maxManualMb = maxManualMb)

    fun downloadTracks(
        tracks: List<TrackDto>,
        label: String? = null,
        maxManualMb: Int = 0
    ): BatchEnqueueResult {
        if (tracks.isEmpty()) {
            return BatchEnqueueResult(0, 0, truncatedByLimit = false, cacheFull = false)
        }

        val plan: ManualBatchPlan
        var actuallyQueued = 0
        var startedService = false

        synchronized(queueLock) {
            val st = _state.value
            val queuedBytesEstimate = manualQueue.sumOf { q ->
                val ex = st.tracks[q.track.path]
                if (ex != null && ex.isAuto && audioFileForEntry(ex).exists()) ex.byteSize
                else q.track.size.coerceAtLeast(0L)
            }
            plan = planManualBatch(
                tracks = tracks,
                currentTracks = st.tracks,
                currentManualBytes = st.manualBytes + queuedBytesEstimate,
                audioExists = { audioFileForEntry(it).exists() },
                maxManualMb = maxManualMb
            )

            val newItems = plan.toDownload.filter { activeQueuedPaths.add(it.path) }
            if (newItems.isNotEmpty()) {
                for (t in newItems) {
                    manualQueue.addLast(QueuedManualItem(t, maxManualMb))
                }
                actuallyQueued = newItems.size
                val wasIdle = st.batchTotal == 0
                val newTotal = if (wasIdle) actuallyQueued else st.batchTotal + actuallyQueued
                val newLabel = if (wasIdle) label else (label ?: st.batchLabel)
                val limitNote = if (plan.truncatedByLimit && maxManualMb > 0) {
                    "Limite du cache manuel atteinte (${formatLimitMb(maxManualMb)}) : $actuallyQueued titre(s) retenu(s)."
                } else null
                _state.value = st.copy(
                    downloadingPaths = st.downloadingPaths + newItems.map { it.path },
                    batchLabel = newLabel,
                    batchTotal = newTotal,
                    batchCompleted = if (wasIdle) 0 else st.batchCompleted,
                    limitReachedNote = limitNote,
                    lastError = null
                )
                ensureManualWorkersLocked()
                startedService = true
            } else if (plan.truncatedByLimit && maxManualMb > 0) {
                _state.value = st.copy(
                    limitReachedNote = "Limite du cache manuel atteinte (${formatLimitMb(maxManualMb)})."
                )
            }
        }

        if (startedService) {
            preloadJob?.cancel()
            OfflineDownloadService.start(appContext)
        }

        val cacheFull = plan.truncatedByLimit && actuallyQueued == 0 && plan.alreadyManualCount < tracks.distinctBy { it.path }.size
        return BatchEnqueueResult(
            queuedCount = actuallyQueued,
            alreadyCachedCount = plan.alreadyManualCount,
            truncatedByLimit = plan.truncatedByLimit,
            cacheFull = cacheFull
        )
    }

    private fun ensureManualWorkersLocked() {
        if (manualWorkerJob?.isActive == true) return
        manualWorkerJob = scope.launch {
            try {
                while (true) {
                    val hasMore = synchronized(queueLock) { manualQueue.isNotEmpty() }
                    if (!hasMore) break
                    coroutineScope {
                        repeat(2) {
                            launch {
                                while (true) {
                                    ensureActive()
                                    val item = synchronized(queueLock) { manualQueue.removeFirstOrNull() } ?: break
                                    if (item.maxManualMb > 0) {
                                        val limitBytes = item.maxManualMb.toLong() * 1024L * 1024L
                                        if (_state.value.manualBytes >= limitBytes) {
                                            abortQueueForLimit(item.track.path, item.maxManualMb)
                                            continue
                                        }
                                    }
                                    downloadSingleInternal(track = item.track, isAuto = false)
                                    finishManualQueueItem(item.track.path)
                                    if (item.maxManualMb > 0) {
                                        val limitBytes = item.maxManualMb.toLong() * 1024L * 1024L
                                        if (_state.value.manualBytes >= limitBytes) {
                                            abortQueueForLimit(null, item.maxManualMb)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } finally {
                synchronized(queueLock) {
                    manualWorkerJob = null
                    activeQueuedPaths.clear()
                    manualQueue.clear()
                    _state.value = _state.value.copy(
                        downloadingPaths = emptySet(),
                        batchLabel = null,
                        batchTotal = 0,
                        batchCompleted = 0
                    )
                }
            }
        }
    }

    private fun finishManualQueueItem(path: String) {
        synchronized(queueLock) {
            activeQueuedPaths.remove(path)
            val st = _state.value
            val remaining = st.downloadingPaths - path
            val done = (st.batchCompleted + 1).coerceAtMost(st.batchTotal.coerceAtLeast(1))
            _state.value = st.copy(
                downloadingPaths = remaining,
                batchCompleted = done
            )
        }
    }

    private fun abortQueueForLimit(skippedPath: String?, maxManualMb: Int) {
        synchronized(queueLock) {
            val droppedPaths = mutableListOf<String>()
            if (skippedPath != null) droppedPaths.add(skippedPath)
            while (manualQueue.isNotEmpty()) {
                val dropped = manualQueue.removeFirst()
                droppedPaths.add(dropped.track.path)
            }
            droppedPaths.forEach { activeQueuedPaths.remove(it) }
            val st = _state.value
            _state.value = st.copy(
                downloadingPaths = st.downloadingPaths - droppedPaths.toSet(),
                limitReachedNote = "Limite du cache manuel atteinte (${formatLimitMb(maxManualMb)})."
            )
        }
    }

    fun cancelManualDownloads() {
        val jobToCancel: Job?
        synchronized(queueLock) {
            jobToCancel = manualWorkerJob
            manualWorkerJob = null
            manualQueue.clear()
            activeQueuedPaths.clear()
            _state.value = _state.value.copy(
                downloadingPaths = emptySet(),
                batchLabel = null,
                batchTotal = 0,
                batchCompleted = 0
            )
        }
        jobToCancel?.cancel()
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
        // Ne pas ralentir un téléchargement manuel de playlist/album en cours
        val manualBusy = synchronized(queueLock) { manualQueue.isNotEmpty() || activeQueuedPaths.isNotEmpty() }
        if (manualBusy) return

        val targets = upcomingTracks.take(preloadCount)
        preloadJob = scope.launch {
            writeMutex.withLock {
                trimAutoCacheLocked(maxAutoMb.toLong() * 1024L * 1024L, activePath)
            }
            for (track in targets) {
                ensureActive()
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

    private suspend fun tryAcquirePath(path: String): Boolean =
        activePathsMutex.withLock { activeDownloadPaths.add(path) }

    private suspend fun releasePath(path: String) {
        activePathsMutex.withLock { activeDownloadPaths.remove(path) }
    }

    private suspend fun downloadSingleInternal(
        track: TrackDto,
        isAuto: Boolean,
        maxAutoBytes: Long = 2048L * 1024L * 1024L,
        activePath: String? = null
    ): Boolean {
        if (!tryAcquirePath(track.path)) return false
        try {
            val existing = _state.value.tracks[track.path]
            if (existing != null && audioFileForEntry(existing).exists()) {
                if (!existing.isAuto) return true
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
                    return true
                }
                markAccessed(track.path)
                return true
            }

            if (isAuto) {
                writeMutex.withLock {
                    _state.value = _state.value.copy(
                        preloadingPaths = _state.value.preloadingPaths + track.path
                    )
                }
            }

            val targetDir = if (isAuto) autoTracksDir else tracksDir
            targetDir.mkdirs()
            val audioName = "${sha256(track.path)}.mp3"
            val audioFile = File(targetDir, audioName)
            val bytes = api.downloadToFile(api.audioUrl(track.path), audioFile)

            val savedCoverName = ensureCoverDownloaded(track)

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
                    preloadingPaths = _state.value.preloadingPaths - track.path
                )
                if (isAuto) {
                    trimAutoCacheLocked(maxAutoBytes, activePath = activePath ?: track.path)
                } else {
                    persistLocked(nextTracks)
                }
            }
            return true
        } catch (ce: CancellationException) {
            if (isAuto) {
                writeMutex.withLock {
                    _state.value = _state.value.copy(
                        preloadingPaths = _state.value.preloadingPaths - track.path
                    )
                }
            }
            throw ce
        } catch (t: Throwable) {
            writeMutex.withLock {
                _state.value = _state.value.copy(
                    preloadingPaths = _state.value.preloadingPaths - track.path,
                    lastError = if (isAuto) _state.value.lastError else (t.message ?: "Erreur lors du téléchargement hors-ligne")
                )
            }
            return false
        } finally {
            releasePath(track.path)
        }
    }

    private suspend fun ensureCoverDownloaded(track: TrackDto): String? = coverMutex.withLock {
        val coverKey = if (track.album.isNotBlank()) {
            "${track.artist}\u001f${track.album}"
        } else {
            track.path
        }
        val coverName = "${sha256(coverKey)}.jpg"
        val coverFile = File(coversDir, coverName)
        if (coverFile.exists() && coverFile.length() > 0L) {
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
    }

    private fun trimAutoCacheLocked(maxAutoBytes: Long, activePath: String?) {
        val currentMap = _state.value.tracks.toMutableMap()
        val autoEntries = currentMap.values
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
            persistLocked(currentMap)
            _state.value = _state.value.copy(tracks = currentMap)
        } else {
            persistLocked(currentMap)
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
        cancelManualDownloads()
        scope.launch {
            writeMutex.withLock {
                val remaining = _state.value.tracks.filterValues { it.isAuto }
                _state.value.tracks.values.filter { !it.isAuto }.forEach {
                    audioFileForEntry(it).delete()
                }
                cleanupUnusedCoversLocked(remaining)
                persistLocked(remaining)
                _state.value = _state.value.copy(
                    tracks = remaining,
                    limitReachedNote = null,
                    lastError = null
                )
            }
        }
    }

    fun clearAutoCache() {
        preloadJob?.cancel()
        scope.launch {
            writeMutex.withLock {
                val remaining = _state.value.tracks.filterValues { !it.isAuto }
                _state.value.tracks.values.filter { it.isAuto }.forEach {
                    audioFileForEntry(it).delete()
                }
                autoTracksDir.listFiles()?.forEach { it.delete() }
                cleanupUnusedCoversLocked(remaining)
                persistLocked(remaining)
                _state.value = _state.value.copy(tracks = remaining, preloadingPaths = emptySet())
            }
        }
    }

    fun clearAll() {
        cancelManualDownloads()
        preloadJob?.cancel()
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

    companion object {
        fun planManualBatch(
            tracks: List<TrackDto>,
            currentTracks: Map<String, OfflineTrack>,
            currentManualBytes: Long,
            audioExists: (OfflineTrack) -> Boolean,
            maxManualMb: Int
        ): ManualBatchPlan {
            val unique = tracks.distinctBy { it.path }
            val maxManualBytes = if (maxManualMb <= 0) Long.MAX_VALUE else maxManualMb.toLong() * 1024L * 1024L
            var projectedManualBytes = currentManualBytes
            val selected = ArrayList<TrackDto>(unique.size)
            var alreadyManual = 0
            var truncated = false

            for (track in unique) {
                val existing = currentTracks[track.path]
                if (existing != null && !existing.isAuto && audioExists(existing)) {
                    alreadyManual++
                    continue
                }
                if (maxManualMb > 0) {
                    val estBytes = if (existing != null && existing.isAuto && audioExists(existing)) {
                        existing.byteSize.coerceAtLeast(0L)
                    } else {
                        track.size.coerceAtLeast(0L)
                    }
                    if (projectedManualBytes >= maxManualBytes) {
                        truncated = true
                        break
                    }
                    if (estBytes > 0L && projectedManualBytes + estBytes > maxManualBytes) {
                        truncated = true
                        break
                    }
                    projectedManualBytes += estBytes
                }
                selected.add(track)
            }
            return ManualBatchPlan(
                toDownload = selected,
                alreadyManualCount = alreadyManual,
                truncatedByLimit = truncated
            )
        }

        private fun formatLimitMb(maxMb: Int): String = when {
            maxMb <= 0 -> "Illimité"
            maxMb >= 1024 && maxMb % 1024 == 0 -> "${maxMb / 1024} Go"
            maxMb >= 1024 -> "${"%.1f".format(maxMb / 1024f)} Go"
            else -> "$maxMb Mo"
        }

        private fun sha256(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
