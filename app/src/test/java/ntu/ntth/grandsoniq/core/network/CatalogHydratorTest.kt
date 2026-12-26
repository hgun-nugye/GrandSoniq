package ntu.ntth.grandsoniq.core.network

import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.AudioUrls
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.PublisherStatus
import ntu.ntth.grandsoniq.core.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogHydratorTest {

    @Test
    fun `extractArtistIdsBySong orders primary before featured and supports legacy role field`() {
        val grouped = CatalogHydrator.extractArtistIdsBySong(
            listOf(
                mapOf("song_id" to "s1", "artist_id" to "art_feat", "artist_role" to "featured"),
                mapOf("song_id" to "s1", "artist_id" to "art_main", "artist_role" to "primary"),
                mapOf("song_id" to "s2", "artist_id" to "art_gov", "role" to "main", "position" to 1)
            )
        )

        assertEquals(listOf("art_main", "art_feat"), grouped["s1"])
        assertEquals(listOf("art_gov"), grouped["s2"])
    }

    @Test
    fun `extractAudioUrlsBySong supports both normalized tiers and governance flat document format`() {
        val urls = CatalogHydrator.extractAudioUrlsBySong(
            listOf(
                "s1__normal" to mapOf("song_id" to "s1", "quality_tier" to "normal", "audio_url" to "https://cdn/n.mp3"),
                "s1__high" to mapOf("song_id" to "s1", "quality_tier" to "high", "audio_url" to "https://cdn/h.mp3"),
                "s1__lossless" to mapOf("song_id" to "s1", "quality_tier" to "lossless", "audio_url" to "https://cdn/l.flac"),
                "s2" to mapOf("song_id" to "s2", "normal_url" to "https://cdn/g_n.mp3", "high_url" to "https://cdn/g_h.mp3")
            )
        )

        assertEquals(
            AudioUrls("https://cdn/n.mp3", "https://cdn/h.mp3", "https://cdn/l.flac"),
            urls["s1"]
        )
        assertEquals(
            AudioUrls("https://cdn/g_n.mp3", "https://cdn/g_h.mp3", ""),
            urls["s2"]
        )
    }

    @Test
    fun `applySongHydrationMaps populates artists genres audioUrls and publisher`() {
        val publisher = Publisher(
            id = "pub_sony",
            name = "Sony Music Vietnam",
            logoUrl = "https://cdn/pub.png",
            isVerified = true,
            status = PublisherStatus.ACTIVE
        )
        val rawSong = Song(
            id = "s1",
            title = "Test Track",
            genreID = "ballad",
            publisherId = "pub_sony"
        )

        val hydrated = CatalogHydrator.applySongHydrationMaps(
            songs = listOf(rawSong),
            artistIdsBySong = mapOf("s1" to listOf("a1", "a2")),
            audioUrlsBySong = mapOf("s1" to AudioUrls(normal = "https://cdn/128.mp3", high = "https://cdn/320.mp3")),
            artistsById = mapOf(
                "a1" to Artist(id = "a1", name = "Ca sĩ A"),
                "a2" to Artist(id = "a2", name = "Ca sĩ B")
            ),
            genresById = mapOf("ballad" to "Ballad"),
            publishersById = mapOf("pub_sony" to publisher)
        ).single()

        assertEquals("a1", hydrated.artistId)
        assertEquals(listOf("a1", "a2"), hydrated.artistIds)
        assertEquals("Ca sĩ A, Ca sĩ B", hydrated.artistName)
        assertEquals("Ballad", hydrated.genre)
        assertEquals("https://cdn/320.mp3", hydrated.audioUrl)
        assertEquals("https://cdn/128.mp3", hydrated.audioUrls.normal)
        assertEquals(publisher, hydrated.publisher)
    }

    @Test
    fun `resolvePlaylistForHome promotes admin playlists without category while keeping personal user playlists excluded`() {
        val adminPlaylist = Playlist(
            id = "pl_top_hits",
            name = "Top Hits",
            ownerId = "demo_admin_01",
            category = "user",
            isPublic = true
        )
        val userPlaylist = Playlist(
            id = "pl_user_pub",
            name = "Của tôi",
            ownerId = "u_1",
            category = "user",
            isPublic = true
        )

        val resolvedAdmin = CatalogHydrator.resolvePlaylistForHome(adminPlaylist, hasExplicitCategory = false)
        val resolvedUser = CatalogHydrator.resolvePlaylistForHome(userPlaylist, hasExplicitCategory = false)

        assertTrue(resolvedAdmin.isCuratedForHome)
        assertEquals("GrandSoniq", resolvedAdmin.ownerName)
        assertFalse(resolvedUser.isCuratedForHome)
    }

    @Test
    fun `resolvePlaylistDisplayOwnerName uses app name for editorial, curated, and legacy demo owners`() {
        val editorPlaylist = Playlist(
            id = "pl_ed_1",
            name = "Biên tập mới",
            ownerId = "demo_editor_free_01",
            ownerName = "Demo Biên tập viên (Free)",
            category = "editorial",
            isPublic = true
        )
        val userPlaylist = Playlist(
            id = "pl_user_2",
            name = "Nhạc đi làm",
            ownerId = "user_real_1",
            ownerName = "Minh Anh",
            category = "user",
            isPublic = true
        )

        assertEquals("GrandSoniq", CatalogHydrator.resolvePlaylistDisplayOwnerName(editorPlaylist))
        assertEquals("Minh Anh", CatalogHydrator.resolvePlaylistDisplayOwnerName(userPlaylist))
    }

    @Test
    fun `resolveAlbumPublisher falls back to app name when missing or legacy VSong name`() {
        val unnamed = CatalogHydrator.resolveAlbumPublisher(
            publisherId = "",
            existing = null,
            fetched = null,
            appName = "GrandSoniq"
        )
        val legacyVsong = CatalogHydrator.resolveAlbumPublisher(
            publisherId = "pub_grandsoniq",
            existing = Publisher(id = "pub_grandsoniq", name = "VSong", isVerified = true),
            fetched = null,
            appName = "GrandSoniq"
        )
        val realPub = CatalogHydrator.resolveAlbumPublisher(
            publisherId = "pub_vmusic",
            existing = null,
            fetched = Publisher(id = "pub_vmusic", name = "VMUSIC Entertainment", isVerified = true),
            appName = "GrandSoniq"
        )

        assertNull(unnamed)
        assertEquals("GrandSoniq", legacyVsong?.name)
        assertEquals("VMUSIC Entertainment", realPub?.name)
    }
}
