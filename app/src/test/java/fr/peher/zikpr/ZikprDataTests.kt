package fr.peher.zikpr

import fr.peher.zikpr.data.AlbumDto
import fr.peher.zikpr.data.PlaylistDto
import fr.peher.zikpr.data.SessionStore
import fr.peher.zikpr.data.TrackDto
import fr.peher.zikpr.playback.MediaIds
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZikprDataTests {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    @Test
    fun albumAndTrackIdsPreserveSpecialCharacters() {
        val artist = "Björk / Sigur Rós"
        val album = "Með suð í eyrum & Café #1"
        val albumId = MediaIds.albumId(artist, album)
        val parsedAlbum = MediaIds.parseAlbumId(albumId)
        assertEquals(artist, parsedAlbum?.first)
        assertEquals(album, parsedAlbum?.second)

        val path = "/music/AC/DC/01 - Rock'n'Roll (100% Live).mp3"
        val ctxId = MediaIds.trackCtxId(albumId, path)
        val parsedCtx = MediaIds.parseTrackCtxId(ctxId)
        assertEquals(albumId, parsedCtx?.first)
        assertEquals(path, parsedCtx?.second)
    }

    @Test
    fun flexibleBooleanDeserializesIntegersAndBooleans() {
        val playlistJson = """
            {
              "id": 7,
              "name": "Mix été",
              "track_count": 42,
              "is_public": 1,
              "is_smart": 0,
              "is_collaborative": true,
              "can_edit": 1,
              "can_add": false
            }
        """.trimIndent()
        val pl = json.decodeFromString<PlaylistDto>(playlistJson)
        assertEquals(7, pl.id)
        assertTrue(pl.isPublic)
        assertFalse(pl.isSmart)
        assertTrue(pl.isCollaborative)
        assertTrue(pl.canEdit)
        assertFalse(pl.canAdd)
    }

    @Test
    fun albumKeyMatchesServerSeparatorAndUrlNormalization() {
        val alb = AlbumDto(artist = "Daft Punk", album = "Discovery")
        assertEquals("Daft Punk\u001fDiscovery", alb.resolvedAlbumKey())

        assertEquals("https://music.peher.fr", SessionStore.normalizeUrl("music.peher.fr/"))
        assertEquals("http://192.168.1.10:8080", SessionStore.normalizeUrl("http://192.168.1.10:8080/"))

        val t = TrackDto(path = "/music/Daft Punk/One More Time.mp3")
        assertEquals("One More Time", t.displayTitle)
        assertEquals("Artiste inconnu", t.displayArtist)
    }
}
