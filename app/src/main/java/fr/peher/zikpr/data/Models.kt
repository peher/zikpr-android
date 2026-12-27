package fr.peher.zikpr.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Désérialise un booléen JSON même si le backend renvoie 0/1 ou "true"/"false".
 */
object FlexibleBoolSerializer : KSerializer<Boolean> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleBool", PrimitiveKind.BOOLEAN)

    override fun serialize(encoder: Encoder, value: Boolean) {
        encoder.encodeBoolean(value)
    }

    override fun deserialize(decoder: Decoder): Boolean {
        if (decoder is JsonDecoder) {
            val elem = decoder.decodeJsonElement()
            if (elem is JsonPrimitive) {
                elem.booleanOrNull?.let { return it }
                elem.intOrNull?.let { return it != 0 }
                return elem.content.equals("true", ignoreCase = true) || elem.content == "1"
            }
        }
        return runCatching { decoder.decodeBoolean() }.getOrDefault(false)
    }
}

@Serializable
data class UserDto(
    val id: Int = 0,
    val username: String = "",
    @SerialName("display_name") val displayName: String = "",
    val role: String = "user",
    @SerialName("is_admin")
    @Serializable(with = FlexibleBoolSerializer::class)
    val isAdmin: Boolean = false
)

@Serializable
data class AuthMeResponse(
    @SerialName("auth_required")
    @Serializable(with = FlexibleBoolSerializer::class)
    val authRequired: Boolean = true,
    @Serializable(with = FlexibleBoolSerializer::class)
    val authenticated: Boolean = false,
    val user: UserDto? = null
)

@Serializable
data class LoginRequest(
    val username: String,
    val password: String
)

@Serializable
data class LoginResponse(
    val user: UserDto? = null,
    val token: String? = null,
    val error: String? = null
)

@Serializable
data class TrackDto(
    val path: String,
    val artist: String = "",
    val album: String = "",
    val title: String = "",
    val genre: String = "",
    val year: Int? = null,
    val duration: Double = 0.0,
    val size: Long = 0L,
    val bpm: Double = 0.0,
    val energy: Double = 0.0,
    val brightness: Double = 0.0,
    val groove: Double = 0.0,
    @SerialName("key_name") val keyName: String = "",
    @SerialName("key_mode") val keyMode: String = "",
    val camelot: String = "",
    val lufs: Double = 0.0,
    @SerialName("track_num") val trackNum: Int? = null,
    @Serializable(with = FlexibleBoolSerializer::class)
    val starred: Boolean = false,
    val playlists: List<String> = emptyList(),
    @SerialName("played_at") val playedAt: Double? = null
) {
    val displayTitle: String
        get() = title.ifBlank { path.substringAfterLast('/').substringBeforeLast('.') }

    val displayArtist: String
        get() = artist.ifBlank { "Artiste inconnu" }

    val displayAlbum: String
        get() = album.ifBlank { "Album inconnu" }
}

@Serializable
data class AlbumDto(
    val artist: String = "",
    val album: String = "",
    @SerialName("album_key") val albumKey: String? = null,
    @SerialName("song_count") val songCount: Int = 0,
    @SerialName("total_duration") val totalDuration: Double = 0.0,
    @SerialName("total_size") val totalSize: Long = 0L,
    val year: Int? = null,
    val genre: String = "",
    val mtime: Double = 0.0,
    @SerialName("cover_path") val coverPath: String = "",
    @SerialName("avg_bpm") val avgBpm: Double = 0.0,
    @SerialName("avg_energy") val avgEnergy: Double = 0.0,
    @Serializable(with = FlexibleBoolSerializer::class)
    val starred: Boolean = false
) {
    val displayArtist: String get() = artist.ifBlank { "Artiste inconnu" }
    val displayAlbum: String get() = album.ifBlank { "Album inconnu" }

    fun resolvedAlbumKey(): String =
        albumKey?.takeIf { it.isNotBlank() } ?: "$displayArtist\u001f$displayAlbum"
}

@Serializable
data class AlbumsResponse(
    val total: Int = 0,
    val page: Int = 1,
    @SerialName("per_page") val perPage: Int = 48,
    val pages: Int = 1,
    val albums: List<AlbumDto> = emptyList()
)

@Serializable
data class AlbumDetailResponse(
    val artist: String = "",
    val album: String = "",
    val year: Int? = null,
    val genre: String = "",
    @SerialName("song_count") val songCount: Int = 0,
    @SerialName("total_duration") val totalDuration: Double = 0.0,
    @SerialName("total_size") val totalSize: Long = 0L,
    @SerialName("avg_bpm") val avgBpm: Double = 0.0,
    @SerialName("avg_energy") val avgEnergy: Double = 0.0,
    @SerialName("cover_path") val coverPath: String = "",
    @Serializable(with = FlexibleBoolSerializer::class)
    val starred: Boolean = false,
    val tracks: List<TrackDto> = emptyList()
) {
    fun toAlbumDto(): AlbumDto = AlbumDto(
        artist = artist,
        album = album,
        songCount = songCount,
        totalDuration = totalDuration,
        totalSize = totalSize,
        year = year,
        genre = genre,
        coverPath = coverPath,
        avgBpm = avgBpm,
        avgEnergy = avgEnergy,
        starred = starred
    )
}

@Serializable
data class ArtistDto(
    val artist: String = "",
    @SerialName("track_count") val trackCount: Int = 0,
    @SerialName("album_count") val albumCount: Int = 0,
    @SerialName("cover_path") val coverPath: String = "",
    val genre: String = "",
    @Serializable(with = FlexibleBoolSerializer::class)
    val starred: Boolean = false
) {
    val displayName: String get() = artist.ifBlank { "Artiste inconnu" }
}

@Serializable
data class ArtistsResponse(
    val total: Int = 0,
    val page: Int = 1,
    @SerialName("per_page") val perPage: Int = 60,
    val pages: Int = 1,
    val artists: List<ArtistDto> = emptyList()
)

@Serializable
data class ArtistDetailResponse(
    val artist: String = "",
    @SerialName("album_count") val albumCount: Int = 0,
    @SerialName("track_count") val trackCount: Int = 0,
    @SerialName("cover_path") val coverPath: String = "",
    @Serializable(with = FlexibleBoolSerializer::class)
    val starred: Boolean = false,
    val albums: List<AlbumDto> = emptyList()
)

@Serializable
data class SearchResponse(
    val artists: List<ArtistDto> = emptyList(),
    val albums: List<AlbumDto> = emptyList(),
    val tracks: List<TrackDto> = emptyList()
)

@Serializable
data class QuickMixResponse(
    val kind: String = "",
    val label: String = "",
    val tracks: List<TrackDto> = emptyList()
)

@Serializable
data class RadioNextRequest(
    val path: String,
    @SerialName("exclude_paths") val excludePaths: List<String> = emptyList(),
    val limit: Int = 3
)

@Serializable
data class TracksResponse(
    val tracks: List<TrackDto> = emptyList()
)

@Serializable
data class SimilarResponse(
    val seed: TrackDto? = null,
    val similar: List<TrackDto> = emptyList()
)

@Serializable
data class LyricsResponse(
    @Serializable(with = FlexibleBoolSerializer::class)
    val found: Boolean = false,
    val plain: String = "",
    val synced: String = "",
    val source: String = ""
)

@Serializable
data class PlaylistDto(
    val id: Int,
    val name: String = "",
    val kind: String = "",
    @SerialName("order_mode") val orderMode: String = "",
    @SerialName("track_count") val trackCount: Int = 0,
    @SerialName("total_duration") val totalDuration: Double = 0.0,
    @SerialName("is_public")
    @Serializable(with = FlexibleBoolSerializer::class)
    val isPublic: Boolean = false,
    @SerialName("is_smart")
    @Serializable(with = FlexibleBoolSerializer::class)
    val isSmart: Boolean = false,
    @SerialName("is_collaborative")
    @Serializable(with = FlexibleBoolSerializer::class)
    val isCollaborative: Boolean = false,
    @SerialName("can_edit")
    @Serializable(with = FlexibleBoolSerializer::class)
    val canEdit: Boolean = false,
    @SerialName("can_add")
    @Serializable(with = FlexibleBoolSerializer::class)
    val canAdd: Boolean = false
)

@Serializable
data class PlaylistsResponse(
    val playlists: List<PlaylistDto> = emptyList()
)

@Serializable
data class PlaylistDetailResponse(
    val playlist: PlaylistDto,
    val tracks: List<TrackDto> = emptyList()
)

@Serializable
data class StarredResponse(
    @SerialName("track_paths") val trackPaths: List<String> = emptyList(),
    val tracks: List<TrackDto> = emptyList(),
    val albums: List<AlbumDto> = emptyList()
)

@Serializable
data class StarRequest(
    @SerialName("item_type") val itemType: String,
    @SerialName("item_key") val itemKey: String
)

@Serializable
data class PlayRequest(
    val path: String,
    val client: String
)

@Serializable
data class OfflineTrack(
    val track: TrackDto,
    val audioFileName: String,
    val coverFileName: String? = null,
    val downloadedAtMs: Long = 0L,
    val byteSize: Long = 0L,
    @Serializable(with = FlexibleBoolSerializer::class)
    val isAuto: Boolean = false,
    val lastAccessedAtMs: Long = 0L
) {
    val effectiveAccessedMs: Long
        get() = if (lastAccessedAtMs > 0L) lastAccessedAtMs else downloadedAtMs
}

@Serializable
data class ArtistIndexArtistDto(
    val artist: String = "",
    @SerialName("album_count") val albumCount: Int = 0,
    @SerialName("track_count") val trackCount: Int = 0,
    @SerialName("cover_path") val coverPath: String = ""
)

@Serializable
data class ArtistIndexGroupDto(
    val letter: String = "#",
    val artists: List<ArtistIndexArtistDto> = emptyList()
)

@Serializable
data class ArtistsIndexResponse(
    val total: Int = 0,
    val groups: List<ArtistIndexGroupDto> = emptyList()
)

@Serializable
data class AlbumIndexGroupDto(
    val letter: String = "#",
    val count: Int = 0
)

@Serializable
data class AlbumsIndexResponse(
    val total: Int = 0,
    val groups: List<AlbumIndexGroupDto> = emptyList()
)

@Serializable
data class AppVersionResponse(
    @Serializable(with = FlexibleBoolSerializer::class)
    val available: Boolean = false,
    @SerialName("version_code") val versionCode: Int = 0,
    @SerialName("version_name") val versionName: String = "",
    val size: Long = 0L,
    val sha256: String = "",
    val notes: String = "",
    @SerialName("download_url") val downloadUrl: String = "/api/app/apk"
)
