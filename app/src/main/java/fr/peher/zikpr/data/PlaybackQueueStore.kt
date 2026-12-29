package fr.peher.zikpr.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class SavedPlaybackState(
    val tracks: List<TrackDto> = emptyList(),
    val currentIndex: Int = 0,
    val positionMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = 0,
    val queueLabel: String = "",
    val savedAtMs: Long = 0L
)

class PlaybackQueueStore(context: Context) {

    private val lock = Any()
    private val stateFile = File(context.filesDir, "saved_playback_state.json")

    fun load(): SavedPlaybackState? = synchronized(lock) {
        if (!stateFile.exists()) return null
        val raw = runCatching { stateFile.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        decode(raw)
    }

    fun save(state: SavedPlaybackState) = synchronized(lock) {
        val trimmed = trimSnapshot(state)
        if (trimmed.tracks.isEmpty()) {
            stateFile.delete()
            return@synchronized
        }
        val tmp = File(stateFile.parentFile, "${stateFile.name}.tmp")
        runCatching {
            stateFile.parentFile?.mkdirs()
            tmp.writeText(encode(trimmed), Charsets.UTF_8)
            if (!tmp.renameTo(stateFile)) {
                stateFile.delete()
                tmp.renameTo(stateFile)
            }
        }.onFailure {
            runCatching { tmp.delete() }
        }
    }

    fun clear() = synchronized(lock) {
        runCatching { stateFile.delete() }
    }

    companion object {
        private const val MAX_SAVED_TRACKS = 200
        private const val KEEP_BEFORE_CURRENT = 40

        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = false
        }

        fun trimSnapshot(
            state: SavedPlaybackState,
            maxTracks: Int = MAX_SAVED_TRACKS,
            keepBefore: Int = KEEP_BEFORE_CURRENT
        ): SavedPlaybackState {
            if (state.tracks.isEmpty()) {
                return state.copy(currentIndex = 0, positionMs = 0L)
            }
            val safeIdx = state.currentIndex.coerceIn(0, state.tracks.lastIndex)
            val safePos = state.positionMs.coerceAtLeast(0L)
            if (state.tracks.size <= maxTracks) {
                return state.copy(currentIndex = safeIdx, positionMs = safePos)
            }
            val start = (safeIdx - keepBefore).coerceAtLeast(0)
            val adjustedStart = if (state.tracks.size - start < maxTracks) {
                (state.tracks.size - maxTracks).coerceAtLeast(0)
            } else {
                start
            }
            val end = (adjustedStart + maxTracks).coerceAtMost(state.tracks.size)
            val sliced = state.tracks.subList(adjustedStart, end).toList()
            val newIdx = (safeIdx - adjustedStart).coerceIn(0, sliced.lastIndex)
            return state.copy(
                tracks = sliced,
                currentIndex = newIdx,
                positionMs = safePos
            )
        }

        fun encode(state: SavedPlaybackState): String = json.encodeToString(state)

        fun decode(raw: String): SavedPlaybackState? {
            if (raw.isBlank()) return null
            return runCatching { json.decodeFromString<SavedPlaybackState>(raw) }
                .getOrNull()
                ?.takeIf { it.tracks.isNotEmpty() }
                ?.let { trimSnapshot(it) }
        }
    }
}
