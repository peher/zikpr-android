package fr.peher.zikpr

import fr.peher.zikpr.data.AlbumDto
import fr.peher.zikpr.data.AlbumsIndexResponse
import fr.peher.zikpr.data.ArtistsIndexResponse
import fr.peher.zikpr.data.OfflineCacheManager
import fr.peher.zikpr.data.OfflineState
import fr.peher.zikpr.data.OfflineTrack
import fr.peher.zikpr.data.PlaybackQueueStore
import fr.peher.zikpr.data.PlaylistDto
import fr.peher.zikpr.data.SavedPlaybackState
import fr.peher.zikpr.data.SessionStore
import fr.peher.zikpr.data.TrackDto
import fr.peher.zikpr.playback.MediaIds
import fr.peher.zikpr.widget.ZikprPlayerWidgetProvider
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

    @Test
    fun artistAndAlbumLetterIdsRoundTrip() {
        val artistId = MediaIds.artistLetterId("#")
        assertTrue(artistId.startsWith(MediaIds.PREFIX_ARTIST_LETTER))
        assertEquals("#", MediaIds.parseArtistLetterId(artistId))

        val albumId = MediaIds.albumLetterId("S")
        assertTrue(albumId.startsWith(MediaIds.PREFIX_ALBUM_LETTER))
        assertEquals("S", MediaIds.parseAlbumLetterId(albumId))
    }

    @Test
    fun indexResponsesDeserializeCorrectly() {
        val artistsJson = """
            {
              "total": 2,
              "groups": [
                {
                  "letter": "S",
                  "artists": [
                    {"artist": "Syd Matters", "album_count": 4, "track_count": 42, "cover_path": "/m/syd.mp3"}
                  ]
                },
                {"letter": "#", "artists": []}
              ]
            }
        """.trimIndent()
        val artistsIdx = json.decodeFromString<ArtistsIndexResponse>(artistsJson)
        assertEquals(2, artistsIdx.total)
        assertEquals(2, artistsIdx.groups.size)
        assertEquals("Syd Matters", artistsIdx.groups[0].artists[0].artist)
        assertEquals("/m/syd.mp3", artistsIdx.groups[0].artists[0].coverPath)

        val albumsJson = """
            {"total": 3249, "groups": [{"letter": "C", "count": 180}, {"letter": "#", "count": 12}]}
        """.trimIndent()
        val albumsIdx = json.decodeFromString<AlbumsIndexResponse>(albumsJson)
        assertEquals(3249, albumsIdx.total)
        assertEquals("C", albumsIdx.groups[0].letter)
        assertEquals(180, albumsIdx.groups[0].count)
    }

    @Test
    fun offlineStateSeparatesManualAndAutoCaches() {
        val t1 = OfflineTrack(
            track = TrackDto(path = "/m/manual.mp3", title = "Manual"),
            audioFileName = "m.mp3",
            downloadedAtMs = 1000L,
            byteSize = 5_000_000L,
            isAuto = false
        )
        val t2 = OfflineTrack(
            track = TrackDto(path = "/m/auto1.mp3", title = "AutoOld"),
            audioFileName = "a1.mp3",
            downloadedAtMs = 2000L,
            byteSize = 3_000_000L,
            isAuto = true,
            lastAccessedAtMs = 2500L
        )
        val t3 = OfflineTrack(
            track = TrackDto(path = "/m/auto2.mp3", title = "AutoNew"),
            audioFileName = "a2.mp3",
            downloadedAtMs = 1500L,
            byteSize = 4_000_000L,
            isAuto = true,
            lastAccessedAtMs = 4000L
        )
        val state = OfflineState(tracks = mapOf(
            t1.track.path to t1,
            t2.track.path to t2,
            t3.track.path to t3
        ))
        assertEquals(1, state.manualTracks.size)
        assertEquals(2, state.autoTracks.size)
        assertEquals(5_000_000L, state.manualBytes)
        assertEquals(7_000_000L, state.autoBytes)
        assertEquals(12_000_000L, state.totalBytes)
        assertEquals(setOf("/m/manual.mp3"), state.manualPaths)
        assertEquals(setOf("/m/auto1.mp3", "/m/auto2.mp3"), state.autoPaths)
        assertEquals("/m/auto2.mp3", state.autoTracks.first().track.path)
    }

    @Test
    fun manualBatchPlanQueuesAllTracksWithinCacheLimit() {
        val fiveMb = 5L * 1024L * 1024L
        val playlist = listOf(
            TrackDto(path = "/m/1.mp3", title = "1", size = fiveMb),
            TrackDto(path = "/m/2.mp3", title = "2", size = fiveMb),
            TrackDto(path = "/m/3.mp3", title = "3", size = fiveMb),
            TrackDto(path = "/m/4.mp3", title = "4", size = fiveMb),
            TrackDto(path = "/m/2.mp3", title = "2dup", size = fiveMb) // doublon ignoré
        )
        val already = mapOf(
            "/m/1.mp3" to OfflineTrack(
                track = playlist[0],
                audioFileName = "1.mp3",
                byteSize = fiveMb,
                isAuto = false
            )
        )

        // Limite à 12 Mo avec 5 Mo déjà en manuel -> peut ajouter /m/2.mp3 (5 Mo) = 10 Mo, /m/3.mp3 (5 Mo) dépasserait
        val capped = OfflineCacheManager.planManualBatch(
            tracks = playlist,
            currentTracks = already,
            currentManualBytes = fiveMb,
            audioExists = { true },
            maxManualMb = 12
        )
        assertEquals(1, capped.alreadyManualCount)
        assertEquals(listOf("/m/2.mp3"), capped.toDownload.map { it.path })
        assertTrue(capped.truncatedByLimit)

        // Sans limite (0 = illimité) -> sélectionne tous les titres restants dédupliqués
        val unlimited = OfflineCacheManager.planManualBatch(
            tracks = playlist,
            currentTracks = already,
            currentManualBytes = fiveMb,
            audioExists = { true },
            maxManualMb = 0
        )
        assertEquals(1, unlimited.alreadyManualCount)
        assertEquals(listOf("/m/2.mp3", "/m/3.mp3", "/m/4.mp3"), unlimited.toDownload.map { it.path })
        assertFalse(unlimited.truncatedByLimit)
    }

    @Test
    fun playbackQueueSnapshotRoundTripsAndTrimsAroundCurrentIndex() {
        val tracks = (0 until 250).map { i ->
            TrackDto(
                path = "/music/Artiste été/Album #$i/01 - Morceau $i.mp3",
                title = "Morceau $i",
                artist = "Artiste été",
                album = "Album #$i",
                duration = 185.5
            )
        }
        val state = SavedPlaybackState(
            tracks = tracks,
            currentIndex = 120,
            positionMs = 42_500L,
            shuffleEnabled = true,
            repeatMode = 2,
            queueLabel = "Mix aléatoire",
            savedAtMs = 1_700_000_000_000L
        )
        val trimmed = PlaybackQueueStore.trimSnapshot(state, maxTracks = 200, keepBefore = 40)
        assertEquals(200, trimmed.tracks.size)
        // 250 - 80 = 170 < 200 -> la fenêtre est reculée à [50..249], donc index 120 -> 70
        assertEquals(70, trimmed.currentIndex)
        assertEquals("/music/Artiste été/Album #120/01 - Morceau 120.mp3", trimmed.tracks[trimmed.currentIndex].path)
        assertEquals(42_500L, trimmed.positionMs)

        val trimmedMiddle = PlaybackQueueStore.trimSnapshot(state.copy(currentIndex = 45), maxTracks = 200, keepBefore = 40)
        assertEquals(200, trimmedMiddle.tracks.size)
        assertEquals(40, trimmedMiddle.currentIndex)
        assertEquals("/music/Artiste été/Album #45/01 - Morceau 45.mp3", trimmedMiddle.tracks[trimmedMiddle.currentIndex].path)

        val encoded = PlaybackQueueStore.encode(trimmed)
        val decoded = PlaybackQueueStore.decode(encoded)
        assertEquals(trimmed, decoded)
        assertEquals(null, PlaybackQueueStore.decode("not json"))
        assertEquals(null, PlaybackQueueStore.decode(""))

        // Vérifie aussi les utilitaires du widget (temps et barre de progression)
        assertEquals("0:42", ZikprPlayerWidgetProvider.formatWidgetTime(42_500L))
        assertEquals("1:02:05", ZikprPlayerWidgetProvider.formatWidgetTime(3_725_000L))
        assertEquals(500, ZikprPlayerWidgetProvider.computeProgressPermille(90_000L, 180_000L))
        assertEquals(0, ZikprPlayerWidgetProvider.computeProgressPermille(10_000L, 0L))
    }
}
