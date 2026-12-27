package fr.peher.zikpr.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaConstants
import fr.peher.zikpr.AppContainer
import fr.peher.zikpr.data.AlbumDto
import fr.peher.zikpr.data.ArtistDto
import fr.peher.zikpr.data.PlaylistDto
import fr.peher.zikpr.data.TrackDto
import java.util.Base64

object MediaIds {
    const val ROOT = "root"
    const val ROOT_RECENT = "root_recent"
    const val CAT_MIXES = "cat:mixes"
    const val CAT_NEW_ALBUMS = "cat:new_albums"
    const val CAT_ALBUMS = "cat:albums"
    const val CAT_ARTISTS = "cat:artists"
    const val CAT_PLAYLISTS = "cat:playlists"
    const val CAT_LIBRARY = "cat:library"

    const val LIB_FAV_TRACKS = "lib:fav_tracks"
    const val LIB_FAV_ALBUMS = "lib:fav_albums"
    const val LIB_RECENT = "lib:recent"
    const val LIB_OFFLINE = "lib:offline"

    const val PLAY_OFFLINE_ALL = "playoffline:all"

    const val PREFIX_PLAY_MIX = "playmix:"
    const val PREFIX_ALBUM = "album:"
    const val PREFIX_ALBUM_LETTER = "albumletter:"
    const val PREFIX_ARTIST = "artist:"
    const val PREFIX_ARTIST_LETTER = "artistletter:"
    const val PREFIX_PLAYLIST = "playlist:"
    const val PREFIX_TRACK = "track:"
    const val PREFIX_TRACK_CTX = "trackctx:"

    fun encodeB64(value: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))

    fun decodeB64(encoded: String): String =
        String(Base64.getUrlDecoder().decode(encoded), Charsets.UTF_8)

    fun albumId(artist: String, album: String): String =
        "$PREFIX_ALBUM${encodeB64(artist)}|${encodeB64(album)}"

    fun parseAlbumId(mediaId: String): Pair<String, String>? {
        val raw = mediaId.removePrefix(PREFIX_ALBUM)
        val parts = raw.split("|")
        if (parts.size != 2) return null
        return runCatching { decodeB64(parts[0]) to decodeB64(parts[1]) }.getOrNull()
    }

    fun artistId(artist: String): String = "$PREFIX_ARTIST${encodeB64(artist)}"

    fun parseArtistId(mediaId: String): String? =
        runCatching { decodeB64(mediaId.removePrefix(PREFIX_ARTIST)) }.getOrNull()

    fun artistLetterId(letter: String): String = "$PREFIX_ARTIST_LETTER${encodeB64(letter)}"

    fun parseArtistLetterId(mediaId: String): String? =
        runCatching { decodeB64(mediaId.removePrefix(PREFIX_ARTIST_LETTER)) }.getOrNull()

    fun albumLetterId(letter: String): String = "$PREFIX_ALBUM_LETTER${encodeB64(letter)}"

    fun parseAlbumLetterId(mediaId: String): String? =
        runCatching { decodeB64(mediaId.removePrefix(PREFIX_ALBUM_LETTER)) }.getOrNull()

    fun playlistId(id: Int): String = "$PREFIX_PLAYLIST$id"

    fun parsePlaylistId(mediaId: String): Int? =
        mediaId.removePrefix(PREFIX_PLAYLIST).toIntOrNull()

    fun trackId(path: String): String = "$PREFIX_TRACK${encodeB64(path)}"

    fun trackCtxId(parentId: String, trackPath: String): String =
        "$PREFIX_TRACK_CTX${encodeB64(parentId)}|${encodeB64(trackPath)}"

    fun parseTrackCtxId(mediaId: String): Pair<String, String>? {
        val raw = mediaId.removePrefix(PREFIX_TRACK_CTX)
        val parts = raw.split("|")
        if (parts.size != 2) return null
        return runCatching { decodeB64(parts[0]) to decodeB64(parts[1]) }.getOrNull()
    }

    fun extractTrackPath(item: MediaItem): String? {
        item.mediaMetadata.extras?.getString(EXTRA_TRACK_PATH)?.takeIf { it.isNotBlank() }?.let { return it }
        val id = item.mediaId
        if (id.startsWith(PREFIX_TRACK_CTX)) {
            return parseTrackCtxId(id)?.second
        }
        if (id.startsWith(PREFIX_TRACK)) {
            return runCatching { decodeB64(id.removePrefix(PREFIX_TRACK)) }.getOrNull()
        }
        return item.localConfiguration?.uri?.getQueryParameter("path")
    }

    const val EXTRA_TRACK_PATH = "fr.peher.zikpr.TRACK_PATH"
    const val EXTRA_DURATION_SEC = "fr.peher.zikpr.DURATION_SEC"
}

object MediaItemMapper {

    fun trackToPlayableMediaItem(
        track: TrackDto,
        container: AppContainer,
        mediaIdOverride: String? = null
    ): MediaItem {
        val localFile = container.offlineCache.localAudioFileOrNull(track.path)
        val uri = if (localFile != null) {
            Uri.fromFile(localFile)
        } else {
            Uri.parse(container.api.audioUrl(track.path))
        }
        val artworkUri = ZikprArtworkProvider.coverUri(track.path, size = 500)
        val extras = Bundle().apply {
            putString(MediaIds.EXTRA_TRACK_PATH, track.path)
            putDouble(MediaIds.EXTRA_DURATION_SEC, track.duration)
            if (localFile != null) {
                putLong(MediaConstants.EXTRAS_KEY_DOWNLOAD_STATUS, MediaConstants.EXTRAS_VALUE_STATUS_DOWNLOADED)
            }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(track.displayTitle)
            .setArtist(track.displayArtist)
            .setAlbumTitle(track.displayAlbum)
            .setSubtitle(track.displayArtist)
            .setGenre(track.genre.ifBlank { null })
            .setTrackNumber(track.trackNum)
            .setReleaseYear(track.year)
            .setDurationMs((track.duration * 1000.0).toLong().coerceAtLeast(0L))
            .setArtworkUri(artworkUri)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId(mediaIdOverride ?: MediaIds.trackId(track.path))
            .setUri(uri)
            .setMediaMetadata(metadata)
            .build()
    }

    fun folderItem(
        mediaId: String,
        title: String,
        subtitle: String? = null,
        artworkUri: Uri? = null,
        mediaType: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
        browsableStyleGrid: Boolean = false,
        playableStyleGrid: Boolean = false,
        isPlayable: Boolean = false,
        isBrowsable: Boolean = true
    ): MediaItem {
        val extras = Bundle().apply {
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                if (browsableStyleGrid) MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                else MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                if (playableStyleGrid) MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                else MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
        }
        val meta = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setArtworkUri(artworkUri)
            .setIsBrowsable(isBrowsable)
            .setIsPlayable(isPlayable)
            .setMediaType(mediaType)
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(meta)
            .build()
    }

    fun albumToFolder(album: AlbumDto, container: AppContainer): MediaItem {
        val subtitle = buildString {
            append(album.displayArtist)
            append(" • ${album.songCount} titre${if (album.songCount > 1) "s" else ""}")
            if (album.year != null && album.year > 0) append(" (${album.year})")
        }
        val artworkUri = if (album.coverPath.isNotBlank()) {
            ZikprArtworkProvider.coverUri(album.coverPath, size = 360)
        } else {
            ZikprArtworkProvider.iconUri("ic_album_disc")
        }
        val extras = Bundle().apply {
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
        }
        val meta = MediaMetadata.Builder()
            .setTitle(album.displayAlbum)
            .setArtist(album.displayArtist)
            .setAlbumTitle(album.displayAlbum)
            .setSubtitle(subtitle)
            .setArtworkUri(artworkUri)
            .setReleaseYear(album.year)
            .setGenre(album.genre.ifBlank { null })
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_ALBUM)
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setMediaId(MediaIds.albumId(album.artist, album.album))
            .setMediaMetadata(meta)
            .build()
    }

    fun artistToFolder(artist: ArtistDto, container: AppContainer): MediaItem {
        val subtitle = "${artist.albumCount} album${if (artist.albumCount > 1) "s" else ""} • ${artist.trackCount} titres"
        val artworkUri = if (artist.coverPath.isNotBlank()) {
            ZikprArtworkProvider.coverUri(artist.coverPath, size = 320)
        } else {
            ZikprArtworkProvider.iconUri("ic_artist_person")
        }
        val extras = Bundle().apply {
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
        }
        val meta = MediaMetadata.Builder()
            .setTitle(artist.displayName)
            .setSubtitle(subtitle)
            .setArtworkUri(artworkUri)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_ARTIST)
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setMediaId(MediaIds.artistId(artist.artist))
            .setMediaMetadata(meta)
            .build()
    }

    fun playlistToFolder(playlist: PlaylistDto, iconUri: Uri): MediaItem {
        val subtitle = buildString {
            append("${playlist.trackCount} titre${if (playlist.trackCount > 1) "s" else ""}")
            if (playlist.isSmart) append(" • Smart")
        }
        val meta = MediaMetadata.Builder()
            .setTitle(playlist.name.ifBlank { "Playlist #${playlist.id}" })
            .setSubtitle(subtitle)
            .setArtworkUri(iconUri)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
            .build()
        return MediaItem.Builder()
            .setMediaId(MediaIds.playlistId(playlist.id))
            .setMediaMetadata(meta)
            .build()
    }

    fun mediaItemToTrackFallback(item: MediaItem, container: AppContainer): TrackDto? {
        val path = MediaIds.extractTrackPath(item) ?: return null
        container.trackRegistry[path]?.let { registered ->
            val starState = container.starredPaths.contains(path)
            return if (registered.starred == starState) registered else registered.copy(starred = starState)
        }
        val meta = item.mediaMetadata
        val durSec = meta.extras?.getDouble(MediaIds.EXTRA_DURATION_SEC)
            ?.takeIf { it > 0.0 }
            ?: ((meta.durationMs ?: 0L) / 1000.0)
        return TrackDto(
            path = path,
            title = meta.title?.toString().orEmpty(),
            artist = meta.artist?.toString().orEmpty(),
            album = meta.albumTitle?.toString().orEmpty(),
            genre = meta.genre?.toString().orEmpty(),
            year = meta.releaseYear,
            trackNum = meta.trackNumber,
            duration = durSec,
            starred = container.starredPaths.contains(path)
        )
    }
}
